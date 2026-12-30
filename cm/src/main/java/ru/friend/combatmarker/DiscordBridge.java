package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DiscordBridge {
    public static class DiscordMsg {
        public final String id;
        public final String author;
        public final String content;

        public DiscordMsg(String id, String author, String content) {
            this.id = id;
            this.author = author;
            this.content = content;
        }
    }

    private static final String API_BASE = "https://discord.com" + "/api/v10/channels/";

    public static String botToken = "";
    public static String channelId = "";
    public static boolean mirrorToGameChat = true;

    public static final List<DiscordMsg> MESSAGES = new CopyOnWriteArrayList<>();
    public static volatile String statusText = "Не настроен (введите Token и ID канала)";
    public static volatile boolean isConnected = false;

    private static String lastSeenMessageId = "";
    private static long lastPollTime = 0;
    private static volatile boolean isPolling = false;

    private static final Path CONFIG_PATH = Paths.get("config", "combatmarker_discord.properties");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    public static boolean isConfigured() {
        return botToken != null && !botToken.trim().isEmpty()
                && channelId != null && !channelId.trim().isEmpty();
    }

    public static void tickClient() {
        if (!isConfigured() || isPolling) return;
        long now = System.currentTimeMillis();
        if (now - lastPollTime < 3000L) return;
        lastPollTime = now;
        fetchMessagesAsync();
    }

    public static void fetchMessagesAsync() {
        if (!isConfigured() || isPolling) return;
        isPolling = true;
        String token = botToken.trim();
        String chan = channelId.trim();

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + chan + "/messages?limit=20"))
                .header("Authorization", "Bot " + token)
                .header("User-Agent", "CombatMarkerMod (1.0)")
                .timeout(Duration.ofSeconds(6))
                .GET()
                .build();

        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenAccept(resp -> {
                    try {
                        if (resp.statusCode() == 200) {
                            List<DiscordMsg> parsed = parseMessagesJson(resp.body());
                            Collections.reverse(parsed);

                            if (!parsed.isEmpty()) {
                                String newestId = parsed.get(parsed.size() - 1).id;
                                if (!lastSeenMessageId.isEmpty() && !newestId.equals(lastSeenMessageId)) {
                                    boolean afterLast = false;
                                    for (DiscordMsg m : parsed) {
                                        if (afterLast && mirrorToGameChat) {
                                            notifyGameChat(m);
                                        }
                                        if (m.id.equals(lastSeenMessageId)) {
                                            afterLast = true;
                                        }
                                    }
                                }
                                lastSeenMessageId = newestId;
                            }

                            MESSAGES.clear();
                            MESSAGES.addAll(parsed);
                            isConnected = true;
                            statusText = "✔ Подключено к Discord (" + parsed.size() + " сообщ.)";
                        } else if (resp.statusCode() == 401) {
                            isConnected = false;
                            statusText = "✖ Ошибка 401: Неверный Bot Token";
                        } else if (resp.statusCode() == 403 || resp.statusCode() == 404) {
                            isConnected = false;
                            statusText = "✖ Нет доступа к каналу (проверьте ID и права бота)";
                        } else {
                            isConnected = false;
                            statusText = "⚠ Ошибка Discord API: HTTP " + resp.statusCode();
                        }
                    } catch (Exception e) {
                        isConnected = false;
                        statusText = "⚠ Ошибка разбора ответа Discord";
                    } finally {
                        isPolling = false;
                    }
                })
                .exceptionally(ex -> {
                    isConnected = false;
                    statusText = "⚠ Нет связи с серверами Discord (включите обход/VPN)";
                    isPolling = false;
                    return null;
                });
    }

    public static void sendMessageAsync(String senderName, String text) {
        if (!isConfigured() || text == null || text.trim().isEmpty()) return;
        String token = botToken.trim();
        String chan = channelId.trim();
        String payloadText = "**[" + senderName + "]**: " + text.trim();
        String jsonBody = "{\"content\":\"" + escapeJson(payloadText) + "\"}";

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(API_BASE + chan + "/messages"))
                .header("Authorization", "Bot " + token)
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("User-Agent", "CombatMarkerMod (1.0)")
                .timeout(Duration.ofSeconds(6))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenAccept(resp -> {
                    if (resp.statusCode() == 200 || resp.statusCode() == 201) {
                        lastPollTime = 0;
                    }
                });
    }

    private static void notifyGameChat(DiscordMsg msg) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendSystemMessage(
                        Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
                                .append(Component.literal(msg.author + ": ").withStyle(ChatFormatting.AQUA))
                                .append(Component.literal(msg.content).withStyle(ChatFormatting.WHITE))
                );
            }
        });
    }

    private static List<DiscordMsg> parseMessagesJson(String json) {
        List<DiscordMsg> list = new ArrayList<>();
        if (json == null || !json.startsWith("[")) return list;

        int depth = 0;
        int objStart = -1;
        boolean inStr = false;
        boolean esc = false;

        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (esc) { esc = false; continue; }
            if (c == '\\') { esc = true; continue; }
            if (c == '"') { inStr = !inStr; continue; }
            if (inStr) continue;

            if (c == '{') {
                if (depth == 0) objStart = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && objStart >= 0) {
                    String obj = json.substring(objStart, i + 1);
                    DiscordMsg m = parseSingleMessage(obj);
                    if (m != null) list.add(m);
                    objStart = -1;
                }
            }
        }
        return list;
    }

    private static DiscordMsg parseSingleMessage(String obj) {
        String id = extractJsonField(obj, "id");
        String content = extractJsonField(obj, "content");

        String author = "User";
        int authIdx = obj.indexOf("\"author\"");
        if (authIdx >= 0) {
            String sub = obj.substring(authIdx);
            String globalName = extractJsonField(sub, "global_name");
            String username = extractJsonField(sub, "username");
            if (globalName != null && !globalName.isEmpty() && !globalName.equals("null")) {
                author = globalName;
            } else if (username != null && !username.isEmpty()) {
                author = username;
            }
        }

        if (id == null || id.isEmpty()) return null;
        if (content == null || content.isEmpty()) content = "[вложение / стикер]";
        return new DiscordMsg(id, author, content);
    }

    private static String extractJsonField(String src, String key) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher m = p.matcher(src);
        if (m.find()) {
            return unescapeJson(m.group(1));
        }
        return "";
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String unescapeJson(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case 'n' -> sb.append(' ');
                    case 'r' -> {}
                    case 't' -> sb.append(' ');
                    case 'u' -> {
                        if (i + 4 < s.length()) {
                            String hex = s.substring(i + 1, i + 5);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            } catch (Exception ignored) {}
                        }
                    }
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            save();
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
            p.load(in);
            botToken = p.getProperty("botToken", "");
            channelId = p.getProperty("channelId", "");
            mirrorToGameChat = Boolean.parseBoolean(p.getProperty("mirrorToGameChat", "true"));
        } catch (Exception ignored) {}
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Properties p = new Properties();
            p.setProperty("botToken", botToken != null ? botToken.trim() : "");
            p.setProperty("channelId", channelId != null ? channelId.trim() : "");
            p.setProperty("mirrorToGameChat", String.valueOf(mirrorToGameChat));
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                p.store(out, "Combat Marker Discord Integration");
            }
        } catch (Exception ignored) {}
    }
}

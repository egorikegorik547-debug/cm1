package ru.friend.combatmarker;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

public class ClientConfig {
    public enum Theme {
        CRIMSON("Багровый неон", 0xFF2A2A, 0xFF758F, 0x06D6A0),
        CYBER("Кибер-бирюза", 0x00BBF9, 0x4CC9F0, 0x06D6A0),
        GOLD("Имперское золото", 0xFFB703, 0xFFD166, 0x80ED99),
        PHANTOM("Фантомный фиолет", 0x9B5DE5, 0xF15BB5, 0x00F5D4);

        public final String title;
        public final int primary;
        public final int secondary;
        public final int positive;

        Theme(String title, int primary, int secondary, int positive) {
            this.title = title;
            this.primary = primary;
            this.secondary = secondary;
            this.positive = positive;
        }
    }

    public static int themeIndex = 0;

    public static boolean showVignette = true;
    public static boolean showSparks = true;
    public static boolean showShake = true;
    public static boolean showWarningText = true;
    public static boolean showPartyHud = true;
    public static boolean showRouteCompass = true;
    public static boolean showMinimapHud = true;
    public static boolean showNavTrail = true;
    public static boolean showCoords = true;
    public static boolean showDistance = true;
    public static boolean showArmorAndFood = true;
    public static boolean showTotems = true;

    public static int combatOffsetX = 0;
    public static int combatOffsetY = 26;
    public static int partyHudX = 8;
    public static int partyHudY = 18;

    private static final Path CONFIG_PATH = Paths.get("config", "combatmarker_client.properties");

    public static Theme getTheme() {
        Theme[] values = Theme.values();
        return values[Math.floorMod(themeIndex, values.length)];
    }

    public static void cycleTheme() {
        themeIndex = (themeIndex + 1) % Theme.values().length;
        save();
    }

    public static void resetDefaults() {
        themeIndex = 0;
        showVignette = true;
        showSparks = true;
        showShake = true;
        showWarningText = true;
        showPartyHud = true;
        showRouteCompass = true;
        showMinimapHud = true;
        showNavTrail = true;
        showCoords = true;
        showDistance = true;
        showArmorAndFood = true;
        showTotems = true;
        combatOffsetX = 0;
        combatOffsetY = 26;
        partyHudX = 8;
        partyHudY = 18;
        save();
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            save();
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
            p.load(in);
            themeIndex = Integer.parseInt(p.getProperty("themeIndex", "0"));
            showVignette = Boolean.parseBoolean(p.getProperty("showVignette", "true"));
            showSparks = Boolean.parseBoolean(p.getProperty("showSparks", "true"));
            showShake = Boolean.parseBoolean(p.getProperty("showShake", "true"));
            showWarningText = Boolean.parseBoolean(p.getProperty("showWarningText", "true"));
            showPartyHud = Boolean.parseBoolean(p.getProperty("showPartyHud", "true"));
            showRouteCompass = Boolean.parseBoolean(p.getProperty("showRouteCompass", "true"));
            showMinimapHud = Boolean.parseBoolean(p.getProperty("showMinimapHud", "true"));
            showNavTrail = Boolean.parseBoolean(p.getProperty("showNavTrail", "true"));
            showCoords = Boolean.parseBoolean(p.getProperty("showCoords", "true"));
            showDistance = Boolean.parseBoolean(p.getProperty("showDistance", "true"));
            showArmorAndFood = Boolean.parseBoolean(p.getProperty("showArmorAndFood", "true"));
            showTotems = Boolean.parseBoolean(p.getProperty("showTotems", "true"));
            combatOffsetX = Integer.parseInt(p.getProperty("combatOffsetX", "0"));
            combatOffsetY = Integer.parseInt(p.getProperty("combatOffsetY", "26"));
            partyHudX = Integer.parseInt(p.getProperty("partyHudX", "8"));
            partyHudY = Integer.parseInt(p.getProperty("partyHudY", "18"));
        } catch (Exception ignored) {}
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Properties p = new Properties();
            p.setProperty("themeIndex", String.valueOf(themeIndex));
            p.setProperty("showVignette", String.valueOf(showVignette));
            p.setProperty("showSparks", String.valueOf(showSparks));
            p.setProperty("showShake", String.valueOf(showShake));
            p.setProperty("showWarningText", String.valueOf(showWarningText));
            p.setProperty("showPartyHud", String.valueOf(showPartyHud));
            p.setProperty("showRouteCompass", String.valueOf(showRouteCompass));
            p.setProperty("showMinimapHud", String.valueOf(showMinimapHud));
            p.setProperty("showNavTrail", String.valueOf(showNavTrail));
            p.setProperty("showCoords", String.valueOf(showCoords));
            p.setProperty("showDistance", String.valueOf(showDistance));
            p.setProperty("showArmorAndFood", String.valueOf(showArmorAndFood));
            p.setProperty("showTotems", String.valueOf(showTotems));
            p.setProperty("combatOffsetX", String.valueOf(combatOffsetX));
            p.setProperty("combatOffsetY", String.valueOf(combatOffsetY));
            p.setProperty("partyHudX", String.valueOf(partyHudX));
            p.setProperty("partyHudY", String.valueOf(partyHudY));
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                p.store(out, "Combat Marker Client Configuration");
            }
        } catch (Exception ignored) {}
    }
}

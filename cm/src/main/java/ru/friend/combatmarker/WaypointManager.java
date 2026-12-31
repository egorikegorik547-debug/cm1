package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class WaypointManager {
    public enum WaypointType {
        NORMAL("📍 Метка", "📍", 0x4CC9F0),
        FOOD("🍖 Еда", "🍖", 0x80ED99),
        DANGER("⚠ Опасность", "⚠", 0xFF3B3B),
        SAFE("🛡 Безопасно", "🛡", 0x06D6A0),
        LOOT("💎 Лут/Данж", "💎", 0xFFD166),
        BASE("🏠 Дом/База", "🏠", 0xB5179E);

        public final String label;
        public final String icon;
        public final int color;

        WaypointType(String label, String icon, int color) {
            this.label = label;
            this.icon = icon;
            this.color = color;
        }

        public static WaypointType fromName(String name) {
            for (WaypointType t : values()) {
                if (t.name().equalsIgnoreCase(name)) return t;
            }
            return NORMAL;
        }
    }

    public static class Waypoint {
        public final String id;
        public String name;
        public double x, y, z;
        public String dimension;
        public WaypointType type;
        public int color;
        public boolean isDeath;
        public boolean isServerGrave;
        public boolean isShared;

        public Waypoint(String id, String name, double x, double y, double z, String dimension,
                        WaypointType type, int color, boolean isDeath, boolean isServerGrave, boolean isShared) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.type = type != null ? type : WaypointType.NORMAL;
            this.color = color;
            this.isDeath = isDeath;
            this.isServerGrave = isServerGrave;
            this.isShared = isShared;
        }
    }

    public static WaypointType selectedType = WaypointType.NORMAL;
    public static final List<Waypoint> WAYPOINTS = new ArrayList<>();
    public static final List<String> ROUTE_IDS = new ArrayList<>();

    private static final Path SAVE_PATH = Paths.get("config", "combatmarker_waypoints.txt");

    public static void cycleSelectedType() {
        WaypointType[] vals = WaypointType.values();
        selectedType = vals[(selectedType.ordinal() + 1) % vals.length];
    }

    public static void addHere(String customName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Player p = mc.player;
        String dim = p.level().dimension().location().getPath();
        addAtCoords(customName, p.getX(), p.getY(), p.getZ(), dim);
    }

    public static void addAtCoords(String customName, double x, double y, double z, String dim) {
        WaypointType t = selectedType;
        String cleanInput = customName != null ? customName.trim() : "";
        String baseName = cleanInput.isEmpty()
                ? (t.label + " #" + (WAYPOINTS.size() + 1))
                : (t.icon + " " + cleanInput);

        String id = UUID.randomUUID().toString();
        if (PartyScreen.cachedData.inParty) {
            WAYPOINTS.add(new Waypoint(id, baseName, x, y, z, dim, t, t.color, false, false, true));
            PartyScreen.needsRebuild = true;
            CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.addWaypoint(id, baseName, x, y, z, dim, t.color, t.name()));
        } else {
            WAYPOINTS.add(new Waypoint(id, baseName, x, y, z, dim, t, t.color, false, false, false));
            save();
            PartyScreen.needsRebuild = true;
        }
    }

    public static void setLocalDeathFallback(double x, double y, double z, String dimension) {
        WAYPOINTS.removeIf(w -> w.id.equals("death_local"));
        Waypoint deathWp = new Waypoint("death_local", "☠ Место смерти", x, y, z, dimension, WaypointType.DANGER, 0xFF2A2A, true, false, false);
        WAYPOINTS.add(0, deathWp);
        save();
    }

    public static void syncFromServer(List<SyncPartyPacket.GraveEntry> serverGraves,
                                      List<SyncPartyPacket.SharedWaypointEntry> sharedWps,
                                      List<String> serverRoute,
                                      String selfName) {
        Set<String> validGraveIds = new HashSet<>();
        boolean hasOwnServerGrave = false;

        for (SyncPartyPacket.GraveEntry g : serverGraves) {
            String wpId = "grave_" + g.graveId();
            validGraveIds.add(wpId);
            boolean isMine = g.ownerName().equalsIgnoreCase(selfName);
            if (isMine) hasOwnServerGrave = true;

            String label = isMine ? "🪦 Моя могила" : ("🪦 Могила: " + g.ownerName());
            int col = isMine ? 0xFF2A2A : 0xFF9F1C;

            Waypoint existing = findById(wpId);
            if (existing == null) {
                WAYPOINTS.add(0, new Waypoint(wpId, label, g.x(), g.y(), g.z(), g.dimension(), WaypointType.DANGER, col, true, true, false));
            } else {
                existing.name = label;
                existing.x = g.x();
                existing.y = g.y();
                existing.z = g.z();
                existing.dimension = g.dimension();
            }
        }

        if (hasOwnServerGrave) {
            WAYPOINTS.removeIf(w -> w.id.equals("death_local"));
        }
        WAYPOINTS.removeIf(w -> w.isServerGrave && !validGraveIds.contains(w.id));

        Set<String> validSharedIds = new HashSet<>();
        for (SyncPartyPacket.SharedWaypointEntry sw : sharedWps) {
            validSharedIds.add(sw.id());
            Waypoint existing = findById(sw.id());
            WaypointType wType = WaypointType.fromName(sw.typeName());
            String fullTitle = sw.name().contains("(" + sw.author() + ")") ? sw.name() : (sw.name() + " (" + sw.author() + ")");
            if (existing == null) {
                WAYPOINTS.add(new Waypoint(sw.id(), fullTitle, sw.x(), sw.y(), sw.z(), sw.dimension(), wType, sw.color(), false, false, true));
            } else {
                existing.name = fullTitle;
                existing.x = sw.x();
                existing.y = sw.y();
                existing.z = sw.z();
                existing.dimension = sw.dimension();
                existing.type = wType;
                existing.color = sw.color();
            }
        }
        WAYPOINTS.removeIf(w -> w.isShared && !validSharedIds.contains(w.id));

        if (PartyScreen.cachedData.inParty) {
            ROUTE_IDS.clear();
            ROUTE_IDS.addAll(serverRoute);
        }
        ROUTE_IDS.removeIf(id -> findById(id) == null);
    }

    public static Waypoint findById(String id) {
        for (Waypoint w : WAYPOINTS) {
            if (w.id.equals(id)) return w;
        }
        return null;
    }

    public static void removeWaypoint(String id) {
        Waypoint target = findById(id);
        if (target == null) return;

        WAYPOINTS.removeIf(w -> w.id.equals(id));
        ROUTE_IDS.remove(id);
        PartyScreen.needsRebuild = true;

        if (target.isServerGrave && id.startsWith("grave_")) {
            String rawGraveId = id.substring(6);
            CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.removeGrave(rawGraveId));
            return;
        }

        if (target.isShared && PartyScreen.cachedData.inParty) {
            CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.removeWaypoint(id));
            return;
        }

        save();
    }

    public static void toggleInRoute(String id) {
        if (PartyScreen.cachedData.inParty) {
            if (ROUTE_IDS.contains(id)) ROUTE_IDS.remove(id);
            else ROUTE_IDS.add(id);
            PartyScreen.needsRebuild = true;
            CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.toggleRoute(id));
            return;
        }
        if (ROUTE_IDS.contains(id)) {
            ROUTE_IDS.remove(id);
        } else {
            ROUTE_IDS.add(id);
        }
        save();
        PartyScreen.needsRebuild = true;
    }

    public static void clearRoute() {
        ROUTE_IDS.clear();
        PartyScreen.needsRebuild = true;
        if (PartyScreen.cachedData.inParty) {
            CombatMarkerMod.CHANNEL.sendToServer(PartyActionPacket.clearRoute());
            return;
        }
        save();
    }

    public static List<Waypoint> getActiveRoute(String currentDimension) {
        List<Waypoint> res = new ArrayList<>();
        for (String id : ROUTE_IDS) {
            Waypoint w = findById(id);
            if (w != null && w.dimension.equals(currentDimension)) {
                res.add(w);
            }
        }
        return res;
    }

    public static void tickAutoAdvance(Player player) {
        if (player == null || ROUTE_IDS.isEmpty()) return;
        String dim = player.level().dimension().location().getPath();
        List<Waypoint> route = getActiveRoute(dim);
        if (route.isEmpty()) return;

        Waypoint next = route.get(0);
        double dist = Math.hypot(next.x - player.getX(), next.z - player.getZ());
        if (dist < 5.0 && Math.abs(next.y - player.getY()) < 6.0) {
            toggleInRoute(next.id);
        }
    }

    public static void save() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            List<String> lines = new ArrayList<>();
            List<String> persistentRoute = new ArrayList<>();
            for (String rId : ROUTE_IDS) {
                Waypoint w = findById(rId);
                if (w != null && !w.isServerGrave && !w.isShared) persistentRoute.add(rId);
            }
            lines.add("ROUTE=" + String.join(",", persistentRoute));
            for (Waypoint w : WAYPOINTS) {
                if (w.isServerGrave || w.isShared) continue;
                String safeName = w.name.replace("|", "/");
                lines.add(String.join("|",
                        w.id,
                        safeName,
                        String.valueOf(w.x),
                        String.valueOf(w.y),
                        String.valueOf(w.z),
                        w.dimension,
                        String.valueOf(w.color),
                        String.valueOf(w.isDeath),
                        w.type.name()
                ));
            }
            Files.write(SAVE_PATH, lines, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static void load() {
        WAYPOINTS.clear();
        ROUTE_IDS.clear();
        if (!Files.exists(SAVE_PATH)) return;
        try {
            List<String> lines = Files.readAllLines(SAVE_PATH, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.startsWith("ROUTE=")) {
                    String raw = line.substring(6).trim();
                    if (!raw.isEmpty()) {
                        ROUTE_IDS.addAll(Arrays.asList(raw.split(",")));
                    }
                    continue;
                }
                String[] parts = line.split("\\|");
                if (parts.length >= 8) {
                    WaypointType t = parts.length >= 9 ? WaypointType.fromName(parts[8]) : WaypointType.NORMAL;
                    WAYPOINTS.add(new Waypoint(
                            parts[0],
                            parts[1],
                            Double.parseDouble(parts[2]),
                            Double.parseDouble(parts[3]),
                            Double.parseDouble(parts[4]),
                            parts[5],
                            t,
                            Integer.parseInt(parts[6]),
                            Boolean.parseBoolean(parts[7]),
                            false,
                            false
                    ));
                }
            }
            ROUTE_IDS.removeIf(id -> findById(id) == null);
        } catch (Exception ignored) {}
    }
}

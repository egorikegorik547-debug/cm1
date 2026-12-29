package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class WaypointManager {
    public static class Waypoint {
        public final String id;
        public String name;
        public double x, y, z;
        public String dimension;
        public int color;
        public boolean isDeath;
        public boolean isServerGrave;

        public Waypoint(String id, String name, double x, double y, double z, String dimension, int color, boolean isDeath, boolean isServerGrave) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.color = color;
            this.isDeath = isDeath;
            this.isServerGrave = isServerGrave;
        }
    }

    public static final int[] PALETTE = { 0x4CC9F0, 0x06D6A0, 0xFFD166, 0xEF476F, 0xB5179E };
    public static final List<Waypoint> WAYPOINTS = new ArrayList<>();
    public static final List<String> ROUTE_IDS = new ArrayList<>();
    private static int colorCycle = 0;

    private static final Path SAVE_PATH = Paths.get("config", "combatmarker_waypoints.txt");

    public static void addHere(String customName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Player p = mc.player;
        String dim = p.level().dimension().location().getPath();
        String name = (customName == null || customName.trim().isEmpty())
                ? "Метка #" + (WAYPOINTS.size() + 1)
                : customName.trim();
        int col = PALETTE[colorCycle % PALETTE.length];
        colorCycle++;

        Waypoint wp = new Waypoint(UUID.randomUUID().toString(), name, p.getX(), p.getY(), p.getZ(), dim, col, false, false);
        WAYPOINTS.add(wp);
        save();
    }

    public static void setLocalDeathFallback(double x, double y, double z, String dimension) {
        WAYPOINTS.removeIf(w -> w.id.equals("death_local"));
        Waypoint deathWp = new Waypoint("death_local", "☠ Место смерти", x, y, z, dimension, 0xFF2A2A, true, false);
        WAYPOINTS.add(0, deathWp);
        save();
    }

    public static void syncPartyGraves(List<SyncPartyPacket.GraveEntry> serverGraves, String selfName) {
        Set<String> validIds = new HashSet<>();
        boolean hasOwnServerGrave = false;

        for (SyncPartyPacket.GraveEntry g : serverGraves) {
            String wpId = "grave_" + g.graveId();
            validIds.add(wpId);
            boolean isMine = g.ownerName().equalsIgnoreCase(selfName);
            if (isMine) hasOwnServerGrave = true;

            String label = isMine ? "🪦 Моя могила" : ("🪦 Могила: " + g.ownerName());
            int col = isMine ? 0xFF2A2A : 0xFF9F1C;

            Waypoint existing = null;
            for (Waypoint w : WAYPOINTS) {
                if (w.id.equals(wpId)) {
                    existing = w;
                    break;
                }
            }
            if (existing == null) {
                WAYPOINTS.add(0, new Waypoint(wpId, label, g.x(), g.y(), g.z(), g.dimension(), col, true, true));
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

        boolean removed = WAYPOINTS.removeIf(w -> w.isServerGrave && !validIds.contains(w.id));
        if (removed) {
            ROUTE_IDS.removeIf(id -> WAYPOINTS.stream().noneMatch(w -> w.id.equals(id)));
            PartyScreen.needsRebuild = true;
        }
    }

    public static void removeWaypoint(String id) {
        WAYPOINTS.removeIf(w -> w.id.equals(id));
        ROUTE_IDS.remove(id);
        save();
    }

    public static void toggleInRoute(String id) {
        if (ROUTE_IDS.contains(id)) {
            ROUTE_IDS.remove(id);
        } else {
            ROUTE_IDS.add(id);
        }
        save();
    }

    public static void clearRoute() {
        ROUTE_IDS.clear();
        save();
    }

    public static List<Waypoint> getActiveRoute(String currentDimension) {
        List<Waypoint> res = new ArrayList<>();
        for (String id : ROUTE_IDS) {
            for (Waypoint w : WAYPOINTS) {
                if (w.id.equals(id) && w.dimension.equals(currentDimension)) {
                    res.add(w);
                    break;
                }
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
            ROUTE_IDS.remove(next.id);
            save();
        }
    }

    public static void save() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            List<String> lines = new ArrayList<>();
            List<String> persistentRoute = new ArrayList<>();
            for (String rId : ROUTE_IDS) {
                if (!rId.startsWith("grave_")) persistentRoute.add(rId);
            }
            lines.add("ROUTE=" + String.join(",", persistentRoute));
            for (Waypoint w : WAYPOINTS) {
                if (w.isServerGrave) continue;
                String safeName = w.name.replace("|", "/");
                lines.add(String.join("|",
                        w.id,
                        safeName,
                        String.valueOf(w.x),
                        String.valueOf(w.y),
                        String.valueOf(w.z),
                        w.dimension,
                        String.valueOf(w.color),
                        String.valueOf(w.isDeath)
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
                    WAYPOINTS.add(new Waypoint(
                            parts[0],
                            parts[1],
                            Double.parseDouble(parts[2]),
                            Double.parseDouble(parts[3]),
                            Double.parseDouble(parts[4]),
                            parts[5],
                            Integer.parseInt(parts[6]),
                            Boolean.parseBoolean(parts[7]),
                            false
                    ));
                }
            }
            ROUTE_IDS.removeIf(id -> WAYPOINTS.stream().noneMatch(w -> w.id.equals(id)));
        } catch (Exception ignored) {}
    }
}

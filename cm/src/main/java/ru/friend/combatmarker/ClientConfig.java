package ru.friend.combatmarker;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;

public class ClientConfig {
    public enum Theme {
        CYBER_BLUE("Кибер-Синий", 0x3A86FF, 0x4CC9F0, 0x06D6A0),
        CRIMSON("Багровый Адреналин", 0xE63946, 0xFF758F, 0xFFB703),
        TOXIC_GREEN("Изумрудный Токсик", 0x06D6A0, 0x80ED99, 0x38B000),
        ROYAL_GOLD("Золотой Империал", 0xFFB703, 0xFFD166, 0xFB8500),
        NEON_PURPLE("Фиолетовый Неон", 0x9B5DE5, 0xF15BB5, 0x00BBF9);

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
    public static boolean showCoords = true;
    public static boolean showDistance = true;
    public static boolean showRadar = true;
    public static boolean showWaypointsOnRadar = true;
    public static boolean showRouteCompass = true;

    public static int combatOffsetX = 0;
    public static int combatOffsetY = 14;
    public static int partyHudX = 8;
    public static int partyHudY = 60;
    public static int radarOffsetX = 10;
    public static int radarOffsetY = 10;
    public static int radarRange = 150;

    private static final Path CONFIG_PATH = Paths.get("config", "combatmarker_client.properties");

    public static Theme getTheme() {
        Theme[] vals = Theme.values();
        return vals[Math.floorMod(themeIndex, vals.length)];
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
        showCoords = true;
        showDistance = true;
        showRadar = true;
        showWaypointsOnRadar = true;
        showRouteCompass = true;
        combatOffsetX = 0;
        combatOffsetY = 14;
        partyHudX = 8;
        partyHudY = 60;
        radarOffsetX = 10;
        radarOffsetY = 10;
        radarRange = 150;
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
            showCoords = Boolean.parseBoolean(p.getProperty("showCoords", "true"));
            showDistance = Boolean.parseBoolean(p.getProperty("showDistance", "true"));
            showRadar = Boolean.parseBoolean(p.getProperty("showRadar", "true"));
            showWaypointsOnRadar = Boolean.parseBoolean(p.getProperty("showWaypointsOnRadar", "true"));
            showRouteCompass = Boolean.parseBoolean(p.getProperty("showRouteCompass", "true"));
            combatOffsetX = Integer.parseInt(p.getProperty("combatOffsetX", "0"));
            combatOffsetY = Integer.parseInt(p.getProperty("combatOffsetY", "14"));
            partyHudX = Integer.parseInt(p.getProperty("partyHudX", "8"));
            partyHudY = Integer.parseInt(p.getProperty("partyHudY", "60"));
            radarOffsetX = Integer.parseInt(p.getProperty("radarOffsetX", "10"));
            radarOffsetY = Integer.parseInt(p.getProperty("radarOffsetY", "10"));
            radarRange = Integer.parseInt(p.getProperty("radarRange", "150"));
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
            p.setProperty("showCoords", String.valueOf(showCoords));
            p.setProperty("showDistance", String.valueOf(showDistance));
            p.setProperty("showRadar", String.valueOf(showRadar));
            p.setProperty("showWaypointsOnRadar", String.valueOf(showWaypointsOnRadar));
            p.setProperty("showRouteCompass", String.valueOf(showRouteCompass));
            p.setProperty("combatOffsetX", String.valueOf(combatOffsetX));
            p.setProperty("combatOffsetY", String.valueOf(combatOffsetY));
            p.setProperty("partyHudX", String.valueOf(partyHudX));
            p.setProperty("partyHudY", String.valueOf(partyHudY));
            p.setProperty("radarOffsetX", String.valueOf(radarOffsetX));
            p.setProperty("radarOffsetY", String.valueOf(radarOffsetY));
            p.setProperty("radarRange", String.valueOf(radarRange));
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                p.store(out, "Combat Marker Client Settings");
            }
        } catch (Exception ignored) {}
    }
}

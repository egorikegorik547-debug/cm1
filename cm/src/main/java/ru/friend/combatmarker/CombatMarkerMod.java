package ru.friend.combatmarker;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.lwjgl.glfw.GLFW;

@Mod(CombatMarkerMod.MODID)
public class CombatMarkerMod {
    public static final String MODID = "combatmarker";
    private static final String PROTOCOL = "7";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MODID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final RegistryObject<Item> GRAVE_DETECTOR = ITEMS.register("grave_detector",
            () -> new GraveDetectorItem(new Item.Properties().stacksTo(1)));

    public CombatMarkerMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(modEventBus);
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::clientSetup);
        modEventBus.addListener(this::addCreative);
        MinecraftForge.EVENT_BUS.register(new CombatHandler());
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(GRAVE_DETECTOR);
        }
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        int id = 0;
        CHANNEL.registerMessage(id++, SyncCombatPacket.class,
                SyncCombatPacket::encode, SyncCombatPacket::decode, SyncCombatPacket::handle);
        CHANNEL.registerMessage(id++, PartyActionPacket.class,
                PartyActionPacket::encode, PartyActionPacket::decode, PartyActionPacket::handle);
        CHANNEL.registerMessage(id++, SyncPartyPacket.class,
                SyncPartyPacket::encode, SyncPartyPacket::decode, SyncPartyPacket::handle);
    }

    private void clientSetup(final FMLClientSetupEvent event) {
        ClientConfig.load();
        WaypointManager.load();
        RecipeAndNoteManager.load();
        SpawnPointManager.load();
        DiscordBridge.load();
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        PartyManager.registerCommands(event.getDispatcher());
    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        public static KeyMapping OPEN_PARTY_KEY;
        public static KeyMapping QUICK_WAYPOINT_KEY;
        public static KeyMapping OPEN_MAP_KEY;
        public static KeyMapping TACTICAL_PING_KEY;

        @SubscribeEvent
        public static void registerOverlays(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("combat_hud", new CombatHudOverlay());
        }

        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            OPEN_PARTY_KEY = new KeyMapping(
                    "Открыть меню отряда, крафтов и Discord",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_P,
                    "Combat Marker"
            );
            QUICK_WAYPOINT_KEY = new KeyMapping(
                    "Быстро поставить общую метку",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_M,
                    "Combat Marker"
            );
            OPEN_MAP_KEY = new KeyMapping(
                    "Открыть тактическую карту мира",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_N,
                    "Combat Marker"
            );
            TACTICAL_PING_KEY = new KeyMapping(
                    "Тактический 3D-пинг по взгляду",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_V,
                    "Combat Marker"
            );
            event.register(OPEN_PARTY_KEY);
            event.register(QUICK_WAYPOINT_KEY);
            event.register(OPEN_MAP_KEY);
            event.register(TACTICAL_PING_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = MODID, value = Dist.CLIENT)
    public static class ClientForgeEvents {
        private static boolean wasDead = false;
        private static int exploreTick = 0;

        @SubscribeEvent
        public static void onScreenOpen(ScreenEvent.Opening event) {
            if (event.getScreen() instanceof DeathScreen) {
                SpawnPointManager.isChoosingRespawn = true;
                event.setNewScreen(new PartyScreen(1));
            }
        }

        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            WaypointManager.WAYPOINTS.removeIf(w -> w.isDeath || w.isServerGrave || w.isShared);
            WaypointManager.ROUTE_IDS.clear();
            WorldMapRenderer.clearCache();
            CombatHudOverlay.clientTicksLeft = 0;
            SpawnPointManager.isChoosingRespawn = false;
        }

        @SubscribeEvent
        public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
            WaypointManager.WAYPOINTS.removeIf(w -> w.isDeath || w.isServerGrave || w.isShared);
            WaypointManager.ROUTE_IDS.clear();
            WorldMapRenderer.clearCache();
            SpawnPointManager.isChoosingRespawn = false;
        }

        @SubscribeEvent
        public static void onKeyInput(InputEvent.Key event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;

            if (event.getKey() == GLFW.GLFW_KEY_B && event.getAction() == GLFW.GLFW_PRESS && Screen.hasControlDown()) {
                SpawnPointManager.tryBindNearBed("");
                return;
            }

            if (ClientModEvents.OPEN_PARTY_KEY != null && ClientModEvents.OPEN_PARTY_KEY.consumeClick()) {
                mc.setScreen(new PartyScreen(0));
            }
            if (ClientModEvents.OPEN_MAP_KEY != null && ClientModEvents.OPEN_MAP_KEY.consumeClick()) {
                mc.setScreen(new PartyScreen(1));
            }
            if (ClientModEvents.TACTICAL_PING_KEY != null && ClientModEvents.TACTICAL_PING_KEY.consumeClick()) {
                PingManager.createPingFromLook();
            }
            if (ClientModEvents.QUICK_WAYPOINT_KEY != null && ClientModEvents.QUICK_WAYPOINT_KEY.consumeClick()) {
                WaypointManager.addHere("");
                mc.player.displayClientMessage(
                        Component.literal("📍 Метка поставлена на [" + (int) mc.player.getX() + ", " + (int) mc.player.getY() + ", " + (int) mc.player.getZ() + "]")
                                .withStyle(ChatFormatting.AQUA),
                        true
                );
            }
        }

                @SubscribeEvent
        public static void onMouseInput(InputEvent.MouseButton.Pre event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && event.getAction() == GLFW.GLFW_PRESS) {
                PingManager.createPingFromLook();
            }
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) {
                wasDead = false;
                return;
            }

            DiscordBridge.tickClient();

            exploreTick++;
            if (exploreTick >= 15) {
                exploreTick = 0;
                WorldMapRenderer.tickExploreAroundPlayer(mc.player, mc.level);
            }

            boolean isDead = !mc.player.isAlive() || mc.player.getHealth() <= 0f;
            if (isDead && !wasDead) {
                String dim = mc.player.level().dimension().location().getPath();
                WaypointManager.setLocalDeathFallback(mc.player.getX(), mc.player.getY(), mc.player.getZ(), dim);
                SpawnPointManager.isChoosingRespawn = true;
                mc.setScreen(new PartyScreen(1));
            } else if (!isDead) {
                SpawnPointManager.isChoosingRespawn = false;
                WaypointManager.tickAutoAdvance(mc.player);
            }
            wasDead = isDead;
        }
    }
}


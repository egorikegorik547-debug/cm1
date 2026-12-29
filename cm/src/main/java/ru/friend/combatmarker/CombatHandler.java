package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CombatHandler {
    public static final int COMBAT_DURATION_TICKS = 300;
    private static final Map<UUID, Integer> TIMERS = new ConcurrentHashMap<>();

    @SubscribeEvent
    public void onLivingAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        if (event.getEntity() instanceof ServerPlayer victim && event.getSource().getEntity() instanceof ServerPlayer attacker) {
            if (!victim.getUUID().equals(attacker.getUUID()) && PartyManager.areInSameParty(victim.getUUID(), attacker.getUUID())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        if (event.getAmount() <= 0) return;

        Entity victim = event.getEntity();
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || victim.getUUID().equals(attacker.getUUID())) return;

        if (victim instanceof ServerPlayer victimPlayer && attacker instanceof ServerPlayer attackerPlayer) {
            if (PartyManager.areInSameParty(victimPlayer.getUUID(), attackerPlayer.getUUID())) {
                event.setCanceled(true);
                return;
            }
            tagPlayer(victimPlayer);
            tagPlayer(attackerPlayer);
            return;
        }

        if (attacker instanceof ServerPlayer attackerPlayer && victim instanceof Enemy) {
            tagPlayer(attackerPlayer);
            return;
        }

        if (victim instanceof ServerPlayer victimPlayer && attacker instanceof Enemy) {
            tagPlayer(victimPlayer);
        }
    }

    private void tagPlayer(ServerPlayer player) {
        boolean wasOut = !TIMERS.containsKey(player.getUUID());
        TIMERS.put(player.getUUID(), COMBAT_DURATION_TICKS);
        syncToClient(player, COMBAT_DURATION_TICKS);
        if (wasOut) {
            player.sendSystemMessage(Component.literal("⚔ Вы вступили в бой! Не выходите из игры 15 сек.")
                    .withStyle(ChatFormatting.RED));
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()) return;
        if (!(event.player instanceof ServerPlayer player)) return;

        UUID id = player.getUUID();
        Integer left = TIMERS.get(id);
        if (left != null) {
            if (left <= 1) {
                TIMERS.remove(id);
                syncToClient(player, 0);
                player.sendSystemMessage(Component.literal("✔ Режим боя окончен. Выход безопасен.")
                        .withStyle(ChatFormatting.GREEN));
            } else {
                TIMERS.put(id, left - 1);
                if (left % 10 == 0) {
                    syncToClient(player, left - 1);
                }
            }
        }
    }

    @SubscribeEvent
    public void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            if (TIMERS.remove(player.getUUID()) != null) {
                syncToClient(player, 0);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            PartyManager.handleLogout(player);
            Integer left = TIMERS.remove(player.getUUID());
            if (left != null && left > 0) {
                if (player.getServer() != null) {
                    player.getServer().getPlayerList().broadcastSystemMessage(
                            Component.literal("☠ Игрок " + player.getName().getString() + " вышел во время боя и погиб!")
                                    .withStyle(ChatFormatting.DARK_RED),
                            false
                    );
                }
                player.kill();
            }
        }
    }

    private void syncToClient(ServerPlayer player, int ticks) {
        CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncCombatPacket(ticks));
    }
}

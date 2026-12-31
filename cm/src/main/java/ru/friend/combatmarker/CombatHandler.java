package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class CombatHandler {
    public static final int COMBAT_DURATION_TICKS = 300;
    private static final Map<UUID, Integer> TIMERS = new ConcurrentHashMap<>();
    // Карта активных противников каждого игрока: playerUUID -> Set<enemyUUID>
    private static final Map<UUID, Set<UUID>> COMBAT_OPPONENTS = new ConcurrentHashMap<>();
    private static final ResourceLocation GRAVESTONE_BLOCK_ID = new ResourceLocation("gravestone", "gravestone");
    private int partySyncCounter = 0;

    public static boolean isInCombat(UUID playerId) {
        Integer t = TIMERS.get(playerId);
        return t != null && t > 0;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        partySyncCounter++;
        if (partySyncCounter >= 10) {
            partySyncCounter = 0;
            PartyManager.tickSyncAll(event.getServer());
        }
    }

        @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            PartyActionPacket.applyPendingBedTeleport(player);
        }
    }

    @SubscribeEvent
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            PartyManager.syncAllPlayers(player.getServer());
        }
    }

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
            tagPlayer(victimPlayer, attackerPlayer.getUUID(), "PvP: " + attackerPlayer.getName().getString());
            tagPlayer(attackerPlayer, victimPlayer.getUUID(), "PvP: " + victimPlayer.getName().getString());
            PartyManager.recordCombatDamage(attackerPlayer, victimPlayer.getName().getString(), event.getAmount(), true);
            PartyManager.recordCombatDamage(victimPlayer, attackerPlayer.getName().getString(), event.getAmount(), false);
            return;
        }

        if (attacker instanceof ServerPlayer attackerPlayer && victim instanceof Enemy) {
            tagPlayer(attackerPlayer, victim.getUUID(), "Моб: " + victim.getDisplayName().getString());
            PartyManager.recordCombatDamage(attackerPlayer, victim.getDisplayName().getString(), event.getAmount(), true);
            return;
        }

        if (victim instanceof ServerPlayer victimPlayer && attacker instanceof Enemy) {
            tagPlayer(victimPlayer, attacker.getUUID(), "Моб: " + attacker.getDisplayName().getString());
            PartyManager.recordCombatDamage(victimPlayer, attacker.getDisplayName().getString(), event.getAmount(), false);
        }
    }

    private void tagPlayer(ServerPlayer player, UUID opponentId, String reason) {
        boolean wasOut = !TIMERS.containsKey(player.getUUID());
        TIMERS.put(player.getUUID(), COMBAT_DURATION_TICKS);
        if (opponentId != null) {
            COMBAT_OPPONENTS.computeIfAbsent(player.getUUID(), k -> ConcurrentHashMap.newKeySet()).add(opponentId);
        }
        syncToClient(player, COMBAT_DURATION_TICKS);
        if (wasOut) {
            player.sendSystemMessage(Component.literal("⚔ Вы вступили в бой! Не выходите из игры 15 сек.")
                    .withStyle(ChatFormatting.RED));
            PartyManager.addCombatLog(player.getName().getString() + " вступил в бой (" + reason + ")");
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
                COMBAT_OPPONENTS.remove(id);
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

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onAnyLivingDeath(LivingDeathEvent event) {
        LivingEntity deadEntity = event.getEntity();
        if (deadEntity.level().isClientSide()) return;
        UUID deadId = deadEntity.getUUID();

        // 1. Проверяем всех игроков, которые дрались с погибшим (игроком или мобом) — снимаем им КД боя!
        if (deadEntity.getServer() != null) {
            for (Map.Entry<UUID, Set<UUID>> entry : new ArrayList<>(COMBAT_OPPONENTS.entrySet())) {
                Set<UUID> opps = entry.getValue();
                if (opps != null && opps.remove(deadId)) {
                    if (opps.isEmpty()) {
                        UUID fighterId = entry.getKey();
                        COMBAT_OPPONENTS.remove(fighterId);
                        if (TIMERS.remove(fighterId) != null) {
                            ServerPlayer fighter = deadEntity.getServer().getPlayerList().getPlayer(fighterId);
                            if (fighter != null) {
                                syncToClient(fighter, 0);
                                fighter.sendSystemMessage(Component.literal("✔ Противник повержен! Режим боя снят.")
                                        .withStyle(ChatFormatting.GREEN));
                            }
                        }
                    }
                }
            }
        }

        // 2. Если погиб сам игрок — сбрасываем его таймер и фиксируем могилу в текущем мире
        if (deadEntity instanceof ServerPlayer player) {
            TIMERS.remove(player.getUUID());
            COMBAT_OPPONENTS.remove(player.getUUID());
            syncToClient(player, 0);

            String killerName = event.getSource().getEntity() != null
                    ? event.getSource().getEntity().getDisplayName().getString()
                    : event.getSource().getMsgId();
            PartyManager.recordDeathStat(player, killerName);

            if (player.level() instanceof ServerLevel serverLevel && player.getServer() != null) {
                BlockPos deathPos = player.blockPosition();
                String dim = serverLevel.dimension().location().getPath();

                player.getServer().tell(new net.minecraft.server.TickTask(
                        player.getServer().getTickCount() + 2,
                        () -> {
                            BlockPos foundGrave = findNearestGravestone(serverLevel, deathPos, 8);
                            BlockPos finalPos = foundGrave != null ? foundGrave : deathPos;
                            PartyManager.recordGrave(player, finalPos.getX() + 0.5, finalPos.getY() + 0.5, finalPos.getZ() + 0.5, dim);
                        }
                ));
            }
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().isClientSide()) return;
        Block block = event.getState().getBlock();
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        if (GRAVESTONE_BLOCK_ID.equals(key) && event.getLevel() instanceof ServerLevel sl) {
            BlockPos pos = event.getPos();
            String dim = sl.dimension().location().getPath();
            PartyManager.removeGraveAt(sl.getServer(), pos.getX(), pos.getY(), pos.getZ(), dim);
        }
    }

    private BlockPos findNearestGravestone(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos check = center.offset(dx, dy, dz);
                    ResourceLocation id = ForgeRegistries.BLOCKS.getKey(level.getBlockState(check).getBlock());
                    if (GRAVESTONE_BLOCK_ID.equals(id)) {
                        double d = check.distSqr(center);
                        if (d < bestDist) {
                            bestDist = d;
                            best = check;
                        }
                    }
                }
            }
        }
        return best;
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            PartyManager.handleLogout(player);
            COMBAT_OPPONENTS.remove(player.getUUID());
            Integer left = TIMERS.remove(player.getUUID());
            if (left != null && left > 0) {
                PartyManager.addCombatLog("☠ " + player.getName().getString() + " ЛИВНУЛ В БОЮ и был казнён!");
                if (player.getServer() != null) {
                    player.getServer().getPlayerList().broadcastSystemMessage(
                            Component.literal("☠ Игрок " + player.getName().getString() + " вышел во время боя и погиб!")
                                    .withStyle(ChatFormatting.DARK_RED),
                            false
                    );
                }
                player.kill();
            }
            PartyManager.syncAllPlayers(player.getServer());
        }
    }

    private void syncToClient(ServerPlayer player, int ticks) {
        CombatMarkerMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncCombatPacket(ticks));
    }
}


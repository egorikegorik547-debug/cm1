package ru.friend.combatmarker;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class GraveDetectorItem extends Item {
    public GraveDetectorItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.getCooldowns().addCooldown(this, 30);

        if (level.isClientSide()) {
            List<BlockPos> foundGraves = scanAllGravesInRadius(level, player.blockPosition(), 150);
            if (foundGraves.isEmpty()) {
                level.playSound(player, player.blockPosition(), SoundEvents.LODESTONE_COMPASS_LOCK, SoundSource.PLAYERS, 0.7f, 0.6f);
                player.displayClientMessage(
                        Component.literal("📡 Детектор: в радиусе 150 блоков могил не найдено.")
                                .withStyle(ChatFormatting.GRAY),
                        true
                );
            } else {
                level.playSound(player, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9f, 1.35f);
                String dim = level.dimension().location().getPath();
                int addedCount = 0;

                for (BlockPos pos : foundGraves) {
                    String wpId = "detected_grave_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ();
                    if (WaypointManager.findById(wpId) == null) {
                        String title = "🪦 Могила [" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]";
                        WaypointManager.WAYPOINTS.add(0, new WaypointManager.Waypoint(
                                wpId, title, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                dim, WaypointManager.WaypointType.DANGER, 0xFF9F1C, true, false, false
                        ));
                        addedCount++;
                    }
                }
                if (addedCount > 0) {
                    WaypointManager.save();
                    PartyScreen.needsRebuild = true;
                }

                BlockPos nearest = foundGraves.get(0);
                int dist = (int) Math.sqrt(nearest.distSqr(player.blockPosition()));
                player.displayClientMessage(
                        Component.literal(String.format("📡 Найдено могил: %d! Ближайшая: [%d, %d, %d] (%dм) — отмечено на карте [N]",
                                foundGraves.size(), nearest.getX(), nearest.getY(), nearest.getZ(), dist))
                                .withStyle(ChatFormatting.GOLD),
                        false
                );
            }
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    public static List<BlockPos> scanAllGravesInRadius(Level level, BlockPos center, int radius) {
        List<BlockPos> results = new ArrayList<>();
        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        double maxDistSq = (double) radius * radius;

        BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);

                for (BlockPos bePos : chunk.getBlockEntitiesPos()) {
                    if (bePos.distSqr(center) <= maxDistSq && isGraveBlock(level.getBlockState(bePos).getBlock())) {
                        results.add(bePos.immutable());
                    }
                }

                int baseX = cx << 4;
                int baseZ = cz << 4;
                for (int lx = 0; lx < 16; lx++) {
                    int wx = baseX + lx;
                    int dx = wx - center.getX();
                    if (dx * dx > maxDistSq) continue;
                    for (int lz = 0; lz < 16; lz++) {
                        int wz = baseZ + lz;
                        int dz = wz - center.getZ();
                        if (dx * dx + dz * dz > maxDistSq) continue;

                        for (int y = minY; y < maxY; y++) {
                            mPos.set(wx, y, wz);
                            Block b = chunk.getBlockState(mPos).getBlock();
                            if (isGraveBlock(b)) {
                                BlockPos imm = mPos.immutable();
                                if (!results.contains(imm)) results.add(imm);
                            }
                        }
                    }
                }
            }
        }

        results.sort(Comparator.comparingDouble(p -> p.distSqr(center)));
        return results;
    }

    private static boolean isGraveBlock(Block block) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
        if (id == null) return false;
        String path = id.getPath().toLowerCase();
        String ns = id.getNamespace().toLowerCase();
        return ns.equals("gravestone") || path.contains("gravestone") || path.equals("grave") || path.contains("tombstone");
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("Нажмите ПКМ, чтобы просканировать").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("все могилы в радиусе 150 блоков").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("и нанести их на карту [N].").withStyle(ChatFormatting.GRAY));
    }
}


package com.secretfire.item;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * Tektonik Yarık İzleyici / Yarık İbresi (secretfire:rift_scanner):
 * 1. Underground (Y < 100): Emits a seismic pulse into surrounding rock, locating the nearest
 *    thermonite_ore, heavy_core_ore, or sulfur_deposit vein within 24 blocks with depth-modulated
 *    echo pitch (above/below/level) and a directional particle trail.
 * 2. Surface (or Shift+Right-Click): Emits a directional sonar pulse toward Planet 9's main
 *    tectonic crater & altar at (0, Y, 0).
 */
public class RiftScannerItem extends Item {
    public static final int VEIN_SCAN_RADIUS = 24;

    public RiftScannerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            // Unified Multi-Mode Scanner: delegate to carried Ember Compass in Overworld or on Shift+Right-Click
            boolean hasCarriedCompass = false;
            for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                if (sp.getInventory().getItem(i).is(SecretFireItems.EMBER_COMPASS)) {
                    hasCarriedCompass = true;
                    break;
                }
            }
            if (!DeadEarthEnvironmentManager.isDeadEarth(serverLevel)) {
                if (hasCarriedCompass) {
                    return SecretFireItems.EMBER_COMPASS.use(level, player, hand);
                }
                serverLevel.playSound(null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                        SecretFireSounds.RIFT_PULSE, SoundSource.PLAYERS, 0.34f, 0.52f);
                sp.sendOverlayMessage(Component.translatable("item.secretfire.rift_scanner.wrong_dim"));
                sp.getCooldowns().addCooldown(stack, 15);
                return InteractionResult.FAIL;
            }
            if (sp.isShiftKeyDown() && hasCarriedCompass) {
                return SecretFireItems.EMBER_COMPASS.use(level, player, hand);
            }

            if (sp.getY() < 100.0 && !sp.isShiftKeyDown()) {
                if (tryAcousticVeinScan(serverLevel, sp, stack)) {
                    return InteractionResult.SUCCESS;
                }
                if (!serverLevel.canSeeSky(sp.blockPosition().above())) {
                    serverLevel.playSound(
                            null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                            SecretFireSounds.RIFT_PULSE, SoundSource.PLAYERS, 0.58f, 0.54f
                    );
                    sp.sendOverlayMessage(Component.translatable("item.secretfire.rift_scanner.no_vein"));
                    sp.getCooldowns().addCooldown(stack, 18);
                    return InteractionResult.SUCCESS;
                }
            }

            if (!sp.isShiftKeyDown()) {
                BlockPos geyserPos = com.secretfire.world.SurfaceMicroEventManager.getActiveGeyserPos();
                if (geyserPos != null && geyserPos.distSqr(sp.blockPosition()) <= 96.0 * 96.0) {
                    Vec3 from = sp.getEyePosition().subtract(0.0, 0.35, 0.0);
                    Vec3 to = Vec3.atCenterOf(geyserPos);
                    Vec3 delta = to.subtract(from);
                    double dist = Math.hypot(delta.x, delta.z);
                    Vec3 dir = delta.lengthSqr() > 1.0e-4 ? delta.normalize() : new Vec3(0.0, 0.0, 1.0);
                    for (int step = 1; step <= 12; step++) {
                        Vec3 p = from.add(dir.scale(step * 1.05));
                        serverLevel.sendParticles(
                                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF8C24),
                                p.x, p.y, p.z, 1, 0.04, 0.04, 0.04, 0.005);
                    }
                    serverLevel.playSound(null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                            SecretFireSounds.RIFT_PULSE, SoundSource.PLAYERS, 0.66f, 1.18f);
                    sp.sendOverlayMessage(Component.translatable("item.secretfire.rift_scanner.geyser_found", Math.round(dist)));
                    sp.getCooldowns().addCooldown(stack, 24);
                    return InteractionResult.SUCCESS;
                }
            }

            BlockPos riftCenter = DeadEarthEnvironmentManager.ensureMainHearthReady(serverLevel);
            Vec3 from = sp.getEyePosition().subtract(0.0, 0.35, 0.0);
            Vec3 to = new Vec3(riftCenter.getX() + 0.5, riftCenter.getY() + 1.0, riftCenter.getZ() + 0.5);
            Vec3 delta = to.subtract(from);
            double dist = Math.hypot(delta.x, delta.z);
            Vec3 dir = delta.lengthSqr() > 1.0e-4 ? delta.normalize() : new Vec3(0.0, 0.0, 1.0);

            for (int step = 1; step <= 14; step++) {
                double distAlong = step * 1.15;
                Vec3 p = from.add(dir.scale(distAlong));
                serverLevel.sendParticles(step % 3 == 0 ? ParticleTypes.FLAME : ParticleTypes.END_ROD,
                        p.x, p.y, p.z, 1, 0.04, 0.04, 0.04, 0.005);
            }

            float proximityPitch = 0.84f + 0.36f * Mth.clamp(1.0f - (float) (dist / 260.0), 0.0f, 1.0f);
            serverLevel.playSound(null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                    SecretFireSounds.RIFT_PULSE, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.64f),
                    SecretFireSounds.varyPitch(serverLevel.getRandom(), proximityPitch));
            float coilFlux = com.secretfire.world.MagneticFieldManager.sampleMagneticFluxAt(sp.getX(), sp.getY() + 1.0, sp.getZ());
            float oreFlux = com.secretfire.world.MagneticFieldManager.sampleNaturalOreFlux(serverLevel, sp.blockPosition(), 14);
            float flux = Math.max(coilFlux, oreFlux);
            if (flux > 0.15f) {
                sp.sendOverlayMessage(Component.translatable("item.secretfire.rift_scanner.magnetic_anomaly",
                        Math.round(flux * 100.0f), Math.round(dist)));
            } else {
                sp.sendOverlayMessage(Component.translatable("item.secretfire.rift_scanner.distance", Math.round(dist)));
            }
            sp.getCooldowns().addCooldown(stack, 30);
        }
        return InteractionResult.SUCCESS;
    }

    private static boolean isVeinTarget(BlockState st) {
        return st.is(SecretFireBlocks.THERMONITE_ORE)
                || st.is(SecretFireBlocks.HEAVY_CORE_ORE)
                || st.is(SecretFireBlocks.SULFUR_DEPOSIT)
                || st.is(SecretFireBlocks.INSCRIBED_TABLET);
    }

    private static boolean tryAcousticVeinScan(ServerLevel level, ServerPlayer player, ItemStack stack) {
        BlockPos origin = player.blockPosition();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        int r = VEIN_SCAN_RADIUS;
        int rSq = r * r;

        BlockPos bestPos = null;
        BlockState bestState = null;
        double bestDistSq = rSq + 1.0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // Palette prefilter (same idea as EmberLanternItem.findNearestConcealedOre): only sections whose
        // palette may hold a target are scanned, instead of reading every block of the ~58k-block sphere.
        java.util.Set<Long> hotSections = new java.util.HashSet<>();
        int minSecY = Math.max(level.getMinY(), oy - r) >> 4;
        int maxSecY = Math.min(level.getMaxY() - 1, oy + r) >> 4;
        for (int cx = (ox - r) >> 4; cx <= (ox + r) >> 4; cx++) {
            for (int cz = (oz - r) >> 4; cz <= (oz + r) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                var chunk = level.getChunk(cx, cz);
                for (int secY = minSecY; secY <= maxSecY; secY++) {
                    int idx = chunk.getSectionIndexFromSectionY(secY);
                    if (idx < 0 || idx >= chunk.getSections().length) {
                        continue;
                    }
                    var section = chunk.getSections()[idx];
                    if (section != null && !section.hasOnlyAir() && section.maybeHas(RiftScannerItem::isVeinTarget)) {
                        hotSections.add(net.minecraft.core.SectionPos.asLong(cx, secY, cz));
                    }
                }
            }
        }
        if (hotSections.isEmpty()) {
            return false;
        }

        for (int dx = -r; dx <= r; dx++) {
            int wx = ox + dx;
            for (int dz = -r; dz <= r; dz++) {
                int horizSq = dx * dx + dz * dz;
                if (horizSq > rSq) {
                    continue;
                }
                int wz = oz + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                for (int dy = -r; dy <= r; dy++) {
                    int distSq = horizSq + dy * dy;
                    if (distSq > rSq || distSq >= bestDistSq) {
                        continue;
                    }
                    int wy = oy + dy;
                    if (wy <= level.getMinY() || wy >= level.getMaxY()) {
                        continue;
                    }
                    if (!hotSections.contains(net.minecraft.core.SectionPos.asLong(wx >> 4, wy >> 4, wz >> 4))) {
                        continue;
                    }
                    cursor.set(wx, wy, wz);
                    BlockState st = level.getBlockState(cursor);
                    if (isVeinTarget(st)) {
                        bestDistSq = distSq;
                        bestPos = cursor.immutable();
                        bestState = st;
                    }
                }
            }
        }

        if (bestPos == null || bestState == null) {
            return false;
        }

        Vec3 from = player.getEyePosition().subtract(0.0, 0.30, 0.0);
        Vec3 to = Vec3.atCenterOf(bestPos);
        Vec3 delta = to.subtract(from);
        double dist = Math.sqrt(bestDistSq);
        Vec3 dir = delta.lengthSqr() > 1.0e-4 ? delta.normalize() : new Vec3(0.0, 0.0, 1.0);

        int dy = bestPos.getY() - oy;
        int glowColor = bestState.is(SecretFireBlocks.THERMONITE_ORE)
                ? 0xFF8830
                : (bestState.is(SecretFireBlocks.HEAVY_CORE_ORE) ? 0xE8C86A : 0xE4D038);

        int steps = Math.min(14, Math.max(5, (int) Math.round(dist * 1.1)));
        for (int step = 1; step <= steps; step++) {
            double distAlong = Math.min(dist, step * 0.85);
            Vec3 p = from.add(dir.scale(distAlong));
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, glowColor),
                    p.x, p.y, p.z,
                    1, 0.03, 0.03, 0.03, 0.003
            );
            if ((step & 1) == 0) {
                level.sendParticles(
                        ParticleTypes.END_ROD,
                        p.x, p.y, p.z,
                        1, 0.02, 0.02, 0.02, 0.002
                );
            }
        }

        float basePitch = dy >= 4 ? 1.12f : (dy <= -4 ? 0.82f : 0.96f);
        float proximityBoost = 0.12f * Mth.clamp(1.0f - (float) (dist / VEIN_SCAN_RADIUS), 0.0f, 1.0f);
        level.playSound(
                null, player.getX(), player.getY() + 0.9, player.getZ(),
                SecretFireSounds.RIFT_PULSE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.66f),
                SecretFireSounds.varyPitch(level.getRandom(), basePitch + proximityBoost)
        );

        Component depthBearing = Component.translatable(
                dy >= 4
                        ? "item.secretfire.rift_scanner.dir_up"
                        : (dy <= -4 ? "item.secretfire.rift_scanner.dir_down" : "item.secretfire.rift_scanner.dir_level")
        );
        player.sendOverlayMessage(Component.translatable(
                "item.secretfire.rift_scanner.vein_found",
                bestState.getBlock().getName(),
                Math.round(dist),
                depthBearing
        ));
        player.getCooldowns().addCooldown(stack, 20);
        return true;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.rift_scanner.desc"));
    }
}

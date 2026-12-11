package com.secretfire.mixin;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.EmberLanternAnchorManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpawnPlacements.class)
public abstract class SpawnPlacementsMixin {
    @Inject(method = "getPlacementType", at = @At("HEAD"), cancellable = true)
    private static void secretfire$useGroundPlacementType(
            EntityType<?> entityType,
            CallbackInfoReturnable<SpawnPlacementType> cir
    ) {
        if (entityType == SecretFireEntities.BASALT_BACK
                || entityType == SecretFireEntities.IRON_SULFIDE_CRUSTACEAN
                || entityType == SecretFireEntities.SEISMIC_HUNTER
                || entityType == SecretFireEntities.EMBER_TICK) {
            cir.setReturnValue(SpawnPlacementTypes.ON_GROUND);
        }
    }

    @Inject(method = "checkSpawnRules", at = @At("HEAD"), cancellable = true)
    private static <T extends net.minecraft.world.entity.Entity> void secretfire$blockHostileSpawnNearSanctuary(
            EntityType<T> entityType,
            ServerLevelAccessor levelAccessor,
            EntitySpawnReason spawnReason,
            BlockPos pos,
            RandomSource random,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (entityType == SecretFireEntities.BASALT_BACK
                || entityType == SecretFireEntities.IRON_SULFIDE_CRUSTACEAN
                || entityType == SecretFireEntities.SEISMIC_HUNTER
                || entityType == SecretFireEntities.EMBER_TICK) {
            if (!entityType.isAllowedInPeaceful() && levelAccessor.getDifficulty() == Difficulty.PEACEFUL) {
                cir.setReturnValue(false);
                return;
            }
            // Keep Ana Ocak ve Kaldera merkezini (r <= 36) yabani canlilardan temiz tut
            // long math: int squares overflow past |x| ~ 46341 and blocked spawns in far-away rings.
            long sx = pos.getX();
            long sz = pos.getZ();
            if (sx * sx + sz * sz <= 36L * 36L) {
                cir.setReturnValue(false);
                return;
            }
            if (levelAccessor instanceof ServerLevel sl && EmberLanternAnchorManager.isWithinSanctuary(sl, pos)) {
                cir.setReturnValue(false);
                return;
            }
            BlockPos belowPos = pos.below();
            BlockState below = levelAccessor.getBlockState(belowPos);
            boolean validFloor = !below.isAir()
                    && below.isRedstoneConductor(levelAccessor, belowPos)
                    && levelAccessor.getFluidState(belowPos).isEmpty()
                    && levelAccessor.getFluidState(pos).isEmpty()
                    && levelAccessor.getBlockState(pos).isAir()
                    && levelAccessor.getBlockState(pos.above()).isAir();
            if (!validFloor) {
                cir.setReturnValue(false);
                return;
            }
            var biome = levelAccessor.getBiome(pos);
            boolean volcanicStone = below.is(Blocks.BASALT)
                    || below.is(Blocks.SMOOTH_BASALT)
                    || below.is(Blocks.BLACKSTONE)
                    || below.is(Blocks.TUFF)
                    || below.is(Blocks.DEEPSLATE)
                    || below.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE);

            if (entityType == SecretFireEntities.IRON_SULFIDE_CRUSTACEAN) {
                boolean allowedBiome = biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY)
                        || biome.is(DeadEarthEnvironmentManager.DEAD_EARTH_WASTES_BIOME_KEY)
                        || biome.is(DeadEarthEnvironmentManager.THE_CALDERA_BIOME_KEY);
                cir.setReturnValue(allowedBiome && volcanicStone
                        && IronSulfideCrustaceanEntity.isNearMagmaHeat(levelAccessor, pos, 5));
                return;
            }
            if (entityType == SecretFireEntities.EMBER_TICK) {
                boolean allowedBiome = biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY)
                        || biome.is(DeadEarthEnvironmentManager.DEAD_EARTH_WASTES_BIOME_KEY)
                        || biome.is(DeadEarthEnvironmentManager.THE_CALDERA_BIOME_KEY);
                cir.setReturnValue(allowedBiome && volcanicStone);
                return;
            }
            if (entityType == SecretFireEntities.SEISMIC_HUNTER) {
                boolean coldOrCanyonFloor = below.is(Blocks.BASALT)
                        || below.is(Blocks.SMOOTH_BASALT)
                        || below.is(Blocks.BLACKSTONE)
                        || below.is(Blocks.OBSIDIAN)
                        || below.is(Blocks.DEEPSLATE)
                        || below.is(SecretFireBlocks.FROZEN_BASALT_REGOLITH)
                        || below.is(Blocks.PACKED_ICE)
                        || below.is(Blocks.BLUE_ICE)
                        || below.is(SecretFireBlocks.FROZEN_METHANE)
                        || below.is(SecretFireBlocks.COSMIC_ICE);
                boolean allowedBiome = !biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY)
                        && !biome.is(DeadEarthEnvironmentManager.THE_CALDERA_BIOME_KEY);
                cir.setReturnValue(allowedBiome && coldOrCanyonFloor
                        && !IronSulfideCrustaceanEntity.isNearMagmaHeat(levelAccessor, pos, 5));
                return;
            }
            boolean rockyFloor = below.is(Blocks.BASALT)
                    || below.is(Blocks.SMOOTH_BASALT)
                    || below.is(Blocks.BLACKSTONE)
                    || below.is(Blocks.OBSIDIAN)
                    || below.is(Blocks.DEEPSLATE)
                    || below.is(SecretFireBlocks.FROZEN_BASALT_REGOLITH);
            boolean allowedBiome = biome.is(DeadEarthEnvironmentManager.DEAD_EARTH_WASTES_BIOME_KEY)
                    || biome.is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY)
                    || biome.is(DeadEarthEnvironmentManager.THE_CALDERA_BIOME_KEY);
            cir.setReturnValue(allowedBiome && rockyFloor);
            return;
        }
        if (entityType.getCategory() != MobCategory.MONSTER) {
            return;
        }
        if (spawnReason != EntitySpawnReason.NATURAL && spawnReason != EntitySpawnReason.CHUNK_GENERATION) {
            return;
        }
        if (levelAccessor instanceof ServerLevel serverLevel && EmberLanternAnchorManager.isWithinSanctuary(serverLevel, pos)) {
            cir.setReturnValue(false);
        }
    }
}

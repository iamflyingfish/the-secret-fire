package com.secretfire.worldgen;

import com.secretfire.SecretFireMod;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import com.secretfire.world.DeadEarthSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Deterministic server-thread generator for the Deep Core Caldera (Y: 4 - 24) and the seismic
 * vertical descent fissure beneath Ana Ocak (0, hearthY, 0) in Ölü Toprak.
 */
public final class DeepCoreCalderaBuilder {
    public static final int CALDERA_FLOOR_Y = 6;
    public static final int CALDERA_DOME_MAX_Y = 24;
    public static final int CALDERA_RADIUS = 24;
    public static final double CORE_RIFT_RADIUS = 3.6;

    private DeepCoreCalderaBuilder() {
    }

    private static long mix64(long x) {
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        return x ^ (x >>> 31);
    }

    private static float hashUnit(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        return ((mix64(h) >>> 40) & 0xFFFFL) / 65535.0f;
    }

    public static void openCalderaAndShaft(ServerLevel level, BlockPos hearthPos) {
        if (level == null || hearthPos == null) {
            return;
        }
        // Load all chunks covered by the 56x56 caldera footprint before carving
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                level.getChunk(cx, cz);
            }
        }

        long seed = level.getSeed();
        int hearthY = Math.max(CALDERA_DOME_MAX_Y + 8, hearthPos.getY());

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState veinStone = SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();
        BlockState beaconLamp = SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState();

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // 1. Carve wide domed Deep Core Caldera (Y: 4..24, radius ~24)
        for (int dx = -CALDERA_RADIUS - 3; dx <= CALDERA_RADIUS + 3; dx++) {
            for (int dz = -CALDERA_RADIUS - 3; dz <= CALDERA_RADIUS + 3; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist > CALDERA_RADIUS + 3.2) {
                    continue;
                }
                double angle = Math.atan2(dz, dx);
                float angularJitter = Mth.sin((float) (angle * 5.0)) * 0.85f + Mth.cos((float) (angle * 3.0)) * 0.65f;
                double effectiveRadius = CALDERA_RADIUS + angularJitter;

                // Outer shell wall reinforcement
                if (dist > effectiveRadius) {
                    for (int y = 4; y <= CALDERA_DOME_MAX_Y; y++) {
                        double ellip = (dist * dist) / ((effectiveRadius + 2.4) * (effectiveRadius + 2.4))
                                + ((y - CALDERA_FLOOR_Y) * (y - CALDERA_FLOOR_Y)) / (19.5 * 19.5);
                        if (ellip <= 1.08) {
                            cursor.set(dx, y, dz);
                            if (!level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                                float r = hashUnit(seed, dx, y, dz);
                                level.setBlock(cursor, r < 0.14f ? veinStone : (r < 0.45f ? blackstone : basalt), 2);
                            }
                        }
                    }
                    continue;
                }

                // Determine arena floor height & geothermal arteries
                int floorY;
                if (dist <= 3.6) {
                    floorY = 5;
                } else if (dist <= 16.5) {
                    floorY = CALDERA_FLOOR_Y;
                } else {
                    float rimT = Mth.clamp((float) ((dist - 16.5) / (effectiveRadius - 16.5)), 0.0f, 1.0f);
                    floorY = CALDERA_FLOOR_Y + Math.round(rimT * 2.5f);
                }

                // Foundation beneath caldera floor (Y = 3 .. floorY - 1)
                for (int y = 3; y < floorY; y++) {
                    cursor.set(dx, y, dz);
                    if (!level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                        if (dist <= 2.4 && y == 4) {
                            level.setBlock(cursor, beaconLamp, 2);
                        } else {
                            level.setBlock(cursor, dist <= 6.0 ? obsidian : blackstone, 2);
                        }
                    }
                }

                // Surface block at floorY
                cursor.set(dx, floorY, dz);
                float h = hashUnit(seed, dx, floorY, dz);
                float radialArm = Math.abs(Mth.sin((float) (angle * 3.0)));
                boolean isVeinArtery = radialArm > 0.94f && dist > 3.2 && dist < 21.0;
                BlockState floorState;
                if (dist <= 1.6) {
                    floorState = beaconLamp;
                } else if (dist <= CORE_RIFT_RADIUS) {
                    floorState = h < 0.48f ? magma : veinStone;
                } else if (isVeinArtery) {
                    floorState = h < 0.58f ? veinStone : magma;
                } else if (Math.abs(dist - 12.0) < 0.65 && h < 0.35f) {
                    floorState = veinStone;
                } else if (h < 0.25f) {
                    floorState = blackstone;
                } else if (h < 0.55f) {
                    floorState = smoothBasalt;
                } else {
                    floorState = basalt;
                }
                level.setBlock(cursor, floorState, 2);

                // Carve interior dome space
                double radialNorm = dist / Math.max(1.0, effectiveRadius);
                int ceilingY = CALDERA_FLOOR_Y + Math.max(5, Math.round(18.0f * (float) Math.sqrt(Math.max(0.0, 1.0 - radialNorm * radialNorm))));
                for (int y = floorY + 1; y <= ceilingY; y++) {
                    cursor.set(dx, y, dz);
                    if (!level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                        level.setBlock(cursor, air, 2);
                    }
                }

                // Dome shell crust + glowing geothermal veins + basalt stalactites
                for (int y = ceilingY + 1; y <= ceilingY + 2; y++) {
                    if (y < hearthY - 2) {
                        cursor.set(dx, y, dz);
                        float ch = hashUnit(seed, dx, y, dz);
                        level.setBlock(cursor, ch < 0.16f ? veinStone : (ch < 0.50f ? blackstone : basalt), 2);
                    }
                }
                if (dist >= 7.5 && dist <= 19.5 && hashUnit(seed ^ 0x44A1L, dx, 24, dz) < 0.032f && ceilingY >= 15) {
                    int stalLen = 2 + (hashUnit(seed, dx, 99, dz) > 0.55f ? 1 : 0);
                    for (int s = 0; s < stalLen; s++) {
                        cursor.set(dx, ceilingY - s, dz);
                        level.setBlock(cursor, s == stalLen - 1 ? blackstone : basalt, 2);
                    }
                }
            }
        }

        // 2. Carve seismic descent fissure shaft directly underneath Ana Ocak (Y: 22 .. hearthY - 1)
        // Preserve the central (0, hearthY, 0) altar on a dramatic East-West obsidian arch bridge
        int bridgeY = hearthY - 1;
        for (int x = -3; x <= 3; x++) {
            for (int z = -1; z <= 1; z++) {
                if (Math.abs(x) <= 1 || z == 0) {
                    cursor.set(x, bridgeY, z);
                    level.setBlock(cursor, obsidian, 2);
                }
            }
        }
        // Keep hearth block & fire above intact
        level.setBlock(hearthPos, level.getBlockState(hearthPos), 2);

        for (int y = CALDERA_FLOOR_Y + 12; y <= hearthY - 1; y++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    // Keep the central arch supporting Ana Ocak
                    if (y >= hearthY - 2 && Math.abs(dx) <= 2 && dz == 0) {
                        continue;
                    }
                    if (y == hearthY - 1 && Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                        continue;
                    }

                    double d = Math.hypot(dx, dz);
                    float crackNoise = hashUnit(seed, dx, y, dz);
                    if (d <= 2.85 + crackNoise * 0.65) {
                        cursor.set(dx, y, dz);
                        BlockState cur = level.getBlockState(cursor);
                        if (!cur.is(SecretFireBlocks.ANCIENT_ALTAR) && !cur.is(Blocks.BEDROCK)) {
                            level.setBlock(cursor, air, 2);
                        }
                    } else if (d <= 4.3) {
                        cursor.set(dx, y, dz);
                        BlockState cur = level.getBlockState(cursor);
                        if (!cur.is(SecretFireBlocks.ANCIENT_ALTAR) && !cur.is(Blocks.BEDROCK)) {
                            level.setBlock(cursor, crackNoise < 0.14f ? veinStone : (crackNoise < 0.50f ? blackstone : basalt), 2);
                        }
                    }
                }
            }
        }

        // Carve spiral basalt ledges descending cleanly around the fissure wall so players can walk down/up safely
        int totalDrop = (hearthY - 1) - (CALDERA_FLOOR_Y + 1);
        int steps = Math.max(12, totalDrop);
        for (int i = 0; i <= steps; i++) {
            int sy = (hearthY - 2) - i;
            if (sy < CALDERA_FLOOR_Y + 1) {
                break;
            }
            double ang = i * 0.42;
            int lx = Math.round((float) Math.cos(ang) * 3.1f);
            int lz = Math.round((float) Math.sin(ang) * 3.1f);
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) {
                    if (Math.abs(ox) + Math.abs(oz) > 1) {
                        continue;
                    }
                    int wx = lx + ox;
                    int wz = lz + oz;
                    if (Math.abs(wx) <= 1 && Math.abs(wz) <= 1 && sy >= hearthY - 2) {
                        continue;
                    }
                    cursor.set(wx, sy, wz);
                    if (!level.getBlockState(cursor).is(SecretFireBlocks.ANCIENT_ALTAR)) {
                        level.setBlock(cursor, (ox == 0 && oz == 0 && (i % 4 == 0)) ? veinStone : smoothBasalt, 2);
                    }
                    for (int clearY = sy + 1; clearY <= sy + 3 && clearY <= hearthY - 2; clearY++) {
                        cursor.set(wx, clearY, wz);
                        if (!level.getBlockState(cursor).is(SecretFireBlocks.ANCIENT_ALTAR)
                                && !(clearY == bridgeY && Math.abs(wx) <= 1 && Math.abs(wz) <= 1)) {
                            level.setBlock(cursor, air, 2);
                        }
                    }
                }
            }
        }

        DeadEarthSavedData saved = DeadEarthSavedData.get(level);
        saved.markCalderaOpened();
        buildCalderaPrepAnteroom(level, hearthY);
        placeCalderaCoreVault(level);
        SecretFireMod.LOGGER.info("Opened Deep Core Caldera beneath Ana Ocak at (0, {}, 0).", CALDERA_FLOOR_Y);
    }

    private static void placeCalderaCoreVault(ServerLevel level) {
        BlockPos coreChestPos = new BlockPos(0, CALDERA_FLOOR_Y, 0);
        level.setBlock(coreChestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 2);
        if (level.getBlockEntity(coreChestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(13, new ItemStack(SecretFireItems.GEOTHERMAL_CORE));
            chest.setItem(11, new ItemStack(SecretFireItems.THERMONITE_CRYSTAL, 4));
            chest.setItem(15, new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT, 3));
            chest.setItem(4, new ItemStack(SecretFireItems.METHANE_SHARD, 4));
            chest.setItem(22, new ItemStack(SecretFireItems.PRESSURE_CRYSTAL, 2));
            chest.setChanged();
        }
    }

    /**
     * Carves a well-lit staging anteroom directly off the south wall of the descent fissure shaft
     * containing an Anvil for Arc Cutter repairs, a Crafting Table, an active Field Heater,
     * and an emergency Pressure Charge & material chest.
     */
    private static void buildCalderaPrepAnteroom(ServerLevel level, int hearthY) {
        int prepFloorY = Mth.clamp(hearthY - 14, CALDERA_DOME_MAX_Y + 13, 44);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState panel = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState pillar = SecretFireBlocks.CHISELED_CRYO_MONOLITH.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState lamp = SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState();

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        // Connect spiral shaft cleanly to the anteroom threshold (Z = 2..4, X = -1..1)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 2; dz <= 4; dz++) {
                cursor.set(dx, prepFloorY, dz);
                if (!level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                    level.setBlock(cursor, smoothBasalt, 2);
                }
                for (int y = prepFloorY + 1; y <= prepFloorY + 3; y++) {
                    cursor.set(dx, y, dz);
                    if (!level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                        level.setBlock(cursor, air, 2);
                    }
                }
            }
        }

        // Carve 7x5x7 prep chamber (X: -3..3, Z: 5..11, floor Y = prepFloorY)
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = 5; dz <= 11; dz++) {
                boolean wallX = Math.abs(dx) == 3;
                boolean wallZ = dz == 5 || dz == 11;
                for (int dy = 0; dy <= 4; dy++) {
                    cursor.set(dx, prepFloorY + dy, dz);
                    if (level.getBlockState(cursor).is(Blocks.BEDROCK)) {
                        continue;
                    }
                    if (dy == 0) {
                        level.setBlock(cursor, (Math.abs(dx) <= 1 && dz >= 6 && dz <= 9) ? smoothBasalt : brick, 2);
                    } else if (dy == 4) {
                        level.setBlock(cursor, (dx == 0 && dz == 8) ? lamp : brick, 2);
                    } else if (wallX || wallZ) {
                        if (dz == 5 && Math.abs(dx) <= 1 && dy <= 3) {
                            level.setBlock(cursor, air, 2); // Open archway toward spiral descent shaft
                        } else if (wallX && (dz == 5 || dz == 11)) {
                            level.setBlock(cursor, pillar, 2);
                        } else if (dy == 2 && (dx == 0 || dz == 8)) {
                            level.setBlock(cursor, lamp, 2);
                        } else {
                            level.setBlock(cursor, (dy == 1 && (wallX || dz == 11)) ? panel : brick, 2);
                        }
                    } else {
                        level.setBlock(cursor, air, 2);
                    }
                }
            }
        }

        // Anvil (repair Arc Cutter), Crafting Table, Active Field Heater & Munitions Chest
        BlockPos anvilPos = new BlockPos(2, prepFloorY + 1, 9);
        level.setBlock(anvilPos, Blocks.ANVIL.defaultBlockState(), 2);
        level.setBlock(new BlockPos(-2, prepFloorY + 1, 9), Blocks.CRAFTING_TABLE.defaultBlockState(), 2);

        BlockPos heaterPos = new BlockPos(0, prepFloorY + 1, 10);
        level.setBlock(heaterPos, SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                .setValue(FieldHeaterBlock.LIT, true)
                .setValue(FieldHeaterBlock.FUEL, 4), 2);
        level.scheduleTick(heaterPos, SecretFireBlocks.FIELD_HEATER, FieldHeaterBlock.TICKS_PER_FUEL_SHARD);

        BlockPos chestPos = new BlockPos(0, prepFloorY + 1, 9);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH), 2);
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(SecretFireItems.THERMIC_CUTTER));
            chest.setItem(1, new ItemStack(SecretFireItems.TECTONIC_MAUL));
            chest.setItem(3, new ItemStack(SecretFireItems.PRESSURE_CRYSTAL, 2));
            chest.setItem(5, new ItemStack(SecretFireItems.THERMONITE_CRYSTAL, 4));
            chest.setItem(7, new ItemStack(SecretFireItems.PYRITE_INGOT, 6));
            chest.setItem(10, new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE, 4));
            chest.setItem(12, new ItemStack(SecretFireItems.STAR_IRON_INGOT, 3));
            chest.setItem(14, new ItemStack(SecretFireItems.SULFUR_CHUNK, 6));
            chest.setItem(16, new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 2));
            chest.setItem(22, new ItemStack(Items.SOUL_TORCH, 8));
            chest.setChanged();
        }
    }
}

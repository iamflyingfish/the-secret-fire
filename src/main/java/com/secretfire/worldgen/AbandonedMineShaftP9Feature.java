package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

import java.util.List;

/**
 * Terk Edilmiş Derin Maden Kuyusu (secretfire:abandoned_mine_shaft_p9):
 * Vertical and stepped excavation shaft spanning Y: 25 - 75 with corroded plated_iridium_panel
 * support beams, broken rail lines, and frozen tool chests holding emergency Heat Capsules,
 * Pyrite Ingots, and short etched basalt notes from the miners' final shift.
 */
public final class AbandonedMineShaftP9Feature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<AbandonedMineShaftP9Feature> CODEC =
            MapCodec.unit(AbandonedMineShaftP9Feature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 86.0) {
            return false;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (surfY < 54) {
            return false;
        }
        int topY = Math.min(74, surfY);
        int bottomY = 27 + random.nextInt(5); // Y: 27..31
        if (topY - bottomY < 22) {
            return false;
        }

        BlockPos baseCenter = new BlockPos(origin.getX(), bottomY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, baseCenter)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0x4D494E4539L);
        BlockState iridiumBeam = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState packedIce = Blocks.PACKED_ICE.defaultBlockState();
        BlockState cryoLamp = SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState();

        // 1. Vertical 3x3 shaft from bottomY up to topY with rusted Iridium Plating support frames every 4 blocks
        for (int wy = bottomY; wy <= topY; wy++) {
            boolean frameTier = ((wy - bottomY) % 4 == 0);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos p = new BlockPos(origin.getX() + dx, wy, origin.getZ() + dz);
                    boolean outerWall = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                    if (outerWall) {
                        boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                        if (corner || frameTier) {
                            WorldGenSafety.safeSetBlock(level, p, iridiumBeam);
                        } else if (rng.nextInt(5) != 0) {
                            WorldGenSafety.safeSetBlock(level, p, brick);
                        }
                    } else {
                        WorldGenSafety.safeSetBlock(level, p, air);
                    }
                }
            }
            // Stepped spiral descent ledges inside the 3x3 shaft interior
            int stepMod = (wy - bottomY) & 3;
            BlockPos ledge = switch (stepMod) {
                case 0 -> new BlockPos(origin.getX() - 1, wy, origin.getZ() - 1);
                case 1 -> new BlockPos(origin.getX() + 1, wy, origin.getZ() - 1);
                case 2 -> new BlockPos(origin.getX() + 1, wy, origin.getZ() + 1);
                default -> new BlockPos(origin.getX() - 1, wy, origin.getZ() + 1);
            };
            WorldGenSafety.safeSetBlock(level, ledge, (wy & 1) == 0 ? iridiumBeam : brick);
        }

        // Surface/upper collar marker + grounded perimeter skirt when piercing surface
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 || Math.abs(dz) == 2) {
                    BlockPos rim = new BlockPos(origin.getX() + dx, topY, origin.getZ() + dz);
                    WorldGenSafety.fillFoundationDown(level, rim.below(), brick, 4);
                    if (topY >= surfY - 1 && (Math.abs(dx) != 2 || Math.abs(dz) != 2) && rng.nextInt(3) != 0) {
                        WorldGenSafety.safeSetBlock(level, rim.above(), Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState());
                    }
                }
            }
        }
        WorldGenSafety.safeSetBlock(level, new BlockPos(origin.getX() - 2, topY + 1, origin.getZ() - 2), cryoLamp);
        WorldGenSafety.safeSetBlock(level, new BlockPos(origin.getX() + 2, topY + 1, origin.getZ() + 2), iridiumBeam);

        // 2. Stepped horizontal extraction gallery at bottomY (Y: 27..31) with broken rail track & ore face
        Direction galleryDir = rng.nextBoolean() ? Direction.EAST : Direction.NORTH;
        Direction sideDir = galleryDir.getClockWise();
        RailShape railShape = galleryDir.getAxis() == Direction.Axis.X ? RailShape.EAST_WEST : RailShape.NORTH_SOUTH;
        BlockState railState = Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, railShape);

        for (int dist = 2; dist <= 7; dist++) {
            BlockPos sliceCenter = baseCenter.relative(galleryDir, dist);
            boolean supportArch = (dist == 3 || dist == 6);
            for (int w = -2; w <= 2; w++) {
                for (int h = -1; h <= 3; h++) {
                    BlockPos p = sliceCenter.relative(sideDir, w).above(h);
                    if (h == -1) {
                        WorldGenSafety.safeSetBlock(level, p, (w == 0 && rng.nextInt(4) == 0) ? packedIce : brick);
                    } else if (Math.abs(w) == 2 || h == 3) {
                        if (supportArch && (Math.abs(w) == 2 || h == 3)) {
                            WorldGenSafety.safeSetBlock(level, p, iridiumBeam);
                        } else if (dist == 7 && Math.abs(w) <= 1 && h <= 2) {
                            // Exposed deep ore face at the end of the drift
                            BlockState ore = (h == 1)
                                    ? SecretFireBlocks.PYRITE_ORE.defaultBlockState()
                                    : (w == 0 ? SecretFireBlocks.SULFUR_DEPOSIT.defaultBlockState() : SecretFireBlocks.EMBER_METEORITE.defaultBlockState());
                            WorldGenSafety.safeSetBlock(level, p, ore);
                        } else {
                            WorldGenSafety.safeSetBlock(level, p, rng.nextInt(4) == 0 ? basalt : brick);
                        }
                    } else {
                        WorldGenSafety.safeSetBlock(level, p, air);
                    }
                }
            }
            // Broken rail line along the gallery floor (some segments snapped by frost/rubble)
            BlockPos railPos = sliceCenter;
            if (dist != 5 && dist < 7) {
                WorldGenSafety.safeSetBlock(level, railPos, railState);
            } else if (dist == 5) {
                WorldGenSafety.safeSetBlock(level, railPos, packedIce);
            }
        }

        // Warm gallery junction marker so players spot the drift from the shaft + etched basalt record & chest
        WorldGenSafety.safeSetBlock(level, baseCenter.relative(galleryDir, 2).relative(sideDir, -2).above(2),
                SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, baseCenter.relative(galleryDir, 3).relative(sideDir, 1),
                Blocks.SOUL_TORCH.defaultBlockState());
        BlockPos tabletPos = baseCenter.relative(galleryDir, 4).relative(sideDir, -1);
        int mineTabletId = Math.floorMod((baseCenter.getX() >> 4) * 19 + (baseCenter.getZ() >> 4) * 37, 3) + 3;
        WorldGenSafety.safeSetBlock(
                level,
                tabletPos,
                SecretFireBlocks.INSCRIBED_TABLET.defaultBlockState()
                        .setValue(InscribedTabletBlock.FACING, sideDir)
                        .setValue(InscribedTabletBlock.TABLET_ID, mineTabletId)
        );

        BlockPos chestPos = baseCenter.relative(galleryDir, 6).relative(sideDir, 1);
        ItemStack minerNote = createEtchedMinerBasaltNote(rng);
        WorldGenSafety.placeCustomLootChest(
                level,
                chestPos,
                sideDir.getOpposite(),
                rng,
                new ItemStack(SecretFireItems.THERMAL_STABILIZER, 1),
                new ItemStack(SecretFireItems.PYRITE_INGOT, 3 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.SULFUR_CHUNK, 3 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.METHANE_SHARD, 2 + rng.nextInt(3)),
                new ItemStack(Items.IRON_PICKAXE, 1),
                minerNote
        );
        return true;
    }

    private static ItemStack createEtchedMinerBasaltNote(RandomSource rng) {
        ItemStack note = new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM, 1);
        int variant = rng.nextInt(3);
        String title = switch (variant) {
            case 0 -> "⟦secretfire.world.t114⟧";
            case 1 -> "⟦secretfire.world.t115⟧";
            default -> "⟦secretfire.world.t116⟧";
        };
        List<Component> lines = switch (variant) {
            case 0 -> List.of(
                    com.secretfire.text.Tx.c("⟦secretfire.world.t117⟧").withStyle(ChatFormatting.GRAY),
                    com.secretfire.text.Tx.c("⟦secretfire.world.t118⟧").withStyle(ChatFormatting.DARK_AQUA)
            );
            case 1 -> List.of(
                    com.secretfire.text.Tx.c("⟦secretfire.world.t119⟧").withStyle(ChatFormatting.GRAY),
                    com.secretfire.text.Tx.c("⟦secretfire.world.t120⟧").withStyle(ChatFormatting.GOLD)
            );
            default -> List.of(
                    com.secretfire.text.Tx.c("⟦secretfire.world.t121⟧").withStyle(ChatFormatting.GRAY),
                    com.secretfire.text.Tx.c("⟦secretfire.world.t122⟧").withStyle(ChatFormatting.YELLOW)
            );
        };
        note.set(DataComponents.CUSTOM_NAME, com.secretfire.text.Tx.c(title).withStyle(ChatFormatting.AQUA));
        note.set(DataComponents.LORE, new ItemLore(lines));
        return note;
    }
}

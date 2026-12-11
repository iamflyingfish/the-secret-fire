package com.secretfire.block;

import com.secretfire.SecretFireMod;
import com.secretfire.entity.BossHitboxGeometry;
import com.secretfire.item.EmberCompassItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.TabletReadOutcome;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.SignalRelayManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Kazınmış Bazalt Tablet (secretfire:inscribed_tablet):
 * Cold-resistant carved basalt stele found across the ruins of Ölü Toprak (9th Planet).
 * Unbreakable in Survival so ancient expedition records cannot be accidentally destroyed.
 */
public class InscribedTabletBlock extends Block {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty TABLET_ID = IntegerProperty.create("tablet_id", 0, 6);

    private static final VoxelShape SHAPE_NS = Shapes.or(
            Block.box(2.0, 0.0, 2.0, 14.0, 3.0, 14.0),
            Block.box(3.0, 3.0, 5.0, 13.0, 16.0, 11.0)
    );
    private static final VoxelShape SHAPE_EW = Shapes.or(
            Block.box(2.0, 0.0, 2.0, 14.0, 3.0, 14.0),
            Block.box(5.0, 3.0, 3.0, 11.0, 16.0, 13.0)
    );

    public InscribedTabletBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(TABLET_ID, 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TABLET_ID);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(TABLET_ID, 1);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction dir = state.getValue(FACING);
        return (dir == Direction.EAST || dir == Direction.WEST) ? SHAPE_EW : SHAPE_NS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            readTablet(serverLevel, pos, state, sp);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hitResult
    ) {
        if (player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            readTablet(serverLevel, pos, state, sp);
        }
        return InteractionResult.SUCCESS;
    }

    private static int resolveEffectiveTabletId(ServerLevel level, BlockPos pos, BlockState state) {
        int storedId = state.hasProperty(TABLET_ID) ? state.getValue(TABLET_ID) : 1;
        if (storedId < 1 || storedId > 5 || !DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return storedId;
        }
        try {
            java.util.Set<Integer> discovered = new java.util.HashSet<>(SecretFireBridge.getDiscoveredTabletIds());
            if (!discovered.contains(storedId)) {
                return storedId;
            }
            int[] priority = switch (storedId) {
                case 1, 2 -> new int[]{1, 2, 3, 4, 5};
                case 3, 4 -> new int[]{3, 4, 5, 1, 2};
                default -> new int[]{5, 4, 3, 2, 1};
            };
            for (int candidate : priority) {
                if (!discovered.contains(candidate)) {
                    level.setBlock(pos, state.setValue(TABLET_ID, candidate), Block.UPDATE_CLIENTS);
                    return candidate;
                }
            }
        } catch (UnsatisfiedLinkError ignored) {
        }
        return storedId;
    }

    private static void readTablet(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            ServerPlayer player
    ) {
        int tabletId = resolveEffectiveTabletId(level, pos, state);
        TabletReadOutcome outcome;
        try {
            String json = SecretFireBridge.onTabletRead(tabletId, player.getUUID().toString());
            outcome = SecretFireBridge.parseTabletRead(json);
        } catch (UnsatisfiedLinkError ignored) {
            outcome = null;
        }

        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.85;
        double cz = pos.getZ() + 0.5;

        level.playSound(null, cx, cy, cz, SecretFireSounds.COMPASS_PULSE, SoundSource.BLOCKS, 0.82f, 0.88f);
        level.playSound(null, cx, cy, cz, SecretFireSounds.EMBER_WHISPER, SoundSource.BLOCKS, 0.78f, 0.90f);
        level.playSound(null, cx, cy - 0.3, cz, SoundEvents.BASALT_STEP, SoundSource.BLOCKS, 0.62f, 0.56f);

        Direction face = state.hasProperty(FACING) ? state.getValue(FACING) : Direction.NORTH;
        RandomSource rng = level.getRandom();
        for (int i = 0; i < 6; i++) {
            double ox = face.getStepX() * 0.24 + (rng.nextDouble() - 0.5) * 0.36;
            double oy = (rng.nextDouble() - 0.2) * 0.45;
            double oz = face.getStepZ() * 0.24 + (rng.nextDouble() - 0.5) * 0.36;
            int color = (i & 1) == 0 ? 0xFFB300 : 0xFFFDF5;
            level.sendParticles(
                    ColorParticleOption.create(i == 0 ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB, color),
                    BossHitboxGeometry.snapVoxel16(cx + ox),
                    BossHitboxGeometry.snapVoxel16(cy + oy),
                    BossHitboxGeometry.snapVoxel16(cz + oz),
                    1, 0.04, 0.04, 0.04, 0.015
            );
        }

        if (outcome != null && outcome.valid) {
            String message = (outcome.subtitle != null && !outcome.subtitle.isBlank())
                    ? outcome.subtitle
                    : ("⟦secretfire.world.t025⟧" + outcome.title);
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(message, 10, 96, 24, false));

            if (DeadEarthEnvironmentManager.isDeadEarth(level) && tabletId >= 1 && tabletId <= 6) {
                com.secretfire.world.DeadEarthSavedData.get(level).registerTabletPosition(tabletId, pos);
                int readCount = Math.max(outcome.discovered_count, 1);
                if (readCount >= 3) {
                    com.secretfire.world.SecretFireProgressManager.unlock(player, "basalt_tablets");
                } else {
                    com.secretfire.world.SecretFireProgressManager.syncToPlayer(player);
                }
                String centerCue = EmberCompassItem.formatMainHearthHint(cx, cz);
                String statusTag = readCount >= 3 ? "⟦secretfire.world.t026⟧" : "";
                player.sendSystemMessage(
                        com.secretfire.text.Tx.c(
                                "⟦secretfire.world.t027⟧" + tabletId + " (" + readCount + "/6)" + statusTag + " • " + centerCue
                        ).withStyle(s -> s.withColor(0xFFE082)),
                        false
                );
            }

            String vow = SecretFireBridge.getCosmicVow(player.getUUID().toString());
            if ("seeker".equals(vow)) {
                String seekerNote = (outcome.seeker_note != null && !outcome.seeker_note.isBlank())
                        ? outcome.seeker_note
                        : SecretFireBridge.getTabletSeekerNote(tabletId);
                if (seekerNote != null && !seekerNote.isBlank()) {
                    String extra = tabletId == 0
                            ? com.secretfire.text.Tx.m("secretfire.world.t028", seekerNote, pos.getX(), pos.getZ())
                            : seekerNote;
                    player.sendSystemMessage(
                            com.secretfire.text.Tx.c(extra)
                                    .withStyle(s -> s.withColor(0xFFD54F)),
                            false
                    );
                }
            }

            if (tabletId == 0) {
                EmberCompassItem.triggerRelaySignalPulse(level, pos, player);
                com.secretfire.journal.EngineerJournalManager.tryGrantOverworldRecoveryCopy(level, pos, player);
                if (outcome.newly_discovered) {
                    Block.popResource(level, pos.above(), new ItemStack(SecretFireItems.RAW_STAR_IRON, 2));
                    SignalRelayManager.onRelayTabletInspected();
                }
            }
            if (outcome.newly_discovered) {
                SecretFireMod.saveMemoryNow();
            }
            com.secretfire.journal.EngineerJournalManager.appendStoryMilestoneNote(
                    level,
                    player,
                    "tablet_" + tabletId,
                    (tabletId == 0 ? "⟦secretfire.world.t030⟧" : ("⟦secretfire.world.t027⟧" + tabletId + ": ")) + outcome.title,
                    outcome.body,
                    tabletId == 0 ? 4 : 6,
                    false,
                    true
            );
        }
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(14) != 0) {
            return;
        }
        double cx = BossHitboxGeometry.snapVoxel16(pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.32);
        double cy = BossHitboxGeometry.snapVoxel16(pos.getY() + 0.55 + random.nextDouble() * 0.32);
        double cz = BossHitboxGeometry.snapVoxel16(pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.32);
        level.addParticle(
                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300),
                cx, cy, cz,
                0.0, 0.012, 0.0
        );
    }
}

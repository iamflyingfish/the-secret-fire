package com.secretfire.block;

import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.world.EmberLanternAnchorManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Placed Seyyar Fener sanctuary anchor block.
 * Waterproof, blocks hostile natural spawns within 6 blocks, grants Regeneration I to positive-bond players,
 * and returns cleanly with its preserved charge on right-click or break.
 */
public class EmberLanternBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final IntegerProperty CHARGE_STAGE = IntegerProperty.create("charge_stage", 0, 3);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    private static final VoxelShape SHAPE = Shapes.or(
            Block.column(6.4, 0.0, 9.3),
            Block.column(4.0, 9.3, 11.0)
    );

    public EmberLanternBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(CHARGE_STAGE, 0)
                .setValue(WATERLOGGED, false));
    }

    public static int stageForCharge(int charge) {
        if (charge <= 0) {
            return 0;
        }
        if (charge <= 33) {
            return 1;
        }
        if (charge <= 66) {
            return 2;
        }
        return 3;
    }

    private static int fallbackChargeForStage(int stage) {
        return switch (stage) {
            case 1 -> 20;
            case 2 -> 50;
            case 3 -> 100;
            default -> 0;
        };
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CHARGE_STAGE, WATERLOGGED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        FluidState fluid = context.getLevel().getFluidState(context.getClickedPos());
        return this.defaultBlockState().setValue(WATERLOGGED, fluid.is(Fluids.WATER));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            LevelReader level,
            ScheduledTickAccess scheduledTickAccess,
            BlockPos pos,
            Direction direction,
            BlockPos neighborPos,
            BlockState neighborState,
            RandomSource random
    ) {
        if (state.getValue(WATERLOGGED)) {
            scheduledTickAccess.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, level, scheduledTickAccess, pos, direction, neighborPos, neighborState, random);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return pickupLantern(state, level, pos, player);
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        if (player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        return pickupLantern(state, level, pos, player);
    }

    private InteractionResult pickupLantern(BlockState state, Level level, BlockPos pos, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            ItemStack picked = lanternStackFor(serverLevel.getBlockEntity(pos), state);

            EmberLanternAnchorManager.unregister(serverLevel, pos);
            BlockState replacement = state.getValue(WATERLOGGED)
                    ? Blocks.WATER.defaultBlockState()
                    : Blocks.AIR.defaultBlockState();
            serverLevel.setBlock(pos, replacement, 3);

            if (player.getMainHandItem().isEmpty()) {
                player.setItemInHand(InteractionHand.MAIN_HAND, picked);
            } else if (!player.addItem(picked)) {
                ItemEntity drop = new ItemEntity(
                        serverLevel,
                        pos.getX() + 0.5,
                        pos.getY() + 0.5,
                        pos.getZ() + 0.5,
                        picked
                );
                drop.setNoPickUpDelay();
                serverLevel.addFreshEntity(drop);
            }
            serverLevel.playSound(null, pos, SoundEvents.LANTERN_BREAK, SoundSource.BLOCKS, 0.85f, 1.1f);
            serverLevel.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.45f, 1.2f);
        }
        return InteractionResult.SUCCESS;
    }

    private static ItemStack lanternStackFor(net.minecraft.world.level.block.entity.BlockEntity blockEntity, BlockState state) {
        if (blockEntity instanceof EmberLanternBlockEntity be) {
            return be.toItemStack();
        }
        ItemStack stack = new ItemStack(SecretFireItems.EMBER_LANTERN);
        EmberLanternItem.setCharge(stack, fallbackChargeForStage(state.getValue(CHARGE_STAGE)));
        return stack;
    }

    /**
     * The only drop path, for players, explosions, lost support and other mods' block breakers alike.
     * (There is no loot table: the stack carries the block entity's charge and components.)
     */
    @Override
    protected java.util.List<ItemStack> getDrops(BlockState state, net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        return java.util.List.of(lanternStackFor(
                params.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY),
                state));
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            EmberLanternAnchorManager.unregister(serverLevel, pos);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.hasProperty(CHARGE_STAGE) || state.getValue(CHARGE_STAGE) <= 0) {
            return;
        }
        if (random.nextInt(3) == 0) {
            double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.16;
            double y = pos.getY() + 0.34 + random.nextDouble() * 0.14;
            double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.16;
            int color = random.nextBoolean() ? 0xFFFDF5 : 0xFFE082;
            level.addParticle(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, color),
                    x, y, z,
                    (random.nextDouble() - 0.5) * 0.008,
                    0.018 + random.nextDouble() * 0.014,
                    (random.nextDouble() - 0.5) * 0.008
            );
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EmberLanternBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> type
    ) {
        if (level.isClientSide() || type != SecretFireBlocks.EMBER_LANTERN_BLOCK_ENTITY) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof EmberLanternBlockEntity lanternBe && lvl instanceof ServerLevel serverLevel) {
                EmberLanternBlockEntity.serverTick(serverLevel, pos, st, lanternBe);
            }
        };
    }
}

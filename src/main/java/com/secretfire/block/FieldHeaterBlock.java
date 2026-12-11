package com.secretfire.block;

import com.secretfire.item.SecretFireItems;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Saha Isı Ünitesi (secretfire:field_heater):
 * Placeable portable miner's heater with Hopper automation (WorldlyContainerHolder),
 * Redstone comparator output, and optional Iron Sulfide Plate insulation (2x burn time, 14m radius).
 */
public class FieldHeaterBlock extends Block implements WorldlyContainerHolder {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final IntegerProperty FUEL = IntegerProperty.create("fuel", 0, 4);
    public static final BooleanProperty INSULATED = BooleanProperty.create("insulated");
    public static final int TICKS_PER_FUEL_SHARD = 1800; // 90 seconds per unit (180s when insulated)
    public static final int WARM_RADIUS = 10;
    public static final int INSULATED_WARM_RADIUS = 14;

    public FieldHeaterBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(LIT, false)
                .setValue(FUEL, 0)
                .setValue(INSULATED, false));
    }

    public static int getFuelValue(ItemStack stack) {
        if (stack.is(SecretFireItems.PYROCLASTIC_GLAND)) return 2;
        if (stack.is(SecretFireItems.METHANE_SHARD)
                || stack.is(SecretFireItems.METEORIC_CARBON)
                || stack.is(SecretFireItems.SULFUR_CHUNK)) return 1;
        return 0;
    }

    public static int getBurnTicks(BlockState state) {
        return state.hasProperty(INSULATED) && state.getValue(INSULATED)
                ? TICKS_PER_FUEL_SHARD * 2
                : TICKS_PER_FUEL_SHARD;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT, FUEL, INSULATED);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
        int fuel = state.getValue(FUEL);
        return fuel <= 0 ? 0 : Math.min(15, fuel * 4 - 1);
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
        if (stack.is(SecretFireItems.IRON_SULFIDE_PLATE) && !state.getValue(INSULATED)) {
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                serverLevel.setBlock(pos, state.setValue(INSULATED, true), Block.UPDATE_ALL);
                serverLevel.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.55f, 1.25f);
                serverLevel.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                        10, 0.28, 0.20, 0.28, 0.04
                );
                if (player instanceof ServerPlayer sp) {
                    sp.sendOverlayMessage(Component.translatable("block.secretfire.field_heater.insulated"));
                }
            }
            return InteractionResult.SUCCESS;
        }
        int fuelGain = getFuelValue(stack);
        if (fuelGain > 0) {
            int curFuel = state.getValue(FUEL);
            if (curFuel >= 4) {
                if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                    sp.sendOverlayMessage(Component.translatable("block.secretfire.field_heater.full"));
                }
                return InteractionResult.SUCCESS;
            }
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                int nextFuel = Math.min(4, curFuel + fuelGain);
                BlockState nextState = state.setValue(FUEL, nextFuel).setValue(LIT, true);
                serverLevel.setBlock(pos, nextState, Block.UPDATE_ALL);
                com.secretfire.world.ThermalFieldManager.registerLitHeater(level, pos);
                serverLevel.scheduleTick(pos, this, getBurnTicks(nextState));
                serverLevel.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.75f, 1.08f);
                serverLevel.playSound(null, pos, SecretFireSounds.INDUCTION_HUM, SoundSource.BLOCKS, 0.65f, 1.15f);
                serverLevel.sendParticles(
                        ParticleTypes.FLAME,
                        pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                        10, 0.22, 0.18, 0.22, 0.02
                );
                if (player instanceof ServerPlayer sp) {
                    sp.sendOverlayMessage(Component.translatable("block.secretfire.field_heater.fueled", nextFuel, 4));
                }
            }
            return InteractionResult.SUCCESS;
        }
        if (state.getValue(LIT) && stack.is(SecretFireItems.ENGINEER_JOURNAL)) {
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp
                    && com.secretfire.journal.EngineerJournalManager.tryAwakenAtFocus(serverLevel, pos, sp, stack)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            int fuel = state.getValue(FUEL);
            if (fuel > 0 && state.getValue(LIT)) {
                sp.sendOverlayMessage(Component.translatable("block.secretfire.field_heater.status_active", fuel, 4));
            } else {
                sp.sendOverlayMessage(Component.translatable("block.secretfire.field_heater.status_empty"));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) {
            return;
        }
        int curFuel = state.getValue(FUEL);
        if (curFuel <= 1) {
            level.setBlock(pos, state.setValue(FUEL, 0).setValue(LIT, false), Block.UPDATE_ALL);
            com.secretfire.world.ThermalFieldManager.unregisterHeater(level, pos);
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.55f, 0.85f);
        } else {
            BlockState nextState = state.setValue(FUEL, curFuel - 1).setValue(LIT, true);
            level.setBlock(pos, nextState, Block.UPDATE_ALL);
            com.secretfire.world.ThermalFieldManager.registerLitHeater(level, pos);
            level.scheduleTick(pos, this, getBurnTicks(nextState));
        }
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide()) {
            com.secretfire.world.ThermalFieldManager.unregisterHeater(level, pos);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public WorldlyContainer getContainer(BlockState state, LevelAccessor level, BlockPos pos) {
        return new FuelInputContainer(state, level, pos);
    }

    private static final class FuelInputContainer extends SimpleContainer implements WorldlyContainer {
        private static final int[] SLOTS = new int[]{0};
        private final BlockState state;
        private final LevelAccessor level;
        private final BlockPos pos;
        private boolean consumed;

        private FuelInputContainer(BlockState state, LevelAccessor level, BlockPos pos) {
            super(1);
            this.state = state;
            this.level = level;
            this.pos = pos;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public int[] getSlotsForFace(Direction side) {
            return state.getValue(FUEL) < 4 ? SLOTS : new int[0];
        }

        @Override
        public boolean canPlaceItemThroughFace(int index, ItemStack stack, @Nullable Direction direction) {
            return !consumed && state.getValue(FUEL) < 4 && getFuelValue(stack) > 0;
        }

        @Override
        public boolean canTakeItemThroughFace(int index, ItemStack stack, Direction direction) {
            return false;
        }

        @Override
        public void setChanged() {
            ItemStack inserted = this.getItem(0);
            int gain = getFuelValue(inserted);
            if (!consumed && gain > 0 && state.getValue(FUEL) < 4) {
                consumed = true;
                this.removeItemNoUpdate(0);
                int nextFuel = Math.min(4, state.getValue(FUEL) + gain);
                BlockState nextState = state.setValue(FUEL, nextFuel).setValue(LIT, true);
                level.setBlock(pos, nextState, Block.UPDATE_ALL);
                com.secretfire.world.ThermalFieldManager.registerLitHeater(level instanceof net.minecraft.world.level.Level heaterLevel ? heaterLevel : null, pos);
                if (level instanceof ServerLevel serverLevel) {
                    serverLevel.scheduleTick(pos, nextState.getBlock(), getBurnTicks(nextState));
                    serverLevel.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.55f, 1.08f);
                }
            }
        }
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) {
            return;
        }
        double cx = pos.getX() + 0.5;
        double cz = pos.getZ() + 0.5;

        // Chimney exhaust: smoke lifts out of the 3D stack cap
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.SMOKE,
                    cx + (random.nextDouble() - 0.5) * 0.32,
                    pos.getY() + 1.06,
                    cz + (random.nextDouble() - 0.5) * 0.32,
                    0.0, 0.028, 0.0);
        }

        // Grate glow: tongues of flame lick through the four side iron bars
        if (random.nextInt(2) == 0) {
            Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            double ox = side.getStepX() * 0.44;
            double oz = side.getStepZ() * 0.44;
            double fx = cx + ox - side.getStepZ() * (random.nextDouble() - 0.5) * 0.4;
            double fz = cz + oz + side.getStepX() * (random.nextDouble() - 0.5) * 0.4;
            double fy = pos.getY() + 0.34 + random.nextDouble() * 0.42;
            level.addParticle(ParticleTypes.SMALL_FLAME, fx, fy, fz, 0.0, 0.012, 0.0);
            if (random.nextInt(3) == 0) {
                level.addParticle(ParticleTypes.FLAME, fx, fy, fz, 0.0, 0.008, 0.0);
            }
        }

        // Heat shimmer off the hood
        if (random.nextInt(6) == 0) {
            level.addParticle(ParticleTypes.SMOKE,
                    cx + (random.nextDouble() - 0.5) * 0.5,
                    pos.getY() + 0.9 + random.nextDouble() * 0.15,
                    cz + (random.nextDouble() - 0.5) * 0.5,
                    0.0, 0.02, 0.0);
        }

        if (random.nextInt(28) == 0) {
            level.playLocalSound(cx, pos.getY() + 0.5, cz,
                    SoundEvents.FURNACE_FIRE_CRACKLE, SoundSource.BLOCKS,
                    0.42f, 0.88f + random.nextFloat() * 0.22f, false);
        }
    }
}

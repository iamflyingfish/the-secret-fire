package com.secretfire.block;

import com.secretfire.item.EmberLanternItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.world.CommandExecutor;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.EmberLanternAnchorManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.List;

/**
 * BlockEntity holding the exact charge of a placed Seyyar Fener and running the 6-block Sanctuary Anchor aura.
 */
public class EmberLanternBlockEntity extends BlockEntity {
    private static final double SANCTUARY_RADIUS_SQ = 6.0 * 6.0;
    private int charge = 0;
    // Item components carried through placement; a placed lantern used to come back without them.
    private boolean lastEmber = false;
    private boolean eternalEmber = false;
    private boolean shuttered = false;

    public EmberLanternBlockEntity(BlockPos pos, BlockState state) {
        super(SecretFireBlocks.EMBER_LANTERN_BLOCK_ENTITY, pos, state);
    }

    public int getCharge() {
        return charge;
    }

    public void setCharge(int charge) {
        this.charge = Mth.clamp(charge, 0, EmberLanternItem.MAX_CHARGE);
        setChanged();
        if (this.level != null && !this.level.isClientSide()) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** Copies the lantern item's components into the placed block. */
    public void copyFromItem(net.minecraft.world.item.ItemStack stack) {
        this.lastEmber = EmberLanternItem.hasLastEmber(stack);
        this.eternalEmber = EmberLanternItem.hasEternalEmber(stack);
        this.shuttered = EmberLanternItem.isShuttered(stack);
        setCharge(EmberLanternItem.getCharge(stack));
    }

    /** The lantern item this block turns back into, with charge and every component restored. */
    public net.minecraft.world.item.ItemStack toItemStack() {
        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(com.secretfire.item.SecretFireItems.EMBER_LANTERN);
        EmberLanternItem.setCharge(stack, charge);
        if (lastEmber) {
            EmberLanternItem.setLastEmber(stack, true);
        }
        if (eternalEmber) {
            EmberLanternItem.setEternalEmber(stack, true);
        }
        if (shuttered) {
            EmberLanternItem.setShuttered(stack, true);
        }
        return stack;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("charge", charge);
        output.putBoolean("last_ember", lastEmber);
        output.putBoolean("eternal_ember", eternalEmber);
        output.putBoolean("shuttered", shuttered);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.charge = Mth.clamp(input.getIntOr("charge", 0), 0, EmberLanternItem.MAX_CHARGE);
        this.lastEmber = input.getBooleanOr("last_ember", false);
        this.eternalEmber = input.getBooleanOr("eternal_ember", false);
        this.shuttered = input.getBooleanOr("shuttered", false);
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel serverLevel) {
            EmberLanternAnchorManager.register(serverLevel, this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level instanceof ServerLevel serverLevel) {
            EmberLanternAnchorManager.unregister(serverLevel, this.worldPosition);
        }
        super.setRemoved();
    }

    public static void serverTick(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            EmberLanternBlockEntity blockEntity
    ) {
        long worldTime = level.getGameTime();
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;

        // Sparse rising micro-sparks (1-2 per second, scale ~0.03) from the upper tower cap
        if (blockEntity.charge > 0) {
            long sparkPhase = Math.floorMod(worldTime + pos.asLong() * 7L, 13L);
            if (sparkPhase == 0L) {
                var rng = level.getRandom();
                double ox = (rng.nextDouble() - 0.5) * 0.24;
                double oz = (rng.nextDouble() - 0.5) * 0.24;
                double vx = (rng.nextDouble() - 0.5) * 0.008;
                double vy = 0.012 + rng.nextDouble() * 0.008;
                double vz = (rng.nextDouble() - 0.5) * 0.008;
                int rgb = rng.nextBoolean() ? 0xFFD54F : 0xFFB300;
                level.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.GLOW_ORB, rgb),
                        cx + ox,
                        pos.getY() + 0.64,
                        cz + oz,
                        0,
                        vx,
                        vy,
                        vz,
                        1.0
                );
            }
        }

        if (worldTime % 20 != 0) {
            return;
        }

        if (blockEntity.charge > 0 && blockEntity.charge < 25
                && Math.floorMod(worldTime + pos.asLong(), 60L) == 0L) {
            level.playSound(null, cx, cy, cz, com.secretfire.sound.SecretFireSounds.LANTERN_CRACKLE,
                    SoundSource.BLOCKS, blockEntity.charge < 5 ? 0.24f : 0.14f,
                    com.secretfire.sound.SecretFireSounds.varyPitch(level.getRandom(), 0.96f));
        }

        // Geothermal Vent Recharge: a lantern placed within 3 blocks of a thermal crack refills naturally
        if (blockEntity.charge < EmberLanternItem.MAX_CHARGE
                && DeadEarthEnvironmentManager.isNearGeothermalVent(level, pos, 3)) {
            int nextCharge = Math.min(EmberLanternItem.MAX_CHARGE, blockEntity.charge + 3);
            blockEntity.setCharge(nextCharge);
            int nextStage = EmberLanternBlock.stageForCharge(nextCharge);
            if (state.hasProperty(EmberLanternBlock.CHARGE_STAGE)
                    && state.getValue(EmberLanternBlock.CHARGE_STAGE) != nextStage) {
                level.setBlockAndUpdate(pos, state.setValue(EmberLanternBlock.CHARGE_STAGE, nextStage));
            }
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300),
                    cx, cy + 0.12, cz, 2, 0.10, 0.14, 0.10, 0.015
            );
            if (worldTime % 100L == 0L) {
                level.playSound(null, cx, cy, cz, com.secretfire.sound.SecretFireSounds.EMBER_WHISPER, SoundSource.BLOCKS, 0.24f, 0.92f);
            }
        }

        for (ServerPlayer player : List.copyOf(level.players())) {
            if (!player.isAlive()) {
                continue;
            }
            if (player.distanceToSqr(cx, cy, cz) <= SANCTUARY_RADIUS_SQ) {
                String json = SecretFireBridge.onLanternSanctuaryTick(
                        player.getUUID().toString(),
                        cx,
                        cy,
                        cz,
                        worldTime
                );
                List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
                if (!cmds.isEmpty()) {
                    CommandExecutor.executeAll(level, cmds);
                }
            }
        }
    }
}

package com.secretfire.block.entity;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.BossHitboxGeometry;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.world.AncientAltarTracker;
import com.secretfire.world.AscensionTransitionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * BlockEntity attached to Ancient Altar (Sönmüş Ocak / Uyanmış Ocak / Ana Ocak):
 * Stores persistent rekindled status, chronicle record ID, Ascension reverse-gravity column state,
 * and Main Hearth (Ana Ocak) permanent sky-pillar state.
 */
public class AncientAltarBlockEntity extends BlockEntity {
    private static volatile Consumer<BlockPos> clientAltarRegister = pos -> {};
    private static volatile Consumer<BlockPos> clientAltarUnregister = pos -> {};
    private static volatile BooleanSupplier clientMainHearthRekindled = () -> false;

    public static void registerClientHooks(
            Consumer<BlockPos> registerCallback,
            Consumer<BlockPos> unregisterCallback,
            BooleanSupplier mainHearthRekindledSupplier
    ) {
        clientAltarRegister = registerCallback != null ? registerCallback : pos -> {};
        clientAltarUnregister = unregisterCallback != null ? unregisterCallback : pos -> {};
        clientMainHearthRekindled = mainHearthRekindledSupplier != null ? mainHearthRekindledSupplier : () -> false;
    }

    private boolean rekindled = false;
    private int recordId = 0;
    private boolean ascensionColumn = false;
    private boolean mainHearth = false;
    private boolean observatoryBeacon = false;
    private boolean foundryHearth = false;

    public AncientAltarBlockEntity(BlockPos pos, BlockState state) {
        super(SecretFireBlocks.ANCIENT_ALTAR_BLOCK_ENTITY, pos, state);
        this.rekindled = state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
    }

    public boolean isRekindled() {
        return rekindled;
    }

    public int getRecordId() {
        return recordId;
    }

    public boolean isAscensionColumn() {
        return ascensionColumn;
    }

    public boolean isMainHearth() {
        return mainHearth;
    }

    public boolean isObservatoryBeacon() {
        return observatoryBeacon;
    }

    public boolean isFoundryHearth() {
        return foundryHearth;
    }

    public void setObservatoryBeacon(boolean observatoryBeacon) {
        this.observatoryBeacon = observatoryBeacon;
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            serverLevel.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setFoundryHearth(boolean foundryHearth) {
        this.foundryHearth = foundryHearth;
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            serverLevel.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setAscensionColumn(boolean active) {
        this.ascensionColumn = active;
        if (active) {
            this.rekindled = true;
        }
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            if (active) {
                AscensionTransitionManager.registerColumn(serverLevel.dimension(), this.worldPosition);
            } else {
                AscensionTransitionManager.unregisterColumn(serverLevel.dimension(), this.worldPosition);
            }
            serverLevel.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setMainHearth(boolean mainHearth, boolean lit) {
        this.mainHearth = mainHearth;
        this.rekindled = lit;
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            serverLevel.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void markRekindled(int unlockedRecordId) {
        this.rekindled = true;
        if (unlockedRecordId > 0) {
            this.recordId = unlockedRecordId;
        }
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            if (!this.mainHearth && !this.observatoryBeacon && !this.foundryHearth) {
                AncientAltarTracker.registerAltar(serverLevel.dimension(), this.worldPosition, true);
            }
            serverLevel.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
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
        output.putBoolean("rekindled", this.rekindled);
        output.putInt("record_id", this.recordId);
        output.putBoolean("ascension_column", this.ascensionColumn);
        output.putBoolean("main_hearth", this.mainHearth);
        output.putBoolean("observatory_beacon", this.observatoryBeacon);
        output.putBoolean("foundry_hearth", this.foundryHearth);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.rekindled = input.getBooleanOr("rekindled", false);
        this.recordId = input.getIntOr("record_id", 0);
        this.ascensionColumn = input.getBooleanOr("ascension_column", false);
        this.mainHearth = input.getBooleanOr("main_hearth", false);
        this.observatoryBeacon = input.getBooleanOr("observatory_beacon", false);
        this.foundryHearth = input.getBooleanOr("foundry_hearth", false);
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel serverLevel) {
            boolean lit = this.rekindled
                    || (getBlockState().hasProperty(AncientAltarBlock.LIT) && getBlockState().getValue(AncientAltarBlock.LIT));
            // Same rule as markRekindled: observatory beacons and foundry hearths are not compass altars.
            if (!this.mainHearth && !this.observatoryBeacon && !this.foundryHearth) {
                AncientAltarTracker.registerAltar(serverLevel.dimension(), this.worldPosition, lit);
            }
            if (this.ascensionColumn) {
                AscensionTransitionManager.registerColumn(serverLevel.dimension(), this.worldPosition);
            }
        } else if (level != null && level.isClientSide()) {
            clientAltarRegister.accept(this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level instanceof ServerLevel serverLevel) {
            AncientAltarTracker.unregisterAltar(serverLevel.dimension(), this.worldPosition);
            AscensionTransitionManager.unregisterColumn(serverLevel.dimension(), this.worldPosition);
        } else if (this.level != null && this.level.isClientSide()) {
            clientAltarUnregister.accept(this.worldPosition);
        }
        super.setRemoved();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, AncientAltarBlockEntity entity) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (entity.ascensionColumn && (serverLevel.getGameTime() + pos.asLong()) % 40L == 0L) {
            AscensionTransitionManager.registerColumn(serverLevel.dimension(), pos);
        }
        if ((serverLevel.getGameTime() + pos.asLong()) % 200L == 0L) {
            boolean lit = state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
            if (lit != entity.rekindled && entity.rekindled) {
                serverLevel.setBlockAndUpdate(pos, state.setValue(AncientAltarBlock.LIT, true));
            }
            if (!entity.mainHearth && !entity.observatoryBeacon && !entity.foundryHearth) {
                AncientAltarTracker.registerAltar(serverLevel.dimension(), pos, lit || entity.rekindled);
            }
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, AncientAltarBlockEntity entity) {
        if (level == null || !level.isClientSide()) {
            return;
        }
        clientAltarRegister.accept(pos);
        long t = level.getGameTime();
        boolean lit = entity.rekindled
                || (state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT));

        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 1.05;
        double cz = pos.getZ() + 0.5;
        double cullRadius = (entity.mainHearth || entity.observatoryBeacon) ? 80.0 : 40.0;
        if (level.getNearestPlayer(cx, cy, cz, cullRadius, false) == null) {
            return;
        }
        var rand = level.getRandom();

        // 1. Uyanmış Ocak: 3-block diameter reverse-gravity ember & detached stone/ash column
        if (entity.ascensionColumn && t % 2 == 0) {
            double rx = BossHitboxGeometry.snapVoxel16(cx + (rand.nextDouble() - 0.5) * 2.6);
            double rz = BossHitboxGeometry.snapVoxel16(cz + (rand.nextDouble() - 0.5) * 2.6);
            double ry = cy + rand.nextDouble() * 4.5;
            level.addParticle(
                    ColorParticleOption.create(SecretFireParticles.STAR_SPARK, rand.nextBoolean() ? 0xFFB300 : 0xFFFDF5),
                    rx, ry, rz,
                    0.0, 0.085 + rand.nextDouble() * 0.055, 0.0
            );
            if (t % 4 == 0 && !clientMainHearthRekindled.getAsBoolean()) {
                level.addParticle(ParticleTypes.WHITE_ASH, rx, cy + 0.2, rz, 0.0, 0.06, 0.0);
                level.addParticle(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                        rx, cy + 0.15, rz,
                        0.0, 0.09, 0.0
                );
            }
        }

        // 2. Rekindled Ana Ocak: Permanent skyward column of warm eternal embers piercing Dead Earth's night
        if (entity.mainHearth && lit) {
            for (int i = 0; i < 3; i++) {
                double sx = BossHitboxGeometry.snapVoxel16(cx + (rand.nextDouble() - 0.5) * 1.6);
                double sz = BossHitboxGeometry.snapVoxel16(cz + (rand.nextDouble() - 0.5) * 1.6);
                double sy = cy + rand.nextDouble() * 14.0;
                level.addParticle(
                        ColorParticleOption.create(
                                i == 0 ? SecretFireParticles.GLOW_ORB : SecretFireParticles.STAR_SPARK,
                                i == 0 ? 0xFFB300 : 0xFFFDF5
                        ),
                        sx, sy, sz,
                        0.0, 0.14 + rand.nextDouble() * 0.08, 0.0
                );
            }
            return;
        }

        // 3. Relit Sönmüş Gözlemevi beacon: thin, vertical 16x16 voxel ember trail rising skyward as a landmark
        if (entity.observatoryBeacon && lit) {
            if (t % 2 == 0) {
                double sx = BossHitboxGeometry.snapVoxel16(cx + (rand.nextDouble() - 0.5) * 0.24);
                double sz = BossHitboxGeometry.snapVoxel16(cz + (rand.nextDouble() - 0.5) * 0.24);
                for (int layer = 0; layer < 2; layer++) {
                    double sy = cy + 0.4 + rand.nextDouble() * 24.0;
                    boolean spark = (layer == 0);
                    level.addParticle(
                            ColorParticleOption.create(
                                    spark ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB,
                                    spark ? 0xFFFDF5 : 0xFFB300
                            ),
                            sx, sy, sz,
                            0.0, 0.20 + rand.nextDouble() * 0.07, 0.0
                    );
                }
            }
            return;
        }

        // 4. Relit Gömülü Demirhane foundry hearth: dense forge embers
        if (entity.foundryHearth && lit) {
            if (t % 3 == 0) {
                double sx = BossHitboxGeometry.snapVoxel16(cx + (rand.nextDouble() - 0.5) * 0.44);
                double sz = BossHitboxGeometry.snapVoxel16(cz + (rand.nextDouble() - 0.5) * 0.44);
                level.addParticle(
                        ColorParticleOption.create(
                                rand.nextBoolean() ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB,
                                rand.nextBoolean() ? 0xFFB300 : 0xFF8F00
                        ),
                        sx, cy + 0.15, sz,
                        (rand.nextDouble() - 0.5) * 0.015,
                        0.07 + rand.nextDouble() * 0.04,
                        (rand.nextDouble() - 0.5) * 0.015
                );
            }
            return;
        }

        if (!lit) {
            if (t % 22 == 0) {
                level.addParticle(
                        ParticleTypes.WHITE_ASH,
                        cx + (rand.nextDouble() - 0.5) * 0.65,
                        cy + 0.05,
                        cz + (rand.nextDouble() - 0.5) * 0.65,
                        0.0, 0.015, 0.0
                );
            }
            return;
        }

        if (t % 5 == 0) {
            ColorParticleOption glow = ColorParticleOption.create(
                    rand.nextInt(3) == 0 ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB,
                    rand.nextBoolean() ? 0xFFB300 : 0xFFFDF5
            );
            level.addParticle(
                    glow,
                    cx + (rand.nextDouble() - 0.5) * 0.52,
                    cy + 0.04,
                    cz + (rand.nextDouble() - 0.5) * 0.52,
                    (rand.nextDouble() - 0.5) * 0.015,
                    0.03 + rand.nextDouble() * 0.025,
                    (rand.nextDouble() - 0.5) * 0.015
            );
        }
    }
}

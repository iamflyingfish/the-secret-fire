package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.structure.SinglePieceStructure;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

/**
 * Native surface structure for Extinguished Hearths ("Sönmüş Ocaklar") in deserts and badlands.
 */
public class AncientFireAltarStructure extends SinglePieceStructure {
    public static final MapCodec<AncientFireAltarStructure> CODEC =
            Structure.simpleCodec(AncientFireAltarStructure::new);

    public AncientFireAltarStructure(StructureSettings settings) {
        super(AncientFireAltarPiece::new, AncientFireAltarPiece.WIDTH, AncientFireAltarPiece.DEPTH, settings);
    }

    @Override
    public StructureType<?> type() {
        return SecretFireWorldgen.ANCIENT_FIRE_ALTAR_STRUCTURE_TYPE;
    }
}

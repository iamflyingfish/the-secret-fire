package com.secretfire.worldgen;

import com.secretfire.SecretFireMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;

/**
 * Worldgen registrations for The Secret Fire structures & surface features.
 */
public final class SecretFireWorldgen {
    public static final Identifier ANCIENT_FIRE_ALTAR_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ancient_fire_altar");
    public static final Identifier MAIN_HEARTH_ID =
            Identifier.fromNamespaceAndPath("secretfire", "main_hearth");
    public static final Identifier SUNKEN_OBSERVATORY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "sunken_observatory");
    public static final Identifier BURIED_FOUNDRY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "buried_foundry");
    public static final Identifier GEOTHERMAL_VENT_ID =
            Identifier.fromNamespaceAndPath("secretfire", "geothermal_vent");
    public static final Identifier RUINED_CAUSEWAY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ruined_causeway");
    public static final Identifier DEAD_EARTH_SURFACE_DETAILS_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_surface_details");
    public static final Identifier DEAD_EARTH_GEOLOGY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_geology");
    public static final Identifier DEAD_EARTH_CLIMATE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_climate");
    public static final Identifier ORBITAL_PROBE_WRECK_ID =
            Identifier.fromNamespaceAndPath("secretfire", "orbital_probe_wreck");
    public static final Identifier SUBTERRANEAN_BUNKER_ID =
            Identifier.fromNamespaceAndPath("secretfire", "subterranean_bunker");
    public static final Identifier ANCIENT_MONOLITH_RUINS_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ancient_monolith_ruins");
    public static final Identifier MAGNETIC_LAUNCH_SHELTER_ID =
            Identifier.fromNamespaceAndPath("secretfire", "magnetic_launch_shelter");
    public static final Identifier CRYO_ICICLE_PATCH_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cryo_icicle_patch");
    public static final Identifier ABANDONED_MINE_SHAFT_P9_ID =
            Identifier.fromNamespaceAndPath("secretfire", "abandoned_mine_shaft_p9");
    public static final Identifier SEALED_SUBTERRANEAN_OUTPOST_ID =
            Identifier.fromNamespaceAndPath("secretfire", "sealed_subterranean_outpost");

    public static final ResourceKey<Structure> ANCIENT_FIRE_ALTAR_STRUCTURE_KEY =
            ResourceKey.create(Registries.STRUCTURE, ANCIENT_FIRE_ALTAR_ID);

    public static final TagKey<Structure> EXTINGUISHED_HEARTHS_TAG =
            TagKey.create(Registries.STRUCTURE, Identifier.fromNamespaceAndPath("secretfire", "extinguished_hearths"));

    public static StructureType<AncientFireAltarStructure> ANCIENT_FIRE_ALTAR_STRUCTURE_TYPE;
    public static StructurePieceType ANCIENT_FIRE_ALTAR_PIECE_TYPE;

    private SecretFireWorldgen() {
    }

    public static void register() {
        /*? if >= 26.3 {*/
        Registry.register(BuiltInRegistries.FEATURE_TYPE, ANCIENT_FIRE_ALTAR_ID, AncientFireAltarFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, MAIN_HEARTH_ID, MainHearthFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, SUNKEN_OBSERVATORY_ID, SunkenObservatoryFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, BURIED_FOUNDRY_ID, BuriedFoundryFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, GEOTHERMAL_VENT_ID, GeothermalVentFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, RUINED_CAUSEWAY_ID, RuinedCausewayFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, DEAD_EARTH_SURFACE_DETAILS_ID, DeadEarthSurfaceDetailsFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, ORBITAL_PROBE_WRECK_ID, OrbitalProbeWreckFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, SUBTERRANEAN_BUNKER_ID, SubterraneanBunkerFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, ANCIENT_MONOLITH_RUINS_ID, AncientMonolithRuinsFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, MAGNETIC_LAUNCH_SHELTER_ID, MagneticLaunchShelterFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, CRYO_ICICLE_PATCH_ID, CryoIciclePatchFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, ABANDONED_MINE_SHAFT_P9_ID, AbandonedMineShaftP9Feature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, SEALED_SUBTERRANEAN_OUTPOST_ID, SealedSubterraneanOutpostFeature.CODEC);
        /*?} else {*/
        /*Registry.register(BuiltInRegistries.FEATURE, ANCIENT_FIRE_ALTAR_ID, new AncientFireAltarFeature());
        Registry.register(BuiltInRegistries.FEATURE, MAIN_HEARTH_ID, new MainHearthFeature());
        Registry.register(BuiltInRegistries.FEATURE, SUNKEN_OBSERVATORY_ID, new SunkenObservatoryFeature());
        Registry.register(BuiltInRegistries.FEATURE, BURIED_FOUNDRY_ID, new BuriedFoundryFeature());
        Registry.register(BuiltInRegistries.FEATURE, GEOTHERMAL_VENT_ID, new GeothermalVentFeature());
        Registry.register(BuiltInRegistries.FEATURE, RUINED_CAUSEWAY_ID, new RuinedCausewayFeature());
        Registry.register(BuiltInRegistries.FEATURE, DEAD_EARTH_SURFACE_DETAILS_ID, new DeadEarthSurfaceDetailsFeature());
        Registry.register(BuiltInRegistries.FEATURE, ORBITAL_PROBE_WRECK_ID, new OrbitalProbeWreckFeature());
        Registry.register(BuiltInRegistries.FEATURE, SUBTERRANEAN_BUNKER_ID, new SubterraneanBunkerFeature());
        Registry.register(BuiltInRegistries.FEATURE, ANCIENT_MONOLITH_RUINS_ID, new AncientMonolithRuinsFeature());
        Registry.register(BuiltInRegistries.FEATURE, MAGNETIC_LAUNCH_SHELTER_ID, new MagneticLaunchShelterFeature());
        Registry.register(BuiltInRegistries.FEATURE, CRYO_ICICLE_PATCH_ID, new CryoIciclePatchFeature());
        Registry.register(BuiltInRegistries.FEATURE, ABANDONED_MINE_SHAFT_P9_ID, new AbandonedMineShaftP9Feature());
        Registry.register(BuiltInRegistries.FEATURE, SEALED_SUBTERRANEAN_OUTPOST_ID, new SealedSubterraneanOutpostFeature());
        *//*?}*/
        Registry.register(BuiltInRegistries.DENSITY_FUNCTION_TYPE, DEAD_EARTH_GEOLOGY_ID, DeadEarthGeologyDensityFunction.CODEC);
        Registry.register(BuiltInRegistries.DENSITY_FUNCTION_TYPE, DEAD_EARTH_CLIMATE_ID, DeadEarthClimateDensityFunction.CODEC);
        ANCIENT_FIRE_ALTAR_STRUCTURE_TYPE = Registry.register(
                BuiltInRegistries.STRUCTURE_TYPE,
                ANCIENT_FIRE_ALTAR_ID,
                () -> AncientFireAltarStructure.CODEC
        );
        ANCIENT_FIRE_ALTAR_PIECE_TYPE = Registry.register(
                BuiltInRegistries.STRUCTURE_PIECE,
                ANCIENT_FIRE_ALTAR_ID,
                (StructurePieceType.ContextlessType) AncientFireAltarPiece::new
        );
        SecretFireMod.LOGGER.info("SecretFire worldgen structures registered (Sönmüş Ocaklar).");
    }
}

package com.secretfire.entity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/**
 * Registers custom entities and their default attributes for The Secret Fire.
 */
public final class SecretFireEntities {
    public static final Identifier EMBER_KNIGHT_BOSS_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_knight_boss");
    public static final ResourceKey<EntityType<?>> EMBER_KNIGHT_BOSS_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, EMBER_KNIGHT_BOSS_ID);

    public static final EntityType<EmberKnightBossEntity> EMBER_KNIGHT_BOSS = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            EMBER_KNIGHT_BOSS_KEY,
            EntityType.Builder.of(EmberKnightBossEntity::new, MobCategory.MONSTER)
                    .sized(1.45f, 3.25f)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build(EMBER_KNIGHT_BOSS_KEY)
    );

    public static final Identifier BASALT_BACK_ID =
            Identifier.fromNamespaceAndPath("secretfire", "basalt_back");
    public static final ResourceKey<EntityType<?>> BASALT_BACK_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, BASALT_BACK_ID);

    public static final EntityType<BasaltBackEntity> BASALT_BACK = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            BASALT_BACK_KEY,
            EntityType.Builder.of(BasaltBackEntity::new, MobCategory.MONSTER)
                    .sized(1.35f, 1.15f)
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(BASALT_BACK_KEY)
    );

    public static final Identifier FIRST_WATCHMAN_ID =
            Identifier.fromNamespaceAndPath("secretfire", "first_watchman");
    public static final ResourceKey<EntityType<?>> FIRST_WATCHMAN_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, FIRST_WATCHMAN_ID);

    public static final EntityType<FirstWatchmanEntity> FIRST_WATCHMAN = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            FIRST_WATCHMAN_KEY,
            EntityType.Builder.of(FirstWatchmanEntity::new, MobCategory.MONSTER)
                    .sized(1.45f, 3.25f)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .build(FIRST_WATCHMAN_KEY)
    );

    public static final Identifier IRON_SULFIDE_CRUSTACEAN_ID =
            Identifier.fromNamespaceAndPath("secretfire", "iron_sulfide_crustacean");
    public static final ResourceKey<EntityType<?>> IRON_SULFIDE_CRUSTACEAN_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, IRON_SULFIDE_CRUSTACEAN_ID);

    public static final EntityType<IronSulfideCrustaceanEntity> IRON_SULFIDE_CRUSTACEAN = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            IRON_SULFIDE_CRUSTACEAN_KEY,
            EntityType.Builder.of(IronSulfideCrustaceanEntity::new, MobCategory.MONSTER)
                    .sized(1.25f, 0.75f)
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(IRON_SULFIDE_CRUSTACEAN_KEY)
    );

    public static final Identifier SEISMIC_HUNTER_ID =
            Identifier.fromNamespaceAndPath("secretfire", "seismic_hunter");
    public static final ResourceKey<EntityType<?>> SEISMIC_HUNTER_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, SEISMIC_HUNTER_ID);

    public static final EntityType<SeismicHunterEntity> SEISMIC_HUNTER = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            SEISMIC_HUNTER_KEY,
            EntityType.Builder.of(SeismicHunterEntity::new, MobCategory.MONSTER)
                    .sized(1.05f, 1.10f)
                    .clientTrackingRange(10)
                    .build(SEISMIC_HUNTER_KEY)
    );

    public static final Identifier EMBER_TICK_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_tick");
    public static final ResourceKey<EntityType<?>> EMBER_TICK_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, EMBER_TICK_ID);

    public static final EntityType<EmberTickEntity> EMBER_TICK = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            EMBER_TICK_KEY,
            EntityType.Builder.of(EmberTickEntity::new, MobCategory.MONSTER)
                    .sized(0.82f, 0.52f)
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(EMBER_TICK_KEY)
    );

    public static final Identifier PRESSURE_CRYSTAL_PROJECTILE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "pressure_crystal_projectile");
    public static final ResourceKey<EntityType<?>> PRESSURE_CRYSTAL_PROJECTILE_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, PRESSURE_CRYSTAL_PROJECTILE_ID);

    public static final EntityType<PressureCrystalProjectile> PRESSURE_CRYSTAL_PROJECTILE = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            PRESSURE_CRYSTAL_PROJECTILE_KEY,
            EntityType.Builder.<PressureCrystalProjectile>of(PressureCrystalProjectile::new, MobCategory.MISC)
                    .sized(0.32f, 0.32f)
                    .clientTrackingRange(8)
                    .updateInterval(2)
                    .build(PRESSURE_CRYSTAL_PROJECTILE_KEY)
    );

    private SecretFireEntities() {
    }

    public static void register() {
        FabricDefaultAttributeRegistry.register(EMBER_KNIGHT_BOSS, EmberKnightBossEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(BASALT_BACK, BasaltBackEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(FIRST_WATCHMAN, FirstWatchmanEntity.createWatchmanAttributes());
        FabricDefaultAttributeRegistry.register(IRON_SULFIDE_CRUSTACEAN, IronSulfideCrustaceanEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(SEISMIC_HUNTER, SeismicHunterEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(EMBER_TICK, EmberTickEntity.createAttributes());
    }
}

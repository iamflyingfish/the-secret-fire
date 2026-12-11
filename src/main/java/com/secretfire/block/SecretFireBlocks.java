package com.secretfire.block;

import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.item.SecretFireGlowingBlockItem;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/**
 * Registers custom blocks, block entities, and block items for The Secret Fire.
 */
public final class SecretFireBlocks {
    public static final Identifier ANCIENT_ALTAR_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ancient_altar");

    public static final ResourceKey<Block> ANCIENT_ALTAR_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, ANCIENT_ALTAR_ID);

    public static final ResourceKey<Item> ANCIENT_ALTAR_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, ANCIENT_ALTAR_ID);

    public static final Block ANCIENT_ALTAR = Registry.register(
            BuiltInRegistries.BLOCK,
            ANCIENT_ALTAR_BLOCK_KEY,
            new AncientAltarBlock(BlockBehaviour.Properties.of()
                    .setId(ANCIENT_ALTAR_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(6.0f, 1200.0f)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()
                    .sound(SoundType.DEEPSLATE_BRICKS)
                    .lightLevel(state -> state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT) ? 11 : 0))
    );

    public static final BlockEntityType<AncientAltarBlockEntity> ANCIENT_ALTAR_BLOCK_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            ANCIENT_ALTAR_ID,
            FabricBlockEntityTypeBuilder.create(AncientAltarBlockEntity::new, ANCIENT_ALTAR).build()
    );

    public static final Item ANCIENT_ALTAR_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            ANCIENT_ALTAR_ITEM_KEY,
            new SecretFireGlowingBlockItem(ANCIENT_ALTAR, new Item.Properties()
                    .setId(ANCIENT_ALTAR_ITEM_KEY)
                    .useBlockDescriptionPrefix(), 7, 1.0f, 0.62f, 0.22f)
    );

    public static final Identifier EMBER_LANTERN_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_lantern");

    public static final ResourceKey<Block> EMBER_LANTERN_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, EMBER_LANTERN_ID);

    public static final Block EMBER_LANTERN_BLOCK = Registry.register(
            BuiltInRegistries.BLOCK,
            EMBER_LANTERN_BLOCK_KEY,
            new EmberLanternBlock(BlockBehaviour.Properties.of()
                    .setId(EMBER_LANTERN_BLOCK_KEY)
                    .mapColor(MapColor.METAL)
                    .strength(2.0f, 6.0f)
                    .noOcclusion()
                    .sound(SoundType.LANTERN)
                    .lightLevel(state -> state.getValue(EmberLanternBlock.CHARGE_STAGE) > 0 ? 15 : 0))
    );

    public static final BlockEntityType<EmberLanternBlockEntity> EMBER_LANTERN_BLOCK_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            EMBER_LANTERN_ID,
            FabricBlockEntityTypeBuilder.create(EmberLanternBlockEntity::new, EMBER_LANTERN_BLOCK).build()
    );

    public static final Identifier EMBER_METEORITE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_meteorite");

    public static final ResourceKey<Block> EMBER_METEORITE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, EMBER_METEORITE_ID);

    public static final ResourceKey<Item> EMBER_METEORITE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_METEORITE_ID);

    public static final Block EMBER_METEORITE = Registry.register(
            BuiltInRegistries.BLOCK,
            EMBER_METEORITE_BLOCK_KEY,
            new EmberMeteoriteBlock(BlockBehaviour.Properties.of()
                    .setId(EMBER_METEORITE_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(4.0f, 12.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.BASALT)
                    .lightLevel(state -> 9))
    );

    public static final Item EMBER_METEORITE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            EMBER_METEORITE_ITEM_KEY,
            new SecretFireGlowingBlockItem(EMBER_METEORITE, new Item.Properties()
                    .setId(EMBER_METEORITE_ITEM_KEY)
                    .useBlockDescriptionPrefix(), -1, 1.0f, 0.50f, 0.16f)
    );

    public static final Identifier INSCRIBED_TABLET_ID =
            Identifier.fromNamespaceAndPath("secretfire", "inscribed_tablet");

    public static final ResourceKey<Block> INSCRIBED_TABLET_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, INSCRIBED_TABLET_ID);

    public static final ResourceKey<Item> INSCRIBED_TABLET_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, INSCRIBED_TABLET_ID);

    public static final Block INSCRIBED_TABLET = Registry.register(
            BuiltInRegistries.BLOCK,
            INSCRIBED_TABLET_BLOCK_KEY,
            new InscribedTabletBlock(BlockBehaviour.Properties.of()
                    .setId(INSCRIBED_TABLET_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(-1.0f, 3600000.0f)
                    .noOcclusion()
                    .sound(SoundType.BASALT)
                    .lightLevel(state -> state.hasProperty(InscribedTabletBlock.TABLET_ID)
                            && state.getValue(InscribedTabletBlock.TABLET_ID) == 0 ? 2 : 4))
    );

    public static final Item INSCRIBED_TABLET_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            INSCRIBED_TABLET_ITEM_KEY,
            new BlockItem(INSCRIBED_TABLET, new Item.Properties()
                    .setId(INSCRIBED_TABLET_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier FROZEN_BASALT_REGOLITH_ID =
            Identifier.fromNamespaceAndPath("secretfire", "frozen_basalt_regolith");
    public static final ResourceKey<Block> FROZEN_BASALT_REGOLITH_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, FROZEN_BASALT_REGOLITH_ID);
    public static final ResourceKey<Item> FROZEN_BASALT_REGOLITH_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, FROZEN_BASALT_REGOLITH_ID);
    public static final Block FROZEN_BASALT_REGOLITH = Registry.register(
            BuiltInRegistries.BLOCK,
            FROZEN_BASALT_REGOLITH_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(FROZEN_BASALT_REGOLITH_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(2.4f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.BASALT))
    );
    public static final Item FROZEN_BASALT_REGOLITH_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            FROZEN_BASALT_REGOLITH_ITEM_KEY,
            new BlockItem(FROZEN_BASALT_REGOLITH, new Item.Properties()
                    .setId(FROZEN_BASALT_REGOLITH_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier GEOTHERMAL_VEIN_STONE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "geothermal_vein_stone");
    public static final ResourceKey<Block> GEOTHERMAL_VEIN_STONE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, GEOTHERMAL_VEIN_STONE_ID);
    public static final ResourceKey<Item> GEOTHERMAL_VEIN_STONE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, GEOTHERMAL_VEIN_STONE_ID);
    public static final Block GEOTHERMAL_VEIN_STONE = Registry.register(
            BuiltInRegistries.BLOCK,
            GEOTHERMAL_VEIN_STONE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(GEOTHERMAL_VEIN_STONE_BLOCK_KEY)
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.0f, 8.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE)
                    .lightLevel(state -> 4))
    );
    public static final Item GEOTHERMAL_VEIN_STONE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            GEOTHERMAL_VEIN_STONE_ITEM_KEY,
            new SecretFireGlowingBlockItem(GEOTHERMAL_VEIN_STONE, new Item.Properties()
                    .setId(GEOTHERMAL_VEIN_STONE_ITEM_KEY)
                    .useBlockDescriptionPrefix(), -1, 1.0f, 0.46f, 0.14f)
    );

    public static final Identifier FROST_CRUST_ID =
            Identifier.fromNamespaceAndPath("secretfire", "frost_crust");
    public static final ResourceKey<Block> FROST_CRUST_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, FROST_CRUST_ID);
    public static final ResourceKey<Item> FROST_CRUST_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, FROST_CRUST_ID);
    public static final Block FROST_CRUST = Registry.register(
            BuiltInRegistries.BLOCK,
            FROST_CRUST_BLOCK_KEY,
            new FrostCrustBlock(BlockBehaviour.Properties.of()
                    .setId(FROST_CRUST_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(0.5f, 1.5f)
                    .noCollision()
                    .noOcclusion()
                    .replaceable()
                    .sound(SoundType.TUFF))
    );
    public static final Item FROST_CRUST_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            FROST_CRUST_ITEM_KEY,
            new BlockItem(FROST_CRUST, new Item.Properties()
                    .setId(FROST_CRUST_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier PYRITE_ORE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "pyrite_ore");
    public static final ResourceKey<Block> PYRITE_ORE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, PYRITE_ORE_ID);
    public static final ResourceKey<Item> PYRITE_ORE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, PYRITE_ORE_ID);
    public static final Block PYRITE_ORE = Registry.register(
            BuiltInRegistries.BLOCK,
            PYRITE_ORE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(PYRITE_ORE_BLOCK_KEY)
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(4.0f, 8.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE))
    );
    public static final Item PYRITE_ORE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            PYRITE_ORE_ITEM_KEY,
            new BlockItem(PYRITE_ORE, new Item.Properties()
                    .setId(PYRITE_ORE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier THERMONITE_ORE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "thermonite_ore");
    public static final ResourceKey<Block> THERMONITE_ORE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, THERMONITE_ORE_ID);
    public static final ResourceKey<Item> THERMONITE_ORE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, THERMONITE_ORE_ID);
    public static final Block THERMONITE_ORE = Registry.register(
            BuiltInRegistries.BLOCK,
            THERMONITE_ORE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(THERMONITE_ORE_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(4.5f, 9.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.BASALT)
                    .lightLevel(state -> 5))
    );
    public static final Item THERMONITE_ORE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            THERMONITE_ORE_ITEM_KEY,
            new BlockItem(THERMONITE_ORE, new Item.Properties()
                    .setId(THERMONITE_ORE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier FROZEN_METHANE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "frozen_methane");
    public static final ResourceKey<Block> FROZEN_METHANE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, FROZEN_METHANE_ID);
    public static final ResourceKey<Item> FROZEN_METHANE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, FROZEN_METHANE_ID);
    public static final Block FROZEN_METHANE = Registry.register(
            BuiltInRegistries.BLOCK,
            FROZEN_METHANE_BLOCK_KEY,
            new SulfurDepositBlock(BlockBehaviour.Properties.of()
                    .setId(FROZEN_METHANE_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(2.4f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.GLASS)
                    .lightLevel(state -> 3))
    );
    public static final Item FROZEN_METHANE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            FROZEN_METHANE_ITEM_KEY,
            new BlockItem(FROZEN_METHANE, new Item.Properties()
                    .setId(FROZEN_METHANE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier COSMIC_ICE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cosmic_ice");
    public static final ResourceKey<Block> COSMIC_ICE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, COSMIC_ICE_ID);
    public static final ResourceKey<Item> COSMIC_ICE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, COSMIC_ICE_ID);
    public static final Block COSMIC_ICE = Registry.register(
            BuiltInRegistries.BLOCK,
            COSMIC_ICE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(COSMIC_ICE_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(2.8f, 7.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.GLASS)
                    .lightLevel(state -> 4))
    );
    public static final Item COSMIC_ICE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            COSMIC_ICE_ITEM_KEY,
            new BlockItem(COSMIC_ICE, new Item.Properties()
                    .setId(COSMIC_ICE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier CARBON_CHONDRITE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "carbon_chondrite");
    public static final ResourceKey<Block> CARBON_CHONDRITE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, CARBON_CHONDRITE_ID);
    public static final ResourceKey<Item> CARBON_CHONDRITE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, CARBON_CHONDRITE_ID);
    public static final Block CARBON_CHONDRITE = Registry.register(
            BuiltInRegistries.BLOCK,
            CARBON_CHONDRITE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(CARBON_CHONDRITE_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.8f, 9.5f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE))
    );
    public static final Item CARBON_CHONDRITE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            CARBON_CHONDRITE_ITEM_KEY,
            new BlockItem(CARBON_CHONDRITE, new Item.Properties()
                    .setId(CARBON_CHONDRITE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier HEAVY_CORE_ORE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "heavy_core_ore");
    public static final ResourceKey<Block> HEAVY_CORE_ORE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, HEAVY_CORE_ORE_ID);
    public static final ResourceKey<Item> HEAVY_CORE_ORE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, HEAVY_CORE_ORE_ID);
    public static final Block HEAVY_CORE_ORE = Registry.register(
            BuiltInRegistries.BLOCK,
            HEAVY_CORE_ORE_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(HEAVY_CORE_ORE_BLOCK_KEY)
                    .mapColor(MapColor.METAL)
                    .strength(5.5f, 12.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE)
                    .lightLevel(state -> 2))
    );
    public static final Item HEAVY_CORE_ORE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            HEAVY_CORE_ORE_ITEM_KEY,
            new BlockItem(HEAVY_CORE_ORE, new Item.Properties()
                    .setId(HEAVY_CORE_ORE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier BASALT_ALLOY_BRICKS_ID =
            Identifier.fromNamespaceAndPath("secretfire", "basalt_alloy_bricks");
    public static final ResourceKey<Block> BASALT_ALLOY_BRICKS_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, BASALT_ALLOY_BRICKS_ID);
    public static final ResourceKey<Item> BASALT_ALLOY_BRICKS_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, BASALT_ALLOY_BRICKS_ID);
    public static final Block BASALT_ALLOY_BRICKS = Registry.register(
            BuiltInRegistries.BLOCK,
            BASALT_ALLOY_BRICKS_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(BASALT_ALLOY_BRICKS_BLOCK_KEY)
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.4f, 8.5f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE_BRICKS))
    );
    public static final Item BASALT_ALLOY_BRICKS_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            BASALT_ALLOY_BRICKS_ITEM_KEY,
            new BlockItem(BASALT_ALLOY_BRICKS, new Item.Properties()
                    .setId(BASALT_ALLOY_BRICKS_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier CHISELED_CRYO_MONOLITH_ID =
            Identifier.fromNamespaceAndPath("secretfire", "chiseled_cryo_monolith");
    public static final ResourceKey<Block> CHISELED_CRYO_MONOLITH_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, CHISELED_CRYO_MONOLITH_ID);
    public static final ResourceKey<Item> CHISELED_CRYO_MONOLITH_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, CHISELED_CRYO_MONOLITH_ID);
    public static final Block CHISELED_CRYO_MONOLITH = Registry.register(
            BuiltInRegistries.BLOCK,
            CHISELED_CRYO_MONOLITH_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(CHISELED_CRYO_MONOLITH_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(4.2f, 11.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.DEEPSLATE)
                    .lightLevel(state -> 4))
    );
    public static final Item CHISELED_CRYO_MONOLITH_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            CHISELED_CRYO_MONOLITH_ITEM_KEY,
            new BlockItem(CHISELED_CRYO_MONOLITH, new Item.Properties()
                    .setId(CHISELED_CRYO_MONOLITH_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier CRYO_CRYSTAL_LAMP_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cryo_crystal_lamp");
    public static final ResourceKey<Block> CRYO_CRYSTAL_LAMP_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, CRYO_CRYSTAL_LAMP_ID);
    public static final ResourceKey<Item> CRYO_CRYSTAL_LAMP_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, CRYO_CRYSTAL_LAMP_ID);
    public static final Block CRYO_CRYSTAL_LAMP = Registry.register(
            BuiltInRegistries.BLOCK,
            CRYO_CRYSTAL_LAMP_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(CRYO_CRYSTAL_LAMP_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(2.6f, 6.5f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.GLASS)
                    .lightLevel(state -> 14))
    );
    public static final Item CRYO_CRYSTAL_LAMP_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            CRYO_CRYSTAL_LAMP_ITEM_KEY,
            new SecretFireGlowingBlockItem(CRYO_CRYSTAL_LAMP, new Item.Properties()
                    .setId(CRYO_CRYSTAL_LAMP_ITEM_KEY)
                    .useBlockDescriptionPrefix(), -1, 0.44f, 0.86f, 1.0f)
    );

    public static final Identifier THERMONITE_BEACON_LAMP_ID =
            Identifier.fromNamespaceAndPath("secretfire", "thermonite_beacon_lamp");
    public static final ResourceKey<Block> THERMONITE_BEACON_LAMP_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, THERMONITE_BEACON_LAMP_ID);
    public static final ResourceKey<Item> THERMONITE_BEACON_LAMP_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, THERMONITE_BEACON_LAMP_ID);
    public static final Block THERMONITE_BEACON_LAMP = Registry.register(
            BuiltInRegistries.BLOCK,
            THERMONITE_BEACON_LAMP_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(THERMONITE_BEACON_LAMP_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(3.0f, 7.5f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.LANTERN)
                    .lightLevel(state -> 15))
    );
    public static final Item THERMONITE_BEACON_LAMP_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            THERMONITE_BEACON_LAMP_ITEM_KEY,
            new SecretFireGlowingBlockItem(THERMONITE_BEACON_LAMP, new Item.Properties()
                    .setId(THERMONITE_BEACON_LAMP_ITEM_KEY)
                    .useBlockDescriptionPrefix(), -1, 1.0f, 0.72f, 0.24f)
    );

    public static final Identifier PLATED_IRIDIUM_PANEL_ID =
            Identifier.fromNamespaceAndPath("secretfire", "plated_iridium_panel");
    public static final ResourceKey<Block> PLATED_IRIDIUM_PANEL_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, PLATED_IRIDIUM_PANEL_ID);
    public static final ResourceKey<Item> PLATED_IRIDIUM_PANEL_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, PLATED_IRIDIUM_PANEL_ID);
    public static final Block PLATED_IRIDIUM_PANEL = Registry.register(
            BuiltInRegistries.BLOCK,
            PLATED_IRIDIUM_PANEL_BLOCK_KEY,
            new Block(BlockBehaviour.Properties.of()
                    .setId(PLATED_IRIDIUM_PANEL_BLOCK_KEY)
                    .mapColor(MapColor.METAL)
                    .strength(5.0f, 12.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.METAL))
    );
    public static final Item PLATED_IRIDIUM_PANEL_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            PLATED_IRIDIUM_PANEL_ITEM_KEY,
            new BlockItem(PLATED_IRIDIUM_PANEL, new Item.Properties()
                    .setId(PLATED_IRIDIUM_PANEL_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier CRYO_ICICLE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cryo_icicle");
    public static final ResourceKey<Block> CRYO_ICICLE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, CRYO_ICICLE_ID);
    public static final ResourceKey<Item> CRYO_ICICLE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, CRYO_ICICLE_ID);
    public static final Block CRYO_ICICLE = Registry.register(
            BuiltInRegistries.BLOCK,
            CRYO_ICICLE_BLOCK_KEY,
            new CryoIcicleBlock(BlockBehaviour.Properties.of()
                    .setId(CRYO_ICICLE_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(0.8f, 2.0f)
                    .noOcclusion()
                    .sound(SoundType.GLASS)
                    .lightLevel(state -> 3))
    );
    public static final Item CRYO_ICICLE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            CRYO_ICICLE_ITEM_KEY,
            new BlockItem(CRYO_ICICLE, new Item.Properties()
                    .setId(CRYO_ICICLE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier SULFUR_DEPOSIT_ID =
            Identifier.fromNamespaceAndPath("secretfire", "sulfur_deposit");
    public static final ResourceKey<Block> SULFUR_DEPOSIT_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, SULFUR_DEPOSIT_ID);
    public static final ResourceKey<Item> SULFUR_DEPOSIT_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, SULFUR_DEPOSIT_ID);
    public static final Block SULFUR_DEPOSIT = Registry.register(
            BuiltInRegistries.BLOCK,
            SULFUR_DEPOSIT_BLOCK_KEY,
            new SulfurDepositBlock(BlockBehaviour.Properties.of()
                    .setId(SULFUR_DEPOSIT_BLOCK_KEY)
                    .mapColor(MapColor.COLOR_YELLOW)
                    .strength(3.2f, 7.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.TUFF)
                    .lightLevel(state -> 3))
    );
    public static final Item SULFUR_DEPOSIT_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            SULFUR_DEPOSIT_ITEM_KEY,
            new BlockItem(SULFUR_DEPOSIT, new Item.Properties()
                    .setId(SULFUR_DEPOSIT_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier FIELD_HEATER_ID =
            Identifier.fromNamespaceAndPath("secretfire", "field_heater");
    public static final ResourceKey<Block> FIELD_HEATER_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, FIELD_HEATER_ID);
    public static final ResourceKey<Item> FIELD_HEATER_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, FIELD_HEATER_ID);
    public static final Block FIELD_HEATER = Registry.register(
            BuiltInRegistries.BLOCK,
            FIELD_HEATER_BLOCK_KEY,
            new FieldHeaterBlock(BlockBehaviour.Properties.of()
                    .setId(FIELD_HEATER_BLOCK_KEY)
                    .mapColor(MapColor.METAL)
                    .strength(3.5f, 8.0f)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()
                    .sound(SoundType.COPPER)
                    .lightLevel(state -> state.hasProperty(FieldHeaterBlock.LIT) && state.getValue(FieldHeaterBlock.LIT) ? 14 : 0))
    );
    public static final Item FIELD_HEATER_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            FIELD_HEATER_ITEM_KEY,
            new BlockItem(FIELD_HEATER, new Item.Properties()
                    .setId(FIELD_HEATER_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    public static final Identifier BRITTLE_METHANE_ICE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "brittle_methane_ice");
    public static final ResourceKey<Block> BRITTLE_METHANE_ICE_BLOCK_KEY =
            ResourceKey.create(Registries.BLOCK, BRITTLE_METHANE_ICE_ID);
    public static final ResourceKey<Item> BRITTLE_METHANE_ICE_ITEM_KEY =
            ResourceKey.create(Registries.ITEM, BRITTLE_METHANE_ICE_ID);
    public static final Block BRITTLE_METHANE_ICE = Registry.register(
            BuiltInRegistries.BLOCK,
            BRITTLE_METHANE_ICE_BLOCK_KEY,
            new BrittleMethaneIceBlock(BlockBehaviour.Properties.of()
                    .setId(BRITTLE_METHANE_ICE_BLOCK_KEY)
                    .mapColor(MapColor.ICE)
                    .strength(0.35f, 0.35f)
                    .friction(0.96f)
                    .sound(SoundType.GLASS))
    );
    public static final Item BRITTLE_METHANE_ICE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            BRITTLE_METHANE_ICE_ITEM_KEY,
            new BlockItem(BRITTLE_METHANE_ICE, new Item.Properties()
                    .setId(BRITTLE_METHANE_ICE_ITEM_KEY)
                    .useBlockDescriptionPrefix())
    );

    private SecretFireBlocks() {
    }

    public static void register() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.BUILDING_BLOCKS)
                .register(output -> {
                    output.accept(ANCIENT_ALTAR_ITEM);
                    output.accept(EMBER_METEORITE_ITEM);
                    output.accept(INSCRIBED_TABLET_ITEM);
                    output.accept(FROZEN_BASALT_REGOLITH_ITEM);
                    output.accept(GEOTHERMAL_VEIN_STONE_ITEM);
                    output.accept(FROST_CRUST_ITEM);
                    output.accept(PYRITE_ORE_ITEM);
                    output.accept(THERMONITE_ORE_ITEM);
                    output.accept(FROZEN_METHANE_ITEM);
                    output.accept(BRITTLE_METHANE_ICE_ITEM);
                    output.accept(COSMIC_ICE_ITEM);
                    output.accept(CARBON_CHONDRITE_ITEM);
                    output.accept(HEAVY_CORE_ORE_ITEM);
                    output.accept(BASALT_ALLOY_BRICKS_ITEM);
                    output.accept(CHISELED_CRYO_MONOLITH_ITEM);
                    output.accept(CRYO_CRYSTAL_LAMP_ITEM);
                    output.accept(THERMONITE_BEACON_LAMP_ITEM);
                    output.accept(PLATED_IRIDIUM_PANEL_ITEM);
                    output.accept(CRYO_ICICLE_ITEM);
                    output.accept(SULFUR_DEPOSIT_ITEM);
                    output.accept(FIELD_HEATER_ITEM);
                });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.NATURAL_BLOCKS)
                .register(output -> {
                    output.accept(PYRITE_ORE_ITEM);
                    output.accept(THERMONITE_ORE_ITEM);
                    output.accept(SULFUR_DEPOSIT_ITEM);
                    output.accept(CRYO_ICICLE_ITEM);
                    output.accept(FROZEN_METHANE_ITEM);
                    output.accept(BRITTLE_METHANE_ICE_ITEM);
                    output.accept(COSMIC_ICE_ITEM);
                    output.accept(CARBON_CHONDRITE_ITEM);
                    output.accept(HEAVY_CORE_ORE_ITEM);
                });
    }
}

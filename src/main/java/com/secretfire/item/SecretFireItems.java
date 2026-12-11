package com.secretfire.item;

import com.mojang.serialization.Codec;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.journal.EngineerJournalData;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Registers custom items and data components for The Secret Fire.
 */
public final class SecretFireItems {
    public static final Identifier EMBER_LANTERN_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_lantern");

    public static final ResourceKey<Item> EMBER_LANTERN_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_LANTERN_ID);

    public static final Identifier EMBER_CODEX_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_codex");

    public static final ResourceKey<Item> EMBER_CODEX_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_CODEX_ID);

    public static final Identifier ENGINEER_JOURNAL_ID =
            Identifier.fromNamespaceAndPath("secretfire", "engineer_journal");

    public static final ResourceKey<Item> ENGINEER_JOURNAL_KEY =
            ResourceKey.create(Registries.ITEM, ENGINEER_JOURNAL_ID);

    public static final Identifier RAW_STAR_IRON_ID =
            Identifier.fromNamespaceAndPath("secretfire", "raw_star_iron");

    public static final ResourceKey<Item> RAW_STAR_IRON_KEY =
            ResourceKey.create(Registries.ITEM, RAW_STAR_IRON_ID);

    public static final Identifier STAR_IRON_INGOT_ID =
            Identifier.fromNamespaceAndPath("secretfire", "star_iron_ingot");

    public static final ResourceKey<Item> STAR_IRON_INGOT_KEY =
            ResourceKey.create(Registries.ITEM, STAR_IRON_INGOT_ID);

    public static final Identifier STAR_IRON_SWORD_ID =
            Identifier.fromNamespaceAndPath("secretfire", "star_iron_sword");

    public static final ResourceKey<Item> STAR_IRON_SWORD_KEY =
            ResourceKey.create(Registries.ITEM, STAR_IRON_SWORD_ID);

    public static final Identifier EMBER_COMPASS_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_compass");

    public static final ResourceKey<Item> EMBER_COMPASS_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_COMPASS_ID);

    public static final Identifier CINDER_CREST_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cinder_crest");

    public static final ResourceKey<Item> CINDER_CREST_KEY =
            ResourceKey.create(Registries.ITEM, CINDER_CREST_ID);

    public static final Identifier CINDER_GREATSWORD_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cinder_greatsword");

    public static final ResourceKey<Item> CINDER_GREATSWORD_KEY =
            ResourceKey.create(Registries.ITEM, CINDER_GREATSWORD_ID);

    public static final Identifier EMBER_KNIGHT_SPAWN_EGG_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_knight_spawn_egg");

    public static final ResourceKey<Item> EMBER_KNIGHT_SPAWN_EGG_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_KNIGHT_SPAWN_EGG_ID);

    public static final Identifier IRON_SULFIDE_PLATE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "iron_sulfide_plate");

    public static final ResourceKey<Item> IRON_SULFIDE_PLATE_KEY =
            ResourceKey.create(Registries.ITEM, IRON_SULFIDE_PLATE_ID);

    public static final Identifier IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG_ID =
            Identifier.fromNamespaceAndPath("secretfire", "iron_sulfide_crustacean_spawn_egg");
    public static final ResourceKey<Item> IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG_KEY =
            ResourceKey.create(Registries.ITEM, IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG_ID);

    public static final Identifier SEISMIC_HUNTER_SPAWN_EGG_ID =
            Identifier.fromNamespaceAndPath("secretfire", "seismic_hunter_spawn_egg");
    public static final ResourceKey<Item> SEISMIC_HUNTER_SPAWN_EGG_KEY =
            ResourceKey.create(Registries.ITEM, SEISMIC_HUNTER_SPAWN_EGG_ID);

    public static final Identifier EMBER_TICK_SPAWN_EGG_ID =
            Identifier.fromNamespaceAndPath("secretfire", "ember_tick_spawn_egg");
    public static final ResourceKey<Item> EMBER_TICK_SPAWN_EGG_KEY =
            ResourceKey.create(Registries.ITEM, EMBER_TICK_SPAWN_EGG_ID);

    public static final TagKey<Item> REPAIRS_STAR_IRON =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("secretfire", "repairs_star_iron"));

    public static final ToolMaterial STAR_IRON_TOOL_MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            1850,
            8.5f,
            3.5f,
            18,
            REPAIRS_STAR_IRON
    );

    public static final ToolMaterial CINDER_CORE_TOOL_MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            2200,
            9.5f,
            4.5f,
            22,
            ItemTags.NETHERITE_TOOL_MATERIALS
    );

    public static final DataComponentType<Integer> EMBER_CHARGE = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "ember_charge"),
            DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(0, 100))
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build()
    );

    public static final DataComponentType<Boolean> HAS_LAST_EMBER = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "has_last_ember"),
            DataComponentType.<Boolean>builder()
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL)
                    .build()
    );

    public static final DataComponentType<Boolean> ETERNAL_EMBER = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "eternal_ember"),
            DataComponentType.<Boolean>builder()
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL)
                    .build()
    );

    public static final DataComponentType<Boolean> LANTERN_SHUTTERED = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "lantern_shuttered"),
            DataComponentType.<Boolean>builder()
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL)
                    .build()
    );

    public static final DataComponentType<Boolean> FOUNDRY_TEMPERED = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "foundry_tempered"),
            DataComponentType.<Boolean>builder()
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL)
                    .build()
    );

    public static final DataComponentType<Boolean> THERMAL_ACTIVE = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "thermal_active"),
            DataComponentType.<Boolean>builder()
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL)
                    .build()
    );

    public static final DataComponentType<EngineerJournalData> ENGINEER_JOURNAL_DATA = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath("secretfire", "engineer_journal_data"),
            DataComponentType.<EngineerJournalData>builder()
                    .persistent(EngineerJournalData.CODEC)
                    .networkSynchronized(EngineerJournalData.STREAM_CODEC)
                    .build()
    );

    public static final TagKey<Item> REPAIRS_THERMAL_ARMOR =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("secretfire", "repairs_thermal_armor"));

    public static final ResourceKey<EquipmentAsset> PYRO_SULFIDE_EQUIPMENT_ASSET =
            ResourceKey.create(EquipmentAssets.ROOT_ID, Identifier.fromNamespaceAndPath("secretfire", "pyro_sulfide"));

    public static final ArmorMaterial PYRO_SULFIDE_ARMOR_MATERIAL = new ArmorMaterial(
            34,
            new EnumMap<>(Map.of(
                    ArmorType.BOOTS, 3,
                    ArmorType.LEGGINGS, 6,
                    ArmorType.CHESTPLATE, 8,
                    ArmorType.HELMET, 3,
                    ArmorType.BODY, 10
            )),
            18,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            2.5f,
            0.08f,
            REPAIRS_THERMAL_ARMOR,
            PYRO_SULFIDE_EQUIPMENT_ASSET
    );

    private static ResourceKey<Item> itemKey(String name) {
        return ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("secretfire", name));
    }

    public static final ResourceKey<Item> RAW_PYRITE_KEY = itemKey("raw_pyrite");
    public static final ResourceKey<Item> PYRITE_INGOT_KEY = itemKey("pyrite_ingot");
    public static final ResourceKey<Item> THERMONITE_CRYSTAL_KEY = itemKey("thermonite_crystal");
    public static final ResourceKey<Item> ACOUSTIC_CHITIN_KEY = itemKey("acoustic_chitin");
    public static final ResourceKey<Item> PYROCLASTIC_GLAND_KEY = itemKey("pyroclastic_gland");
    public static final ResourceKey<Item> THERMAL_HELMET_KEY = itemKey("thermal_helmet");
    public static final ResourceKey<Item> THERMAL_CHESTPLATE_KEY = itemKey("thermal_chestplate");
    public static final ResourceKey<Item> THERMAL_LEGGINGS_KEY = itemKey("thermal_leggings");
    public static final ResourceKey<Item> THERMAL_BOOTS_KEY = itemKey("thermal_boots");
    public static final ResourceKey<Item> THERMAL_STABILIZER_KEY = itemKey("thermal_stabilizer");
    public static final ResourceKey<Item> THERMIC_CUTTER_KEY = itemKey("thermic_cutter");
    public static final ResourceKey<Item> TECTONIC_MAUL_KEY = itemKey("tectonic_maul");
    public static final ResourceKey<Item> PRESSURE_CRYSTAL_KEY = itemKey("pressure_crystal");
    public static final ResourceKey<Item> RIFT_SCANNER_KEY = itemKey("rift_scanner");
    public static final ResourceKey<Item> ABYSSAL_CORE_KEY = itemKey("abyssal_core");
    public static final ResourceKey<Item> SINGULARITY_AEGIS_CHESTPLATE_KEY = itemKey("singularity_aegis_chestplate");
    public static final ResourceKey<Item> SINGULARITY_CATALYST_KEY = itemKey("singularity_catalyst");
    public static final ResourceKey<Item> METHANE_SHARD_KEY = itemKey("methane_shard");
    public static final ResourceKey<Item> COSMIC_ICE_SHARD_KEY = itemKey("cosmic_ice_shard");
    public static final ResourceKey<Item> METEORIC_CARBON_KEY = itemKey("meteoric_carbon");
    public static final ResourceKey<Item> IRIDIUM_FRAGMENT_KEY = itemKey("iridium_fragment");
    public static final ResourceKey<Item> KINETIC_BOOTS_KEY = itemKey("kinetic_boots");
    public static final ResourceKey<Item> SEAL_EMBLEM_KEY = itemKey("seal_emblem");
    public static final ResourceKey<Item> COMMANDER_INSIGNIA_KEY = itemKey("commander_insignia");
    public static final ResourceKey<Item> SULFUR_CHUNK_KEY = itemKey("sulfur_chunk");
    public static final ResourceKey<Item> CHEMICAL_HEAT_PACK_KEY = itemKey("chemical_heat_pack");
    public static final ResourceKey<Item> GEOTHERMAL_CORE_KEY = itemKey("geothermal_core");
    public static final ResourceKey<Item> BASALT_BACK_SPAWN_EGG_KEY = itemKey("basalt_back_spawn_egg");
    public static final ResourceKey<Item> FIRST_WATCHMAN_SPAWN_EGG_KEY = itemKey("first_watchman_spawn_egg");
    public static final ResourceKey<Item> SECRET_FIRE_TAB_ICON_KEY = itemKey("secret_fire_tab_icon");

    public static final ResourceKey<EquipmentAsset> KINETIC_THRUSTER_EQUIPMENT_ASSET =
            ResourceKey.create(EquipmentAssets.ROOT_ID, Identifier.fromNamespaceAndPath("secretfire", "kinetic_thruster"));

    public static final ArmorMaterial KINETIC_THRUSTER_ARMOR_MATERIAL = new ArmorMaterial(
            38,
            new EnumMap<>(Map.of(
                    ArmorType.BOOTS, 3,
                    ArmorType.LEGGINGS, 6,
                    ArmorType.CHESTPLATE, 8,
                    ArmorType.HELMET, 3,
                    ArmorType.BODY, 10
            )),
            20,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            2.5f,
            0.10f,
            REPAIRS_THERMAL_ARMOR,
            KINETIC_THRUSTER_EQUIPMENT_ASSET
    );

    public static final ResourceKey<EquipmentAsset> SINGULARITY_AEGIS_EQUIPMENT_ASSET =
            ResourceKey.create(EquipmentAssets.ROOT_ID, Identifier.fromNamespaceAndPath("secretfire", "singularity_aegis"));

    public static final ArmorMaterial SINGULARITY_AEGIS_ARMOR_MATERIAL = new ArmorMaterial(
            44,
            new EnumMap<>(Map.of(
                    ArmorType.BOOTS, 4,
                    ArmorType.LEGGINGS, 7,
                    ArmorType.CHESTPLATE, 9,
                    ArmorType.HELMET, 4,
                    ArmorType.BODY, 12
            )),
            24,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            4.0f,
            0.15f,
            REPAIRS_THERMAL_ARMOR,
            SINGULARITY_AEGIS_EQUIPMENT_ASSET
    );

    public static final ToolMaterial PLANET9_ALLOY_TOOL_MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            1550,
            9.0f,
            4.0f,
            18,
            REPAIRS_THERMAL_ARMOR
    );

    public static final Item EMBER_LANTERN = Registry.register(
            BuiltInRegistries.ITEM,
            EMBER_LANTERN_KEY,
            new EmberLanternItem(new Item.Properties()
                    .setId(EMBER_LANTERN_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.RARE)
                    .component(EMBER_CHARGE, 0))
    );

    public static final Item EMBER_CODEX = Registry.register(
            BuiltInRegistries.ITEM,
            EMBER_CODEX_KEY,
            new EmberCodexItem(new Item.Properties()
                    .setId(EMBER_CODEX_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item ENGINEER_JOURNAL = Registry.register(
            BuiltInRegistries.ITEM,
            ENGINEER_JOURNAL_KEY,
            new EngineerJournalItem(new Item.Properties()
                    .setId(ENGINEER_JOURNAL_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.RARE)
                    .component(ENGINEER_JOURNAL_DATA, EngineerJournalData.EMPTY))
    );

    public static final Item RAW_STAR_IRON = Registry.register(
            BuiltInRegistries.ITEM,
            RAW_STAR_IRON_KEY,
            new RawStarIronItem(new Item.Properties()
                    .setId(RAW_STAR_IRON_KEY)
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item IRON_SULFIDE_PLATE = Registry.register(
            BuiltInRegistries.ITEM,
            IRON_SULFIDE_PLATE_KEY,
            new IronSulfidePlateItem(new Item.Properties()
                    .setId(IRON_SULFIDE_PLATE_KEY)
                    .fireResistant()
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item STAR_IRON_INGOT = Registry.register(
            BuiltInRegistries.ITEM,
            STAR_IRON_INGOT_KEY,
            new StarIronIngotItem(new Item.Properties()
                    .setId(STAR_IRON_INGOT_KEY)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item STAR_IRON_SWORD = Registry.register(
            BuiltInRegistries.ITEM,
            STAR_IRON_SWORD_KEY,
            new StarIronSwordItem(new Item.Properties()
                    .setId(STAR_IRON_SWORD_KEY)
                    .sword(STAR_IRON_TOOL_MATERIAL, 3.0f, -2.35f)
                    .fireResistant()
                    .repairable(STAR_IRON_INGOT)
                    .rarity(Rarity.RARE))
    );

    public static final Item EMBER_COMPASS = Registry.register(
            BuiltInRegistries.ITEM,
            EMBER_COMPASS_KEY,
            new EmberCompassItem(new Item.Properties()
                    .setId(EMBER_COMPASS_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item CINDER_CREST = Registry.register(
            BuiltInRegistries.ITEM,
            CINDER_CREST_KEY,
            new CinderCrestItem(new Item.Properties()
                    .setId(CINDER_CREST_KEY)
                    .stacksTo(16)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item CINDER_GREATSWORD = Registry.register(
            BuiltInRegistries.ITEM,
            CINDER_GREATSWORD_KEY,
            new CinderGreatswordItem(new Item.Properties()
                    .setId(CINDER_GREATSWORD_KEY)
                    .sword(CINDER_CORE_TOOL_MATERIAL, 4.5f, -2.5f)
                    .fireResistant()
                    .repairable(STAR_IRON_INGOT)
                    .rarity(Rarity.EPIC))
    );

    public static final Item EMBER_KNIGHT_SPAWN_EGG = Registry.register(
            BuiltInRegistries.ITEM,
            EMBER_KNIGHT_SPAWN_EGG_KEY,
            new SpawnEggItem(new Item.Properties()
                    .setId(EMBER_KNIGHT_SPAWN_EGG_KEY)
                    .component(
                            DataComponents.ENTITY_DATA,
                            TypedEntityData.of(SecretFireEntities.EMBER_KNIGHT_BOSS, new CompoundTag())
                    ))
    );

    public static final Item IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG = registerSpawnEgg(
            IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG_KEY, SecretFireEntities.IRON_SULFIDE_CRUSTACEAN);

    public static final Item SEISMIC_HUNTER_SPAWN_EGG = registerSpawnEgg(
            SEISMIC_HUNTER_SPAWN_EGG_KEY, SecretFireEntities.SEISMIC_HUNTER);

    public static final Item EMBER_TICK_SPAWN_EGG = registerSpawnEgg(
            EMBER_TICK_SPAWN_EGG_KEY, SecretFireEntities.EMBER_TICK);

    public static final Item RAW_PYRITE = Registry.register(
            BuiltInRegistries.ITEM,
            RAW_PYRITE_KEY,
            new Item(new Item.Properties().setId(RAW_PYRITE_KEY).rarity(Rarity.UNCOMMON))
    );

    public static final Item PYRITE_INGOT = Registry.register(
            BuiltInRegistries.ITEM,
            PYRITE_INGOT_KEY,
            new Item(new Item.Properties().setId(PYRITE_INGOT_KEY).fireResistant().rarity(Rarity.UNCOMMON))
    );

    public static final Item THERMONITE_CRYSTAL = Registry.register(
            BuiltInRegistries.ITEM,
            THERMONITE_CRYSTAL_KEY,
            new Item(new Item.Properties().setId(THERMONITE_CRYSTAL_KEY).fireResistant().rarity(Rarity.RARE))
    );

    public static final Item ACOUSTIC_CHITIN = Registry.register(
            BuiltInRegistries.ITEM,
            ACOUSTIC_CHITIN_KEY,
            new Item(new Item.Properties().setId(ACOUSTIC_CHITIN_KEY).rarity(Rarity.UNCOMMON))
    );

    public static final Item PYROCLASTIC_GLAND = Registry.register(
            BuiltInRegistries.ITEM,
            PYROCLASTIC_GLAND_KEY,
            new Item(new Item.Properties().setId(PYROCLASTIC_GLAND_KEY).fireResistant().rarity(Rarity.UNCOMMON))
    );

    public static final Item THERMAL_HELMET = Registry.register(
            BuiltInRegistries.ITEM,
            THERMAL_HELMET_KEY,
            new DescribedItem(new Item.Properties().setId(THERMAL_HELMET_KEY)
                    .humanoidArmor(PYRO_SULFIDE_ARMOR_MATERIAL, ArmorType.HELMET)
                    .fireResistant().rarity(Rarity.RARE),
                    "tooltip.secretfire.thermal_armor.desc1",
                    "tooltip.secretfire.thermal_armor.desc2")
    );

    public static final Item THERMAL_CHESTPLATE = Registry.register(
            BuiltInRegistries.ITEM,
            THERMAL_CHESTPLATE_KEY,
            new DescribedItem(new Item.Properties().setId(THERMAL_CHESTPLATE_KEY)
                    .humanoidArmor(PYRO_SULFIDE_ARMOR_MATERIAL, ArmorType.CHESTPLATE)
                    .fireResistant().rarity(Rarity.RARE),
                    "tooltip.secretfire.thermal_armor.desc1",
                    "tooltip.secretfire.thermal_armor.desc2")
    );

    public static final Item THERMAL_LEGGINGS = Registry.register(
            BuiltInRegistries.ITEM,
            THERMAL_LEGGINGS_KEY,
            new DescribedItem(new Item.Properties().setId(THERMAL_LEGGINGS_KEY)
                    .humanoidArmor(PYRO_SULFIDE_ARMOR_MATERIAL, ArmorType.LEGGINGS)
                    .fireResistant().rarity(Rarity.RARE),
                    "tooltip.secretfire.thermal_armor.desc1",
                    "tooltip.secretfire.thermal_armor.desc2")
    );

    public static final Item THERMAL_BOOTS = Registry.register(
            BuiltInRegistries.ITEM,
            THERMAL_BOOTS_KEY,
            new DescribedItem(new Item.Properties().setId(THERMAL_BOOTS_KEY)
                    .humanoidArmor(PYRO_SULFIDE_ARMOR_MATERIAL, ArmorType.BOOTS)
                    .fireResistant().rarity(Rarity.RARE),
                    "tooltip.secretfire.thermal_armor.desc1",
                    "tooltip.secretfire.thermal_armor.desc2")
    );

    public static final Item THERMAL_STABILIZER = Registry.register(
            BuiltInRegistries.ITEM,
            THERMAL_STABILIZER_KEY,
            new ThermalStabilizerItem(new Item.Properties().setId(THERMAL_STABILIZER_KEY)
                    .stacksTo(1)
                    .durability(240)
                    .repairable(THERMONITE_CRYSTAL)
                    .fireResistant()
                    .rarity(Rarity.RARE)
                    .component(THERMAL_ACTIVE, false))
    );

    public static final Item THERMIC_CUTTER = Registry.register(
            BuiltInRegistries.ITEM,
            THERMIC_CUTTER_KEY,
            new ThermicCutterItem(new Item.Properties().setId(THERMIC_CUTTER_KEY)
                    .sword(PLANET9_ALLOY_TOOL_MATERIAL, 2.5f, -2.15f)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item TECTONIC_MAUL = Registry.register(
            BuiltInRegistries.ITEM,
            TECTONIC_MAUL_KEY,
            new TectonicMaulItem(new Item.Properties().setId(TECTONIC_MAUL_KEY)
                    .sword(PLANET9_ALLOY_TOOL_MATERIAL, 6.5f, -2.95f)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item PRESSURE_CRYSTAL = Registry.register(
            BuiltInRegistries.ITEM,
            PRESSURE_CRYSTAL_KEY,
            new PressureCrystalItem(new Item.Properties().setId(PRESSURE_CRYSTAL_KEY)
                    .stacksTo(16)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item RIFT_SCANNER = Registry.register(
            BuiltInRegistries.ITEM,
            RIFT_SCANNER_KEY,
            new RiftScannerItem(new Item.Properties().setId(RIFT_SCANNER_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item ABYSSAL_CORE = Registry.register(
            BuiltInRegistries.ITEM,
            ABYSSAL_CORE_KEY,
            new Item(new Item.Properties().setId(ABYSSAL_CORE_KEY)
                    .stacksTo(16)
                    .fireResistant()
                    .rarity(Rarity.EPIC))
    );

    public static final Item SINGULARITY_AEGIS_CHESTPLATE = Registry.register(
            BuiltInRegistries.ITEM,
            SINGULARITY_AEGIS_CHESTPLATE_KEY,
            new DescribedItem(new Item.Properties().setId(SINGULARITY_AEGIS_CHESTPLATE_KEY)
                    .humanoidArmor(SINGULARITY_AEGIS_ARMOR_MATERIAL, ArmorType.CHESTPLATE)
                    .fireResistant()
                    .rarity(Rarity.EPIC),
                    "tooltip.secretfire.singularity_aegis.desc1",
                    "tooltip.secretfire.singularity_aegis.desc2")
    );

    public static final Item SINGULARITY_CATALYST = Registry.register(
            BuiltInRegistries.ITEM,
            SINGULARITY_CATALYST_KEY,
            new SingularityCatalystItem(new Item.Properties().setId(SINGULARITY_CATALYST_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.EPIC))
    );

    public static final Item METHANE_SHARD = Registry.register(
            BuiltInRegistries.ITEM,
            METHANE_SHARD_KEY,
            new Item(new Item.Properties().setId(METHANE_SHARD_KEY)
                    .stacksTo(64)
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item COSMIC_ICE_SHARD = Registry.register(
            BuiltInRegistries.ITEM,
            COSMIC_ICE_SHARD_KEY,
            new Item(new Item.Properties().setId(COSMIC_ICE_SHARD_KEY)
                    .stacksTo(64)
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item METEORIC_CARBON = Registry.register(
            BuiltInRegistries.ITEM,
            METEORIC_CARBON_KEY,
            new Item(new Item.Properties().setId(METEORIC_CARBON_KEY)
                    .stacksTo(64)
                    .rarity(Rarity.COMMON))
    );

    public static final Item IRIDIUM_FRAGMENT = Registry.register(
            BuiltInRegistries.ITEM,
            IRIDIUM_FRAGMENT_KEY,
            new Item(new Item.Properties().setId(IRIDIUM_FRAGMENT_KEY)
                    .stacksTo(64)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item KINETIC_BOOTS = Registry.register(
            BuiltInRegistries.ITEM,
            KINETIC_BOOTS_KEY,
            new KineticBootsItem(new Item.Properties().setId(KINETIC_BOOTS_KEY)
                    .humanoidArmor(KINETIC_THRUSTER_ARMOR_MATERIAL, ArmorType.BOOTS)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item SEAL_EMBLEM = Registry.register(
            BuiltInRegistries.ITEM,
            SEAL_EMBLEM_KEY,
            new SealEmblemItem(new Item.Properties()
                    .setId(SEAL_EMBLEM_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item COMMANDER_INSIGNIA = Registry.register(
            BuiltInRegistries.ITEM,
            COMMANDER_INSIGNIA_KEY,
            new CommanderInsigniaItem(new Item.Properties()
                    .setId(COMMANDER_INSIGNIA_KEY)
                    .stacksTo(1)
                    .fireResistant()
                    .rarity(Rarity.RARE))
    );

    public static final Item SULFUR_CHUNK = Registry.register(
            BuiltInRegistries.ITEM,
            SULFUR_CHUNK_KEY,
            new Item(new Item.Properties()
                    .setId(SULFUR_CHUNK_KEY)
                    .stacksTo(64)
                    .rarity(Rarity.COMMON))
    );

    public static final Item CHEMICAL_HEAT_PACK = Registry.register(
            BuiltInRegistries.ITEM,
            CHEMICAL_HEAT_PACK_KEY,
            new ChemicalHeatPackItem(new Item.Properties()
                    .setId(CHEMICAL_HEAT_PACK_KEY)
                    .stacksTo(16)
                    .rarity(Rarity.UNCOMMON))
    );

    public static final Item GEOTHERMAL_CORE = Registry.register(
            BuiltInRegistries.ITEM,
            GEOTHERMAL_CORE_KEY,
            new Item(new Item.Properties()
                    .setId(GEOTHERMAL_CORE_KEY)
                    .stacksTo(16)
                    .fireResistant()
                    .rarity(Rarity.EPIC))
    );

    public static final Item BASALT_BACK_SPAWN_EGG = registerSpawnEgg(
            BASALT_BACK_SPAWN_EGG_KEY, SecretFireEntities.BASALT_BACK);

    public static final Item FIRST_WATCHMAN_SPAWN_EGG = registerSpawnEgg(
            FIRST_WATCHMAN_SPAWN_EGG_KEY, SecretFireEntities.FIRST_WATCHMAN);

    public static final Item SECRET_FIRE_TAB_ICON = Registry.register(
            BuiltInRegistries.ITEM,
            SECRET_FIRE_TAB_ICON_KEY,
            new Item(new Item.Properties().setId(SECRET_FIRE_TAB_ICON_KEY))
    );

    private static Item registerSpawnEgg(ResourceKey<Item> key, net.minecraft.world.entity.EntityType<?> entityType) {
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new SpawnEggItem(new Item.Properties()
                        .setId(key)
                        .component(DataComponents.ENTITY_DATA, TypedEntityData.of(entityType, new CompoundTag())))
        );
    }

    public static final ResourceKey<CreativeModeTab> SECRET_FIRE_EQUIPMENT_TAB_KEY = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath("secretfire", "equipment_tab")
    );

    public static final ResourceKey<CreativeModeTab> SECRET_FIRE_WORLD_TAB_KEY = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath("secretfire", "world_tab")
    );

    // Sekme 1 - Gizli Ateş: Ekipman & Teknoloji (9 + 9 + 6 = 24 eşya, kaydırmasız 9'lu satır hizası)
    public static final CreativeModeTab SECRET_FIRE_EQUIPMENT_TAB = Registry.register(
            BuiltInRegistries.CREATIVE_MODE_TAB,
            SECRET_FIRE_EQUIPMENT_TAB_KEY,
            FabricCreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.secretfire.equipment"))
                    .icon(() -> new ItemStack(SECRET_FIRE_TAB_ICON))
                    .displayItems((params, output) -> {
                        // Row 1 - Guides, exploration and field heat tools
                        output.accept(EMBER_CODEX);
                        output.accept(ENGINEER_JOURNAL);
                        ItemStack litLantern = new ItemStack(EMBER_LANTERN);
                        litLantern.set(EMBER_CHARGE, EmberLanternItem.MAX_CHARGE);
                        litLantern.set(DataComponents.CUSTOM_MODEL_DATA,
                                new CustomModelData(List.of((float) EmberLanternItem.MAX_CHARGE), List.of(), List.of(), List.of()));
                        output.accept(litLantern);
                        output.accept(EMBER_COMPASS);
                        output.accept(RIFT_SCANNER);
                        output.accept(THERMAL_STABILIZER);
                        output.accept(CHEMICAL_HEAT_PACK);
                        output.accept(SecretFireBlocks.FIELD_HEATER_ITEM);
                        output.accept(THERMIC_CUTTER);

                        // Row 2 - Weapons followed by the complete armor set (never split across rows)
                        output.accept(STAR_IRON_SWORD);
                        output.accept(TECTONIC_MAUL);
                        output.accept(CINDER_GREATSWORD);
                        output.accept(THERMAL_HELMET);
                        output.accept(THERMAL_CHESTPLATE);
                        output.accept(THERMAL_LEGGINGS);
                        output.accept(THERMAL_BOOTS);
                        output.accept(KINETIC_BOOTS);
                        output.accept(SINGULARITY_AEGIS_CHESTPLATE);
                    })
                    .build()
    );

    // Sekme 2 - Gizli Ateş: Dünya, Maden & Canlılar (4 tam 9'lu satır + alt satırda 7 Çağırma Yumurtası)
    public static final CreativeModeTab SECRET_FIRE_WORLD_TAB = Registry.register(
            BuiltInRegistries.CREATIVE_MODE_TAB,
            SECRET_FIRE_WORLD_TAB_KEY,
            FabricCreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.secretfire.world"))
                    .icon(() -> new ItemStack(THERMONITE_CRYSTAL))
                    .displayItems((params, output) -> {
                        // Satır 1 (9 slot): Doğal Gezegen Cevherleri & Yüzey Tortuları
                        output.accept(SecretFireBlocks.PYRITE_ORE_ITEM);
                        output.accept(SecretFireBlocks.EMBER_METEORITE_ITEM);
                        output.accept(SecretFireBlocks.THERMONITE_ORE_ITEM);
                        output.accept(SecretFireBlocks.HEAVY_CORE_ORE_ITEM);
                        output.accept(SecretFireBlocks.SULFUR_DEPOSIT_ITEM);
                        output.accept(SecretFireBlocks.CARBON_CHONDRITE_ITEM);
                        output.accept(SecretFireBlocks.FROZEN_METHANE_ITEM);
                        output.accept(SecretFireBlocks.COSMIC_ICE_ITEM);
                        output.accept(SecretFireBlocks.CRYO_ICICLE_ITEM);

                        // Row 2 - Terrain, structure blocks, lamps and the altar
                        output.accept(SecretFireBlocks.GEOTHERMAL_VEIN_STONE_ITEM);
                        output.accept(SecretFireBlocks.FROZEN_BASALT_REGOLITH_ITEM);
                        output.accept(SecretFireBlocks.FROST_CRUST_ITEM);
                        output.accept(SecretFireBlocks.BASALT_ALLOY_BRICKS_ITEM);
                        output.accept(SecretFireBlocks.CHISELED_CRYO_MONOLITH_ITEM);
                        output.accept(SecretFireBlocks.PLATED_IRIDIUM_PANEL_ITEM);
                        output.accept(SecretFireBlocks.CRYO_CRYSTAL_LAMP_ITEM);
                        output.accept(SecretFireBlocks.THERMONITE_BEACON_LAMP_ITEM);
                        output.accept(SecretFireBlocks.ANCIENT_ALTAR_ITEM);

                        // Satır 3 (9 slot): Ham Metaller, Külçeler & Enerji Kristalleri
                        output.accept(RAW_PYRITE);
                        output.accept(PYRITE_INGOT);
                        output.accept(RAW_STAR_IRON);
                        output.accept(STAR_IRON_INGOT);
                        output.accept(THERMONITE_CRYSTAL);
                        output.accept(IRIDIUM_FRAGMENT);
                        output.accept(SULFUR_CHUNK);
                        output.accept(METEORIC_CARBON);
                        output.accept(PRESSURE_CRYSTAL);

                        // Row 4 - Parts, creature loot and boss relics
                        output.accept(METHANE_SHARD);
                        output.accept(COSMIC_ICE_SHARD);
                        output.accept(IRON_SULFIDE_PLATE);
                        output.accept(ACOUSTIC_CHITIN);
                        output.accept(PYROCLASTIC_GLAND);
                        output.accept(SEAL_EMBLEM);
                        output.accept(COMMANDER_INSIGNIA);
                        output.accept(CINDER_CREST);
                        output.accept(SINGULARITY_CATALYST);

                        // Row 5 - Cores, the inscribed tablet and every spawn egg
                        output.accept(ABYSSAL_CORE);
                        output.accept(GEOTHERMAL_CORE);
                        output.accept(SecretFireBlocks.INSCRIBED_TABLET_ITEM);
                        output.accept(IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG);
                        output.accept(SEISMIC_HUNTER_SPAWN_EGG);
                        output.accept(EMBER_TICK_SPAWN_EGG);
                        output.accept(BASALT_BACK_SPAWN_EGG);
                        output.accept(FIRST_WATCHMAN_SPAWN_EGG);
                        output.accept(EMBER_KNIGHT_SPAWN_EGG);
                    })
                    .build()
    );

    private static final class DescribedItem extends Item {
        private final String[] tooltipKeys;

        private DescribedItem(Properties properties, String... tooltipKeys) {
            super(properties);
            this.tooltipKeys = tooltipKeys;
        }

        @Override
        public void appendHoverText(
                ItemStack stack,
                TooltipContext context,
                TooltipDisplay tooltipDisplay,
                Consumer<Component> tooltipAdder,
                TooltipFlag flag
        ) {
            for (String key : tooltipKeys) {
                tooltipAdder.accept(Component.translatable(key).withStyle(s -> s.withColor(0xD8CCB6)));
            }
        }
    }

    private SecretFireItems() {
    }

    public static void register() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES)
                .register(output -> {
                    ItemStack litLantern = new ItemStack(EMBER_LANTERN);
                    litLantern.set(EMBER_CHARGE, EmberLanternItem.MAX_CHARGE);
                    litLantern.set(DataComponents.CUSTOM_MODEL_DATA,
                            new CustomModelData(List.of((float) EmberLanternItem.MAX_CHARGE), List.of(), List.of(), List.of()));
                    output.accept(litLantern);
                    output.accept(EMBER_COMPASS);
                    output.accept(EMBER_CODEX);
                    output.accept(ENGINEER_JOURNAL);
                    output.accept(CINDER_CREST);
                    output.accept(THERMAL_STABILIZER);
                    output.accept(RIFT_SCANNER);
                    output.accept(SINGULARITY_CATALYST);
                    output.accept(CHEMICAL_HEAT_PACK);
                    output.accept(SecretFireBlocks.FIELD_HEATER_ITEM);
                });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT)
                .register(output -> {
                    output.accept(STAR_IRON_SWORD);
                    output.accept(CINDER_GREATSWORD);
                    output.accept(THERMIC_CUTTER);
                    output.accept(TECTONIC_MAUL);
                    output.accept(PRESSURE_CRYSTAL);
                    output.accept(THERMAL_HELMET);
                    output.accept(THERMAL_CHESTPLATE);
                    output.accept(THERMAL_LEGGINGS);
                    output.accept(THERMAL_BOOTS);
                    output.accept(KINETIC_BOOTS);
                    output.accept(SINGULARITY_AEGIS_CHESTPLATE);
                });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.INGREDIENTS)
                .register(output -> {
                    output.accept(RAW_STAR_IRON);
                    output.accept(IRON_SULFIDE_PLATE);
                    output.accept(STAR_IRON_INGOT);
                    output.accept(RAW_PYRITE);
                    output.accept(PYRITE_INGOT);
                    output.accept(THERMONITE_CRYSTAL);
                    output.accept(SULFUR_CHUNK);
                    output.accept(ACOUSTIC_CHITIN);
                    output.accept(PYROCLASTIC_GLAND);
                    output.accept(ABYSSAL_CORE);
                    output.accept(SEAL_EMBLEM);
                    output.accept(COMMANDER_INSIGNIA);
                    output.accept(METHANE_SHARD);
                    output.accept(COSMIC_ICE_SHARD);
                    output.accept(METEORIC_CARBON);
                    output.accept(IRIDIUM_FRAGMENT);
                    output.accept(GEOTHERMAL_CORE);
                });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
                .register(output -> {
                    output.accept(IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG);
                    output.accept(SEISMIC_HUNTER_SPAWN_EGG);
                    output.accept(EMBER_TICK_SPAWN_EGG);
                    output.accept(BASALT_BACK_SPAWN_EGG);
                    output.accept(FIRST_WATCHMAN_SPAWN_EGG);
                    output.accept(EMBER_KNIGHT_SPAWN_EGG);
                });
    }
}

package com.secretfire.compat.jade;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.compat.SecretFireCompatTooltips;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Optional Jade integration plugin (active only when Jade is installed).
 */
@WailaPlugin
public final class SecretFireJadePlugin implements IWailaPlugin {

    private static final IServerDataProvider<EntityAccessor> ENTITY_DATA_PROVIDER =
            new IServerDataProvider<>() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_ENTITY_DATA_ID;
                }

                @Override
                public void appendServerData(CompoundTag tag, EntityAccessor accessor) {
                    SecretFireCompatTooltips.writeEntityData(tag, accessor.getEntity());
                }
            };

    private static final IServerDataProvider<BlockAccessor> ALTAR_DATA_PROVIDER =
            new IServerDataProvider<>() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_ALTAR_DATA_ID;
                }

                @Override
                public void appendServerData(CompoundTag tag, BlockAccessor accessor) {
                    SecretFireCompatTooltips.writeAltarData(tag, accessor.getBlockEntity());
                }
            };

    private static final IServerDataProvider<BlockAccessor> TABLET_DATA_PROVIDER =
            new IServerDataProvider<>() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_TABLET_DATA_ID;
                }

                @Override
                public void appendServerData(CompoundTag tag, BlockAccessor accessor) {
                    SecretFireCompatTooltips.writeTabletData(tag, accessor.getBlockState());
                }
            };

    private static final IEntityComponentProvider ENTITY_TOOLTIP_PROVIDER =
            new IEntityComponentProvider() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_ENTITY_DATA_ID;
                }

                @Override
                public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
                    SecretFireCompatTooltips.appendEntityTooltip(
                            accessor.getEntity(),
                            accessor.getServerData(),
                            tooltip::add
                    );
                }
            };

    private static final IBlockComponentProvider ALTAR_TOOLTIP_PROVIDER =
            new IBlockComponentProvider() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_ALTAR_DATA_ID;
                }

                @Override
                public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
                    SecretFireCompatTooltips.appendAltarTooltip(
                            accessor.getBlockState(),
                            accessor.getBlockEntity(),
                            accessor.getServerData(),
                            tooltip::add
                    );
                }
            };

    private static final IBlockComponentProvider HEATER_TOOLTIP_PROVIDER =
            new IBlockComponentProvider() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_HEATER_DATA_ID;
                }

                @Override
                public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
                    SecretFireCompatTooltips.appendFieldHeaterTooltip(accessor.getBlockState(), tooltip::add);
                }
            };

    private static final IBlockComponentProvider TABLET_TOOLTIP_PROVIDER =            new IBlockComponentProvider() {
                @Override
                public Identifier getUid() {
                    return SecretFireCompatTooltips.HUD_TABLET_DATA_ID;
                }

                @Override
                public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
                    SecretFireCompatTooltips.appendTabletTooltip(
                            accessor.getBlockState(),
                            accessor.getServerData(),
                            tooltip::add
                    );
                }
            };

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerEntityDataProvider(ENTITY_DATA_PROVIDER, IronSulfideCrustaceanEntity.class);
        registration.registerEntityDataProvider(ENTITY_DATA_PROVIDER, com.secretfire.entity.EmberTickEntity.class);
        registration.registerEntityDataProvider(ENTITY_DATA_PROVIDER, com.secretfire.entity.BasaltBackEntity.class);
        registration.registerEntityDataProvider(ENTITY_DATA_PROVIDER, com.secretfire.entity.SeismicHunterEntity.class);
        registration.registerEntityDataProvider(ENTITY_DATA_PROVIDER, com.secretfire.entity.EmberKnightBossEntity.class);
        registration.registerBlockDataProvider(ALTAR_DATA_PROVIDER, AncientAltarBlockEntity.class);
        registration.registerBlockDataProvider(TABLET_DATA_PROVIDER, InscribedTabletBlock.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerEntityComponent(ENTITY_TOOLTIP_PROVIDER, IronSulfideCrustaceanEntity.class);
        registration.registerEntityComponent(ENTITY_TOOLTIP_PROVIDER, com.secretfire.entity.EmberTickEntity.class);
        registration.registerEntityComponent(ENTITY_TOOLTIP_PROVIDER, com.secretfire.entity.BasaltBackEntity.class);
        registration.registerEntityComponent(ENTITY_TOOLTIP_PROVIDER, com.secretfire.entity.SeismicHunterEntity.class);
        registration.registerEntityComponent(ENTITY_TOOLTIP_PROVIDER, com.secretfire.entity.EmberKnightBossEntity.class);
        registration.registerBlockComponent(ALTAR_TOOLTIP_PROVIDER, AncientAltarBlock.class);
        registration.registerBlockComponent(HEATER_TOOLTIP_PROVIDER, FieldHeaterBlock.class);
        registration.registerBlockComponent(TABLET_TOOLTIP_PROVIDER, InscribedTabletBlock.class);
    }
}

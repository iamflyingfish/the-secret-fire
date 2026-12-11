package com.secretfire.compat.wthit;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.compat.SecretFireCompatTooltips;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import mcp.mobius.waila.api.IBlockAccessor;
import mcp.mobius.waila.api.IBlockComponentProvider;
import mcp.mobius.waila.api.IClientRegistrar;
import mcp.mobius.waila.api.IEntityAccessor;
import mcp.mobius.waila.api.IEntityComponentProvider;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.IWailaClientPlugin;

/**
 * Optional WTHIT client tooltip plugin (active only when WTHIT is installed).
 */
public final class SecretFireWthitClientPlugin implements IWailaClientPlugin {

    private static final IEntityComponentProvider ENTITY_TOOLTIP = new IEntityComponentProvider() {
        @Override
        public void appendBody(ITooltip tooltip, IEntityAccessor accessor, IPluginConfig config) {
            SecretFireCompatTooltips.appendEntityTooltip(
                    accessor.getEntity(),
                    accessor.getData().raw(),
                    tooltip::addLine
            );
        }
    };

    private static final IBlockComponentProvider ALTAR_TOOLTIP = new IBlockComponentProvider() {
        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            SecretFireCompatTooltips.appendAltarTooltip(
                    accessor.getBlockState(),
                    accessor.getBlockEntity(),
                    accessor.getData().raw(),
                    tooltip::addLine
            );
        }
    };

    private static final IBlockComponentProvider HEATER_TOOLTIP = new IBlockComponentProvider() {
        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            SecretFireCompatTooltips.appendFieldHeaterTooltip(accessor.getBlockState(), tooltip::addLine);
        }
    };

    private static final IBlockComponentProvider TABLET_TOOLTIP = new IBlockComponentProvider() {
        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            SecretFireCompatTooltips.appendTabletTooltip(
                    accessor.getBlockState(),
                    accessor.getData().raw(),
                    tooltip::addLine
            );
        }
    };

    private static final java.util.concurrent.atomic.AtomicBoolean REGISTERED = new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public void register(IClientRegistrar registrar) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return; // loaded through both plugin manifests
        }
        registrar.body(ENTITY_TOOLTIP, IronSulfideCrustaceanEntity.class);
        registrar.body(ENTITY_TOOLTIP, com.secretfire.entity.EmberTickEntity.class);
        registrar.body(ENTITY_TOOLTIP, com.secretfire.entity.BasaltBackEntity.class);
        registrar.body(ENTITY_TOOLTIP, com.secretfire.entity.SeismicHunterEntity.class);
        registrar.body(ENTITY_TOOLTIP, com.secretfire.entity.EmberKnightBossEntity.class);
        registrar.body(ALTAR_TOOLTIP, AncientAltarBlock.class);
        registrar.body(HEATER_TOOLTIP, FieldHeaterBlock.class);
        registrar.body(TABLET_TOOLTIP, InscribedTabletBlock.class);
    }
}

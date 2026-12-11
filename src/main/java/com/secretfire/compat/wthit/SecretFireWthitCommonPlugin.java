package com.secretfire.compat.wthit;

import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.compat.SecretFireCompatTooltips;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import mcp.mobius.waila.api.ICommonRegistrar;
import mcp.mobius.waila.api.IDataProvider;
import mcp.mobius.waila.api.IDataWriter;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.IServerAccessor;
import mcp.mobius.waila.api.IWailaCommonPlugin;
import net.minecraft.world.entity.Entity;

/**
 * Optional WTHIT common data plugin (active only when WTHIT is installed).
 */
public final class SecretFireWthitCommonPlugin implements IWailaCommonPlugin {

    private static final IDataProvider<Entity> ENTITY_DATA_PROVIDER =
            (IDataWriter data, IServerAccessor<Entity> accessor, IPluginConfig config) ->
                    SecretFireCompatTooltips.writeEntityData(data.raw(), accessor.getTarget());

    private static final IDataProvider<AncientAltarBlockEntity> ALTAR_DATA_PROVIDER =
            (IDataWriter data, IServerAccessor<AncientAltarBlockEntity> accessor, IPluginConfig config) ->
                    SecretFireCompatTooltips.writeAltarData(data.raw(), accessor.getTarget());

    /** Both waila_plugins.json and wthit_plugins.json point here; register once or every line doubles. */
    private static final java.util.concurrent.atomic.AtomicBoolean REGISTERED = new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public void register(ICommonRegistrar registrar) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        registrar.entityData(ENTITY_DATA_PROVIDER, IronSulfideCrustaceanEntity.class);
        // writeEntityData already supports these four; they were simply never registered.
        registrar.entityData(ENTITY_DATA_PROVIDER, com.secretfire.entity.EmberTickEntity.class);
        registrar.entityData(ENTITY_DATA_PROVIDER, com.secretfire.entity.BasaltBackEntity.class);
        registrar.entityData(ENTITY_DATA_PROVIDER, com.secretfire.entity.SeismicHunterEntity.class);
        registrar.entityData(ENTITY_DATA_PROVIDER, com.secretfire.entity.EmberKnightBossEntity.class);
        registrar.blockData(ALTAR_DATA_PROVIDER, AncientAltarBlockEntity.class);
    }
}

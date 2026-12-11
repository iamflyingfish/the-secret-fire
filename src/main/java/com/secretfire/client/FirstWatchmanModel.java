package com.secretfire.client;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.GeoRenderState;
import com.secretfire.entity.FirstWatchmanEntity;
import net.minecraft.resources.Identifier;

/**
 * Dedicated GeckoLib 5.5.7 model for Eski Nobetci ({@link FirstWatchmanEntity}):
 * - Uses the asymmetric blacksmith-guardian geometry {@code secretfire:first_watchman}
 *   (hunched silhouette, enlarged right arm & pauldron, frozen left shoulder chains,
 *   knee/elbow riveted lock pistons, blinded riveted welding visor with icicles,
 *   vertical iron-barred smelting furnace chest grate around the inner "Son Kor" heart,
 *   wrist-chained notched blacksmith cleaver, 3 dorsal iridium energy tether sockets,
 *   and removable dorsal frost/stone crust slabs).
 * - Switches texture from cold rusted iron ({@code first_watchman.png}) to the carved basalt
 *   and frozen iron monument texture ({@code first_watchman_petrified.png}) when petrified.
 */
public final class FirstWatchmanModel extends ObsidianColossusGeoModel<FirstWatchmanEntity> {
    private static final Identifier WATCHMAN_MODEL_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "first_watchman");
    private static final Identifier WATCHMAN_TEXTURE_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/first_watchman.png");
    private static final Identifier WATCHMAN_PETRIFIED_TEXTURE_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/first_watchman_petrified.png");

    public static final DataTicket<Integer> BROKEN_TETHERS =
            DataTicket.create("secretfire_watchman_broken_tethers", Integer.class);

    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return WATCHMAN_MODEL_RESOURCE;
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        boolean petrified = renderState.getOrDefaultGeckolibData(PETRIFIED, false);
        return petrified ? WATCHMAN_PETRIFIED_TEXTURE_RESOURCE : WATCHMAN_TEXTURE_RESOURCE;
    }

    @Override
    public void addAdditionalStateData(FirstWatchmanEntity animatable, Object relatedObject, GeoRenderState renderState) {
        super.addAdditionalStateData(animatable, relatedObject, renderState);
        renderState.addGeckolibData(BROKEN_TETHERS, animatable.getBrokenPillarTethers());
    }
}

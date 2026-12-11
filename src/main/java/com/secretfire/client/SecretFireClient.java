package com.secretfire.client;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.client.particle.AshFlakeParticle;
import com.secretfire.client.particle.SecretFireGlowParticle;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.network.AcousticWavePayload;
import com.secretfire.network.AltarRekindlePayload;
import com.secretfire.network.AscensionStatePayload;
import com.secretfire.network.BossCombatFxPayload;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.network.CloseEngineerJournalPayload;
import com.secretfire.network.CommunionReplyPayload;
import com.secretfire.network.CosmicAuroraPayload;
import com.secretfire.network.EmberCompassTargetPayload;
import com.secretfire.network.EngineerJournalReplyPayload;
import com.secretfire.network.FireSyncPayload;
import com.secretfire.network.LocalStormPayload;
import com.secretfire.network.MeteorImpactPayload;
import com.secretfire.network.MeteorStrikePayload;
import com.secretfire.network.OpeningMeteorPayload;
import com.secretfire.network.OpenCommunionPayload;
import com.secretfire.network.OpenCodexPayload;
import com.secretfire.network.OpenEngineerJournalPayload;
import com.secretfire.network.OpenFocusTributePayload;
import com.secretfire.network.OrbitalTransitPayload;
import com.secretfire.network.QuestProgressSyncPayload;
import com.secretfire.network.SeekerPulsePayload;
import com.secretfire.network.ShieldImpactPayload;
import com.secretfire.network.ShieldStatePayload;
import com.secretfire.network.SilenceEclipsePayload;
import com.secretfire.network.SparkShowerStatePayload;
import com.secretfire.network.StartCosmicVisionPayload;
import com.secretfire.network.TranceSoundPayload;
import com.secretfire.network.TranceStatePayload;
import com.secretfire.network.TrialVisualPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class SecretFireClient implements ClientModInitializer {
    private static final List<SecretFireSoundInstance> ACTIVE_TRANCE_SOUNDS = new ArrayList<>();
    private static final KeyMapping.Category SECRETFIRE_KEY_CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("secretfire", "general")
    );
    private static KeyMapping toggleQuestHudKey;
    private static KeyMapping openConfigKey;
    private static KeyMapping voxelMorphKey;
    private static int prewarmIdleTicks = 0;
    private static boolean whisperFontWarmed = false;
    private static boolean prewarmCompleted = false;
    private static ResourceKey<Level> lastClientDimension = null;
    /** Identity of the last client level: a new world in the same dimension (server switch) is a new session. */
    private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientLevel> lastClientLevel =
            new java.lang.ref.WeakReference<>(null);
    /** The out-of-world reset ran once already; it used to repeat 20 times a second on the title screen. */
    private static boolean sessionResetDone = true;
    private static long lastEndMainGameTime = 0L;
    private static float lastEndMainPartialTicks = 0.0f;

    @Override
    public void onInitializeClient() {
        TectonicDebrisManager.registerIrisMapping();
        CosmicTextures.preloadAsync();
        QuestTrackerState.ensureConfigLoaded();
        toggleQuestHudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.secretfire.toggle_quest_hud",
                InputConstants.KEY_H,
                SECRETFIRE_KEY_CATEGORY
        ));
        openConfigKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.secretfire.open_config",
                InputConstants.UNKNOWN.getValue(),
                SECRETFIRE_KEY_CATEGORY
        ));
        voxelMorphKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.secretfire.voxel_morph",
                InputConstants.UNKNOWN.getValue(),
                SECRETFIRE_KEY_CATEGORY
        ));
        ParticleProviderRegistry.getInstance().register(
                SecretFireParticles.GLOW_ORB,
                sprites -> new SecretFireGlowParticle.Provider(sprites, false)
        );
        ParticleProviderRegistry.getInstance().register(
                SecretFireParticles.STAR_SPARK,
                sprites -> new SecretFireGlowParticle.Provider(sprites, true)
        );
        ParticleProviderRegistry.getInstance().register(
                SecretFireParticles.ASH_FLAKE,
                AshFlakeParticle.Provider::new
        );
        BlockEntityRendererRegistry.register(
                SecretFireBlocks.EMBER_LANTERN_BLOCK_ENTITY,
                EmberLanternBlockEntityRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.EMBER_KNIGHT_BOSS,
                EmberKnightBossRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.BASALT_BACK,
                BasaltBackRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.FIRST_WATCHMAN,
                FirstWatchmanRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.IRON_SULFIDE_CRUSTACEAN,
                IronSulfideCrustaceanRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.SEISMIC_HUNTER,
                SeismicHunterRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.EMBER_TICK,
                EmberTickRenderer::new
        );
        EntityRendererRegistry.register(
                SecretFireEntities.PRESSURE_CRYSTAL_PROJECTILE,
                net.minecraft.client.renderer.entity.ThrownItemRenderer::new
        );

        HudElementRegistry.attachElementBefore(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("secretfire", "cosmic_trance_overlay"),
                CosmicHudOverlay::render
        );
        HudElementRegistry.attachElementBefore(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("secretfire", "voxel_swarm_overlay"),
                VoxelSwarmHudOverlay::render
        );

        /*? if < 26.2 {*/
        /*LevelRenderEvents.START_MAIN.register(SecretFireSpaceDomeRenderer::onBeforeRenderPass);
        *//*?}*/
        /*? if >= 26.3 {*/
        LevelRenderEvents.BEFORE_RENDER_PASS.register(SecretFireSpaceDomeRenderer::onBeforeRenderPass);
        /*?} else {*/
        /*LevelRenderEvents.START_MAIN.register(context -> {
            lastEndMainGameTime = context.levelState().gameTime;
            lastEndMainPartialTicks = GfxBridge.partialTicks(context);
            if (IrisCompat.isShaderPackInUse()
                    && !ClientCosmicVisionState.shouldHideWorld()
                    && !ClientOrbitalTransitState.shouldHideWorld()) {
                onIrisPrepareTranslucents(context.levelState().cameraRenderState);
            }
        });
        LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(context -> {
            if (IrisCompat.isShaderPackInUse()
                    && !ClientCosmicVisionState.shouldHideWorld()
                    && !ClientOrbitalTransitState.shouldHideWorld()) {
                onIrisAfterTranslucentFeatures(null, context.levelState().cameraRenderState);
            }
        });
        *//*?}*/
        /*? if >= 26.2 {*/
        LevelRenderEvents.END_MAIN.register(context -> {
            lastEndMainGameTime = context.levelState().gameTime;
            lastEndMainPartialTicks = GfxBridge.partialTicks(context);
            CombatFeelManager.onRenderFrame();
            RenderTarget mainTarget = GfxBridge.mainRenderTarget(context);
            CameraRenderState cameraState = context.levelState().cameraRenderState;
            var camPos = cameraState.pos;
            var baseViewRot = cameraState.viewRotationMatrix;
            long gameTime = context.levelState().gameTime;
            float partialTicks = GfxBridge.partialTicks(context);

            if (IrisCompat.isShaderPackInUse()) {
                if (!ClientCosmicVisionState.isActive()) {
                    EmberShieldRenderer.enforceLocalScreenAndItemStop(Minecraft.getInstance());
                    boolean debris = TectonicDebrisManager.prepareEndMain(mainTarget, camPos, baseViewRot);
                    boolean shock = ClientShockwaveBlockRenderer.prepareEndMain(mainTarget, camPos, baseViewRot);
                    boolean swarm = VoxelSwarmWorldRenderer.prepareEndMain(mainTarget, camPos, baseViewRot);
                    if (debris || shock || swarm) {
                        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                                () -> "SecretFire Iris EndMain Batch",
                                mainTarget,
                                true
                        )) {
                            if (pass != null) {
                                if (debris) TectonicDebrisManager.drawEndMain(pass);
                                if (shock) ClientShockwaveBlockRenderer.drawEndMain(pass);
                                if (swarm) VoxelSwarmWorldRenderer.drawEndMain(pass);
                            }
                        }
                    }
                }
                return;
            }
            if (ClientCosmicVisionState.isActive()) {
                CosmicVisionRenderer.onEndMain(context);
                return;
            }

            boolean sparks = SparkShowerRenderer.prepareEndMain(mainTarget, baseViewRot);
            boolean meteor = OpeningMeteorRenderer.prepareEndMain(mainTarget, cameraState);
            boolean visuals = SecretFireWorldVisuals.prepareEndMain(mainTarget, cameraState);
            if (sparks || meteor || visuals) {
                try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                        () -> "SecretFire Sky & World Visuals Batch",
                        mainTarget,
                        true
                )) {
                    if (pass != null) {
                        if (sparks) SparkShowerRenderer.drawEndMain(pass);
                        if (meteor) OpeningMeteorRenderer.drawEndMain(pass);
                        if (visuals) SecretFireWorldVisuals.drawEndMain(pass);
                    }
                }
            }

            SecretFireSpaceDomeRenderer.onEndMain(context);

            EmberShieldRenderer.enforceLocalScreenAndItemStop(Minecraft.getInstance());
            boolean core = SecretFireCoreRenderer.prepareEndMain(mainTarget, camPos, baseViewRot, gameTime, partialTicks);
            boolean altar = AltarTraceRenderer.prepareEndMain(mainTarget, camPos, baseViewRot);
            boolean debris = TectonicDebrisManager.prepareEndMain(mainTarget, camPos, baseViewRot);
            boolean shock = ClientShockwaveBlockRenderer.prepareEndMain(mainTarget, camPos, baseViewRot);
            boolean trail = BossWeaponTrailRenderer.prepareEndMain(mainTarget, camPos, baseViewRot, gameTime, partialTicks);
            boolean tether = BossHearthTetherRenderer.prepareEndMain(mainTarget, camPos, baseViewRot, gameTime, partialTicks);
            boolean shield = EmberShieldRenderer.prepareEndMain(Minecraft.getInstance(), mainTarget, camPos, baseViewRot, gameTime, partialTicks);
            boolean swarm = VoxelSwarmWorldRenderer.prepareEndMain(mainTarget, camPos, baseViewRot);
            if (core || altar || debris || shock || trail || tether || shield || swarm) {
                try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                        () -> "SecretFire World & Combat FX Batch",
                        mainTarget,
                        true
                )) {
                    if (pass != null) {
                        if (core) SecretFireCoreRenderer.drawEndMain(pass);
                        if (altar) AltarTraceRenderer.drawEndMain(pass);
                        if (debris) TectonicDebrisManager.drawEndMain(pass);
                        if (shock) ClientShockwaveBlockRenderer.drawEndMain(pass);
                        if (trail) BossWeaponTrailRenderer.drawEndMain(pass);
                        if (tether) BossHearthTetherRenderer.drawEndMain(pass);
                        if (shield) EmberShieldRenderer.drawEndMain(pass);
                        if (swarm) VoxelSwarmWorldRenderer.drawEndMain(pass);
                    }
                }
            }

            OrbitalTransitRenderer.onEndMain(context);
        });
        /*?} else {*/
        /*LevelRenderEvents.END_MAIN.register(context -> {
            lastEndMainGameTime = context.levelState().gameTime;
            lastEndMainPartialTicks = GfxBridge.partialTicks(context);
            CombatFeelManager.onRenderFrame();
            if (IrisCompat.isShaderPackInUse()) {
                if (!ClientCosmicVisionState.isActive()) {
                    TectonicDebrisManager.onEndMain(context);
                    ClientShockwaveBlockRenderer.onEndMain(context);
                    EmberShieldRenderer.onEndMain(context);
                    VoxelSwarmWorldRenderer.onEndMain(context);
                }
                return;
            }
            if (ClientCosmicVisionState.isActive()) {
                CosmicVisionRenderer.onEndMain(context);
                return;
            }
            SparkShowerRenderer.onEndMain(context);
            OpeningMeteorRenderer.onEndMain(context);
            SecretFireWorldVisuals.onEndMain(context);
            SecretFireSpaceDomeRenderer.onEndMain(context);
            SecretFireCoreRenderer.onEndMain(context);
            AltarTraceRenderer.onEndMain(context);
            TectonicDebrisManager.onEndMain(context);
            ClientShockwaveBlockRenderer.onEndMain(context);
            BossWeaponTrailRenderer.onEndMain(context);
            BossHearthTetherRenderer.onEndMain(context);
            EmberShieldRenderer.onEndMain(context);
            VoxelSwarmWorldRenderer.onEndMain(context);
            OrbitalTransitRenderer.onEndMain(context);
        });*/
        /*?}*/

        com.secretfire.block.entity.AncientAltarBlockEntity.registerClientHooks(
                ClientAltarTracker::register,
                ClientAltarTracker::unregister,
                ClientDeadEarthState::isMainHearthRekindled
        );

        ClientPlayNetworking.registerGlobalReceiver(TranceStatePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ClientTranceState.begin(payload.durationTicks());
                    if (payload.durationTicks() != 0) {
                        SecretFireSoundManager.ensureResonanceLoopPlaying(context.client().getSoundManager());
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(AscensionStatePayload.TYPE, (payload, context) ->
                context.client().execute(() ->
                        ClientDeadEarthState.updateFromServer(payload.veilAlpha(), payload.mainHearthRekindled())
                )
        );

        ClientPlayNetworking.registerGlobalReceiver(OpenFocusTributePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ClientCommunionState.reset();
                    context.client().setScreenAndShow(new FocusTributeScreen(
                            payload.gatewayPos(),
                            payload.toPlanet9(),
                            payload.canUseHealthFallback(),
                            payload.promptText()
                    ));
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(OrbitalTransitPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ClientOrbitalTransitState.start(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.BossDebugStatePayload.TYPE, (payload, context) ->
                context.client().execute(() -> BossDebugRenderer.setEnabled(payload.enabled()))
        );

        ClientPlayNetworking.registerGlobalReceiver(QuestProgressSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> QuestTrackerState.syncFromServer(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(OpenCommunionPayload.TYPE, (payload, context) ->
                context.client().execute(() ->
                        ClientCommunionState.open(
                                payload.firePos(),
                                payload.initialText(),
                                payload.bondScore(),
                                payload.remote()
                        )
                )
        );

        ClientPlayNetworking.registerGlobalReceiver(StartCosmicVisionPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientCosmicVisionState.start(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(SparkShowerStatePayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientSparkShowerState.handleSync(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(OpenCodexPayload.TYPE, (payload, context) ->
                context.client().execute(() ->
                        context.client().setScreenAndShow(new EmberCodexScreen(
                                payload.bondScore(),
                                payload.cosmicVow(),
                                payload.tyrantDefeated(),
                                payload.hasGrace(),
                                payload.starIronForged(),
                                payload.unlockedRecords(),
                                payload.rekindledCount(),
                                payload.eclipseCleared(),
                                payload.discoveredTablets(),
                                payload.watchmanKilledBeforeTruth(),
                                payload.mainHearthRekindled(),
                                payload.progressMask(),
                                payload.surfaceHearthsCount()
                        ))
                )
        );

        ClientPlayNetworking.registerGlobalReceiver(OpenEngineerJournalPayload.TYPE, (payload, context) ->
                context.client().execute(() ->
                        context.client().setScreenAndShow(new EngineerJournalScreen(
                                payload.hand(),
                                payload.data(),
                                payload.telemetry(),
                                payload.initialRelicQuote()
                        ))
                )
        );

        ClientPlayNetworking.registerGlobalReceiver(EngineerJournalReplyPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    if (GfxBridge.currentScreen(context.client()) instanceof EngineerJournalScreen journal) {
                        journal.onServerReply(payload.entry(), payload.updatedData(), payload.telemetry());
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(CloseEngineerJournalPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    if (GfxBridge.currentScreen(context.client()) instanceof EngineerJournalScreen journal) {
                        journal.onInterruptedByDamage();
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(AltarRekindlePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ClientAltarTracker.unregister(payload.pos());
                    if (payload.subtitle() != null && !payload.subtitle().isBlank()) {
                        ClientWhisperSubtitle.show(payload.subtitle(), 8, 70, 22);
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(SilenceEclipsePayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientSilenceEclipseState.handleSync(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(SeekerPulsePayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> SecretFireWorldVisuals.onSeekerPulse(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(MeteorStrikePayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> SecretFireWorldVisuals.onMeteorStrike(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(CosmicAuroraPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientDeadEarthState.updateAuroraFromServer(
                        payload.active(), payload.intensity(), payload.spectralPhase()))
        );

        ClientPlayNetworking.registerGlobalReceiver(LocalStormPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientDeadEarthState.updateLocalStorm(
                        payload.active(), payload.intensity(), payload.stormZone()))
        );

        ClientPlayNetworking.registerGlobalReceiver(EmberCompassTargetPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> EmberCompassClientState.updateTarget(
                        payload.hasTarget(), payload.targetX(), payload.targetZ(), payload.targetLabel()))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.ChapterBannerPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> CosmicHudOverlay.showChapterBanner(payload.chapter()))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.VoxelFormSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ClientVoxelSwarmState.applySync(
                        context.client(), payload.entityId(), payload.mode(), payload.blockStateId()))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.VoxelImpactPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ClientVoxelSwarmState.onImpact(payload.entityId(), payload.strength()))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.FinaleCreditsPayload.TYPE, (payload, context) ->
                context.client().execute(() -> FinaleCreditsScreen.schedule(payload.delayTicks()))
        );

        ClientPlayNetworking.registerGlobalReceiver(TrialVisualPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> SecretFireWorldVisuals.onTrialVisualSync(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(OpeningMeteorPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> OpeningMeteorRenderer.onMeteorPacket(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(MeteorImpactPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> OpeningMeteorRenderer.onImpactPacket(payload.x(), payload.y(), payload.z()))
        );

        ClientPlayNetworking.registerGlobalReceiver(BossCombatFxPayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> CombatFeelManager.onCombatFxPacket(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(com.secretfire.network.GroundShockwavePayload.TYPE, (payload, context) ->
                executeOnClientLevel(context, () -> ClientShockwaveBlockRenderer.onGroundShockwavePacket(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(AcousticWavePayload.TYPE, (payload, context) ->
                context.client().execute(() -> SecretFireWorldVisuals.onAcousticWave(payload))
        );

        ClientPlayNetworking.registerGlobalReceiver(BossShockwavePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    var player = context.client().player;
                    if (player == null) {
                        return;
                    }
                    double dist = Math.sqrt(player.distanceToSqr(payload.x(), payload.y(), payload.z()));
                    float falloff = Math.max(0.0f, 1.0f - (float) (dist / 34.0));
                    float shake = payload.intensity() * falloff;
                    if (shake > 0.04f) {
                        if (GfxBridge.currentScreen(context.client()) instanceof EngineerJournalScreen journal) {
                            journal.triggerSeismicShake();
                        }
                        if (payload.kind() == BossShockwavePayload.KIND_PHASE_SHIFT
                                || payload.kind() == BossShockwavePayload.KIND_CORE_NOVA) {
                            ClientScreenShake.triggerEarthquake(shake * 0.9f, 1.05f);
                        } else {
                            ClientScreenShake.triggerImpact(shake, payload.kind() == BossShockwavePayload.KIND_WHIP ? -2.2f * falloff : 3.4f * falloff);
                        }
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(CommunionReplyPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    SecretFireSoundManager.playFireReplyChime();
                    if (payload.closeScreen()) {
                        ClientCommunionState.closeFromServer(payload.replyText());
                    } else if (ClientCommunionState.isActive()) {
                        ClientCommunionState.setReply(payload.replyText());
                    } else if (!payload.replyText().isBlank()) {
                        ClientWhisperSubtitle.show(payload.replyText(), 12, 52, 20);
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(WhisperSubtitlePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    if (payload.clear()) {
                        ClientWhisperSubtitle.clear();
                    } else {

                        ClientWhisperSubtitle.show(
                                localizeWhisper(payload.text()),
                                payload.fadeInTicks(),
                                payload.stayTicks(),
                                payload.fadeOutTicks()
                        );
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(FireSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    ClientLevel level = context.client().level;
                    if (level != null) {
                        ClientFireTracker.update(level, payload.pos(), payload.active(), payload.elapsedTicks());
                    }
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(ShieldStatePayload.TYPE, (payload, context) ->
                context.client().execute(() ->
                        EmberShieldRenderer.onShieldStatePacket(payload.entityId(), payload.active(), payload.radius())
                )
        );

        ClientPlayNetworking.registerGlobalReceiver(ShieldImpactPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    EmberShieldRenderer.onShieldImpactPacket(
                            payload.x(),
                            payload.y(),
                            payload.z(),
                            payload.nx(),
                            payload.ny(),
                            payload.nz(),
                            payload.parry()
                    );
                    ClientScreenShake.triggerImpact(
                            payload.parry() ? 0.48f : 0.22f,
                            payload.parry() ? -2.8f : -1.1f
                    );
                    ClientScreenShake.triggerShieldRecoil(payload.parry());
                })
        );

        ClientPlayNetworking.registerGlobalReceiver(TranceSoundPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    SoundManager soundManager = context.client().getSoundManager();
                    pruneInactiveSounds(soundManager);
                    if (ClientCosmicVisionState.isActive()
                            && "minecraft:entity.warden.heartbeat".equals(payload.soundId())) {
                        return;
                    }
                    if ("minecraft:entity.lightning_bolt.thunder".equals(payload.soundId())) {
                        ClientScreenShake.triggerImpact(0.55f, 1.8f);
                    } else if ("minecraft:entity.generic.explode".equals(payload.soundId())
                            || "minecraft:block.anvil.land".equals(payload.soundId())) {
                        ClientScreenShake.triggerImpact(0.36f, 1.2f);
                    }
                    String soundId = SecretFireSoundMix.route(payload.soundId());
                    if (soundId == null) {
                        return;
                    }
                    SoundEvent event = resolveSoundEvent(soundId);
                    float volume = SecretFireSoundMix.volume(payload.soundId(), payload.volume());
                    if (event == null || volume <= 0.0f) {
                        return;
                    }
                    SecretFireSoundInstance instance = new SecretFireSoundInstance(
                            event,
                            payload.x(),
                            payload.y(),
                            payload.z(),
                            volume,
                            SecretFireSoundMix.pitch(payload.soundId(), payload.pitch())
                    );
                    ACTIVE_TRANCE_SOUNDS.add(instance);
                    soundManager.play(instance);
                })
        );

        ClientTickEvents.START_CLIENT_TICK.register(SecretFireClient::syncClientLevelSession);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            FinaleCreditsScreen.tickPending(client);
            ClientTranceState.tick();
            ClientCommunionState.tick(client);
            SecretFireCoreRenderer.tickClientEmbers(client);
            EmberShieldRenderer.tickClientParticles(client);
            EmberLanternRenderer.tickClientInertia(client);
            OpeningMeteorRenderer.tickClient(client);
            ClientShockwaveBlockRenderer.tickClient(client);
            SecretFireWorldVisuals.tickClient(client);
            SecretFireSoundManager.tickClient(client);
            if (client.level == null && !sessionResetDone) {
                sessionResetDone = true;
                prewarmIdleTicks = 0;
                lastClientDimension = null;
                lastClientLevel = new java.lang.ref.WeakReference<>(null);
                ClientFireTracker.clearAll();
                ClientAltarTracker.clearAll();
                EmberShieldRenderer.reset();
                OpeningMeteorRenderer.reset();
                SecretFireWorldVisuals.reset();
                ClientTranceState.reset();
                ClientCommunionState.reset();
                ClientCosmicVisionState.reset();
                ClientSparkShowerState.reset();
                SparkShowerRenderer.reset();
                ClientSilenceEclipseState.reset();
                ClientDeadEarthState.reset();
                EmberCompassClientState.reset();
                ClientOrbitalTransitState.reset();
                ClientCameraFocus.reset();
                ClientScreenShake.reset();
                CombatFeelManager.reset();
                TectonicDebrisManager.reset();
                ClientShockwaveBlockRenderer.reset();
                BossWeaponTrailRenderer.reset();
                BossHearthTetherRenderer.reset();
                WeaponSlashTrailRenderer.reset();
                BossDebugRenderer.reset();
                ClientDisguiseVisuals.clearAll();
                ClientVoxelSwarmState.reset();
                VoxelSwarmWorldRenderer.reset();
                com.secretfire.world.VoxelForms.clearAll();
                BasaltBackRenderer.resetClientState();
                EmberKnightBossRenderer.resetClientState();
                ObsidianColossusGeoModel.resetClientState();
                EmberTickRenderer.resetClientState();
                FirstWatchmanRenderer.resetClientState();
                IronSulfideCrustaceanRenderer.resetClientState();
                SeismicHunterRenderer.resetClientState();
                DeadEarthHudOverlay.reset();
                CameraImpactHandler.reset();
                ClientWhisperSubtitle.reset();
                QuestTrackerState.resetSession();
                SecretFireSoundManager.stopAll(client.getSoundManager());
                stopActiveTranceSounds(client.getSoundManager());
                GfxBridge.releaseSharedPools();
            } else if (client.level != null) {
                syncClientLevelSession(client);
                while (voxelMorphKey != null && voxelMorphKey.consumeClick()) {
                    if (GfxBridge.currentScreen(client) == null) {
                        ClientVoxelSwarmState.onMorphKeyPressed(client, client.player != null && client.player.isShiftKeyDown());
                    }
                }
                while (openConfigKey != null && openConfigKey.consumeClick()) {
                    if (GfxBridge.currentScreen(client) == null) {
                        client.setScreenAndShow(new SecretFireConfigScreen(null));
                    }
                }
                while (toggleQuestHudKey != null && toggleQuestHudKey.consumeClick()) {
                    boolean nowEnabled = QuestTrackerState.toggleHudEnabled();
                    client.getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvents.UI_BUTTON_CLICK, nowEnabled ? 1.18f : 0.86f));
                    if (client.player != null) {
                        client.player.sendOverlayMessage(
                                Component.translatable(nowEnabled ? "hud.secretfire.quest_hud.on" : "hud.secretfire.quest_hud.off")
                                        .withStyle(s -> s.withColor(nowEnabled ? 0xFFE09F3E : 0xFFA29B92))
                        );
                    }
                }
                ClientFireTracker.tickPendingAir(client.level);
                ClientOrbitalTransitState.tickClient(client);
                ClientSilenceEclipseState.tickClient();
                CombatFeelManager.tickClient();
                DeadEarthHudOverlay.tickClient(client);
                EmberCompassClientState.tickClient(client);
                CameraImpactHandler.tickClient(client);
                TectonicDebrisManager.tickClient(client);
                pruneInactiveSounds(client.getSoundManager());
                if (IrisCompat.isIrisLoaded()) {
                    // Keeps the cached shaderpack flag fresh so a toggle is picked up without a restart.
                    IrisCompat.refreshShaderPackState();
                }
                if (!ClientCosmicVisionState.isActive() && !prewarmCompleted) {
                    prewarmIdleTicks++;
                    if (prewarmIdleTicks >= 10) {
                        boolean cosmicStillUploading = CosmicTextures.pumpUploadStep();
                        switch (prewarmIdleTicks) {
                            case 10 -> {
                                OpeningMeteorRenderer.prewarmStep();
                                SecretFireCoreRenderer.prewarmStep();
                            }
                            case 11 -> {
                                AltarTraceRenderer.prewarmStep();
                                EmberShieldRenderer.prewarmStep();
                            }
                            case 12 -> {
                                SparkShowerRenderer.prewarmStep();
                                SecretFireWorldVisuals.prewarmStep();
                            }
                            case 13 -> {
                                SecretFireSpaceDomeRenderer.prewarmStep();
                                CosmicVisionRenderer.prewarmStep();
                            }
                            case 14 -> {
                                OrbitalTransitRenderer.prewarmStep();
                                BossWeaponTrailRenderer.prewarmStep();
                            }
                            case 15 -> {
                                BossHearthTetherRenderer.prewarmStep();
                                TectonicDebrisManager.prewarmStep();
                            }
                            default -> {
                                if (prewarmIdleTicks < 35) {
                                    OpeningMeteorRenderer.prewarmStep();
                                    SecretFireCoreRenderer.prewarmStep();
                                    SecretFireSpaceDomeRenderer.prewarmStep();
                                    CosmicVisionRenderer.prewarmStep();
                                    OrbitalTransitRenderer.prewarmStep();
                                }
                            }
                        }
                        if (!whisperFontWarmed && prewarmIdleTicks >= 16 && client.font != null) {
                            whisperFontWarmed = true;
                            client.font.width(Component.translatable("secretfire.ui.t008")
                                    .withStyle(Style.EMPTY.withFont(
                                            new FontDescription.Resource(Identifier.fromNamespaceAndPath("secretfire", "whisper"))
                                    )));
                        }
                        if (!cosmicStillUploading && whisperFontWarmed && prewarmIdleTicks >= 40) {
                            prewarmCompleted = true;
                        }
                    }
                }
            }
        });
    }

    /**
     * Synchronizes level/dimension change resets before S2C packets or client ticks run so packets
     * arriving on the join tick (e.g. during JEI startup) are never wiped by a late END_CLIENT_TICK reset.
     */
    private static void syncClientLevelSession(Minecraft client) {
        if (client == null || client.level == null) {
            return;
        }
        sessionResetDone = false;
        boolean newLevel = client.level != lastClientLevel.get();
        if (newLevel || !client.level.dimension().equals(lastClientDimension)) {
            lastClientLevel = new java.lang.ref.WeakReference<>(client.level);
            lastClientDimension = client.level.dimension();
            ClientFireTracker.clearAll();
            ClientAltarTracker.clearAll();
            EmberShieldRenderer.reset();
            DeadEarthHudOverlay.reset();
            EmberCompassClientState.reset();
            CameraImpactHandler.reset();
            OpeningMeteorRenderer.reset();
            ClientTranceState.reset();
            CombatFeelManager.reset();
            TectonicDebrisManager.reset();
            BossWeaponTrailRenderer.reset();
            BossHearthTetherRenderer.reset();
            WeaponSlashTrailRenderer.reset();
            ClientShockwaveBlockRenderer.reset();
            BossDebugRenderer.clearPoses();
            ClientDisguiseVisuals.clearAll();
            SparkShowerRenderer.reset();
            ObsidianColossusGeoModel.resetClientState();
        }
    }

    private static void executeOnClientLevel(ClientPlayNetworking.Context context, Runnable task) {
        Minecraft client = context.client();
        client.execute(() -> {
            syncClientLevelSession(client);
            task.run();
        });
    }

    private static void pruneInactiveSounds(SoundManager soundManager) {
        Iterator<SecretFireSoundInstance> it = ACTIVE_TRANCE_SOUNDS.iterator();
        while (it.hasNext()) {
            if (!soundManager.isActive(it.next())) {
                it.remove();
            }
        }
    }

    private static void stopActiveTranceSounds(SoundManager soundManager) {
        for (SecretFireSoundInstance instance : ACTIVE_TRANCE_SOUNDS) {
            soundManager.stop(instance);
        }
        ACTIVE_TRANCE_SOUNDS.clear();
    }

    private static SoundEvent resolveSoundEvent(String soundId) {
        return switch (soundId) {
            case "minecraft:entity.warden.heartbeat" -> SoundEvents.WARDEN_HEARTBEAT;
            case "minecraft:entity.warden.listening" -> SoundEvents.WARDEN_LISTENING;
            case "minecraft:entity.warden.listening_angry" -> SoundEvents.WARDEN_LISTENING_ANGRY;
            case "minecraft:entity.warden.tendril_clicks" -> SoundEvents.WARDEN_TENDRIL_CLICKS;
            case "minecraft:entity.warden.sonic_charge" -> SoundEvents.WARDEN_SONIC_CHARGE;
            case "minecraft:entity.warden.nearby_closest" -> SoundEvents.WARDEN_NEARBY_CLOSEST;
            case "minecraft:entity.warden.angry" -> SoundEvents.WARDEN_ANGRY;
            case "minecraft:block.sculk_catalyst.bloom" -> SoundEvents.SCULK_CATALYST_BLOOM;
            case "minecraft:ambient.soul_sand_valley.mood" -> SoundEvents.AMBIENT_SOUL_SAND_VALLEY_MOOD.value();
            case "minecraft:ambient.cave" -> SoundEvents.AMBIENT_CAVE.value();
            case "minecraft:block.respawn_anchor.deplete" -> SoundEvents.RESPAWN_ANCHOR_DEPLETE.value();
            case "minecraft:block.respawn_anchor.charge" -> SoundEvents.RESPAWN_ANCHOR_CHARGE;
            case "minecraft:block.portal.ambient" -> SoundEvents.PORTAL_AMBIENT;
            case "minecraft:block.beacon.ambient" -> SoundEvents.BEACON_AMBIENT;
            case "minecraft:block.beacon.activate" -> SoundEvents.BEACON_ACTIVATE;
            case "minecraft:block.beacon.power_select" -> SoundEvents.BEACON_POWER_SELECT;
            case "minecraft:block.amethyst_block.chime" -> SoundEvents.AMETHYST_BLOCK_CHIME;
            case "minecraft:block.amethyst_block.resonate" -> SoundEvents.AMETHYST_BLOCK_RESONATE;
            case "minecraft:block.amethyst_cluster.hit" -> SoundEvents.AMETHYST_CLUSTER_HIT;
            case "minecraft:block.note_block.bell" -> SoundEvents.NOTE_BLOCK_BELL.value();
            case "minecraft:block.anvil.land" -> SoundEvents.ANVIL_LAND;
            case "minecraft:entity.generic.explode" -> SoundEvents.GENERIC_EXPLODE.value();
            case "minecraft:particle.soul_escape" -> SoundEvents.SOUL_ESCAPE.value();
            case "minecraft:entity.phantom.ambient" -> SoundEvents.PHANTOM_AMBIENT;
            case "minecraft:block.sculk_shrieker.shriek" -> SoundEvents.SCULK_SHRIEKER_SHRIEK;
            case "minecraft:entity.lightning_bolt.thunder" -> SoundEvents.LIGHTNING_BOLT_THUNDER;
            case "minecraft:block.fire.extinguish" -> SoundEvents.FIRE_EXTINGUISH;
            case "minecraft:entity.blaze.shoot" -> SoundEvents.BLAZE_SHOOT;
            case "minecraft:item.firecharge.use" -> SoundEvents.FIRECHARGE_USE;
            case "minecraft:block.fire.ambient" -> SoundEvents.FIRE_AMBIENT;
            default -> null;
        };
    }

    public static void onSkippedMainPassRender() {
        CombatFeelManager.onRenderFrame();
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(Minecraft.getInstance());
        if (!IrisCompat.isRenderTargetValid(mainTarget)) {
            return;
        }
        if (ClientCosmicVisionState.isActive()) {
            CosmicVisionRenderer.renderPostIris(mainTarget);
            return;
        }
        if (ClientOrbitalTransitState.isActive()) {
            OrbitalTransitRenderer.renderPostIris(mainTarget);
        }
    }

    public static void onIrisPrepareTranslucents(CameraRenderState cameraState) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || cameraState == null) {
            return;
        }
        IrisCompat.beginIrisFrame();
        long gameTime = lastEndMainGameTime != 0L ? lastEndMainGameTime : mc.level.getGameTime();
        float partialTicks = lastEndMainGameTime != 0L
                ? lastEndMainPartialTicks
                : mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        SecretFireSpaceDomeRenderer.prepareIrisTranslucentFeatures(cameraState, gameTime, partialTicks);
        SecretFireCoreRenderer.prepareIrisTranslucentFeatures(cameraState, gameTime, partialTicks);
        SecretFireWorldVisuals.prepareIrisTranslucentFeatures(cameraState);
        IrisCompat.getSharedBatch().uploadAll();
    }

    public static void onIrisAfterTranslucentFeatures(
            GfxBridge.GfxPass renderPass,
            CameraRenderState cameraState
    ) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || cameraState == null) {
            return;
        }
        /*? if >= 26.3 {*/
        if (renderPass == null) {
            return;
        }
        /*?}*/
        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        try {
            SecretFireSpaceDomeRenderer.executeIrisTranslucentFeatures(renderPass, cameraState);
            batch.drawGroup(IrisCompat.GROUP_SECRET_FIRE_CORE, renderPass);
            batch.drawGroup(IrisCompat.GROUP_OPENING_METEOR, renderPass);
            batch.drawGroup(IrisCompat.GROUP_WORLD_VISUALS, renderPass);
        } finally {
            batch.endExecute();
        }
    }

    public static void onPostIrisLevelRender(CameraRenderState cameraState) {
        if (!IrisCompat.isShaderPackInUse()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return;
        }
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(mc);
        // A resizing window or a shaderpack that scales its buffers can hand back a zero-size target;
        // opening a RenderPass on it is a hard crash, so bail out instead.
        if (!IrisCompat.isRenderTargetValid(mainTarget)) {
            return;
        }
        if (ClientCosmicVisionState.isActive()) {
            CosmicVisionRenderer.renderPostIris(mainTarget);
            return;
        }
        if (ClientOrbitalTransitState.isActive()) {
            OrbitalTransitRenderer.renderPostIris(mainTarget);
        }
        if (cameraState == null || cameraState.pos == null || cameraState.viewRotationMatrix == null) {
            return;
        }
        long gameTime = lastEndMainGameTime != 0L ? lastEndMainGameTime : mc.level.getGameTime();
        float partialTicks = lastEndMainGameTime != 0L
                ? lastEndMainPartialTicks
                : mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);

        /*? if >= 26.2 {*/
        boolean sparks = SparkShowerRenderer.prepareEndMain(mainTarget, cameraState.viewRotationMatrix);
        boolean meteor = OpeningMeteorRenderer.prepareEndMain(mainTarget, cameraState);
        boolean altar = AltarTraceRenderer.prepareEndMain(mainTarget, cameraState.pos, cameraState.viewRotationMatrix);
        boolean trail = BossWeaponTrailRenderer.prepareEndMain(mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);
        boolean tether = BossHearthTetherRenderer.prepareEndMain(mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);
        boolean shield = EmberShieldRenderer.prepareEndMain(mc, mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);
        if (sparks || meteor || altar || trail || tether || shield) {
            try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                    () -> "SecretFire Post-Iris FX Batch",
                    mainTarget,
                    true
            )) {
                if (pass != null) {
                    if (sparks) SparkShowerRenderer.drawEndMain(pass);
                    if (meteor) OpeningMeteorRenderer.drawEndMain(pass);
                    if (altar) AltarTraceRenderer.drawEndMain(pass);
                    if (trail) BossWeaponTrailRenderer.drawEndMain(pass);
                    if (tether) BossHearthTetherRenderer.drawEndMain(pass);
                    if (shield) EmberShieldRenderer.drawEndMain(pass);
                }
            }
        }
        /*?} else {*/
        /*SparkShowerRenderer.renderPostIris(mainTarget, cameraState.viewRotationMatrix);
        OpeningMeteorRenderer.renderPostIris(mainTarget, cameraState);
        AltarTraceRenderer.renderPostIris(mainTarget, cameraState.pos, cameraState.viewRotationMatrix);
        BossWeaponTrailRenderer.renderPostIris(mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);
        BossHearthTetherRenderer.renderPostIris(mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);
        EmberShieldRenderer.renderPostIris(mainTarget, cameraState.pos, cameraState.viewRotationMatrix, gameTime, partialTicks);*/
        /*?}*/
    }

    /**
     * Resolves subtitle text keys against the active language file, keeping raw poetic
     * legacy strings (e.g. from datapacks) rendering exactly as before.
     */
    private static String localizeWhisper(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String trimmed = rawText.trim();
        try {
            // MC 26.3 keeps only I18n.get(...): it returns the key itself when no translation exists,
            // so equality with the key is the "missing translation" signal (raw strings pass through).
            if (trimmed.startsWith("subtitle.secretfire.") || trimmed.startsWith("hint.secretfire.")) {
                String resolved = net.minecraft.client.resources.language.I18n.get(trimmed);
                if (resolved != null && !resolved.isBlank() && !resolved.equals(trimmed)) {
                    return resolved;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to the raw string when the language manager is unavailable mid-reload.
        }
        return trimmed;
    }
}

package com.secretfire.client.particle;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.ColorParticleOption;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Glowing micro-spark particle using the vanilla translucent particle atlas layer
 * so sprites always bind cleanly without missing-texture quads.
 */
public class SecretFireGlowParticle extends SingleQuadParticle {

    private final float baseSize;
    private final float spinSpeed;
    private final boolean starStyle;
    private final float flutterPhase;
    private final float initR;
    private final float initG;
    private final float initB;

    protected SecretFireGlowParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double xd,
            double yd,
            double zd,
            ColorParticleOption option,
            TextureAtlasSprite sprite,
            boolean starStyle
    ) {
        super(level, x, y, z, xd, yd, zd, sprite);
        this.xd = xd;
        this.yd = yd;
        this.zd = zd;
        this.friction = starStyle ? 0.96f : 0.97f;
        this.gravity = starStyle ? -0.002f : -0.008f;
        this.hasPhysics = false;
        this.starStyle = starStyle;
        this.lifetime = starStyle ? (22 + this.random.nextInt(12)) : (24 + this.random.nextInt(14));
        this.baseSize = starStyle ? (0.052f + this.random.nextFloat() * 0.030f)
                                  : (0.058f + this.random.nextFloat() * 0.032f);
        this.quadSize = this.baseSize * 0.90f;
        float optR = Mth.clamp(option.getRed(), 0.0f, 1.0f);
        float optG = Mth.clamp(option.getGreen(), 0.0f, 1.0f);
        float optB = Mth.clamp(option.getBlue(), 0.0f, 1.0f);
        if (optR + optG + optB < 0.05f) {
            this.rCol = 1.0f;
            this.gCol = 0.835f;
            this.bCol = 0.310f;
        } else {
            this.rCol = optR;
            this.gCol = optG;
            this.bCol = optB;
        }
        this.initR = this.rCol;
        this.initG = this.gCol;
        this.initB = this.bCol;
        this.alpha = 0.0f;
        this.roll = this.random.nextFloat() * Mth.TWO_PI;
        this.oRoll = this.roll;
        this.flutterPhase = this.random.nextFloat() * Mth.TWO_PI;
        this.spinSpeed = starStyle ? ((this.random.nextFloat() - 0.5f) * 0.14f)
                                   : ((this.random.nextFloat() - 0.5f) * 0.04f);
    }

    @Override
    public void tick() {
        this.oRoll = this.roll;
        this.roll += this.spinSpeed;
        super.tick();
        if (!this.removed) {
            float t = this.age * 0.28f + this.flutterPhase;
            double curl = this.starStyle ? 0.0012 : 0.0007;
            this.xd = this.xd * 0.982 + Mth.cos(t) * curl;
            this.zd = this.zd * 0.982 + Mth.sin(t * 1.17f) * curl;
        }
    }

    @Override
    public void extract(QuadParticleRenderState renderState, Camera camera, float partialTick) {
        float lifeProgress = Mth.clamp((this.age + partialTick) / (float) Math.max(1, this.lifetime), 0.0f, 1.0f);
        float fadeIn = lifeProgress < 0.18f ? easeOutCubic(lifeProgress / 0.18f) : 1.0f;
        float fadeOut = 1.0f - smoothstep(0.28f, 1.0f, lifeProgress);
        float envelope = fadeIn * fadeOut;
        float shimmer = this.starStyle
                ? (0.80f + 0.20f * Mth.sin((this.age + partialTick) * 0.62f + this.roll))
                : 1.0f;
        // Subtle blackbody ember cooling for warm gold/white sparks over the tail of their lifetime
        if (this.initR > 0.85f && this.initG > 0.45f) {
            float cool = smoothstep(0.42f, 1.0f, lifeProgress) * 0.45f;
            this.rCol = this.initR;
            this.gCol = Mth.lerp(cool, this.initG, 0.56f);
            this.bCol = Mth.lerp(cool, this.initB, 0.08f);
        }
        float rawAlpha = Mth.clamp(envelope * 0.96f * shimmer, 0.0f, 0.98f);
        float irisShrink = 1.0f;
        if (IrisCompat.isShaderPackInUse()) {
            // Iris particle programs discard fragments at <= 0.1 alpha; hold >= 0.12 and taper size to 0 smoothly.
            if (rawAlpha > 0.001f && rawAlpha < 0.12f) {
                irisShrink = rawAlpha / 0.12f;
                this.alpha = 0.12f;
            } else {
                this.alpha = rawAlpha;
            }
        } else {
            this.alpha = rawAlpha;
        }
        this.quadSize = this.baseSize * (0.85f + 0.15f * Mth.sqrt(Math.max(0.0f, envelope))) * irisShrink;
        super.extract(renderState, camera, partialTick);
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        return 1.0f - inv * inv * inv;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    @Override
    protected SingleQuadParticle.Layer getLayer() {
        return SingleQuadParticle.Layer.TRANSLUCENT;
    }

    @Override
    protected int getLightCoords(float partialTick) {
        return 15728880;
    }

    public static class Provider implements ParticleProvider<ColorParticleOption> {
        private final SpriteSet sprites;
        private final boolean starStyle;

        public Provider(SpriteSet sprites, boolean starStyle) {
            this.sprites = sprites;
            this.starStyle = starStyle;
        }

        @Override
        public Particle createParticle(
                ColorParticleOption option,
                ClientLevel level,
                double x,
                double y,
                double z,
                double xd,
                double yd,
                double zd,
                RandomSource random
        ) {
            return new SecretFireGlowParticle(
                    level,
                    x,
                    y,
                    z,
                    xd,
                    yd,
                    zd,
                    option,
                    this.sprites.first(),
                    this.starStyle
            );
        }
    }
}

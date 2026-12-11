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
 * 16x16 pixel-art weightless basalt ash flake particle that detaches from dissolving
 * boss bone surfaces, cools from faint dying ember (#B84A14) into dark basalt ash (#4A4A52),
 * and drifts upward (vy = +0.02) with low-gravity outer-planet leaf flutter.
 */
public class AshFlakeParticle extends SingleQuadParticle {

    // Dying ember edge (#B84A14) -> Dark basalt ash (#4A4A52)
    private static final float ASH_R = 0x4A / 255.0f;
    private static final float ASH_G = 0x4A / 255.0f;
    private static final float ASH_B = 0x52 / 255.0f;

    private static volatile double implosionTargetX = 0.0;
    private static volatile double implosionTargetY = 0.0;
    private static volatile double implosionTargetZ = 0.0;
    private static volatile long implosionUntilNanos = 0L;

    public static void setImplosionTarget(double x, double y, double z, long durationNanos) {
        implosionTargetX = x;
        implosionTargetY = y;
        implosionTargetZ = z;
        implosionUntilNanos = System.nanoTime() + Math.max(0L, durationNanos);
    }

    private final float baseSize;
    private final float spinSpeed;
    private final float flutterPhase;
    private final float swayFreq;
    private final float initR;
    private final float initG;
    private final float initB;
    private final boolean emberRimmed;
    private final boolean directedStream;
    private final boolean frostCrystalMode;
    private final boolean geothermalVaporMode;

    protected AshFlakeParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double xd,
            double yd,
            double zd,
            ColorParticleOption option,
            TextureAtlasSprite sprite
    ) {
        super(level, x, y, z, xd, yd, zd, sprite);
        this.directedStream = (xd * xd + zd * zd) > 0.0020;
        this.frostCrystalMode = !this.directedStream && yd < -0.001;
        this.geothermalVaporMode = !this.directedStream && !this.frostCrystalMode
                && yd > 0.004 && yd < 0.0155;
        this.xd = xd;
        if (this.directedStream) {
            this.yd = yd;
            this.lifetime = 26 + this.random.nextInt(14);
        } else if (this.frostCrystalMode) {
            // 0.18g outer-planet ultra-slow settling frost crystal or dark basalt mote
            this.yd = yd;
            this.lifetime = 84 + this.random.nextInt(44);
        } else if (this.geothermalVaporMode) {
            // Fine slow-rising geothermal steam pixel
            this.yd = yd;
            this.lifetime = 42 + this.random.nextInt(22);
        } else {
            // Weightless outer-planet upward drift around vy = +0.02
            this.yd = yd > 0.005 ? yd : (0.018 + this.random.nextDouble() * 0.009);
            this.lifetime = 46 + this.random.nextInt(32);
        }
        this.zd = zd;
        this.friction = 0.985f;
        this.gravity = 0.0f;
        this.hasPhysics = false;
        this.baseSize = this.directedStream
                ? (0.045f + this.random.nextFloat() * 0.030f)
                : (this.frostCrystalMode
                        ? (0.026f + this.random.nextFloat() * 0.018f)
                        : (this.geothermalVaporMode
                                ? (0.030f + this.random.nextFloat() * 0.018f)
                                : (0.036f + this.random.nextFloat() * 0.034f)));
        this.quadSize = this.baseSize;

        float optR = Mth.clamp(option.getRed(), 0.0f, 1.0f);
        float optG = Mth.clamp(option.getGreen(), 0.0f, 1.0f);
        float optB = Mth.clamp(option.getBlue(), 0.0f, 1.0f);
        if (optR + optG + optB < 0.05f) {
            this.initR = ASH_R;
            this.initG = ASH_G;
            this.initB = ASH_B;
            this.emberRimmed = false;
        } else {
            this.initR = optR;
            this.initG = optG;
            this.initB = optB;
            this.emberRimmed = !this.frostCrystalMode && !this.geothermalVaporMode && optR > 0.50f;
        }
        this.rCol = this.initR;
        this.gCol = this.initG;
        this.bCol = this.initB;
        this.alpha = 0.94f;
        this.roll = this.random.nextFloat() * Mth.TWO_PI;
        this.oRoll = this.roll;
        this.flutterPhase = this.random.nextFloat() * Mth.TWO_PI;
        this.swayFreq = 0.16f + this.random.nextFloat() * 0.09f;
        this.spinSpeed = (this.random.nextFloat() - 0.5f) * 0.11f;
    }

    @Override
    public void tick() {
        this.oRoll = this.roll;
        this.roll += this.spinSpeed;
        super.tick();
        if (!this.removed) {
            if (System.nanoTime() <= implosionUntilNanos) {
                double dx = implosionTargetX - this.x;
                double dy = implosionTargetY - this.y;
                double dz = implosionTargetZ - this.z;
                double dSq = dx * dx + dy * dy + dz * dz;
                if (dSq <= 14.0 * 14.0) {
                    if (dSq < 0.25) {
                        this.remove();
                        return;
                    }
                    double d = Math.sqrt(dSq);
                    double invD = 1.0 / d;
                    double rx = dx * invD;
                    double ry = dy * invD;
                    double rz = dz * invD;
                    // Inward spiral implosion toward core_heart
                    double hLen = Math.max(0.05, Math.hypot(dx, dz));
                    double tx = -dz / hLen;
                    double tz = dx / hLen;
                    double pull = Mth.clamp(0.18 + (14.0 - d) * 0.022, 0.16, 0.48);
                    double swirl = Mth.clamp(0.14 * (d / 14.0), 0.04, 0.16);
                    this.xd = Mth.lerp(0.35, this.xd, rx * pull + tx * swirl);
                    this.yd = Mth.lerp(0.35, this.yd, ry * pull);
                    this.zd = Mth.lerp(0.35, this.zd, rz * pull + tz * swirl);
                    return;
                }
            }
            float t = this.age * this.swayFreq + this.flutterPhase;
            if (this.directedStream) {
                // Smoothly stream along the directed sniff scent current with subtle vortex curl
                this.xd = this.xd * 0.99 + Mth.cos(t * 1.4f) * 0.0016;
                this.zd = this.zd * 0.99 + Mth.sin(t * 1.4f + 0.5f) * 0.0016;
                this.yd = this.yd * 0.99 + 0.0012 * Mth.sin(t);
            } else if (this.frostCrystalMode) {
                // 0.18g outer-orbit slow horizontal sway and calm crystal descent
                this.xd = this.xd * 0.96 + Mth.cos(t * 0.7f) * 0.0012;
                this.zd = this.zd * 0.96 + Mth.sin(t * 0.78f + 0.5f) * 0.0012;
                double targetVy = -0.0056 + 0.0012 * Mth.sin(t * 0.65f);
                this.yd = Mth.lerp(0.14, this.yd, targetVy);
            } else if (this.geothermalVaporMode) {
                // Rising thin 16x16 geothermal steam shimmer
                this.xd = this.xd * 0.95 + Mth.cos(t * 1.1f) * 0.0018;
                this.zd = this.zd * 0.95 + Mth.sin(t * 1.1f + 0.4f) * 0.0018;
                double targetVy = 0.0115 + 0.0025 * Mth.sin(t);
                this.yd = Mth.lerp(0.16, this.yd, targetVy);
            } else {
                // Weightless leaf flutter & lateral wobble
                this.xd = this.xd * 0.96 + Mth.cos(t) * 0.0024;
                this.zd = this.zd * 0.96 + Mth.sin(t * 1.13f + 0.7f) * 0.0024;
                // Steady ~+0.02 upward drift with gentle vertical oscillation
                double targetVy = 0.020 + 0.004 * Mth.sin(t * 0.85f);
                this.yd = Mth.lerp(0.18, this.yd, targetVy);
            }
        }
    }

    @Override
    public void extract(QuadParticleRenderState renderState, Camera camera, float partialTick) {
        float lifeProgress = Mth.clamp((this.age + partialTick) / (float) Math.max(1, this.lifetime), 0.0f, 1.0f);
        float shadeJitter = 0.86f + 0.14f * Mth.sin(this.flutterPhase);
        if (this.frostCrystalMode || this.geothermalVaporMode) {
            this.rCol = this.initR * shadeJitter;
            this.gCol = this.initG * shadeJitter;
            this.bCol = this.initB * shadeJitter;
        } else {
            // Any dying-ember-rimmed flake (#B84A14) cools rapidly into dark basalt ash (#4A4A52) as it floats up
            float cool = smoothstep(0.0f, 0.22f, lifeProgress);
            this.rCol = Mth.lerp(cool, this.initR, ASH_R * shadeJitter);
            this.gCol = Mth.lerp(cool, this.initG, ASH_G * shadeJitter);
            this.bCol = Mth.lerp(cool, this.initB, ASH_B * shadeJitter);
        }

        float fadeIn = lifeProgress < 0.08f ? (lifeProgress / 0.08f) : 1.0f;
        float fadeOut = 1.0f - smoothstep(this.geothermalVaporMode ? 0.42f : 0.55f, 1.0f, lifeProgress);
        float maxAlpha = this.geothermalVaporMode ? 0.56f : (this.frostCrystalMode ? 0.74f : 0.88f);
        float rawAlpha = Mth.clamp(fadeIn * fadeOut * maxAlpha, 0.0f, 0.90f);
        float irisShrink = 1.0f;
        if (IrisCompat.isShaderPackInUse()) {
            // Keep alpha above Iris's 0.1 cutout floor and fade flake size cleanly to 0 instead of popping off.
            if (rawAlpha > 0.001f && rawAlpha < 0.12f) {
                irisShrink = rawAlpha / 0.12f;
                this.alpha = 0.12f;
            } else {
                this.alpha = rawAlpha;
            }
        } else {
            this.alpha = rawAlpha;
        }

        // Simulated 3D leaf-tumble foreshortening as the ash flake wobbles in the air
        float tumble = 0.72f + 0.28f * Mth.abs(Mth.cos((this.age + partialTick) * this.swayFreq + this.flutterPhase));
        this.quadSize = this.baseSize * tumble * (1.0f - 0.35f * lifeProgress) * irisShrink;
        super.extract(renderState, camera, partialTick);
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
        if (this.emberRimmed && this.age < 14) {
            return 15728880;
        }
        return super.getLightCoords(partialTick);
    }

    public static class Provider implements ParticleProvider<ColorParticleOption> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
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
            return new AshFlakeParticle(
                    level, x, y, z, xd, yd, zd, option, this.sprites.first()
            );
        }
    }
}

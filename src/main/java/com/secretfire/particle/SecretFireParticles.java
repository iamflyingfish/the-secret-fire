package com.secretfire.particle;

import com.secretfire.SecretFireMod;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * Common registry for custom Secret Fire glowing particle types.
 */
public final class SecretFireParticles {
    public static final ParticleType<ColorParticleOption> GLOW_ORB = FabricParticleTypes.complex(
            true,
            ColorParticleOption::codec,
            ColorParticleOption::streamCodec
    );

    public static final ParticleType<ColorParticleOption> STAR_SPARK = FabricParticleTypes.complex(
            true,
            ColorParticleOption::codec,
            ColorParticleOption::streamCodec
    );

    public static final ParticleType<ColorParticleOption> ASH_FLAKE = FabricParticleTypes.complex(
            true,
            ColorParticleOption::codec,
            ColorParticleOption::streamCodec
    );

    private SecretFireParticles() {
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.PARTICLE_TYPE,
                Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "glow_orb"),
                GLOW_ORB
        );
        Registry.register(
                BuiltInRegistries.PARTICLE_TYPE,
                Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "star_spark"),
                STAR_SPARK
        );
        Registry.register(
                BuiltInRegistries.PARTICLE_TYPE,
                Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "ash_flake"),
                ASH_FLAKE
        );
    }
}

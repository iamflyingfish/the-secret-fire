package com.secretfire.worldgen;

import net.minecraft.resources.Identifier;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Thread-local seed bridge for pre-26.3 RandomState wiring (< 26.3) so
 * DeadEarthGeologyDensityFunction and DeadEarthClimateDensityFunction receive
 * the exact same world-seed-derived long as MC 26.3's CompileContext.createRandom(SEED_SALT).
 */
public final class DeadEarthSeedContext {
    public static final Identifier SEED_SALT =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_geology");
    public static final long DEFAULT_SEED = 0x5E2E7F19A4B3C1D7L;

    private static final ThreadLocal<Deque<Long>> SEED_STACK = ThreadLocal.withInitial(ArrayDeque::new);

    private DeadEarthSeedContext() {
    }

    public static void push(long seed) {
        SEED_STACK.get().push(seed);
    }

    public static void pop() {
        Deque<Long> stack = SEED_STACK.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            SEED_STACK.remove();
        }
    }

    public static boolean hasSeed() {
        return !SEED_STACK.get().isEmpty();
    }

    public static long currentSeed() {
        Deque<Long> stack = SEED_STACK.get();
        return stack.isEmpty() ? DEFAULT_SEED : stack.peek();
    }
}

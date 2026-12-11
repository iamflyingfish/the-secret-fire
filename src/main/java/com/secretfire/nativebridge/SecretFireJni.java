package com.secretfire.nativebridge;

/**
 * Package-private raw JNI declaration holder for secret_fire_core.
 * Always invoked strictly behind {@link SecretFireBridge} after {@link NativeLoader#isLoaded()} checks.
 */
final class SecretFireJni {
    private SecretFireJni() {}

    static native void onResetRuntimeState();

    static native long evaluateBossTactic(
            int bossId,
            long worldTick,
            float dist,
            float dy,
            float strafeVel,
            float radialVel,
            int shieldUpTicks,
            boolean isUsingItem,
            boolean emberLanternActive,
            boolean emberShieldActive,
            float bossHpRatio,
            float postureRatio,
            boolean tunnelBlocked,
            int cooldownMask
    );

    static native void recordBossSwingOutcome(
            int bossId,
            long worldTick,
            boolean hitLanded,
            boolean playerDodged
    );

    static native void removeBossAiState(int bossId);

    static native boolean isAscensionUnlocked();

    static native void setAscensionUnlocked(boolean unlocked);

    static native boolean hasVisitedDeadEarth();

    static native void setVisitedDeadEarth(boolean visited);

    static native boolean isWatchmanDefeated();

    static native void setWatchmanDefeated(boolean defeated);

    static native boolean isMainHearthRekindled();

    static native void setMainHearthRekindled(boolean rekindled);

    static native boolean isRelayPodDropped();

    static native boolean tryClaimRelayPodDrop();

    static native boolean isRelayTabletDiscovered();

    static native boolean hasHeardDistantPulse();

    static native boolean tryClaimDistantPulse();

    static native boolean hasWitnessedWatchmanHesitation();

    static native void setWitnessedWatchmanHesitation(boolean witnessed);

    static native String onItemThrownInFire(
            long dimHash,
            int x,
            int y,
            int z,
            int entityId,
            String itemId,
            String playerUuid,
            String playerName,
            long worldTime,
            boolean isStormy,
            boolean redstoneNoise,
            int nearbyMobs,
            boolean hasTarget,
            double targetDx,
            double targetDy,
            double targetDz,
            double playerX,
            double playerZ
    );

    static native String onFireTick(
            long dimHash,
            int x,
            int y,
            int z,
            long worldTime,
            boolean isStormy,
            boolean redstoneNoise,
            int nearbyMobs,
            boolean playerNearby,
            String nearestPlayerUuid,
            String nearestPlayerName,
            double playerX,
            double playerY,
            double playerZ,
            int trialEnemiesAlive,
            double trialPlayerDist
    );

    static native String onPlayerGraceTick(
            String playerUuid,
            long worldTime,
            double playerX,
            double playerY,
            double playerZ
    );

    static native String onRightClickFire(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            long worldTime,
            float healthRatio,
            int lanternCharge,
            boolean isNight,
            boolean isRaining,
            boolean tyrantDefeated
    );

    static native String onCommunionQuery(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            float playerHealth,
            float playerMaxHealth,
            float healthRatio,
            boolean isRaining,
            boolean isNight,
            int lanternState,
            boolean isRemote,
            int bondScore,
            long worldTime,
            String question,
            boolean hasAncientCity,
            double cityDx,
            double cityDy,
            double cityDz,
            boolean hasStronghold,
            double strongholdDx,
            double strongholdDy,
            double strongholdDz,
            boolean hasOre,
            double oreDx,
            double oreDy,
            double oreDz,
            double playerX,
            double playerZ
    );

    static native int getBondScore(String playerUuid);

    static native String onCommunionClose(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            boolean isRemote
    );

    static native String onLanternFillAtFire(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            double playerX,
            double playerY,
            double playerZ,
            long worldTime
    );

    static native String onLanternHeldTick(
            String playerUuid,
            int charge,
            double px,
            double py,
            double pz,
            long worldTime,
            boolean heldInHand,
            boolean consumeChargeNow,
            boolean hasOreVein,
            double oreX,
            double oreY,
            double oreZ
    );

    static native String onLanternKill(
            String playerUuid,
            int currentCharge,
            double px,
            double py,
            double pz
    );

    static native String onLanternRemoteCommunion(
            long dimHash,
            String playerUuid,
            String playerName,
            int charge,
            double px,
            double py,
            double pz,
            long worldTime
    );

    static native String onLanternSanctuaryTick(
            String playerUuid,
            double lx,
            double ly,
            double lz,
            long worldTime
    );

    static native String onLanternShieldActivate(
            String playerUuid,
            int currentCharge,
            double px,
            double py,
            double pz
    );

    static native String onLanternShieldTick(
            double px,
            double py,
            double pz,
            long worldTime,
            int currentCharge,
            double domeRadius
    );

    static native String onLanternShieldParry(
            double ix,
            double iy,
            double iz,
            double px,
            double py,
            double pz
    );

    static native String onLanternShieldDischarge(
            double px,
            double py,
            double pz
    );

    static native double getShieldRadius(String playerUuid);

    static native int getShieldHoldCostPerSec(String playerUuid);

    static native boolean canShieldReflect(String playerUuid);

    static native boolean hasShieldRegenAura(String playerUuid);

    static native String onLanternShieldDeflect(
            double ix,
            double iy,
            double iz,
            double nx,
            double ny,
            double nz
    );

    static native String onAltarIgnited(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            boolean usedCoal,
            long worldTime
    );

    static native boolean onLoadMemory(String path);

    static native boolean onSaveMemory(String path);

    static native String onCosmicVisionChoice(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            int choice,
            long worldTime,
            boolean remote
    );

    static native String onWorldNightTick(
            long dimHash,
            long worldTime,
            long timeOfDay,
            boolean isClearWeather,
            int maxBondOnline,
            boolean hasPlayers
    );

    static native String onForceSparkShower(long dimHash, long worldTime);

    static native boolean isSparkShowerActive(long dimHash);

    static native String getCosmicVow(String playerUuid);

    static native boolean isTyrantDefeated(String playerUuid);

    static native void setTyrantDefeated(String playerUuid, boolean defeated);

    static native boolean hasWhiteFlameGrace(String playerUuid, long worldTime);

    static native int getStarIronForged(String playerUuid);

    static native boolean tryClaimOpeningMeteor();

    static native boolean hasSeenOpeningMeteor();

    static native String onAltarRekindled(
            String dimension,
            int x,
            int y,
            int z,
            String playerUuid,
            long worldTime
    );

    static native String getUnlockedRecordsJson();

    static native String pollEnvironmentalWhisper(
            String playerUuid,
            int lanternCharge,
            boolean isNight,
            boolean isStormy,
            long worldTime,
            boolean playerDiedCold,
            double px,
            double py,
            double pz
    );

    static native String tickSilenceEclipse(
            long worldTime,
            String playerUuid,
            int maxBondOnline,
            double px,
            double py,
            double pz
    );

    static native String getSilenceEclipseState();

    static native int getRekindledAltarCount();

    static native boolean isSilenceEclipseCleared();

    static native String onTabletRead(int tabletId, String playerUuid);

    static native String getDiscoveredTabletsJson();

    static native int getDiscoveredTabletCount();

    static native boolean isWatchmanKilledBeforeTruth();

    static native boolean isWatchmanUnlockedViaTethers();

    static native void setWatchmanUnlockedViaTethers(boolean unlocked);

    static native String getWatchmanFinalWhisper();

    static native void setPlayerHoldsRiftSeal(String playerUuid, boolean held);

    static native String getTabletSeekerNote(int tabletId);

    static native int onStructureHearthLit(
            String kind,
            String dimension,
            int x,
            int y,
            int z,
            String playerUuid
    );

    static native int getLitObservatoriesCount();

    static native int getLitFoundriesCount();

    // Zero-allocation batch terrain & spatial vibration grid JNI entry points
    static native int sampleDeadEarthClimateBatch(
            long seed,
            boolean humidityMode,
            int minX,
            int stepX,
            int sizeX,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outCols
    );

    static native int sampleDeadEarthGeologyVolumeBatch(
            long seed,
            int minX,
            int stepX,
            int sizeX,
            int minY,
            int stepY,
            int sizeY,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outDensities
    );

    static native int sampleDeadEarthChunkColumns(
            long seed,
            int baseX,
            int baseZ,
            float[] outPacked
    );

    static native int matchSeismicSpatialGrid(
            int hunterCount,
            double[] hunterX,
            double[] hunterY,
            double[] hunterZ,
            float[] hunterRange,
            int emitterCount,
            double[] emitterX,
            double[] emitterY,
            double[] emitterZ,
            float[] emitterRadius,
            int[] outMatchedIdx
    );

    static native void thermalReset();

    static native int thermalTickDecay(long worldTick, float decayFactor);

    static native int thermalDepositBatch(
            int count,
            double[] xs,
            double[] ys,
            double[] zs,
            float[] heats,
            int[] kinds,
            long worldTick
    );

    static native int thermalQueryBatch(
            int agentCount,
            double[] ax,
            double[] ay,
            double[] az,
            float[] aranges,
            double[] outTx,
            double[] outTy,
            double[] outTz,
            float[] outHeat,
            int[] outKind
    );

    static native void magneticReset();

    static native int magneticUpsertNode(
            double x,
            double y,
            double z,
            float strength,
            int polarity,
            float radius,
            long expiryTick
    );

    static native int magneticTickPrune(long worldTick);

    static native int magneticQueryBatch(
            int count,
            double[] ex,
            double[] ey,
            double[] ez,
            float[] ferricMass,
            float[] outFx,
            float[] outFy,
            float[] outFz,
            float[] outFlux,
            int[] outPolarity
    );

    static native int voxelSwarmLayout(int[] outUvs);

    static native void voxelSwarmInit(int entityId, float playerX, float playerY, float playerZ, int[] skinRgb);

    static native void voxelSwarmSetBlockPalette(int entityId, int[] blockRgb);

    static native int voxelSwarmStep(int entityId, float[] input, float[] outPacked);

    static native void voxelSwarmImpact(int entityId, float strength);

    static native void voxelSwarmRemove(int entityId);
}

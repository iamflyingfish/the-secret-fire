package com.secretfire.item;

import com.secretfire.block.EmberLanternBlock;
import com.secretfire.block.EmberLanternBlockEntity;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.world.CommandExecutor;
import com.secretfire.world.EmberShieldManager;
import com.secretfire.world.SparkShowerManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.List;
import java.util.function.Consumer;

/**
 * Seyyar Fener (secretfire:ember_lantern):
 * Portable vessel of the Eternal Flame holding 0..100 ember charge.
 * Works underwater, reveals hidden threats, echoes concealed ore veins below Y=40,
 * opens remote Communion (15 charge), and deploys as a 6-block Sanctuary Anchor (Shift + Right-Click).
 */
public class EmberLanternItem extends Item {
    public static final int MAX_CHARGE = 100;
    public static final int REMOTE_COMMUNION_COST = 15;
    private static final int USE_DURATION_TICKS = 72000;
    private static final int SHIELD_HOLD_THRESHOLD_TICKS = 4;
    private static final int TRUTH_AURA_INTERVAL_TICKS = 40;
    private static final int ORE_ECHO_INTERVAL_TICKS = 35;
    private static final int ORE_SCAN_RADIUS = 12;

    public EmberLanternItem(Properties properties) {
        super(properties);
    }

    public static boolean hasLastEmber(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(SecretFireItems.HAS_LAST_EMBER));
    }

    public static void setLastEmber(ItemStack stack, boolean active) {
        if (!stack.isEmpty() && stack.getItem() instanceof EmberLanternItem) {
            stack.set(SecretFireItems.HAS_LAST_EMBER, active);
        }
    }

    public static boolean hasEternalEmber(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(SecretFireItems.ETERNAL_EMBER));
    }

    public static void setEternalEmber(ItemStack stack, boolean active) {
        if (!stack.isEmpty() && stack.getItem() instanceof EmberLanternItem) {
            stack.set(SecretFireItems.ETERNAL_EMBER, active);
            if (active) {
                stack.set(SecretFireItems.EMBER_CHARGE, MAX_CHARGE);
                stack.set(DataComponents.CUSTOM_MODEL_DATA,
                        new CustomModelData(List.of((float) MAX_CHARGE), List.of(), List.of(), List.of()));
            }
        }
    }

    public static boolean isShuttered(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(SecretFireItems.LANTERN_SHUTTERED));
    }

    public static void setShuttered(ItemStack stack, boolean shuttered) {
        if (!stack.isEmpty() && stack.getItem() instanceof EmberLanternItem) {
            stack.set(SecretFireItems.LANTERN_SHUTTERED, shuttered);
        }
    }

    public static int getCharge(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof EmberLanternItem)) {
            return 0;
        }
        if (hasEternalEmber(stack)) {
            return MAX_CHARGE;
        }
        Integer val = stack.get(SecretFireItems.EMBER_CHARGE);
        return val != null ? Mth.clamp(val, 0, MAX_CHARGE) : 0;
    }

    /**
     * Deterministic irregular flicker envelope [0..1] for low-fuel Seyyar Fener (< 25% sputter, < 5% momentary blackout).
     */
    public static float computeLowFuelFlicker(int charge, long timeMillis) {
        if (charge <= 0) {
            return 0.0f;
        }
        if (charge >= 25) {
            return 1.0f;
        }
        double sec = (timeMillis & 0xFFFFFFL) * 0.001;
        double chaos = 0.50
                + 0.24 * Math.sin(sec * 17.3)
                + 0.16 * Math.sin(sec * 31.7 + 1.1)
                + 0.10 * Math.cos(sec * 53.1 + 2.4);
        if (charge < 5) {
            // Brief irregular blackout pockets (~16% duty) punctuated by weak sputtering flare-ups
            double phase = (sec * 0.58 + 0.15 * Math.sin(sec * 1.9)) % 1.0;
            if (phase < 0.0) phase += 1.0;
            if (phase > 0.72 && phase < 0.89) {
                return 0.0f;
            }
            return Mth.clamp((float) (0.24 + 0.68 * chaos), 0.12f, 0.92f);
        }
        float severity = 1.0f - (charge / 25.0f);
        float minFloor = Mth.lerp(severity, 0.74f, 0.26f);
        return Mth.clamp((float) Mth.lerp(chaos, minFloor, 1.0f), minFloor, 1.0f);
    }

    public static void setCharge(ItemStack stack, int charge) {
        if (stack.isEmpty() || !(stack.getItem() instanceof EmberLanternItem)) {
            return;
        }
        int clamped = hasEternalEmber(stack) ? MAX_CHARGE : Mth.clamp(charge, 0, MAX_CHARGE);
        stack.set(SecretFireItems.EMBER_CHARGE, clamped);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(List.of((float) clamped), List.of(), List.of(), List.of()));
    }

    /**
     * Resolves player's Seyyar Fener state for Communion HUD & Rust context:
     * -1 = none carried, 0 = empty (charge == 0), 1 = partially charged (1..99), 2 = full (100).
     */
    public static int resolveLanternState(Player player) {
        if (player == null) {
            return -1;
        }
        int bestCharge = -1;
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem) {
            bestCharge = Math.max(bestCharge, getCharge(main));
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem) {
            bestCharge = Math.max(bestCharge, getCharge(off));
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.getItem() instanceof EmberLanternItem) {
                bestCharge = Math.max(bestCharge, getCharge(stack));
            }
        }
        if (bestCharge < 0) {
            return -1;
        }
        if (bestCharge == 0) {
            return 0;
        }
        return bestCharge >= MAX_CHARGE ? 2 : 1;
    }

    public static ItemStack findHeldOrCarriedLantern(Player player, boolean requireUnfull) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem && (!requireUnfull || getCharge(main) < MAX_CHARGE)) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem && (!requireUnfull || getCharge(off) < MAX_CHARGE)) {
            return off;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack candidate = inv.getItem(i);
            if (candidate.getItem() instanceof EmberLanternItem
                    && (!requireUnfull || getCharge(candidate) < MAX_CHARGE)) {
                return candidate;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !context.isSecondaryUseActive()) {
            return InteractionResult.PASS;
        }

        Level level = context.getLevel();
        BlockPlaceContext placeContext = new BlockPlaceContext(context);
        BlockPos placePos = placeContext.getClickedPos();
        BlockState existing = level.getBlockState(placePos);
        if (!existing.canBeReplaced(placeContext)) {
            return InteractionResult.FAIL;
        }

        int charge = getCharge(context.getItemInHand());
        BlockState lanternState = SecretFireBlocks.EMBER_LANTERN_BLOCK.getStateForPlacement(placeContext);
        if (lanternState == null) {
            lanternState = SecretFireBlocks.EMBER_LANTERN_BLOCK.defaultBlockState();
        }
        lanternState = lanternState.setValue(EmberLanternBlock.CHARGE_STAGE, EmberLanternBlock.stageForCharge(charge));

        if (!level.isClientSide()) {
            level.setBlock(placePos, lanternState, 3);
            if (level.getBlockEntity(placePos) instanceof EmberLanternBlockEntity blockEntity) {
                blockEntity.copyFromItem(context.getItemInHand());
            }
            level.playSound(
                    null,
                    placePos,
                    SoundEvents.LANTERN_PLACE,
                    SoundSource.BLOCKS,
                    0.95f,
                    0.95f
            );
            if (!player.isCreative()) {
                context.getItemInHand().shrink(1);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return USE_DURATION_TICKS;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BLOCK;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
                ItemStack stack = player.getItemInHand(hand);
                int charge = getCharge(stack);
                InteractionHand otherHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                ItemStack fuelStack = player.getItemInHand(otherHand);
                int fuelGain = fuelStack.is(SecretFireItems.PYROCLASTIC_GLAND) ? 55
                        : (fuelStack.is(SecretFireItems.THERMONITE_CRYSTAL) ? 45
                        : (fuelStack.is(SecretFireItems.PYRITE_INGOT) || fuelStack.is(SecretFireItems.METEORIC_CARBON) ? 25
                        : (fuelStack.is(SecretFireItems.SULFUR_CHUNK) ? 20
                        : (fuelStack.is(SecretFireItems.METHANE_SHARD) ? 15 : 0))));
                if (fuelGain > 0 && charge < MAX_CHARGE && !hasEternalEmber(stack)) {
                    int nextCharge = Math.min(MAX_CHARGE, charge + fuelGain);
                    setCharge(stack, nextCharge);
                    if (!player.isCreative()) {
                        fuelStack.shrink(1);
                    }
                    sp.getInventory().setChanged();
                    serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                            SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.58f, 1.16f);
                    serverLevel.sendParticles(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082),
                            sp.getX(), sp.getY() + 1.1, sp.getZ(),
                            10, 0.25, 0.25, 0.25, 0.05
                    );
                    sp.sendOverlayMessage(
                            Component.translatable("item.secretfire.ember_lantern.quick_refuel", nextCharge)
                                    .withStyle(s -> s.withColor(0xFFE082))
                    );
                    return InteractionResult.SUCCESS;
                }
                String vow = SecretFireBridge.getCosmicVow(sp.getUUID().toString());
                if ("seeker".equals(vow) && charge >= 4 && !fuelStack.isEmpty()) {
                    if (com.secretfire.world.VowAbilityManager.triggerSeekerOrePulse(serverLevel, sp, 20)) {
                        setCharge(stack, charge - 4);
                        sp.getInventory().setChanged();
                        return InteractionResult.SUCCESS;
                    }
                }
                // Toggle thermal shutter for Hypothermic Stealth when offhand is not fuel
                boolean nextShuttered = !isShuttered(stack);
                setShuttered(stack, nextShuttered);
                sp.getInventory().setChanged();
                serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                        nextShuttered ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN,
                        SoundSource.PLAYERS, 0.52f, nextShuttered ? 0.85f : 1.18f);
                sp.sendOverlayMessage(Component.translatable(
                        nextShuttered ? "item.secretfire.ember_lantern.shutter_closed"
                                : "item.secretfire.ember_lantern.shutter_open"
                ).withStyle(s -> s.withColor(nextShuttered ? 0x7EC8E3 : 0xFFE082)));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseTicks) {
        if (level.isClientSide()
                || !(livingEntity instanceof ServerPlayer sp)
                || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        int elapsed = getUseDuration(stack, livingEntity) - remainingUseTicks;
        if (elapsed == SHIELD_HOLD_THRESHOLD_TICKS) {
            int charge = getCharge(stack);
            if (charge >= EmberShieldManager.MIN_CHARGE) {
                setCharge(stack, charge - EmberShieldManager.ACTIVATION_COST);
                sp.getInventory().setChanged();
                EmberShieldManager.activate(serverLevel, sp, charge);
            } else {
                String json = SecretFireBridge.onLanternShieldActivate(
                        sp.getUUID().toString(),
                        charge,
                        sp.getX(),
                        sp.getY(),
                        sp.getZ()
                );
                List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
                if (!cmds.isEmpty()) {
                    CommandExecutor.executeAll(serverLevel, cmds);
                }
                sp.stopUsingItem();
            }
            return;
        }

        if (elapsed > SHIELD_HOLD_THRESHOLD_TICKS && EmberShieldManager.isShieldActive(sp)) {
            int activeTicks = elapsed - SHIELD_HOLD_THRESHOLD_TICKS;
            if (activeTicks > 0 && activeTicks % 20 == 0) {
                int current = getCharge(stack);
                if (current <= 0) {
                    EmberShieldManager.deactivate(serverLevel, sp, false);
                    sp.stopUsingItem();
                } else {
                    int drainPerSec = EmberShieldManager.getHoldDrainPerSec(sp);
                    int remaining = Math.max(0, current - drainPerSec);
                    setCharge(stack, remaining);
                    sp.getInventory().setChanged();
                }
            }
        }
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeLeft) {
        if (!level.isClientSide()
                && livingEntity instanceof ServerPlayer sp
                && level instanceof ServerLevel serverLevel
                && EmberShieldManager.isShieldActive(sp)) {
            EmberShieldManager.deactivate(serverLevel, sp, true);
        }
        return super.releaseUsing(stack, level, livingEntity, timeLeft);
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot) {
        if (!(entity instanceof ServerPlayer player) || !player.isAlive()) {
            return;
        }
        if (!hasEternalEmber(stack) && SecretFireBridge.isMainHearthRekindled()) {
            setEternalEmber(stack, true);
            player.getInventory().setChanged();
        }
        int charge = getCharge(stack);
        long worldTime = level.getGameTime();
        boolean inHand = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;

        // Passive sky-charging during Spark Shower nights (+2 every 60 ticks under open sky)
        if (charge < MAX_CHARGE
                && SparkShowerManager.isSparkShowerActive(level)
                && level.canSeeSky(player.blockPosition())
                && ((worldTime + player.getId()) % 60 == 0)) {
            charge = Math.min(MAX_CHARGE, charge + 2);
            setCharge(stack, charge);
            player.getInventory().setChanged();
            spawnSkyAbsorptionSparks(level, player, inHand);
        }

        if (charge <= 0) {
            return;
        }

        boolean consumeNow = inHand && ((worldTime + player.getId()) % TRUTH_AURA_INTERVAL_TICKS == 0);

        boolean shouldScanOre = player.getY() < 40.0
                && ((worldTime + player.getId()) % ORE_ECHO_INTERVAL_TICKS == 0);
        BlockPos orePos = shouldScanOre ? findNearestConcealedOre(level, player.blockPosition(), ORE_SCAN_RADIUS) : null;

        if (!consumeNow && orePos == null) {
            return;
        }

        String json = SecretFireBridge.onLanternHeldTick(
                player.getUUID().toString(),
                charge,
                player.getX(),
                player.getY(),
                player.getZ(),
                worldTime,
                inHand,
                consumeNow,
                orePos != null,
                orePos != null ? orePos.getX() + 0.5 : 0.0,
                orePos != null ? orePos.getY() + 0.5 : 0.0,
                orePos != null ? orePos.getZ() + 0.5 : 0.0
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    private static void spawnSkyAbsorptionSparks(ServerLevel level, ServerPlayer player, boolean inHand) {
        double cx = player.getX();
        double cy = player.getY() + (inHand ? 1.18 : 0.95);
        double cz = player.getZ();
        ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        for (int i = 0; i < 4; i++) {
            double ang = (i / 4.0) * Math.PI * 2.0 + (level.getGameTime() * 0.15);
            double px = cx + Math.cos(ang) * 0.42;
            double pz = cz + Math.sin(ang) * 0.42;
            level.sendParticles(spark, px, cy + 0.45, pz, 0, -Math.cos(ang) * 0.04, -0.06, -Math.sin(ang) * 0.04, 1.0);
        }
        level.sendParticles(gold, cx, cy, cz, 2, 0.18, 0.14, 0.18, 0.01);
    }

    private static BlockPos findNearestConcealedOre(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        int bestDistSq = Integer.MAX_VALUE;
        int minY = Math.max(level.getMinY(), center.getY() - radius);
        int maxY = Math.min(level.getMaxY() - 1, center.getY() + radius);
        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            int chunkMinX = cx << 4;
            int chunkMaxX = chunkMinX + 15;
            int clampedMinX = Math.max(center.getX() - radius, chunkMinX);
            int clampedMaxX = Math.min(center.getX() + radius, chunkMaxX);
            int minDx = clampAxisDist(center.getX(), clampedMinX, clampedMaxX);
            if (minDx * minDx >= bestDistSq) {
                continue;
            }
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                int chunkMinZ = cz << 4;
                int chunkMaxZ = chunkMinZ + 15;
                int clampedMinZ = Math.max(center.getZ() - radius, chunkMinZ);
                int clampedMaxZ = Math.min(center.getZ() + radius, chunkMaxZ);
                int minDz = clampAxisDist(center.getZ(), clampedMinZ, clampedMaxZ);
                if (minDx * minDx + minDz * minDz >= bestDistSq) {
                    continue;
                }

                var chunk = level.getChunk(cx, cz);
                var sections = chunk.getSections();
                int minSec = chunk.getSectionIndex(minY);
                int maxSec = chunk.getSectionIndex(maxY);

                for (int secIdx = minSec; secIdx <= maxSec; secIdx++) {
                    var section = sections[secIdx];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(EmberLanternItem::isValuableOre)) {
                        continue;
                    }
                    int secMinY = Math.max(minY, chunk.getSectionYFromSectionIndex(secIdx) << 4);
                    int secMaxY = Math.min(maxY, (chunk.getSectionYFromSectionIndex(secIdx) << 4) + 15);
                    int minDy = clampAxisDist(center.getY(), secMinY, secMaxY);
                    if (minDx * minDx + minDz * minDz + minDy * minDy >= bestDistSq) {
                        continue;
                    }

                    for (int x = clampedMinX; x <= clampedMaxX; x++) {
                        int dx = x - center.getX();
                        int dx2 = dx * dx;
                        if (dx2 >= bestDistSq) continue;
                        for (int z = clampedMinZ; z <= clampedMaxZ; z++) {
                            int dz = z - center.getZ();
                            int xz2 = dx2 + dz * dz;
                            if (xz2 >= bestDistSq) continue;
                            for (int y = secMinY; y <= secMaxY; y++) {
                                int dy = y - center.getY();
                                int d2 = xz2 + dy * dy;
                                if (d2 >= bestDistSq) continue;

                                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                if (isValuableOre(state)) {
                                    cursor.set(x, y, z);
                                    if (isConcealed(level, cursor, neighbor)) {
                                        bestDistSq = d2;
                                        best = cursor.immutable();
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    private static int clampAxisDist(int coord, int min, int max) {
        if (coord < min) return min - coord;
        if (coord > max) return coord - max;
        return 0;
    }

    private static boolean isValuableOre(BlockState state) {
        return state.is(SecretFireBlocks.EMBER_METEORITE)
                || state.is(Blocks.DIAMOND_ORE)
                || state.is(Blocks.DEEPSLATE_DIAMOND_ORE)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.EMERALD_ORE)
                || state.is(Blocks.DEEPSLATE_EMERALD_ORE)
                || state.is(Blocks.GOLD_ORE)
                || state.is(Blocks.DEEPSLATE_GOLD_ORE)
                || state.is(Blocks.NETHER_GOLD_ORE);
    }

    private static boolean isConcealed(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos neighbor) {
        for (Direction dir : Direction.values()) {
            neighbor.setWithOffset(pos, dir);
            if (level.getBlockState(neighbor).isAir()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Component getName(ItemStack stack) {
        int charge = getCharge(stack);
        int nameColor = charge > 0 ? 0xFFD54F : 0xE5C483;
        return super.getName(stack).copy().withStyle(style -> style.withColor(nameColor));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        int charge = getCharge(stack);
        int statusColor = charge >= 67
                ? 0xFFEE9C
                : (charge >= 34 ? 0xFFD54F : (charge > 0 ? 0xFF8A50 : 0xE2CBA2));

        int filledPips = Math.round((charge / (float) MAX_CHARGE) * 6.0f);
        StringBuilder meter = new StringBuilder("[");
        for (int i = 0; i < 6; i++) {
            meter.append(i < filledPips ? '■' : '□');
        }
        meter.append("]");

        tooltipAdder.accept(
                com.secretfire.text.Tx.c(com.secretfire.text.Tx.m("secretfire.world.t042", charge))
                        .withStyle(s -> s.withColor(statusColor))
                        .append(com.secretfire.text.Tx.c(meter.toString())
                                .withStyle(s -> s.withColor(charge > 0 ? 0xFFB74D : 0x7A6340)))
        );
        if (hasEternalEmber(stack)) {
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t043⟧")
                    .withStyle(s -> s.withColor(0xFFE082)));
        } else if (hasLastEmber(stack)) {
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t044⟧")
                    .withStyle(s -> s.withColor(0xFFB74D)));
        }
        if (charge > 0) {
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t045⟧")
                    .withStyle(s -> s.withColor(0xEFE6D4)));
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t046⟧")
                    .withStyle(s -> s.withColor(0xCBB690)));
        } else {
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t047⟧")
                    .withStyle(s -> s.withColor(0xEFE6D4)));
            tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t048⟧")
                    .withStyle(s -> s.withColor(0xD8BE90)));
        }
    }

    public int getLightEmission(Player player, ItemStack stack) {
        int charge = getCharge(stack);
        if (charge <= 0) {
            return 0;
        }
        return Math.min(15, 7 + (charge * 8) / MAX_CHARGE);
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        if (hasEternalEmber(stack)) {
            return new Vector3f(1.0f, 0.72f, 0.28f);
        }
        return new Vector3f(1.0f, 0.56f, 0.18f);
    }
}

package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Clean centered mode indicator above the hotbar ("Swarm form" / "Cube form" / "Disguised: <Block>").
 * The 1st-person 3D tumbling voxel perimeter border is rendered in true 3D by VoxelSwarmWorldRenderer.
 */
public final class VoxelSwarmHudOverlay {
    private VoxelSwarmHudOverlay() {}

    public static void render(GuiGraphicsExtractor guiGraphics, DeltaTracker deltaTracker) {
        if (!ClientVoxelSwarmState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || GfxBridge.currentScreen(mc) != null) {
            return;
        }

        Component label = ClientVoxelSwarmState.getStatusLabel();
        if (!label.getString().isEmpty()) {
            int sw = mc.getWindow().getGuiScaledWidth();
            int sh = mc.getWindow().getGuiScaledHeight();
            int tw = mc.font.width(label);
            int lx = (sw - tw) / 2;
            int ly = sh - 44;
            guiGraphics.text(mc.font, label, lx, ly, 0xFFF4F6FA, true);
        }
    }
}

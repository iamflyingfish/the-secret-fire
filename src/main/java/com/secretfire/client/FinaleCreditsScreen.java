package com.secretfire.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Closing credits shown once Ateşin İmtihanı is won and Commander Eldur is freed: a short epilogue
 * on each crew member's fate, then the credits. Never forced: ESC skips at any time, Space or a
 * click speeds it up, and the game simply continues afterwards.
 */
public final class FinaleCreditsScreen extends Screen {
    private static final int COL_BACKDROP = 0xF2050407;
    private static final int COL_TITLE = 0xFFFFC76A;
    private static final int COL_HEADING = 0xFFE89A3C;
    private static final int COL_BODY = 0xFFE6DCCB;
    private static final int COL_HINT = 0x998C8070;
    private static final float SCROLL_PX_PER_SEC = 24.0f;
    private static final float FAST_MULTIPLIER = 5.0f;
    private static final int LINE_H = 12;
    private static final int GAP_H = 14;

    private static int pendingOpenTicks = -1;

    private enum Style { TITLE, HEADING, BODY, GAP }

    private record Line(String text, Style style) {}

    private final List<Line> lines;
    private float scrollPx = 0.0f;
    private long lastFrameNanos = 0L;
    private boolean fast = false;
    private boolean finished = false;
    private int contentHeight = 0;

    /** Opens the credits after {@code delayTicks} client ticks (lets the victory whisper play first). */
    public static void schedule(int delayTicks) {
        pendingOpenTicks = Math.max(0, delayTicks);
    }

    public static void tickPending(Minecraft client) {
        if (pendingOpenTicks < 0) {
            return;
        }
        if (pendingOpenTicks > 0) {
            pendingOpenTicks--;
            return;
        }
        pendingOpenTicks = -1;
        if (client != null && client.player != null) {
            client.setScreenAndShow(new FinaleCreditsScreen());
        }
    }

    public FinaleCreditsScreen() {
        super(Component.translatable("screen.secretfire.finale_credits.title"));
        this.lines = buildLines();
        for (Line line : lines) {
            contentHeight += line.style() == Style.GAP ? GAP_H : LINE_H;
        }
    }

    private static List<Line> buildLines() {
        List<Line> l = new ArrayList<>();
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line01"), Style.TITLE));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line02"), Style.BODY));
        l.add(gap());
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line03"), Style.HEADING));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line04"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line05"), Style.HEADING));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line06"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line07"), Style.HEADING));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line08"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line09"), Style.HEADING));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line10"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line11"), Style.HEADING));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line12"), Style.BODY));
        l.add(gap());
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line13"), Style.BODY));
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line14"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line15"), Style.BODY));
        l.add(gap());
        l.add(gap());
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line16"), Style.HEADING));
        l.add(new Line("Metehan", Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line17"), Style.BODY));
        l.add(gap());
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line18"), Style.BODY));
        l.add(gap());
        l.add(new Line(com.secretfire.text.Tx.s("secretfire.credits.line19"), Style.BODY));
        return l;
    }

    
    private static Line gap() {
        return new Line("", Style.GAP);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void tick() {
        if (finished) {
            this.onClose();
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, COL_BACKDROP);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        if (lastFrameNanos != 0L) {
            float dt = Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
            scrollPx += dt * SCROLL_PX_PER_SEC * (fast ? FAST_MULTIPLIER : 1.0f);
        }
        lastFrameNanos = now;

        // Content starts just below the screen and scrolls up; close once it has fully passed.
        int y = Math.round(this.height - scrollPx);
        if (y + contentHeight < -LINE_H * 3) {
            finished = true;
            return;
        }

        int midX = this.width / 2;
        for (Line line : lines) {
            if (line.style() == Style.GAP) {
                y += GAP_H;
                continue;
            }
            if (y > -LINE_H && y < this.height) {
                int color = switch (line.style()) {
                    case TITLE -> COL_TITLE;
                    case HEADING -> COL_HEADING;
                    default -> COL_BODY;
                };
                int alpha = fadeAlpha(y);
                Component text = Component.literal(line.text());
                g.text(this.font, text, midX - this.font.width(text) / 2, y, withAlpha(color, alpha), false);
            }
            y += LINE_H;
        }

        Component hint = Component.translatable("secretfire.credits.t001");
        g.text(this.font, hint, this.width - this.font.width(hint) - 8, this.height - 14, COL_HINT, false);
    }

    /** Soft fade at the top and bottom edges of the screen. */
    private int fadeAlpha(int y) {
        float edge = 36.0f;
        float top = Mth.clamp(y / edge, 0.0f, 1.0f);
        float bottom = Mth.clamp((this.height - y) / edge, 0.0f, 1.0f);
        return Math.round(255 * Math.min(top, bottom));
    }

    private static int withAlpha(int argb, int alpha) {
        int baseAlpha = (argb >>> 24) & 0xFF;
        int a = Math.round(baseAlpha * (alpha / 255.0f));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) {
            fast = !fast;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        fast = !fast;
        return true;
    }
}

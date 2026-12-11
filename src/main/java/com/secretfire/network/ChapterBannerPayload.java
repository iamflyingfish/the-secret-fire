package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * S2C animasyonlu bölüm başlığı HUD tetikleme paketi (Bölüm I - IV ve Son: Ateşin İmtihanı).
 */
public record ChapterBannerPayload(int chapter) implements CustomPacketPayload {
    /** Chapter number used for the finale banner ("Son" / "Ateşin İmtihanı"). */
    public static final int FINALE_CHAPTER = 5;

    public static final Type<ChapterBannerPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "chapter_banner")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ChapterBannerPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> buf.writeVarInt(Mth.clamp(val.chapter(), 1, FINALE_CHAPTER)),
                    buf -> new ChapterBannerPayload(Mth.clamp(buf.readVarInt(), 1, FINALE_CHAPTER))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

package com.openwheelracing.network;

import com.openwheelracing.content.car.ServerLiveryTextures;
import com.openwheelracing.content.menu.CarAssemblyMenu;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class LiveryTransferPayloads {
    private static final Map<ServerPlayer, LiveryTransfer> UPLOADS = new WeakHashMap<>();
    private static LiveryTransfer downloads = new LiveryTransfer();
    private static Object clientSession;

    public record Upload(LiveryTransfer.Chunk chunk) implements CustomPacketPayload {
        public static final Type<Upload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("openwheelracing", "livery_upload_chunk"));
        @Override public Type<Upload> type() { return TYPE; }
    }
    public record Download(LiveryTransfer.Chunk chunk) implements CustomPacketPayload {
        public static final Type<Download> TYPE = new Type<>(Identifier.fromNamespaceAndPath("openwheelracing", "livery_download_chunk"));
        @Override public Type<Download> type() { return TYPE; }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Upload.TYPE, StreamCodec.of((buffer, message) -> message.chunk.write(buffer),
            buffer -> new Upload(LiveryTransfer.Chunk.read(buffer))), (message, context) -> context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsLivery()) return;
                UPLOADS.computeIfAbsent(player, ignored -> new LiveryTransfer()).accept(message.chunk, System.nanoTime()).ifPresent(png -> {
                    try { ServerLiveryTextures.save(player.level().getServer(), png.textureId(), png.bytes()); }
                    catch (java.io.IOException ignored) {}
                });
            }));
        registrar.playToClient(Download.TYPE, StreamCodec.of((buffer, message) -> message.chunk.write(buffer),
            buffer -> new Download(LiveryTransfer.Chunk.read(buffer))), (message, context) -> context.enqueueWork(() -> {
                // Common payload registration must not link Minecraft client classes on a dedicated server.
                try {
                    Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
                    Object instance = minecraft.getMethod("getInstance").invoke(null);
                    Object session = minecraft.getMethod("getConnection").invoke(instance);
                    if (session != clientSession) { downloads = new LiveryTransfer(); clientSession = session; }
                    downloads.accept(message.chunk, System.nanoTime()).ifPresent(png ->
                        OWRNetwork.applyLiveryTextureCache(new OWRNetwork.LiveryTextureCacheMessage(png.textureId(), png.bytes())));
                } catch (ReflectiveOperationException ignored) {}
            }));
    }
}

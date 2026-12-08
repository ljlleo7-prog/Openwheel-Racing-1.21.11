package com.openwheelracing.client.livery;

import com.mojang.blaze3d.platform.NativeImage;
import com.openwheelracing.client.render.OpenwheelCarRenderer;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.network.LiveryTransfer;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Decode sequentially off-thread; keep at most two prepared images and upload one per frame. */
@EventBusSubscriber(modid = "openwheelracing", value = Dist.CLIENT)
public final class SyncedLiveryLoader {
    private record Request(Minecraft minecraft, Object session, String id, byte[] bytes) {}
    private record Prepared(Request request, NativeImage image, byte[] hash) {}
    private static final Map<String, Request> QUEUED = new LinkedHashMap<>();
    private static final Map<String, Request> LATEST = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> LOADED = new ConcurrentHashMap<>();
    private static final ArrayBlockingQueue<Prepared> READY = new ArrayBlockingQueue<>(1);
    private static boolean started;
    private static Object session;

    private SyncedLiveryLoader() {}

    public static void enqueue(Minecraft minecraft, String id, byte[] png) {
        String safe = CarLiveryTexture.sanitize(id);
        if (safe.isEmpty() || png.length > LiveryTransfer.MAX_BYTES || !LiveryTransfer.pngDimensionsMatch(safe, png)) return;
        synchronized (QUEUED) {
            if (session != minecraft.getConnection()) { QUEUED.clear(); LATEST.clear(); session = minecraft.getConnection(); }
            Request request = new Request(minecraft, session, safe, png);
            LATEST.put(safe, request); QUEUED.put(safe, request);
            if (!started) {
                started = true;
                Thread worker = new Thread(SyncedLiveryLoader::decode, "OWR livery decoder"); worker.setDaemon(true); worker.start();
            }
            QUEUED.notifyAll();
        }
    }

    static void invalidate(String id) { LOADED.remove(id); }
    static boolean isPending(String id) { return LATEST.containsKey(id); }

    private static void decode() {
        while (true) {
            NativeImage image = null;
            Request request = null;
            try {
                synchronized (QUEUED) {
                    while (QUEUED.isEmpty()) QUEUED.wait();
                    var iterator = QUEUED.entrySet().iterator(); request = iterator.next().getValue(); iterator.remove();
                }
                if (LATEST.get(request.id) != request) continue;
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(request.bytes);
                if (Arrays.equals(hash, LOADED.get(request.id))) { LATEST.remove(request.id, request); continue; }
                image = NativeImage.read(request.bytes);
                int size = new CarLiveryTexture(request.id).atlasSize();
                if (image.getWidth() != size || image.getHeight() != size || LATEST.get(request.id) != request) {
                    image.close(); image = null; LATEST.remove(request.id, request); continue;
                }
                if (new CarLiveryTexture(request.id).isPicture()) ClientLiveryTextures.normalizePicture(image);
                Files.createDirectories(ClientLiveryTextures.directory(request.minecraft));
                Files.write(ClientLiveryTextures.file(request.minecraft, request.id), request.bytes);
                READY.put(new Prepared(request, image, hash)); image = null;
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            catch (Exception e) {
                if (request != null) LATEST.remove(request.id, request);
                com.mojang.logging.LogUtils.getLogger().warn("Could not decode synced livery", e);
            }
            finally { if (image != null) image.close(); }
        }
    }

    @SubscribeEvent
    public static void upload(RenderFrameEvent.Pre event) {
        Prepared prepared = READY.poll(); if (prepared == null) return;
        Request request = prepared.request;
        if (request.minecraft.getConnection() != request.session || !LATEST.remove(request.id, request)) { prepared.image.close(); return; }
        ClientLiveryTextures.registerPrepared(request.minecraft, request.id, prepared.image);
        LOADED.put(request.id, prepared.hash);
        OpenwheelCarRenderer.invalidateLiveryCache(request.id);
    }
}

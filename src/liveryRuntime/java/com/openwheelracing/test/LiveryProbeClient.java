package com.openwheelracing.test;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import com.openwheelracing.client.livery.ClientLiveryTextures;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.network.LiveryTransferPayloads;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.opengl.GL11;

/** Actual Minecraft renderer and TCP payload handler, never bundled in the release JAR. */
@EventBusSubscriber(modid = "openwheelracing", value = Dist.CLIENT)
public final class LiveryProbeClient {
    private static final String[] PHASES = {"preset", "v1", "v2", "v1", "v2", "preset"};
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static final List<Object> PHASE_REPORTS = new ArrayList<>();
    private static final List<Double> FRAMES = new ArrayList<>(), RENDER = new ArrayList<>(), COLD = new ArrayList<>();
    private static final AtomicLong BYTES = new AtomicLong(), PACKETS = new AtomicLong();
    private static long previousFrame, renderStart, phaseStart, connectedAt;
    private static int phase = -3;
    private static boolean connecting, initialized;
    private static long startBytes, startPackets;

    private static boolean enabled() { return "client".equals(System.getProperty("openwheelracing.liveryBenchmark")); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) throws Exception {
        if (!enabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!connecting && mc.screen instanceof TitleScreen) {
            connecting = true;
            mc.options.enableVsync().set(false); mc.options.framerateLimit().set(260);
            mc.options.renderDistance().set(6); mc.options.simulationDistance().set(5);
            mc.options.pauseOnLostFocus = false; mc.options.hideGui = true;
            ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString("127.0.0.1:25576"),
                new ServerData("Livery probe", "127.0.0.1:25576", ServerData.Type.OTHER), false, null);
        }
        if (mc.player == null || mc.getConnection() == null) return;
        if (mc.screen instanceof PauseScreen) mc.setScreen(null);
        long now = System.nanoTime();
        if (!initialized) {
            initialized = true; connectedAt = now;
            REPORT.put("gpu", GL11.glGetString(GL11.GL_RENDERER));
            REPORT.put("resolution", mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
            REPORT.put("transport", "Dedicated NeoForge server over localhost TCP; normal OWR upload/cache payload handlers");
            var channel = mc.getConnection().getConnection().channel();
            channel.eventLoop().execute(() -> channel.pipeline().addBefore("packet_handler", "livery-probe", new ChannelDuplexHandler() {
                @Override public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
                    if (message instanceof ClientboundCustomPayloadPacket packet && packet.payload() instanceof OWRNetwork.LiveryTextureCacheMessage livery) {
                        PACKETS.incrementAndGet(); BYTES.addAndGet(livery.pngBytes().length);
                    }
                    if (message instanceof ClientboundCustomPayloadPacket packet && packet.payload() instanceof LiveryTransferPayloads.Download livery) {
                        PACKETS.incrementAndGet(); BYTES.addAndGet(livery.chunk().bytes().length);
                    }
                    super.channelRead(context, message);
                }
            }));
            command("grid");
        }
        double elapsed = (now - connectedAt) / 1e9;
        if (phase == -3 && elapsed > 12) { command("upload"); phase = -2; phaseStart = now; }
        else if (phase == -2 && now - phaseStart > 1_000_000_000L) {
            byte[] png = Files.readAllBytes(mc.gameDirectory.toPath().resolve("../runtime-server/openwheelracing/liveries/picture_v2_probe_0.png"));
            REPORT.put("uploadedSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png)));
            OWRNetwork.sendToServer(new OWRNetwork.UploadLiveryTextureMessage("picture_v2_probe_uploaded", png));
            phase = -1; phaseStart = now;
        } else if (phase == -1 && now - phaseStart > 4_000_000_000L) {
            command("verifyupload"); nextPhase();
        } else if (phase >= 0 && phase < PHASES.length && now - phaseStart > 14_000_000_000L) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("phaseStartedAt", java.time.Instant.now().minusNanos(now - phaseStart).toString());
            result.put("phase", PHASES[phase]); result.put("framesMs", stats(FRAMES)); result.put("renderCpuGpuMs", stats(RENDER)); result.put("coldFramesMs", stats(COLD));
            result.put("receivedPngBytes", BYTES.get() - startBytes); result.put("receivedPayloads", PACKETS.get() - startPackets);
            int cars = 0; for (var entity : mc.level.entitiesForRendering()) if (entity instanceof OpenwheelCarEntity) cars++;
            result.put("loadedCars", cars); PHASE_REPORTS.add(result);
            System.out.println("LIVERY_PROBE " + new GsonBuilder().create().toJson(result));
            Screenshot.grab(mc.gameDirectory, "livery-" + phase + "-" + PHASES[phase] + ".png", mc.getMainRenderTarget(), 1, c -> {});
            nextPhase();
        }
    }

    private static void command(String value) { Minecraft.getInstance().getConnection().sendCommand("liveryprobe " + value); }

    private static void nextPhase() throws Exception {
        phase++;
        if (phase == PHASES.length) { finish(); return; }
        FRAMES.clear(); RENDER.clear(); COLD.clear(); previousFrame = 0;
        phaseStart = System.nanoTime(); startBytes = BYTES.get(); startPackets = PACKETS.get();
        command(PHASES[phase]);
    }

    @SubscribeEvent
    public static void pre(RenderFrameEvent.Pre event) {
        if (!enabled()) return;
        var player = Minecraft.getInstance().player;
        if (player != null && initialized) {
            player.setYRot(0); player.yRotO = 0; player.setXRot(22); player.xRotO = 22;
        }
        renderStart = System.nanoTime();
    }

    @SubscribeEvent
    public static void post(RenderFrameEvent.Post event) {
        if (!enabled() || phase < 0 || phase >= PHASES.length) return;
        if (Minecraft.getInstance().screen != null) { previousFrame = 0; return; }
        // Include completed GPU work, not just asynchronous draw submission.
        GL11.glFinish(); long now = System.nanoTime();
        if (previousFrame != 0) {
            double frame = (now - previousFrame) / 1e6;
            if (now - phaseStart > 6_000_000_000L) { FRAMES.add(frame); RENDER.add((now - renderStart) / 1e6); }
            else COLD.add(frame);
        }
        previousFrame = now;
    }

    private static Map<String, Object> stats(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        if (sorted.length == 0) return Map.of("samples", 0);
        return Map.of("samples", sorted.length, "mean", Arrays.stream(sorted).average().orElse(0), "p50", sorted[sorted.length/2],
            "p95", sorted[(int)(sorted.length*.95)], "p99", sorted[(int)(sorted.length*.99)], "max", sorted[sorted.length-1]);
    }

    private static void finish() throws Exception {
        Minecraft mc = Minecraft.getInstance();
        byte[] echoed = Files.readAllBytes(ClientLiveryTextures.file(mc, "picture_v2_probe_uploaded"));
        REPORT.put("echoedSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(echoed)));
        REPORT.put("uploadRoundTripMatches", REPORT.get("uploadedSha256").equals(REPORT.get("echoedSha256")));
        REPORT.put("phases", PHASE_REPORTS);
        var images = ClientLiveryTextures.class.getDeclaredField("IMAGES"); images.setAccessible(true);
        @SuppressWarnings("unchecked") var cached = (Map<String, NativeImage>) images.get(null);
        REPORT.put("nativeImageBytes", cached.values().stream().mapToLong(image -> (long)image.getWidth()*image.getHeight()*4).sum());
        REPORT.put("cachedTextures", cached.size());
        REPORT.put("note", "24 parked grid cars plus any default safety car; stationary camera; 2560x1440 Retina framebuffer; glFinish per frame includes completed GPU work. Not a moving-race or WAN-latency test.");
        Files.writeString(mc.gameDirectory.toPath().resolve("client-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        System.out.println("LIVERY_PROBE COMPLETE " + REPORT.get("uploadRoundTripMatches")); mc.stop();
    }
}

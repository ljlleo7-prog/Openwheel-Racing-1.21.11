package com.openwheelracing.test;

import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.content.car.ServerLiveryTextures;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.menu.CarAssemblyMenu;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWREntities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Development-only source set, excluded from the production JAR. Uses an isolated TCP server/world. */
@EventBusSubscriber(modid = "openwheelracing")
public final class LiveryProbeServer {
    private static final List<OpenwheelCarEntity> CARS = new ArrayList<>();
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static byte[] v1, v2;

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        if (!"server".equals(System.getProperty("openwheelracing.liveryBenchmark"))) return;
        event.getDispatcher().register(Commands.literal("liveryprobe")
            .then(Commands.argument("phase", StringArgumentType.word()).executes(context -> {
                try {
                    run(context.getSource().getPlayerOrException(), StringArgumentType.getString(context, "phase"));
                } catch (Exception e) {
                    throw new IllegalStateException("Livery probe failed", e);
                }
                return 1;
            })));
    }

    private static void run(ServerPlayer player, String phase) throws Exception {
        var server = player.level().getServer();
        var level = player.level();
        level.setDayTime(6000); level.setWeatherParameters(0, 6000, false, false);
        if (v1 == null) {
            v1 = fixture(512); v2 = fixture(1024);
            REPORT.put("v1PngBytes", v1.length); REPORT.put("v2PngBytes", v2.length);
            for (int i = 0; i < 24; i++) {
                ServerLiveryTextures.save(server, "picture_v1_probe_" + i, v1);
                ServerLiveryTextures.save(server, "picture_v2_probe_" + i, v2);
            }
        }
        if (phase.equals("grid")) {
            List<OpenwheelCarEntity> previous = new ArrayList<>();
            for (var entity : level.getAllEntities()) if (entity instanceof OpenwheelCarEntity car) previous.add(car);
            previous.forEach(OpenwheelCarEntity::discard);
            CARS.clear();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(level, 0, 72, -14, java.util.Set.of(), 0, 22, false);
            for (int x = -25; x < 25; x++) for (int z = -20; z < 55; z++) {
                level.setBlockAndUpdate(new BlockPos(x, 63, z), Blocks.SMOOTH_STONE.defaultBlockState());
            }
            for (int i = 0; i < 24; i++) {
                var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
                car.setPos((i % 4 - 1.5) * 4.5, 64.05, 3 + (i / 4) * 6);
                car.setNoGravity(true); car.setTyresFitted(true);
                level.addFreshEntity(car); CARS.add(car);
            }
        } else if (phase.equals("upload")) {
            var data = new SimpleContainerData(3); data.set(2, 2);
            player.containerMenu = new CarAssemblyMenu(99, player.getInventory(), new SimpleContainer(7), data);
        } else if (phase.equals("verifyupload")) {
            byte[] png = ServerLiveryTextures.read(server, "picture_v2_probe_uploaded");
            REPORT.put("uploadBytes", png.length);
            REPORT.put("uploadSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png)));
            OWRNetwork.sendLiveryTexture(player, "picture_v2_probe_uploaded", png);
            player.containerMenu = player.inventoryMenu;
        } else {
            for (int i = 0; i < CARS.size(); i++) {
                String id = phase.equals("preset") ? "" : "picture_" + phase + "_probe_" + i;
                CARS.get(i).setLiveryTexture(new CarLiveryTexture(id));
                ServerLiveryTextures.syncToPlayer(CARS.get(i), player);
            }
        }
        REPORT.put("cars", CARS.size());
        Files.writeString(server.getServerDirectory().resolve("server-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        System.out.println("LIVERY_PROBE phase=" + phase);
    }

    // High-entropy image deliberately stresses PNG size, splitting, decode and upload.
    private static byte[] fixture(int size) throws Exception {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        java.util.Random random = new java.util.Random(7729);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) image.setRGB(x, y, 0xff000000 | random.nextInt(0x1000000));
        image.setRGB(0, 0, 0xffffffff);
        var output = new ByteArrayOutputStream(); ImageIO.write(image, "PNG", output); return output.toByteArray();
    }
}

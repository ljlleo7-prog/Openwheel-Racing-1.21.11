package com.openwheelracing.client.livery;

import com.google.gson.Gson;
import com.mojang.serialization.JsonOps;
import com.openwheelracing.client.render.ColoredObjModel;
import com.openwheelracing.client.render.OpenwheelCarRenderer;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.car.CarLiveryTexture;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveryCompatibilityTest {
    @Test
    void openWheelMeshBakesUnitCornerNormalsWithoutBlendingAcrossCreases() {
        var faces = LiveryWorkbenchExporter.loadModel().faces;
        int smoothed = 0;
        for (var face : faces) {
            float[] normal = face.vertexNormals();
            assertEquals(12, normal.length);
            for (int corner = 0; corner < 4; corner++) {
                int i = corner * 3;
                float x = normal[i], y = normal[i + 1], z = normal[i + 2];
                assertEquals(1, x * x + y * y + z * z, 0.00001f);
                float dot = x * face.nx() + y * face.ny() + z * face.nz();
                assertTrue(dot >= 0.70710f);
                if (dot < 0.9999f) smoothed++;
            }
            if (face.vertexCount() == 3) {
                for (int axis = 0; axis < 3; axis++) assertEquals(normal[6 + axis], normal[9 + axis]);
            }
        }
        assertTrue(smoothed > 0);
    }

    @Test
    void existingSerializedIdsKeepLegacySamplingAndPicturesOptInAcrossRoundTrips() {
        for (String id : new String[] {"", "livery_1784692988460", "custom_team", "picture_v1_demo", "picture_v2_demo"}) {
            CarLiveryTexture texture = new CarLiveryTexture(id);
            var encoded = CarLiveryTexture.CODEC.encodeStart(JsonOps.INSTANCE, texture).getOrThrow();
            var restored = CarLiveryTexture.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            assertEquals(id, restored.id());
            assertEquals(id.startsWith("picture_v1_") || id.startsWith("picture_v2_"), restored.isPicture());
            assertEquals(id.startsWith("picture_v2_") ? 1024 : 512, restored.atlasSize());
        }
    }

    @Test
    void pictureUvsStayWithinTheExistingAtlasAndLeaveTheWhiteTexelUnused() throws Exception {
        // Load the real model without starting a client or creating a GPU context.
        Path assets = Path.of("src/main/resources/assets/openwheelracing");
        ResourceManager resources = (ResourceManager) Proxy.newProxyInstance(ResourceManager.class.getClassLoader(),
            new Class<?>[] {ResourceManager.class}, (proxy, method, args) -> {
                if (method.getName().equals("getResource")) {
                    Path file = assets.resolve(((Identifier) args[0]).getPath());
                    return Files.isRegularFile(file) ? Optional.of(new Resource(null, () -> Files.newInputStream(file))) : Optional.empty();
                }
                throw new UnsupportedOperationException(method.getName());
            });
        var model = ColoredObjModel.load(resources, Identifier.fromNamespaceAndPath("openwheelracing", "objmodels/f1_car_2026.obj"));
        assertFalse(model.faces.isEmpty());
        int paintable = 0;
        for (var face : model.faces) {
            if (!face.hasLiveryRegion()) continue;
            paintable++;
            assertTrue(face.liveryRegionX() > 0 && face.liveryRegionY() > 0);
            assertTrue(face.liveryRegionX() + face.liveryRegionWidth() <= 512);
            assertTrue(face.liveryRegionY() + face.liveryRegionHeight() <= 512);
            float[] xyz = {face.x0(), face.y0(), face.z0(), face.x1(), face.y1(), face.z1(),
                face.x2(), face.y2(), face.z2(), face.x3(), face.y3(), face.z3()};
            for (int v = 0; v < 4; v++) {
                float u = face.liveryPixelX(xyz[v * 3], xyz[v * 3 + 1], xyz[v * 3 + 2]);
                float y = face.liveryPixelY(xyz[v * 3], xyz[v * 3 + 1], xyz[v * 3 + 2]);
                assertTrue(Float.isFinite(u) && u >= 0 && u < 512);
                assertTrue(Float.isFinite(y) && y >= 0 && y < 512);
            }
        }
        assertTrue(paintable > 0);
        // Export the exact runtime layout for the sample-world preparation script.
        Path output = Path.of("build/livery/runtime-faces.json");
        Files.createDirectories(output.getParent());
        Files.writeString(output, new Gson().toJson(model.faces));
    }
    @Test
    void sharedWorkbenchHelpersPreserveOriginalTransformsAndLegacyFirstTriangleSampling() {
        var model = LiveryWorkbenchExporter.loadModel();
        float scale = 1.9f / (0.806891f - -0.806891f);
        for (var face : model.faces) {
            assertEquals(face.x0() * scale, OpenwheelCarRenderer.modelX(face.x0()));
            assertEquals((face.y0() - -0.341034f) * scale, OpenwheelCarRenderer.modelY(face.y0()));
            assertEquals((face.z0() - (-5.237548f + -0.467113f) * 0.5f) * scale, OpenwheelCarRenderer.modelZ(face.z0()));
            float[] uvs = OpenwheelCarRenderer.bakePictureUvs(face);
            if (!OpenwheelCarRenderer.isLiveryPaintable(face)) {
                for (float uv : uvs) assertEquals(0.5f / 512, uv);
                continue;
            }
            assertEquals((face.liveryPixelX(face.x0(), face.y0(), face.z0()) + 0.5f) / 512, uvs[0]);
            assertEquals((face.liveryPixelY(face.x0(), face.y0(), face.z0()) + 0.5f) / 512, uvs[1]);
            float x = (face.x0() + face.x1() + face.x2()) / 3.0f;
            float y = (face.y0() + face.y1() + face.y2()) / 3.0f;
            float z = (face.z0() + face.z1() + face.z2()) / 3.0f;
            int[] sample = OpenwheelCarRenderer.legacySamplePixel(face);
            assertEquals(Math.max(0, Math.min(511, Math.round(face.liveryPixelX(x, y, z)))), sample[0]);
            assertEquals(Math.max(0, Math.min(511, Math.round(face.liveryPixelY(x, y, z)))), sample[1]);
        }
    }

    @Test
    void everyIndependentFaceOwnsDisjointTexelsAndPackingIsStable() {
        var model = LiveryWorkbenchExporter.loadModel();
        var atlas = new IndependentLiveryAtlas(model.faces);
        var repeated = new IndependentLiveryAtlas(model.faces);
        int[] owners = new int[1024 * 1024];
        java.util.Arrays.fill(owners, -1);
        int count = 0;
        for (int i = 0; i < model.faces.size(); i++) {
            var face = model.faces.get(i);
            float[] uv = atlas.uvs(i, face.vertexCount());
            assertArrayEquals(uv, repeated.uvs(i, face.vertexCount()));
            var cell = atlas.cell(i);
            if (cell == null) {
                for (float value : uv) assertEquals(.5f / 1024, value);
                continue;
            }
            count++;
            int minX = cell.x() + 1, minY = cell.y() + 1;
            int maxX = cell.x() + cell.size() - 2, maxY = cell.y() + cell.size() - 2;
            for (int v = 0; v < 4; v++) {
                assertTrue((int) (uv[v * 2] * 1024) >= minX && (int) (uv[v * 2] * 1024) <= maxX);
                assertTrue((int) (uv[v * 2 + 1] * 1024) >= minY && (int) (uv[v * 2 + 1] * 1024) <= maxY);
            }
            for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++) {
                int index = y * 1024 + x;
                assertEquals(-1, owners[index], "Faces share a texel");
                owners[index] = i;
            }
        }
        assertEquals(25880, count);
        assertEquals(-1, owners[0]);
    }

    @Test
    void paintedLegacyExportBakesTheRenderedFaceColorAndPresetFallback() {
        var faces = LiveryWorkbenchExporter.loadModel().faces;
        var atlas = new IndependentLiveryAtlas(faces);
        var colors = CarLiveryColors.DEFAULT;
        int[] pixels = LiveryAtlasExport.bakeLegacy(faces, (x, y) -> (x & 1) == 0 ? 0xFF315DA7 : 0, false, colors);
        assertEquals(0xFFFFFFFF, pixels[0]);
        int painted = 0, fallback = 0;
        for (int i = 0; i < faces.size(); i++) {
            var cell = atlas.cell(i);
            if (cell == null) continue;
            var face = faces.get(i);
            int expected;
            if ((OpenwheelCarRenderer.legacySamplePixel(face)[0] & 1) == 0) {
                expected = 0xFF315DA7;
                painted++;
            } else {
                expected = OpenwheelCarRenderer.liveryColor(face, colors, null) | 0xFF000000;
                fallback++;
            }
            assertEquals(expected, pixels[(cell.y() + 1) * 1024 + cell.x() + 1]);
            assertEquals(expected, pixels[(cell.y() + cell.size() - 2) * 1024 + cell.x() + cell.size() - 2]);
        }
        assertTrue(painted > 0 && fallback > 0);
    }

    @Test
    void v1PictureExportMapsEachFaceCornerAndCompositesOverWhite() {
        var faces = LiveryWorkbenchExporter.loadModel().faces;
        var atlas = new IndependentLiveryAtlas(faces);
        java.util.function.IntBinaryOperator source = (x, y) -> 0x80000000 | (x / 2 << 16) | (y / 2 << 8);
        int[] pixels = LiveryAtlasExport.bakeLegacy(faces, source, true, CarLiveryColors.DEFAULT);
        assertEquals(0xFFFFFFFF, pixels[0]);
        for (int i = 0; i < faces.size(); i++) {
            var cell = atlas.cell(i);
            if (cell == null) continue;
            var face = faces.get(i);
            float[] uv = OpenwheelCarRenderer.bakePictureUvs(face);
            int loX = cell.x() + 1, loY = cell.y() + 1;
            int hiX = cell.x() + cell.size() - 2, hiY = cell.y() + cell.size() - 2;
            int[] corners = {loY * 1024 + loX, loY * 1024 + hiX, hiY * 1024 + hiX, hiY * 1024 + loX};
            for (int vertex = 0; vertex < face.vertexCount(); vertex++) {
                int x = (int) (uv[vertex * 2] * 512), y = (int) (uv[vertex * 2 + 1] * 512);
                assertEquals(PictureLivery.composite(source.applyAsInt(x, y), 0xFFFFFFFF), pixels[corners[vertex]]);
            }
        }
    }
}

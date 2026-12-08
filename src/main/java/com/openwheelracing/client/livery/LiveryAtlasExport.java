package com.openwheelracing.client.livery;

import com.mojang.blaze3d.platform.NativeImage;
import com.openwheelracing.client.render.ColoredObjModel;
import com.openwheelracing.client.render.OpenwheelCarRenderer;
import com.openwheelracing.content.car.CarLiveryColors;
import java.util.List;
import java.util.function.IntBinaryOperator;

public final class LiveryAtlasExport {
    private LiveryAtlasExport() {}

    /** Converts the editor canvas without changing its pixels or livery ID. Caller owns the result. */
    public static NativeImage toIndependent(NativeImage source, boolean picture, CarLiveryColors colors,
                                            List<ColoredObjModel.Face> faces) {
        int size = IndependentLiveryAtlas.SIZE;
        NativeImage output = new NativeImage(size, size, true);
        try {
            if (source.getWidth() == size) {
                output.copyFrom(source);
            } else {
                int[] pixels = bakeLegacy(faces, source::getPixel, picture, colors);
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) output.setPixel(x, y, pixels[y * size + x]);
                }
            }
            output.setPixel(0, 0, 0xFFFFFFFF);
            return output;
        } catch (RuntimeException failure) {
            output.close();
            throw failure;
        }
    }

    static int[] bakeLegacy(List<ColoredObjModel.Face> faces, IntBinaryOperator source,
                            boolean picture, CarLiveryColors colors) {
        var atlas = new IndependentLiveryAtlas(faces);
        int[] result = new int[IndependentLiveryAtlas.SIZE * IndependentLiveryAtlas.SIZE];
        result[0] = 0xFFFFFFFF;
        for (int i = 0; i < faces.size(); i++) {
            var cell = atlas.cell(i);
            if (cell == null) continue;
            var face = faces.get(i);
            int side = cell.size() - 2;
            if (!picture) {
                int[] sample = OpenwheelCarRenderer.legacySamplePixel(face);
                int pixel = source.applyAsInt(sample[0], sample[1]);
                int color = (pixel >>> 24) != 0 ? pixel : OpenwheelCarRenderer.liveryColor(face, colors, null);
                for (int y = 0; y < side; y++) {
                    int row = offset(cell, 0, y);
                    java.util.Arrays.fill(result, row, row + side, color | 0xFF000000);
                }
                continue;
            }
            float[] uv = OpenwheelCarRenderer.bakePictureUvs(face);
            for (int y = 0; y < side; y++) {
                // The v2 patch runs from the first interior texel center to the last.
                for (int x = face.vertexCount() == 3 ? y : 0; x < side; x++) {
                    float u = x / (float) (side - 1);
                    float v = y / (float) (side - 1);
                    int oldX = legacyCoordinate(uv, 0, u, v);
                    int oldY = legacyCoordinate(uv, 1, u, v);
                    result[offset(cell, x, y)] = PictureLivery.composite(source.applyAsInt(oldX, oldY), 0xFFFFFFFF);
                }
            }
        }
        return result;
    }

    private static int offset(IndependentLiveryAtlas.Cell cell, int x, int y) {
        return (cell.y() + 1 + y) * IndependentLiveryAtlas.SIZE + cell.x() + 1 + x;
    }

    private static int legacyCoordinate(float[] uv, int axis, float u, float v) {
        // Interpolate the same 0-1-2 and 0-2-3 triangles submitted by the renderer.
        float value = v <= u
            ? (1 - u) * uv[axis] + (u - v) * uv[axis + 2] + v * uv[axis + 4]
            : (1 - v) * uv[axis] + u * uv[axis + 4] + (v - u) * uv[axis + 6];
        return Math.clamp((int) (value * ClientLiveryTextures.SIZE), 0, ClientLiveryTextures.SIZE - 1);
    }
}

package com.openwheelracing.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.openwheelracing.client.livery.ClientLiveryTextures;
import com.openwheelracing.client.livery.LiveryUvMapping;
import com.openwheelracing.client.livery.IndependentLiveryAtlas;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.content.car.TyreType;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

public class OpenwheelCarRenderer extends EntityRenderer<OpenwheelCarEntity, OpenwheelCarRenderer.CarRenderState> {
    private static final Identifier CAR_OBJ = Identifier.fromNamespaceAndPath("openwheelracing", "objmodels/f1_car_2026.obj");
    private static final Identifier WHITE_TEX = Identifier.fromNamespaceAndPath("openwheelracing", "textures/entity/car_white.png");
    private static final RenderType RT_CAR = RenderTypes.entityCutoutNoCull(WHITE_TEX);

    private static final float SOURCE_MIN_X = -0.806891f;
    private static final float SOURCE_MAX_X = 0.806891f;
    private static final float SOURCE_MIN_Y = -0.341034f;
    private static final float SOURCE_MAX_Y = 0.639583f;
    private static final float SOURCE_MIN_Z = -5.237548f;
    private static final float SOURCE_MAX_Z = -0.467113f;
    private static final float TARGET_WIDTH = 1.9f;
    private static final float UNIFORM_RENDER_SCALE = TARGET_WIDTH / (SOURCE_MAX_X - SOURCE_MIN_X);
    private static final float MODEL_X_SCALE = UNIFORM_RENDER_SCALE;
    private static final float MODEL_Y_SCALE = UNIFORM_RENDER_SCALE;
    private static final float MODEL_Z_SCALE = UNIFORM_RENDER_SCALE;
    private static final float MODEL_Z_CENTER = (SOURCE_MIN_Z + SOURCE_MAX_Z) * 0.5f;
    private static final float FRONT_WHEEL_LEFT_PIVOT_X = -0.647447f;
    private static final float FRONT_WHEEL_RIGHT_PIVOT_X = 0.647447f;
    private static final float FRONT_WHEEL_PIVOT_Z = -1.556256f;

    private static final int CARBON = rgb(34, 38, 48);
    private static final int TYRE = rgb(35, 38, 44);
    private static final int TREAD_PATTERNS = 64;
    private static final int WEAR_LEVELS = 16;
    private static final int TEMPERATURE_LEVELS = 4;
    private static final int TREAD_BLUR_LEVELS = 4;
    private static final int TREAD_BLUR_STRIDE = WEAR_LEVELS * TEMPERATURE_LEVELS * TREAD_PATTERNS;
    private static final int CONTAMINATION_LEVELS = 4;
    private static final int[] TYRE_PALETTE = bakeTyrePalette();
    private static final int GROOVE_LANES = 16;
    private static final int TREAD_PHASES = 48;
    private static final byte[] INTERMEDIATE_GROOVES = bakeGrooves(false);
    private static final byte[] WET_GROOVES = bakeGrooves(true);
    private static int[] tyrePatterns;
    private static float[][][] treadNormals;
    private static final int TREAD_ROUGHNESS_STRIDE = TEMPERATURE_LEVELS * TREAD_PATTERNS;
    private static final java.util.Map<OpenwheelCarEntity, TreadMotion> TREAD_MOTION = new java.util.WeakHashMap<>();

    private static final class TreadMotion {
        final double[] phase = new double[4];
        double lastTick = Double.NaN;
    }
    private static final int METAL = rgb(155, 155, 150);

    private static ColoredObjModel carModel;
    private static float[] frontWheelPivots;
    private static float[][] pictureUvs;
    private static float[][] independentUvs;
    // Pre-baked color array per livery index — populated once per livery, reused every frame.
    private static final java.util.HashMap<String, int[]> BAKED_COLORS = new java.util.HashMap<>();

    public static void invalidateLiveryCache(String textureId) {
        BAKED_COLORS.keySet().removeIf(key -> key.endsWith(":" + textureId));
    }

    public OpenwheelCarRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 1.2f;
    }

    @Override
    public CarRenderState createRenderState() {
        return new CarRenderState();
    }

    @Override
    public void extractRenderState(OpenwheelCarEntity car, CarRenderState state, float partialTick) {
        super.extractRenderState(car, state, partialTick);
        Minecraft minecraft = Minecraft.getInstance();
        boolean localCar = minecraft.player != null && minecraft.player.getVehicle() == car;
        state.yRot = RemoteCarRenderPose.apply(car, state, partialTick, localCar);
        state.frontWheelSteerDegrees = car.getFrontWheelSteerDegrees();
        state.lightCoords = 15728880;
        state.tyreCompound = car.getTyreCompound();
        state.tyresFitted = car.hasTyres();
        state.tyreType = car.getTyreType();
        updateTreadMotion(car, state, partialTick, localCar);
        float min = car.getTyreWorkingTemperatureMinCelsius();
        float max = car.getTyreWorkingTemperatureMaxCelsius();
        state.tyrePaletteOffsets[0] = tyrePaletteOffset(car.getTyreWearFlPercent(), car.getTyreTemperatureFlCelsius(), min);
        state.tyreHeat[0] = blisterLevel(car, 0, car.getTyreTemperatureFlCelsius(), max);
        state.tyrePaletteOffsets[1] = tyrePaletteOffset(car.getTyreWearFrPercent(), car.getTyreTemperatureFrCelsius(), min);
        state.tyreHeat[1] = blisterLevel(car, 1, car.getTyreTemperatureFrCelsius(), max);
        state.tyrePaletteOffsets[2] = tyrePaletteOffset(car.getTyreWearRlPercent(), car.getTyreTemperatureRlCelsius(), min);
        state.tyreHeat[2] = blisterLevel(car, 2, car.getTyreTemperatureRlCelsius(), max);
        state.tyrePaletteOffsets[3] = tyrePaletteOffset(car.getTyreWearRrPercent(), car.getTyreTemperatureRrCelsius(), min);
        state.tyreHeat[3] = blisterLevel(car, 3, car.getTyreTemperatureRrCelsius(), max);
        state.liveryColors = car.getLiveryColors();
        state.liveryTexture = car.getLiveryTexture();
        state.jackLift = car.getJackLift(partialTick);
        state.bumpPitch = car.getTerrainBumpPitch(partialTick);
    }

    @Override
    public void submit(CarRenderState state, PoseStack poseStack, SubmitNodeCollector nodeCollector, CameraRenderState cameraState) {
        super.submit(state, poseStack, nodeCollector, cameraState);
        loadModel();

        NativeImage liveryImage = state.liveryTexture.isPresent() ? ClientLiveryTextures.loadExisting(Minecraft.getInstance(), state.liveryTexture) : null;
        String liveryColorKey = liveryColorKey(state.liveryColors, state.liveryTexture);
        int[] bakedColors = BAKED_COLORS.computeIfAbsent(liveryColorKey, ignored -> carModel.bakeColors(face -> state.liveryTexture.isPicture() && liveryImage != null && isLiveryPaintable(face)
            ? 0xFFFFFFFF : liveryColor(face, state.liveryColors, state.liveryTexture.isPicture() ? null : liveryImage)));

        poseStack.pushPose();
        poseStack.translate(0.0f, state.jackLift, 0.0f);
        poseStack.mulPose(Axis.YP.rotationDegrees(-state.yRot));
        // Rock around the chassis rather than its ground-level model origin.
        poseStack.translate(0.0f, 0.35f, 0.0f);
        poseStack.mulPose(Axis.XP.rotationDegrees(state.bumpPitch));
        poseStack.translate(0.0f, -0.35f, 0.0f);

        int light = state.lightCoords;
        boolean tyresFitted = state.tyresFitted;
        float frontWheelSteerDegrees = state.frontWheelSteerDegrees;
        boolean picture = state.liveryTexture.isPicture() && liveryImage != null;
        RenderType renderType = picture
            ? RenderTypes.entityCutoutNoCull(ClientLiveryTextures.textureLocation(state.liveryTexture).orElse(WHITE_TEX)) : RT_CAR;
        byte[] grooves = switch (state.tyreType) {
            case SLICK -> null;
            case INTERMEDIATE -> INTERMEDIATE_GROOVES;
            case WET -> WET_GROOVES;
        };
        nodeCollector.submitCustomGeometry(poseStack, renderType, (pose, consumer) -> drawModel(consumer, pose, carModel, bakedColors, light, frontWheelSteerDegrees, tyresFitted, picture, state.liveryTexture.isIndependent(), state.tyrePaletteOffsets, state.tyreHeat, state.treadPhase, state.treadBlur, state.contaminationLevels, grooves));

        poseStack.popPose();
    }

    private static void loadModel() {
        if (carModel == null) {
            carModel = ColoredObjModel.load(Minecraft.getInstance().getResourceManager(), CAR_OBJ);
            frontWheelPivots = bakeFrontWheelPivots(carModel);
            pictureUvs = new float[carModel.faces.size()][];
            independentUvs = new float[carModel.faces.size()][];
            IndependentLiveryAtlas independent = new IndependentLiveryAtlas(carModel.faces);
            tyrePatterns = bakeRollingTread(carModel.faces);
            treadNormals = new float[carModel.faces.size()][][];
            for (int i = 0; i < carModel.faces.size(); i++) {
                var face = carModel.faces.get(i);
                if (tyrePatterns[i] >= 0 && (tyrePatterns[i] & 64) == 0) {
                    treadNormals[i] = new float[][] {
                        tiltTreadNormals(face.vertexNormals(), -.17f), tiltTreadNormals(face.vertexNormals(), .17f),
                        tiltTreadNormals(face.vertexNormals(), -.37f), tiltTreadNormals(face.vertexNormals(), .37f)
                    };
                }
                pictureUvs[i] = bakePictureUvs(face);
                independentUvs[i] = independent.uvs(i, carModel.faces.get(i).vertexCount());
            }
        }
    }

    /** Shared by the renderer and offline HTML exporter; no second UV implementation. */
    public static float[] bakePictureUvs(ColoredObjModel.Face face) {
        float[] uv = new float[8];
        if (isLiveryPaintable(face)) {
            float[] xyz = {face.x0(), face.y0(), face.z0(), face.x1(), face.y1(), face.z1(),
                face.x2(), face.y2(), face.z2(), face.x3(), face.y3(), face.z3()};
            for (int v = 0; v < 4; v++) {
                uv[v * 2] = (face.liveryPixelX(xyz[v * 3], xyz[v * 3 + 1], xyz[v * 3 + 2]) + 0.5f) / ClientLiveryTextures.SIZE;
                uv[v * 2 + 1] = (face.liveryPixelY(xyz[v * 3], xyz[v * 3 + 1], xyz[v * 3 + 2]) + 0.5f) / ClientLiveryTextures.SIZE;
            }
        } else {
            java.util.Arrays.fill(uv, 0.5f / ClientLiveryTextures.SIZE);
        }
        return uv;
    }

    public static float modelX(float x) { return x * MODEL_X_SCALE; }
    public static float modelY(float y) { return (y - SOURCE_MIN_Y) * MODEL_Y_SCALE; }
    public static float modelZ(float z) { return (z - MODEL_Z_CENTER) * MODEL_Z_SCALE; }

    public static int[] legacySamplePixel(ColoredObjModel.Face face) {
        float x = (face.x0() + face.x1() + face.x2()) / 3.0f;
        float y = (face.y0() + face.y1() + face.y2()) / 3.0f;
        float z = (face.z0() + face.z1() + face.z2()) / 3.0f;
        int u = Math.max(0, Math.min(ClientLiveryTextures.SIZE - 1, Math.round(face.liveryPixelX(x, y, z))));
        int v = Math.max(0, Math.min(ClientLiveryTextures.SIZE - 1, Math.round(face.liveryPixelY(x, y, z))));
        return new int[] {u, v};
    }

    private static float[] bakeFrontWheelPivots(ColoredObjModel model) {
        float[] pivots = new float[model.faces.size()];
        List<ColoredObjModel.Face> faces = model.faces;
        for (int i = 0; i < faces.size(); i++) {
            String group = faces.get(i).group();
            pivots[i] = group.equals("Wheel_Front_Left") ? FRONT_WHEEL_LEFT_PIVOT_X : group.equals("Wheel_Front_Right") ? FRONT_WHEEL_RIGHT_PIVOT_X : Float.NaN;
        }
        return pivots;
    }

    private static void drawModel(VertexConsumer consumer, PoseStack.Pose pose, ColoredObjModel model, int[] bakedColors, int light, float frontWheelSteerDegrees, boolean tyresFitted, boolean picture, boolean independent, int[] tyrePaletteOffsets, int[] tyreHeat, int[] treadPhase, int[] treadBlur, int[] contaminationLevels, byte[] grooves) {
        float steerRadians = (float) Math.toRadians(-frontWheelSteerDegrees);
        float steerSin = (float) Math.sin(steerRadians);
        float steerCos = (float) Math.cos(steerRadians);
        List<ColoredObjModel.Face> faces = model.faces;
        for (int i = 0; i < faces.size(); i++) {
            ColoredObjModel.Face face = faces.get(i);
            if (!tyresFitted && face.group().startsWith("Wheel_")) continue;
            int pattern = tyrePatterns[i];
            int color = bakedColors[i];
            float[] normals = face.vertexNormals();
            if (pattern >= 0) {
                int wheel = (pattern >>> 7) & 3;
                int detail = pattern & 63;
                int condition = tyrePaletteOffsets[wheel];
                int rotation = ((pattern >>> 9 & 63) + treadPhase[wheel]) % TREAD_PHASES;
                if (treadNormals[i] != null) {
                    // Use the full revolution for wear, with fine grain fading at speed.
                    int rollingWear = (detail & 56) | (rotation / 6);
                    color = TYRE_PALETTE[treadBlur[wheel] * TREAD_BLUR_STRIDE + condition + rollingWear];
                }
                if (contaminationLevels[wheel] != 0) {
                    // One broad dirt band per turn stays readable from behind the car.
                    int dirtPhase = rotation / 6;
                    int lane = (detail >>> 3) + ((pattern & 64) != 0 ? 8 : 0);
                    color = dirtyRubber(color, lane, dirtPhase, contaminationLevels[wheel]);
                }
                int wear = condition / TREAD_ROUGHNESS_STRIDE;
                if (wear >= 3 && treadNormals[i] != null) {
                    int lane = detail >>> 3;
                    int sector = (rotation + lane * 3) % 48;
                    // Vary both the height and direction of the relief around the wheel.
                    int ridge = (lane + sector / 12) & 1;
                    boolean deep = wear >= 9 && sector < 14;
                    normals = treadNormals[i][ridge + (deep ? 2 : 0)];
                }
                if (tyreHeat[wheel] > 0 && treadNormals[i] != null) {
                    // A localized blister has a dark center and a raised lip. Use the full
                    // wheel revolution so both remain visible when the fine tread is blurred.
                    int sector = (rotation + (detail >>> 3) * 3) % 48;
                    int width = 2 + tyreHeat[wheel];
                    if (sector <= width) {
                        boolean lip = sector == 0 || sector == width;
                        color = shade(color, tyreHeat[wheel] * (lip ? 4 : -5));
                        normals = treadNormals[i][sector < width / 2 ? 2 : 3];
                    }
                }
                if (grooves != null && treadNormals[i] != null) {
                    int groove = grooves[(pattern >>> 15) * TREAD_PHASES + rotation];
                    if (groove != 0) color = shade(color, groove);
                }
            }
            float pivotX = frontWheelPivots[i];
            float[] uv = independent ? independentUvs[i] : pictureUvs[i];
            if (Float.isNaN(pivotX)) {
                vertex(consumer, pose, face.x0(), face.y0(), face.z0(), normals[0], normals[1], normals[2], color, light, picture ? uv[0] : 0.0f, picture ? uv[1] : 0.0f);
                vertex(consumer, pose, face.x1(), face.y1(), face.z1(), normals[3], normals[4], normals[5], color, light, picture ? uv[2] : 0.0f, picture ? uv[3] : 0.0f);
                vertex(consumer, pose, face.x2(), face.y2(), face.z2(), normals[6], normals[7], normals[8], color, light, picture ? uv[4] : 0.0f, picture ? uv[5] : 0.0f);
                vertex(consumer, pose, face.x3(), face.y3(), face.z3(), normals[9], normals[10], normals[11], color, light, picture ? uv[6] : 0.0f, picture ? uv[7] : 0.0f);
            } else {
                steeredVertex(consumer, pose, face.x0(), face.y0(), face.z0(), normals[0], normals[1], normals[2], color, light, picture ? uv[0] : 0.0f, picture ? uv[1] : 0.0f, pivotX, steerSin, steerCos);
                steeredVertex(consumer, pose, face.x1(), face.y1(), face.z1(), normals[3], normals[4], normals[5], color, light, picture ? uv[2] : 0.0f, picture ? uv[3] : 0.0f, pivotX, steerSin, steerCos);
                steeredVertex(consumer, pose, face.x2(), face.y2(), face.z2(), normals[6], normals[7], normals[8], color, light, picture ? uv[4] : 0.0f, picture ? uv[5] : 0.0f, pivotX, steerSin, steerCos);
                steeredVertex(consumer, pose, face.x3(), face.y3(), face.z3(), normals[9], normals[10], normals[11], color, light, picture ? uv[6] : 0.0f, picture ? uv[7] : 0.0f, pivotX, steerSin, steerCos);
            }
        }
    }

    private static String liveryColorKey(CarLiveryColors colors, CarLiveryTexture texture) {
        return colors.body() + ":" + colors.accent1() + ":" + colors.accent2() + ":" + texture.id();
    }

    public static int liveryColor(ColoredObjModel.Face face, CarLiveryColors colors, NativeImage liveryImage) {
        int materialRgb = face.materialRgb();
        int r = (materialRgb >> 16) & 255;
        int g = (materialRgb >> 8) & 255;
        int b = materialRgb & 255;
        int brightness = Math.max(r, Math.max(g, b));
        String group = face.group();

        if (isRubber(face)) {
            return TYRE;
        }
        if (isCarbonFibre(face)) {
            return carbonDetail(face);
        }
        if (liveryImage != null && isLiveryPaintable(face)) {
            int sampled = sampleLivery(face, liveryImage);
            if (((sampled >>> 24) & 255) > 0) {
                return sampled;
            }
        }
        if (group.endsWith("-FW-Endplate") || group.startsWith("RW-")) {
            return fixedAeroDetailColor(r, g, b, brightness);
        }
        if (group.endsWith("-Front-Connector")) {
            return materialDetailColor(r, g, b, brightness, METAL, colors.accent1(), colors.accent2());
        }
        if (group.equals("FW-Tip")) {
            return materialDetailColor(r, g, b, brightness, colors.accent2(), colors.accent1(), METAL);
        }
        if (group.equals("Upper-Body") || group.equals("Chassis")) {
            return materialDetailColor(r, g, b, brightness, colors.body(), colors.accent1(), colors.accent2());
        }
        if (group.equals("LeftSection") || group.equals("RightSection")) {
            return materialDetailColor(r, g, b, brightness, colors.body(), colors.accent1(), colors.accent2());
        }
        if (group.equals("MidSection")) {
            return materialDetailColor(r, g, b, brightness, colors.body(), colors.accent1(), colors.accent2());
        }
        return materialDetailColor(r, g, b, brightness, colors.body(), colors.accent1(), colors.accent2());
    }

    private static int carbonDetail(ColoredObjModel.Face face) {
        float x = (face.x0() + face.x1() + face.x2()) / 3;
        float y = (face.y0() + face.y1() + face.y2()) / 3;
        float z = (face.z0() + face.z1() + face.z2()) / 3;
        int u = (int) Math.floor((Math.abs(face.nx()) > 0.7f ? y : x) * 48);
        int v = (int) Math.floor((Math.abs(face.nz()) > 0.7f ? y : z) * 48);
        boolean warp = ((u >> 1) + (v >> 1)) % 2 == 0;
        return shade(CARBON, ((warp ? u : v) & 1) == 0 ? 2 : -3);
    }

    /** Bake small normal tilts along the wheel axle and around the tread. */
    private static float[] tiltTreadNormals(float[] source, float tilt) {
        float[] result = new float[source.length];
        for (int i = 0; i < source.length; i += 3) {
            float nx = source[i], ny = source[i + 1], nz = source[i + 2];
            float x = nx + tilt * (1 - nx * nx);
            float y = ny + tilt * (-nx * ny + .45f * nz);
            float z = nz + tilt * (-nx * nz - .45f * ny);
            float length = (float) Math.sqrt(x * x + y * y + z * z);
            result[i] = x / length;
            result[i + 1] = y / length;
            result[i + 2] = z / length;
        }
        return result;
    }

    private static void updateTreadMotion(OpenwheelCarEntity car, CarRenderState state, float partialTick, boolean localCar) {
        TreadMotion motion = TREAD_MOTION.computeIfAbsent(car, ignored -> new TreadMotion());
        double now = car.tickCount + (double) partialTick;
        double delta = now - motion.lastTick;
        double seconds = delta > 0 && delta <= 2 ? delta / 20 : 0;
        motion.lastTick = now;
        for (int wheel = 0; wheel < 4; wheel++) {
            double angularSpeed = car.getTreadWheelSpeed(wheel, localCar);
            motion.phase[wheel] = (motion.phase[wheel] + angularSpeed * seconds * (48 / (2 * Math.PI))) % 48;
            float dirt = car.getTreadContamination(wheel, localCar);
            state.contaminationLevels[wheel] = Math.round((CONTAMINATION_LEVELS - 1)
                * (float) Math.sqrt(Math.clamp(dirt, 0, 1)));
            state.treadPhase[wheel] = Math.floorMod((int) Math.floor(motion.phase[wheel]), 48);
            // Blur each tread independently, including a locked wheel beside a spinning one.
            state.treadBlur[wheel] = (int) Math.round(3 * Math.clamp(Math.abs(angularSpeed) / 40, 0, 1));
        }
    }

    private static int tyreWheel(ColoredObjModel.Face face) {
        if (!isRubber(face)) return -1;
        return switch (face.group()) {
            case "Wheel_Front_Left" -> 0;
            case "Wheel_Front_Right" -> 1;
            case "Wheel_Rear_Left" -> 2;
            case "Wheel_Rear_Right" -> 3;
            default -> -1;
        };
    }

    private static int[] bakeRollingTread(List<ColoredObjModel.Face> faces) {
        float[] minY = {10, 10, 10, 10}, minZ = minY.clone(), minTreadX = minY.clone();
        float[] maxY = {-10, -10, -10, -10}, maxZ = maxY.clone(), maxTreadX = maxY.clone();
        for (var face : faces) {
            int wheel = tyreWheel(face);
            if (wheel < 0) continue;
            if (Math.abs(face.nx()) <= .55f) {
                minTreadX[wheel] = Math.min(minTreadX[wheel], Math.min(Math.min(face.x0(), face.x1()), Math.min(face.x2(), face.x3())));
                maxTreadX[wheel] = Math.max(maxTreadX[wheel], Math.max(Math.max(face.x0(), face.x1()), Math.max(face.x2(), face.x3())));
            }
            minY[wheel] = Math.min(minY[wheel], Math.min(Math.min(face.y0(), face.y1()), Math.min(face.y2(), face.y3())));
            maxY[wheel] = Math.max(maxY[wheel], Math.max(Math.max(face.y0(), face.y1()), Math.max(face.y2(), face.y3())));
            minZ[wheel] = Math.min(minZ[wheel], Math.min(Math.min(face.z0(), face.z1()), Math.min(face.z2(), face.z3())));
            maxZ[wheel] = Math.max(maxZ[wheel], Math.max(Math.max(face.z0(), face.z1()), Math.max(face.z2(), face.z3())));
        }
        int[] result = new int[faces.size()];
        for (int i = 0; i < result.length; i++) {
            var face = faces.get(i);
            int wheel = tyreWheel(face);
            if (wheel < 0) { result[i] = -1; continue; }
            float x = (face.x0() + face.x1() + face.x2()) / 3;
            float y = (face.y0() + face.y1() + face.y2()) / 3 - (minY[wheel] + maxY[wheel]) / 2;
            float z = (face.z0() + face.z1() + face.z2()) / 3 - (minZ[wheel] + maxZ[wheel]) / 2;
            int lane = (int) Math.floor(x * 56);
            int phase = (int) Math.floor(Math.atan2(z, y) * (48 / (2 * Math.PI)));
            boolean sidewall = Math.abs(face.nx()) > 0.55f;
            int grooveLane = sidewall ? 0 : Math.clamp((int) ((x - minTreadX[wheel]) * GROOVE_LANES
                / (maxTreadX[wheel] - minTreadX[wheel])), 0, GROOVE_LANES - 1);
            result[i] = (grooveLane << 15) | (Math.floorMod(phase, TREAD_PHASES) << 9)
                | (wheel << 7) | (sidewall ? 64 : 0) | ((lane & 7) << 3) | (phase & 7);
        }
        return result;
    }

    private static byte[] bakeGrooves(boolean wet) {
        byte[] grooves = new byte[GROOVE_LANES * TREAD_PHASES];
        for (int lane = 0; lane < GROOVE_LANES; lane++) {
            int fromCenter = Math.abs(2 * lane - (GROOVE_LANES - 1)) / 2;
            for (int phase = 0; phase < TREAD_PHASES; phase++) {
                // Intermediates have narrow, spaced chevrons. Wets use wider
                // drainage cuts interrupted by two continuous channels.
                int diagonal = wet ? (phase + fromCenter) % 8 : (phase + fromCenter / 2) % 12;
                int shade = wet
                    ? fromCenter == 3 ? -24 : diagonal <= 1 ? -21 : diagonal == 2 ? 4 : 0
                    : diagonal == 0 && fromCenter > 0 ? -16 : diagonal == 1 && fromCenter > 0 ? 3 : 0;
                grooves[lane * TREAD_PHASES + phase] = (byte) shade;
            }
        }
        return grooves;
    }

    // Visual estimates derived from the already synced per-wheel wear and temperature.
    private static int tyrePaletteOffset(float wear, float temperature, float min) {
        float used = Math.clamp((wear - 1.0f) / 49.0f, 0, 1);
        // Show the first clear wear patches near 10%, then keep adding contrast up to 60%.
        float scuff = Math.clamp((wear - 3.0f) / 57.0f, 0, 1);
        int dirt = Math.round((WEAR_LEVELS - 1) * scuff);
        int grain = Math.round((TEMPERATURE_LEVELS - 1) * used * Math.clamp((min - temperature) / 18, 0, 1));
        return treadConditionOffset(dirt, grain);
    }

    private static int blisterLevel(OpenwheelCarEntity car, int wheel, float temperature, float max) {
        // ERA already syncs persistent per-wheel blistering. Other models use an overheating cue.
        float severity = car.usesEraTyreCondition()
            ? (float) Math.sqrt(Math.clamp(car.getTyreBlistering(wheel), 0, 1))
            : Math.clamp((temperature - max - 4) / 18, 0, 1);
        return Math.round((TEMPERATURE_LEVELS - 1) * severity);
    }

    private static int treadConditionOffset(int dirt, int grain) {
        return (dirt * TEMPERATURE_LEVELS + grain) * TREAD_PATTERNS;
    }

    private static int[] bakeTyrePalette() {
        int[] palette = new int[TREAD_BLUR_LEVELS * TREAD_BLUR_STRIDE];
        // Streaks stay in their own tread lanes and become easier to see as the rubber wears.
        int[] laneScuff = {8, 46, 23, 39, 14, 53, 29, 43};
        for (int blur = 0; blur < TREAD_BLUR_LEVELS; blur++) {
            for (int dirt = 0; dirt < WEAR_LEVELS; dirt++) {
                float worn = dirt / (float) (WEAR_LEVELS - 1);
                for (int grain = 0; grain < TEMPERATURE_LEVELS; grain++) {
                    int offset = blur * TREAD_BLUR_STRIDE + treadConditionOffset(dirt, grain);
                    for (int pattern = 0; pattern < TREAD_PATTERNS; pattern++) {
                        int lane = pattern >>> 3;
                        int phase = pattern & 7;
                        int wave = 2 - Math.abs(4 - ((phase + (lane & 1) * 4) & 7));
                        float rolling = wave * worn * (2 + grain);
                        int streak = (phase + (lane >>> 1)) & 7;
                        float coverage = streak < 3 ? 1f : streak == 3 || streak == 7 ? .55f : .18f;
                        int scuff = (lane & 1) + Math.round(laneScuff[lane] * worn * coverage + rolling * (3 - blur) / 3);
                        // Shift worn highlights toward warm grey to read as road dirt.
                        palette[offset + pattern] = rgb(
                            (TYRE >>> 16 & 255) + scuff + Math.round(6 * worn),
                            (TYRE >>> 8 & 255) + scuff + Math.round(3 * worn),
                            (TYRE & 255) + scuff);
                    }
                }
            }
        }
        return palette;
    }

    private static int dirtyRubber(int rubber, int lane, int phase, int dirt) {
        phase = (phase + ((lane & 7) >>> 1)) & 7;
        int coverage = phase <= 1 ? 54 : phase == 2 || phase == 7 ? 29 : 7;
        // The shoulder and exposed rubber sidewall get a lighter dusting.
        if (lane >= 8) coverage = coverage * 3 / 4;
        int weight = coverage * dirt;
        return rgb(mixDirt(rubber >>> 16 & 255, 153, weight),
            mixDirt(rubber >>> 8 & 255, 113, weight), mixDirt(rubber & 255, 74, weight));
    }

    private static int mixDirt(int rubber, int soil, int weight) {
        return (rubber * (300 - weight) + soil * weight + 150) / 300;
    }

    private static int shade(int color, int delta) {
        return rgb(Math.clamp((color >>> 16 & 255) + delta, 0, 255),
            Math.clamp((color >>> 8 & 255) + delta, 0, 255), Math.clamp((color & 255) + delta, 0, 255));
    }

    private static boolean isCarbonFibre(ColoredObjModel.Face face) {
        int materialRgb = face.materialRgb() & 0x00FFFFFF;
        String group = face.group();
        return materialRgb == 0x00222630 || group.equals("Underfloor-mid") || group.equals("Underfloor") || group.equals("Diffuser");
    }

    private static boolean isRubber(ColoredObjModel.Face face) {
        return (face.materialRgb() & 0x00FFFFFF) == 0x002A2E36;
    }

    public static boolean isLiveryPaintable(ColoredObjModel.Face face) {
        return face.hasLiveryRegion() && LiveryUvMapping.isPaintableMaterial(face.materialRgb());
    }

    private static int sampleLivery(ColoredObjModel.Face face, NativeImage image) {
        int[] pixel = legacySamplePixel(face);
        return image.getPixel(pixel[0], pixel[1]);
    }

    private static int fixedAeroDetailColor(int r, int g, int b, int brightness) {
        if (r == 0 && g == 0 && b == 0) {
            return CARBON;
        }
        if (brightness > 120) {
            return METAL;
        }
        return CARBON;
    }

    private static int materialDetailColor(int r, int g, int b, int brightness, int baseColor, int accent1, int accent2) {
        if (r == 0 && g == 0 && b == 0) {
            return CARBON;
        }
        if (r > 180 && g < 90 && b < 80) {
            return accent2;
        }
        if (r > 220 && g > 180 && b > 120) {
            return accent2;
        }
        if (brightness > 120 && Math.abs(r - g) < 18 && Math.abs(g - b) < 18) {
            return accent1;
        }
        if (brightness > 120) {
            return METAL;
        }
        return baseColor;
    }

    private static void steeredVertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, float normalX, float normalY, float normalZ, int color, int light, float u, float v, float pivotX, float steerSin, float steerCos) {
        float dx = x - pivotX;
        float dz = z - FRONT_WHEEL_PIVOT_Z;
        float steeredX = pivotX + dx * steerCos + dz * steerSin;
        float steeredZ = FRONT_WHEEL_PIVOT_Z - dx * steerSin + dz * steerCos;
        float steeredNormalX = normalX * steerCos + normalZ * steerSin;
        float steeredNormalZ = -normalX * steerSin + normalZ * steerCos;
        vertex(consumer, pose, steeredX, y, steeredZ, steeredNormalX, normalY, steeredNormalZ, color, light, u, v);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, float normalX, float normalY, float normalZ, int color, int light, float u, float v) {
        consumer.addVertex(pose, modelX(x), modelY(y), modelZ(z))
            .setColor(color)
            .setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, normalX, normalY, normalZ);
    }

    private static int rgb(int r, int g, int b) {
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static class CarRenderState extends EntityRenderState {
        private final int[] tyrePaletteOffsets = new int[4];
        private final int[] tyreHeat = new int[4];
        private final int[] treadPhase = new int[4];
        private final int[] treadBlur = new int[4];
        private final int[] contaminationLevels = new int[4];
        public float yRot;
        public float frontWheelSteerDegrees;
        public int lightCoords;
        public int tyreCompound;
        public boolean tyresFitted = true;
        private TyreType tyreType = TyreType.SLICK;
        public float jackLift;
        public float bumpPitch;
        public CarLiveryColors liveryColors = CarLiveryColors.DEFAULT;
        public CarLiveryTexture liveryTexture = CarLiveryTexture.NONE;
    }
}

package com.openwheelracing.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.openwheelracing.client.livery.ClientLiveryTextures;
import com.openwheelracing.client.livery.ClientLiveryTextures.TemplateRegion;
import com.openwheelracing.client.livery.LiveryAtlasExport;
import com.openwheelracing.client.livery.LiveryPreviewRenderer;
import com.openwheelracing.client.render.ColoredObjModel;
import com.openwheelracing.client.render.OpenwheelCarRenderer;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.network.OWRNetwork;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import com.openwheelracing.client.livery.PictureLivery;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

public class LiveryEditorScreen extends Screen {
    private static final int MAX_VIEW_SIZE = 320;
    private static final int MIN_VIEW_SIZE = 192;
    private static final int MAX_HISTORY = 32;
    private static final int[] TEXTURE_ZOOM_FACTORS = {0, 1, 2, 4, 8};
    private static final int FIT_TEXTURE_ZOOM_INDEX = 0;
    private static final int MAX_TEXTURE_ZOOM_INDEX = TEXTURE_ZOOM_FACTORS.length - 1;
    private static final String PREVIEW_TEX_ID = "editor_3d_preview";
    private static final String TEXTURE_TEX_ID = "editor_livery_canvas";

    private final Screen parent;
    private final ItemStack stack;

    private NativeImage liveryImage;
    private CarLiveryTexture texture;
    private boolean pictureMode;
    private NativeImage importedPicture;
    private String importedName = "";

    private LiveryPreviewRenderer.Preview preview;
    private List<TextureAnnotation> annotations = List.of();
    private final ArrayDeque<HistoryEntry> undoStack = new ArrayDeque<>();
    private final ArrayDeque<HistoryEntry> redoStack = new ArrayDeque<>();
    private int textureZoomIndex = FIT_TEXTURE_ZOOM_INDEX;
    private int textureViewU;
    private int textureViewV;
    private boolean previewDirty = true;
    private boolean textureDirty = true;
    private Identifier previewLocation;
    private Identifier textureLocation;

    private int red = 235;
    private int green = 18;
    private int blue = 32;
    private int brushRadius = 8;

    private float yaw = 35.0f;
    private boolean paintingTexture;
    private boolean paintingPreview;
    private double lastPreviewX;
    private double lastPreviewY;
    private boolean panningTexture;
    private boolean rotating;
    private double lastPanX;
    private double lastPanY;

    private int viewSize;
    private int previewX;
    private int previewY;
    private int textureX;
    private int textureY;
    private int controlsX;
    private int controlsY;

    private String status = Component.translatable("screen.openwheelracing.livery.initial_hint").getString();

    public LiveryEditorScreen(Screen parent, ItemStack stack) {
        super(Component.translatable("screen.openwheelracing.livery.title"));
        this.parent = parent;
        this.stack = stack.copy();
    }

    @Override
    protected void init() {
        viewSize = Math.max(MIN_VIEW_SIZE, Math.min(MAX_VIEW_SIZE, Math.min((width - 48) / 2, height - 150)));
        int totalWidth = viewSize * 2 + 24;
        previewX = Math.max(8, (width - totalWidth) / 2);
        previewY = Math.max(28, (height - viewSize - 110) / 2);
        textureX = previewX + viewSize + 24;
        textureY = previewY;
        controlsX = previewX;
        controlsY = previewY + viewSize + 28;
        clampTextureView();

        if (liveryImage == null) {
            texture = PrototypeCarItem.getLiveryTexture(stack);
            pictureMode = texture.isPicture() || !texture.isPresent();
            NativeImage loaded = texture.isPresent()
                ? ClientLiveryTextures.loadOrCreate(Minecraft.getInstance(), texture, PrototypeCarItem.getLiveryColors(stack).body())
                : ClientLiveryTextures.independentTemplate(Minecraft.getInstance(), PrototypeCarItem.getLiveryColors(stack));
            liveryImage = texture != null && texture.isPresent() ? copyImage(loaded) : loaded;
            annotations = buildAnnotations();
            previewDirty = true;
            textureDirty = true;
        }

        if (annotations.isEmpty()) {
            annotations = buildAnnotations();
        }

        clearWidgets();
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.import"), button -> choosePicture(false))
            .bounds(controlsX + 216, controlsY + 16, 88, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.paste_path"), button -> importClipboardPath())
            .bounds(controlsX + 308, controlsY + 16, 96, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.import_atlas"), button -> choosePicture(true))
            .bounds(controlsX + 308, controlsY + 40, 96, 20).build());
        addRenderableWidget(new RgbSlider(controlsX, controlsY + 16, 104, 18, 0));
        addRenderableWidget(new RgbSlider(controlsX, controlsY + 40, 104, 18, 1));
        addRenderableWidget(new RgbSlider(controlsX, controlsY + 64, 104, 18, 2));
        addRenderableWidget(new BrushSlider(controlsX + 116, controlsY + 16, 88, 18));
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.save"), button -> save())
            .bounds(controlsX + 116, controlsY + 40, 42, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.back"), button -> closeToParent())
            .bounds(controlsX + 162, controlsY + 40, 42, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.reset"), button -> reset())
            .bounds(controlsX + 116, controlsY + 72, 44, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.zoom_out"), button -> zoomTexture(-1, textureX + viewSize / 2.0, textureY + viewSize / 2.0))
            .bounds(controlsX + 164, controlsY + 72, 44, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.zoom_in"), button -> zoomTexture(1, textureX + viewSize / 2.0, textureY + viewSize / 2.0))
            .bounds(controlsX + 212, controlsY + 72, 44, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.undo"), button -> undo())
            .bounds(controlsX + 260, controlsY + 72, 44, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.redo"), button -> redo())
            .bounds(controlsX + 308, controlsY + 72, 44, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.livery.export"), button -> exportAtlas())
            .tooltip(Tooltip.create(Component.translatable("screen.openwheelracing.livery.export_hint")))
            .bounds(controlsX + 356, controlsY + 72, 48, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // This editor can open in a frame where the assembly screen already blurred.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xEE14181E);

        if (previewDirty) {
            rebuildPreview();
            previewLocation = ClientLiveryTextures.register(Minecraft.getInstance(), PREVIEW_TEX_ID, copyImage(preview.image()));
            previewDirty = false;
        }
        if (textureDirty) {
            textureLocation = ClientLiveryTextures.register(Minecraft.getInstance(), TEXTURE_TEX_ID, renderTextureView());
            textureDirty = false;
        }

        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.preview_3d"), previewX, previewY - 14, 0xFFE8EDF2, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.texture_zoom", textureZoomLabel()), textureX, textureY - 14, 0xFFE8EDF2, false);
        drawImagePane(graphics, previewLocation, previewX, previewY, viewSize);
        drawImagePane(graphics, textureLocation, textureX, textureY, viewSize);
        drawAnnotations(graphics);

        if (insideTexture(mouseX, mouseY)) {
            if (importedPicture == null) drawBrushCursor(graphics, mouseX, mouseY);
            else drawPicturePlacement(graphics, mouseX, mouseY);
            drawTextureCoordinate(graphics, mouseX, mouseY);
        }

        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.brush_color"), controlsX, controlsY + 2, 0xFFB9C2CC, false);
        int color = brushColor();
        graphics.fill(controlsX + 216, controlsY + 40, controlsX + 234, controlsY + 58, color);
        graphics.renderOutline(controlsX + 216, controlsY + 40, 18, 18, 0xFF8792A2);
        graphics.drawString(font, CarLiveryColors.colorName(color), controlsX + 240, controlsY + 46, 0xFFB9C2CC, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.brush_radius", brushRadius), controlsX + 116, controlsY + 2, 0xFFE8EDF2, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.yaw", Math.round(yaw)), previewX, previewY + viewSize + 8, 0xFF8792A2, false);
        graphics.drawString(font, font.plainSubstrByWidth(status, viewSize * 2 + 24), previewX, previewY + viewSize + 20, 0xFF8792A2, false);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (importedPicture != null && insidePreview(event.x(), event.y()) && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && preview != null) {
            if (canvasSize() == 1024) {
                pastePictureOnCar(event.x(), event.y());
                return true;
            }
            int px = (int) event.x() - previewX, py = (int) event.y() - previewY;
            pastePictureAtUv(preview.hitU(px, py), preview.hitV(px, py));
            return true;
        }
        if (insideTexture(event.x(), event.y()) && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (importedPicture != null) {
                pastePictureAt(event.x(), event.y());
                return true;
            }
            paintingTexture = true;
            beginHistoryEdit();
            paintTextureAt(event.x(), event.y());
            return true;
        }
        if (insidePreview(event.x(), event.y()) && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && preview != null) {
            paintingPreview = true;
            beginHistoryEdit();
            lastPreviewX = event.x();
            lastPreviewY = event.y();
            paintPreviewAt(event.x(), event.y());
            return true;
        }
        if (insideTexture(event.x(), event.y()) && (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT || event.button() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) && textureZoomIndex != FIT_TEXTURE_ZOOM_INDEX) {
            panningTexture = true;
            lastPanX = event.x();
            lastPanY = event.y();
            return true;
        }
        if (insidePreview(event.x(), event.y()) && event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rotating = true;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (paintingPreview) {
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(event.x() - lastPreviewX, event.y() - lastPreviewY) / Math.max(1, brushRadius / 2.0)));
            for (int i = 1; i <= steps; i++) {
                paintPreviewAt(lastPreviewX + (event.x() - lastPreviewX) * i / steps,
                    lastPreviewY + (event.y() - lastPreviewY) * i / steps);
            }
            lastPreviewX = event.x();
            lastPreviewY = event.y();
            return true;
        }
        if (paintingTexture) {
            paintTextureAt(event.x(), event.y());
            return true;
        }
        if (panningTexture) {
            panTexture(event.x() - lastPanX, event.y() - lastPanY);
            lastPanX = event.x();
            lastPanY = event.y();
            return true;
        }
        if (rotating) {
            yaw = (float) ((yaw - dragX * 0.6) % 360.0);
            previewDirty = true;
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        paintingTexture = false;
        paintingPreview = false;
        panningTexture = false;
        rotating = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        boolean control = (event.modifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0;
        boolean shift = (event.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
        if (control && keyCode == GLFW.GLFW_KEY_V) {
            importClipboardPath();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && importedPicture != null) {
            importedPicture.close();
            importedPicture = null;
            status = Component.translatable("screen.openwheelracing.livery.cancelled").getString();
            return true;
        }
        if (control && keyCode == GLFW.GLFW_KEY_Z && !shift) {
            undo();
            return true;
        }
        if (control && (keyCode == GLFW.GLFW_KEY_Y || keyCode == GLFW.GLFW_KEY_Z && shift)) {
            redo();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_EQUAL || keyCode == GLFW.GLFW_KEY_KP_ADD) {
            zoomTexture(1, textureX + viewSize / 2.0, textureY + viewSize / 2.0);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_MINUS || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT) {
            zoomTexture(-1, textureX + viewSize / 2.0, textureY + viewSize / 2.0);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_0) {
            resetTextureZoom();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (insideTexture(mouseX, mouseY)) {
            zoomTexture(scrollY > 0.0 ? 1 : -1, mouseX, mouseY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        closeToParent();
    }

    @Override
    public void removed() {
        super.removed();
        if (preview != null) {
            preview.image().close();
            preview = null;
        }
        if (importedPicture != null) { importedPicture.close(); importedPicture = null; }
        if (liveryImage != null) { liveryImage.close(); liveryImage = null; }
        clearHistory(undoStack);
        clearHistory(redoStack);
    }

    private void drawImagePane(GuiGraphics graphics, Identifier location, int x, int y, int size) {
        graphics.fill(x - 2, y - 2, x + size + 2, y + size + 2, 0xFF050608);
        if (location != null) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, location, x, y, 0.0f, 0.0f, size, size, size, size, size, size);
        }
        graphics.renderOutline(x, y, size, size, 0xFF4A5568);
    }

    private void drawAnnotations(GuiGraphics graphics) {
        for (TextureAnnotation annotation : annotations) {
            int left = texturePixelScreenX(annotation.x());
            int top = texturePixelScreenY(annotation.y());
            int right = texturePixelScreenX(annotation.x() + annotation.width());
            int bottom = texturePixelScreenY(annotation.y() + annotation.height());
            int clippedLeft = Math.max(textureX, left);
            int clippedTop = Math.max(textureY, top);
            int clippedRight = Math.min(textureX + viewSize, right);
            int clippedBottom = Math.min(textureY + viewSize, bottom);
            if (clippedRight <= clippedLeft || clippedBottom <= clippedTop) {
                continue;
            }
            int w = clippedRight - clippedLeft;
            int h = clippedBottom - clippedTop;
            graphics.renderOutline(clippedLeft, clippedTop, w, h, annotation.color());
            if (w > font.width(annotation.name()) + 6 && h > 12) {
                graphics.fill(clippedLeft + 1, clippedTop + 1, clippedLeft + Math.min(w - 1, font.width(annotation.name()) + 5), clippedTop + 11, 0xAA050608);
                graphics.drawString(font, annotation.name(), clippedLeft + 3, clippedTop + 3, annotation.color(), false);
            }
        }
    }

    private void drawTextureCoordinate(GuiGraphics graphics, int mouseX, int mouseY) {
        int u = textureUCoordinate(mouseX);
        int v = textureVCoordinate(mouseY);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.livery.uv", u, v), textureX, textureY + viewSize + 8, 0xFFB9C2CC, false);
    }

    private void drawBrushCursor(GuiGraphics graphics, int mouseX, int mouseY) {
        int centerU = textureUCoordinate(mouseX);
        int centerV = textureVCoordinate(mouseY);
        if (brushRadius <= 1) {
            int x = texturePixelScreenX(centerU);
            int y = texturePixelScreenY(centerV);
            int size = texturePixelScreenSize();
            graphics.renderOutline(x, y, size, size, brushColor());
            return;
        }
        int diameter = Math.max(1, Math.round((brushRadius * 2.0f - 1.0f) * texturePixelScreenSize()));
        int x = texturePixelScreenX(centerU) - diameter / 2;
        int y = texturePixelScreenY(centerV) - diameter / 2;
        graphics.renderOutline(x, y, diameter, diameter, brushColor());
    }

    private void drawPicturePlacement(GuiGraphics graphics, int mouseX, int mouseY) {
        int u = textureUCoordinate(mouseX), v = textureVCoordinate(mouseY);
        for (TextureAnnotation panel : annotations) {
            if (u < panel.x() || v < panel.y() || u >= panel.x() + panel.width() || v >= panel.y() + panel.height()) continue;
            var placement = PictureLivery.fit(importedPicture.getWidth(), importedPicture.getHeight(), panel.x(), panel.y(), panel.width(), panel.height());
            int left = Math.max(textureX, texturePixelScreenX(placement.x()));
            int top = Math.max(textureY, texturePixelScreenY(placement.y()));
            int right = Math.min(textureX + viewSize, texturePixelScreenX(placement.x() + placement.width()));
            int bottom = Math.min(textureY + viewSize, texturePixelScreenY(placement.y() + placement.height()));
            if (right > left && bottom > top) graphics.renderOutline(left, top, right - left, bottom - top, 0xFFFFFFFF);
            return;
        }
    }

    private void pastePictureOnCar(double screenX, double screenY) {
        var placement = PictureLivery.fit(importedPicture.getWidth(), importedPicture.getHeight(),
            (int) screenX - previewX - viewSize / 4, (int) screenY - previewY - viewSize / 4, viewSize / 2, viewSize / 2);
        beginHistoryEdit();
        for (int y = 0; y < placement.height(); y++) for (int x = 0; x < placement.width(); x++) {
            int px = placement.x() + x, py = placement.y() + y;
            if (px < 0 || py < 0 || px >= viewSize || py >= viewSize) continue;
            int u = preview.hitU(px, py), v = preview.hitV(px, py);
            if (u < 0 || v < 0) continue;
            int color = importedPicture.getPixel(x * importedPicture.getWidth() / placement.width(), y * importedPicture.getHeight() / placement.height());
            liveryImage.setPixel(u, v, PictureLivery.composite(color, liveryImage.getPixel(u, v)));
        }
        previewDirty = true;
        textureDirty = true;
        status = Component.translatable("screen.openwheelracing.livery.placed", importedName, Component.translatable("screen.openwheelracing.livery.preview_3d")).getString();
    }

    private void paintPreviewAt(double screenX, double screenY) {
        if (preview == null) return;
        int centerX = (int) screenX - previewX, centerY = (int) screenY - previewY;
        for (int dy = -brushRadius; dy <= brushRadius; dy++) for (int dx = -brushRadius; dx <= brushRadius; dx++) {
            if (dx * dx + dy * dy > brushRadius * brushRadius) continue;
            int x = centerX + dx, y = centerY + dy;
            if (x < 0 || y < 0 || x >= viewSize || y >= viewSize) continue;
            int u = preview.hitU(x, y), v = preview.hitV(x, y);
            if (u >= 0 && v >= 0 && u < canvasSize() && v < canvasSize()) liveryImage.setPixel(u, v, brushColor());
        }
        previewDirty = true;
        textureDirty = true;
    }

    private void paintTextureAt(double screenX, double screenY) {
        int centerU = textureUCoordinate(screenX);
        int centerV = textureVCoordinate(screenY);
        int color = brushColor();
        if (brushRadius <= 1) {
            liveryImage.setPixel(centerU, centerV, color);
        } else {
            for (int dy = -brushRadius; dy <= brushRadius; dy++) {
                for (int dx = -brushRadius; dx <= brushRadius; dx++) {
                    if (dx * dx + dy * dy > brushRadius * brushRadius) {
                        continue;
                    }
                    int u = centerU + dx;
                    int v = centerV + dy;
                    if (u < 0 || v < 0 || u >= canvasSize() || v >= canvasSize()) {
                        continue;
                    }
                    liveryImage.setPixel(u, v, color);
                }
            }
        }
        previewDirty = true;
        textureDirty = true;
    }

    private int textureUCoordinate(double screenX) {
        int localX = Math.max(0, Math.min(viewSize - 1, (int) (screenX - textureX)));
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return clamp(localX * canvasSize() / viewSize, 0, canvasSize() - 1);
        }
        return clamp(textureViewU + localX / textureZoomFactor(), 0, canvasSize() - 1);
    }

    private int textureVCoordinate(double screenY) {
        int localY = Math.max(0, Math.min(viewSize - 1, (int) (screenY - textureY)));
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return clamp(localY * canvasSize() / viewSize, 0, canvasSize() - 1);
        }
        return clamp(textureViewV + localY / textureZoomFactor(), 0, canvasSize() - 1);
    }

    private NativeImage renderTextureView() {
        NativeImage image = new NativeImage(viewSize, viewSize, true);
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            for (int y = 0; y < viewSize; y++) {
                int sourceV = y * canvasSize() / viewSize;
                for (int x = 0; x < viewSize; x++) {
                    int sourceU = x * canvasSize() / viewSize;
                    image.setPixel(x, y, liveryImage.getPixel(sourceU, sourceV));
                }
            }
            return image;
        }
        int factor = textureZoomFactor();
        for (int y = 0; y < viewSize; y++) {
            int sourceV = clamp(textureViewV + y / factor, 0, canvasSize() - 1);
            for (int x = 0; x < viewSize; x++) {
                int sourceU = clamp(textureViewU + x / factor, 0, canvasSize() - 1);
                image.setPixel(x, y, liveryImage.getPixel(sourceU, sourceV));
            }
        }
        return image;
    }

    private void zoomTexture(int delta, double focusX, double focusY) {
        int nextZoomIndex = clamp(textureZoomIndex + delta, FIT_TEXTURE_ZOOM_INDEX, MAX_TEXTURE_ZOOM_INDEX);
        if (nextZoomIndex == textureZoomIndex) {
            status = Component.translatable("screen.openwheelracing.livery.texture_zoom", textureZoomLabel()).getString();
            return;
        }
        int focusU = textureUCoordinate(focusX);
        int focusV = textureVCoordinate(focusY);
        int localX = Math.max(0, Math.min(viewSize - 1, (int) (focusX - textureX)));
        int localY = Math.max(0, Math.min(viewSize - 1, (int) (focusY - textureY)));
        textureZoomIndex = nextZoomIndex;
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            textureViewU = 0;
            textureViewV = 0;
        } else {
            int factor = textureZoomFactor();
            textureViewU = focusU - localX / factor;
            textureViewV = focusV - localY / factor;
            clampTextureView();
        }
        textureDirty = true;
        status = Component.translatable("screen.openwheelracing.livery.texture_zoom", textureZoomLabel()).getString();
    }

    private void resetTextureZoom() {
        textureZoomIndex = FIT_TEXTURE_ZOOM_INDEX;
        textureViewU = 0;
        textureViewV = 0;
        textureDirty = true;
        status = Component.translatable("screen.openwheelracing.livery.texture_zoom", Component.translatable("screen.openwheelracing.livery.fit")).getString();
    }

    private void panTexture(double dragX, double dragY) {
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return;
        }
        int oldU = textureViewU;
        int oldV = textureViewV;
        int factor = textureZoomFactor();
        textureViewU -= Math.round((float) dragX / factor);
        textureViewV -= Math.round((float) dragY / factor);
        clampTextureView();
        if (oldU != textureViewU || oldV != textureViewV) {
            textureDirty = true;
        }
    }

    private void clampTextureView() {
        int visible = visibleTexturePixels();
        textureViewU = clamp(textureViewU, 0, Math.max(0, canvasSize() - visible));
        textureViewV = clamp(textureViewV, 0, Math.max(0, canvasSize() - visible));
    }

    private int visibleTexturePixels() {
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return canvasSize();
        }
        return Math.max(1, (viewSize + textureZoomFactor() - 1) / textureZoomFactor());
    }

    private int textureZoomFactor() {
        return TEXTURE_ZOOM_FACTORS[textureZoomIndex];
    }

    private String textureZoomLabel() {
        return textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX
            ? Component.translatable("screen.openwheelracing.livery.fit").getString() : textureZoomFactor() + "x";
    }

    private int texturePixelScreenX(int u) {
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return textureX + u * viewSize / canvasSize();
        }
        return textureX + (u - textureViewU) * textureZoomFactor();
    }

    private int texturePixelScreenY(int v) {
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return textureY + v * viewSize / canvasSize();
        }
        return textureY + (v - textureViewV) * textureZoomFactor();
    }

    private int texturePixelScreenSize() {
        if (textureZoomIndex == FIT_TEXTURE_ZOOM_INDEX) {
            return Math.max(1, Math.round(viewSize / (float) canvasSize()));
        }
        return textureZoomFactor();
    }

    private int canvasSize() { return liveryImage == null ? 512 : liveryImage.getWidth(); }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private void rebuildPreview() {
        if (preview != null) {
            preview.image().close();
        }
        preview = LiveryPreviewRenderer.render(liveryImage, PrototypeCarItem.getLiveryColors(stack), yaw, viewSize, viewSize, pictureMode);
    }

    private void choosePicture(boolean asAtlas) {
        try (MemoryStack memory = MemoryStack.stackPush()) {
            if (asAtlas && importedPicture != null) {
                importedPicture.close();
                importedPicture = null;
            }
            String selected = TinyFileDialogs.tinyfd_openFileDialog(Component.translatable("screen.openwheelracing.livery.import_picture_dialog").getString(), "",
                memory.pointers(memory.UTF8("*.png")), Component.translatable("screen.openwheelracing.livery.png_image").getString(), false);
            if (selected != null) {
                importPicture(Path.of(selected));
                if (asAtlas && importedPicture != null) {
                    if ((importedPicture.getWidth() != 512 && importedPicture.getWidth() != 1024) || importedPicture.getHeight() != importedPicture.getWidth()) {
                        status = Component.translatable("screen.openwheelracing.livery.atlas_size").getString();
                        importedPicture.close();
                        importedPicture = null;
                        return;
                    }
                    ClientLiveryTextures.normalizePicture(importedPicture);
                    beginHistoryEdit();
                    replaceLiveryImage(importedPicture);
                    importedPicture = null;
                    pictureMode = true;
                    annotations = buildAnnotations();
                    liveryImage.setPixel(0, 0, 0xFFFFFFFF);
                    status = Component.translatable("screen.openwheelracing.livery.atlas_loaded").getString();
                }
            }
        }
    }

    private void exportAtlas() {
        try (MemoryStack memory = MemoryStack.stackPush()) {
            String selected = TinyFileDialogs.tinyfd_saveFileDialog(
                Component.translatable("screen.openwheelracing.livery.export_hint").getString(),
                "picture_v2_export.png", memory.pointers(memory.UTF8("*.png")), "PNG");
            if (selected == null) return;
            Path target = Path.of(selected.toLowerCase(java.util.Locale.ROOT).endsWith(".png") ? selected : selected + ".png");
            var model = ColoredObjModel.load(minecraft.getResourceManager(),
                Identifier.fromNamespaceAndPath("openwheelracing", "objmodels/f1_car_2026.obj"));
            try (NativeImage png = LiveryAtlasExport.toIndependent(liveryImage, pictureMode,
                    PrototypeCarItem.getLiveryColors(stack), model.faces)) {
                png.writeToFile(target);
            }
            status = Component.translatable("screen.openwheelracing.livery.exported", target.getFileName()).getString();
        } catch (IOException | RuntimeException e) {
            status = Component.translatable("screen.openwheelracing.livery.export_failed", e.getMessage()).getString();
        }
    }

    private void importClipboardPath() {
        try {
            String value = Minecraft.getInstance().keyboardHandler.getClipboard().strip();
            if (value.startsWith("\"") && value.endsWith("\"")) value = value.substring(1, value.length() - 1);
            importPicture(value.startsWith("file:") ? Path.of(java.net.URI.create(value)) : Path.of(value));
        } catch (RuntimeException e) {
            status = Component.translatable("screen.openwheelracing.livery.invalid_path").getString();
        }
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) importPicture(paths.getFirst());
    }

    private void importPicture(Path path) {
        try {
            if (Files.size(path) > 16 * 1024 * 1024) throw new IOException("PNG exceeds 16 MiB");
            // Read dimensions before allocating native memory or decompressing pixels.
            byte[] bytes = Files.readAllBytes(path);
            java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(bytes);
            if (bytes.length < 24 || header.getLong(0) != 0x89504E470D0A1A0AL
                || header.getInt(12) != 0x49484452) throw new IOException("Expected a PNG image");
            int w = header.getInt(16), h = header.getInt(20);
            if (w <= 0 || h <= 0 || w > 4096 || h > 4096) throw new IOException("Maximum picture size is 4096 x 4096");
            NativeImage loaded = NativeImage.read(bytes);
            if (importedPicture != null) importedPicture.close();
            importedPicture = loaded;
            importedName = path.getFileName().toString();
            status = Component.translatable("screen.openwheelracing.livery.place", importedName).getString();
        } catch (IOException | RuntimeException e) {
            status = Component.translatable("screen.openwheelracing.livery.failed", e.getMessage()).getString();
        }
    }

    private void pastePictureAt(double x, double y) {
        pastePictureAtUv(textureUCoordinate(x), textureVCoordinate(y));
    }

    private void pastePictureAtUv(int u, int v) {
        for (TextureAnnotation panel : annotations) {
            if (u < panel.x() || v < panel.y() || u >= panel.x() + panel.width() || v >= panel.y() + panel.height()) continue;
            beginHistoryEdit();
            if (!pictureMode) {
                replaceLiveryImage(ClientLiveryTextures.pictureBase(liveryImage, PrototypeCarItem.getLiveryColors(stack)));
                pictureMode = true;
            }
            PictureLivery.Placement placement = PictureLivery.fit(importedPicture.getWidth(), importedPicture.getHeight(),
                panel.x(), panel.y(), panel.width(), panel.height());
            for (int py = 0; py < placement.height(); py++) {
                for (int px = 0; px < placement.width(); px++) {
                    int tx = placement.x() + px, ty = placement.y() + py;
                    int color = importedPicture.getPixel(px * importedPicture.getWidth() / placement.width(),
                        py * importedPicture.getHeight() / placement.height());
                    liveryImage.setPixel(tx, ty, PictureLivery.composite(color, liveryImage.getPixel(tx, ty)));
                }
            }
            previewDirty = true;
            textureDirty = true;
            status = Component.translatable("screen.openwheelracing.livery.placed", importedName, panel.name()).getString();
            return;
        }
        status = Component.translatable("screen.openwheelracing.livery.select_panel").getString();
    }

    private void save() {
        try {
            if (pictureMode) {
                // An immutable id avoids altering other cars sharing an older texture.
                texture = new CarLiveryTexture((canvasSize() == 1024 ? "picture_v2_" : "picture_v1_") + java.util.UUID.randomUUID());
                liveryImage.setPixel(0, 0, 0xFFFFFFFF);
                ClientLiveryTextures.save(Minecraft.getInstance(), texture.id(), liveryImage);
            } else if (texture == null || !texture.isPresent() || texture.isPicture()) {
                texture = ClientLiveryTextures.saveNew(Minecraft.getInstance(), liveryImage);
            } else {
                ClientLiveryTextures.save(Minecraft.getInstance(), texture.id(), liveryImage);
            }
            byte[] pngBytes = ClientLiveryTextures.readPngBytes(Minecraft.getInstance(), texture.id());
            OWRNetwork.sendToServer(new OWRNetwork.UploadLiveryTextureMessage(texture.id(), pngBytes));
            OWRNetwork.sendToServer(new OWRNetwork.SetLiveryTextureMessage(texture.id()));
            OpenwheelCarRenderer.invalidateLiveryCache(texture.id());
            status = Component.translatable("screen.openwheelracing.livery.saved", texture.id() + ".png").getString();
        } catch (IOException e) {
            status = Component.translatable("screen.openwheelracing.livery.save_failed", e.getMessage()).getString();
        }
    }

    private void reset() {
        beginHistoryEdit();
        if (canvasSize() == 1024) {
            replaceLiveryImage(ClientLiveryTextures.independentTemplate(Minecraft.getInstance(), PrototypeCarItem.getLiveryColors(stack)));
            return;
        }
        ClientLiveryTextures.fillTemplate(liveryImage, PrototypeCarItem.getLiveryColors(stack).body());
        if (pictureMode) replaceLiveryImage(ClientLiveryTextures.pictureBase(liveryImage, PrototypeCarItem.getLiveryColors(stack)));
        previewDirty = true;
        textureDirty = true;
        status = Component.translatable("screen.openwheelracing.livery.template_reset").getString();
    }

    private void beginHistoryEdit() {
        undoStack.addLast(new HistoryEntry(copyImage(liveryImage), pictureMode));
        while (undoStack.size() > MAX_HISTORY) {
            HistoryEntry removed = undoStack.removeFirst();
            removed.image().close();
        }
        clearHistory(redoStack);
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            status = Component.translatable("screen.openwheelracing.livery.nothing_to_undo").getString();
            return;
        }
        redoStack.addLast(new HistoryEntry(copyImage(liveryImage), pictureMode));
        restoreHistory(undoStack.removeLast());
        status = Component.translatable("screen.openwheelracing.livery.undo_done").getString();
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            status = Component.translatable("screen.openwheelracing.livery.nothing_to_redo").getString();
            return;
        }
        undoStack.addLast(new HistoryEntry(copyImage(liveryImage), pictureMode));
        restoreHistory(redoStack.removeLast());
        status = Component.translatable("screen.openwheelracing.livery.redo_done").getString();
    }

    private record HistoryEntry(NativeImage image, boolean picture) {}

    private void restoreHistory(HistoryEntry entry) {
        pictureMode = entry.picture();
        replaceLiveryImage(entry.image());
        annotations = buildAnnotations();
    }

    private void replaceLiveryImage(NativeImage image) {
        NativeImage old = liveryImage;
        liveryImage = image;
        old.close();
        previewDirty = true;
        textureDirty = true;
    }

    private void clearHistory(ArrayDeque<HistoryEntry> stack) {
        while (!stack.isEmpty()) {
            stack.removeLast().image().close();
        }
    }

    private List<TextureAnnotation> buildAnnotations() {
        if (canvasSize() == 1024) return List.of();
        List<TextureAnnotation> result = new ArrayList<>();
        int colorIndex = 0;
        for (TemplateRegion region : ClientLiveryTextures.templateRegions(Minecraft.getInstance())) {
            result.add(new TextureAnnotation(annotationName(region.group()), region.x(), region.y(), region.width(), region.height(), annotationColor(colorIndex++)));
        }
        return result;
    }

    private String annotationName(String group) {
        return switch (group) {
            case "Chassis" -> Component.translatable("screen.openwheelracing.livery.annotation.body").getString();
            case "Left-FW-Endplate" -> Component.translatable("screen.openwheelracing.livery.annotation.left_front_wing").getString();
            case "Right-FW-Endplate" -> Component.translatable("screen.openwheelracing.livery.annotation.right_front_wing").getString();
            case "Wheel_Front_Left" -> Component.translatable("screen.openwheelracing.livery.annotation.front_left_wheel").getString();
            case "Wheel_Front_Right" -> Component.translatable("screen.openwheelracing.livery.annotation.front_right_wheel").getString();
            case "Wheel_Rear_Left" -> Component.translatable("screen.openwheelracing.livery.annotation.rear_left_wheel").getString();
            case "Wheel_Rear_Right" -> Component.translatable("screen.openwheelracing.livery.annotation.rear_right_wheel").getString();
            default -> group;
        };
    }

    private int annotationColor(int index) {
        int[] colors = {0xFF4ADE80, 0xFF60A5FA, 0xFFFACC15, 0xFFF472B6, 0xFFC084FC, 0xFF22D3EE};
        return colors[index % colors.length];
    }

    private boolean insidePreview(double x, double y) {
        return x >= previewX && y >= previewY && x < previewX + viewSize && y < previewY + viewSize;
    }

    private boolean insideTexture(double x, double y) {
        return x >= textureX && y >= textureY && x < textureX + viewSize && y < textureY + viewSize;
    }

    private int brushColor() {
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }

    private NativeImage copyImage(NativeImage source) {
        NativeImage copy = new NativeImage(source.getWidth(), source.getHeight(), true);
        copy.copyFrom(source);
        return copy;
    }

    private void closeToParent() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    private class RgbSlider extends AbstractSliderButton {
        private final int channel;

        private RgbSlider(int x, int y, int width, int height, int channel) {
            super(x, y, width, height, Component.empty(), 0.0);
            this.channel = channel;
            value = currentValue() / 255.0;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable("screen.openwheelracing.livery.rgb_value", name(), currentValue()));
        }

        @Override
        protected void applyValue() {
            int v = (int) Math.round(value * 255.0);
            switch (channel) {
                case 0 -> red = v;
                case 1 -> green = v;
                case 2 -> blue = v;
                default -> {}
            }
        }

        private int currentValue() {
            return switch (channel) {
                case 0 -> red;
                case 1 -> green;
                case 2 -> blue;
                default -> 0;
            };
        }

        private String name() {
            return switch (channel) {
                case 0 -> "R";
                case 1 -> "G";
                case 2 -> "B";
                default -> "?";
            };
        }
    }

    private class BrushSlider extends AbstractSliderButton {
        private BrushSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Component.empty(), (brushRadius - 1) / 31.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable("screen.openwheelracing.livery.brush_radius", brushRadius));
        }

        @Override
        protected void applyValue() {
            brushRadius = 1 + (int) Math.round(value * 31.0);
        }
    }

    private record TextureAnnotation(String name, int x, int y, int width, int height, int color) {}
}

# Offline livery workbench

Build and open the self-contained HTML:

```sh
# From the repository root:
./gradlew exportLiveryWorkbenchModel
npm --prefix tools/livery-workbench ci
npm --prefix tools/livery-workbench run build
open build/livery/livery-workbench.html
```

The generated file includes Three.js, the model, CSS, and all application code. It works directly from disk, without a server or CDN. Copy that one HTML file to share the tool. Use a browser with WebGL enabled. No images or projects are uploaded.

The build also writes the same finished page to `tools/livery-workbench/index.html` and `tools/livery-workbench/dist/index.html`; either opens directly. The build source is `index.template.html`, which contains placeholders and is not an application entry point.

Use **Place picture on car** to choose a picture, or focus the 3D view and paste/drop an image onto it. Move the placement box, resize its corner (Shift allows free aspect), use the wheel to scale, and rotate/mirror it with the controls. **Apply picture** or Enter bakes it into the atlas; Escape cancels without changing your layers. You can rotate the car while placing to choose the projection direction.

A projected image crosses adjoining faces using their actual 3D positions, irrespective of the orientation or location of their separate UV patches. Accelerated mesh rays exclude hidden surfaces and follow the mod’s two-sided rendering, including visible faces whose mesh winding points away from the camera. The result stays attached to the car when the view rotates. It is a projection from the chosen view, so an image is not automatically wrapped onto the occluded opposite side. Rotate the car and place another image there if needed.

**Place picture on car** always adds a new layer. Select an existing picture and choose **Edit on car** to convert an atlas layer or reposition a projected layer; the original projector view is restored. Project saves retain the source image, baked pixels, and placement, and PNG export is still a single standard v2 atlas. There are no additional in-game decal layers or render passes.

Select **Brush** or **Eraser**, then left-drag directly on the 3D car. Right-drag or Alt-drag orbits the camera; scroll zooms. The brush radius is measured in screen pixels. Painting uses a depth-tested GPU texel-address buffer, so only visible paintable surfaces receive strokes. Each 3D stroke is a separate undoable layer; erasing restores the base atlas in that area. Surface strokes remain attached to UVs rather than moving when the camera turns.

Version 2 gives each of the 25,880 paintable OBJ faces a private, padded UV region in a 1024×1024 atlas. No pair of paintable faces shares a texel, including edges. This removes the planar sidepod overlap without changing the car mesh, face count, or gameplay geometry submission count. Small faces receive small texture patches; brush painting on the car is the easiest way to work across adjacent faces. The Java packer is the sole source of the browser and mod UVs.

Existing unversioned liveries and `picture_v1_` 512×512 liveries still render with their original mapping in the mod. Importing a 512×512 PNG into the new workbench reprojects it into the independent atlas; finite-resolution resampling can change fine details. Export uses `picture_v2_`. Version 1 JSON projects remain usable in the previous workbench (a copy is retained at `build/livery/legacy-v1-workbench.html` during this upgrade); export them as PNG before importing here. Version 2 projects keep editable layers.

Choose English or 中文 in the header; the choice is saved in this browser. Atlas zoom accepts any percentage from 5% to 6400%. The wheel zooms around the pointer; Space-drag or middle-drag pans without painting. **Fit** resets the atlas view.

When adding, pasting, or dropping a picture, drag on the import preview to crop it or enter its bounds in pixels. Use **Transparent color** or **Pick from image** to remove matching colors. A tolerance of 0 removes exact matches. Higher values include nearby colors and preserve the alpha of pixels that remain. **Open atlas PNG** keeps the original atlas dimensions and layout.

The left half is an orbitable 3D view; the right half is the paint editor. Select a panel on the car or atlas, then paste an actual image with Ctrl/Cmd+V, drop a file, or use **Add picture**. The image fits the panel. **Focus panel** zooms and scrolls the editor to small panels for painting. **Move** drags layers; the square handle resizes them (Shift keeps the aspect ratio). Position, size, rotation, opacity, mirroring, ordering, and visibility have controls below the canvas. Brush, eraser, line, rectangle, ellipse, text, color picker, undo/redo, and zoom are available. Keyboard shortcuts are shown in tooltips. The direct **Paste image** button depends on browser clipboard permissions; keyboard paste and file selection remain available.

**Save project** downloads editable JSON with embedded images; **Open project** restores it. **Export PNG** creates a 1024×1024 atlas with a `picture_v2_` filename, transparent unused space, and the reserved white pixel at (0, 0). Paint, pictures, and shapes are clipped to the texels referenced by paintable car faces, including edge/sliver texels needed for nearest filtering. Empty island rectangles and gaps remain transparent. In the mod's livery editor, select **Import atlas**, choose this PNG, and **Save**. Use **Import PNG** in the mod for placing a single image on one panel instead. No world editing is required.

The build also generates ready-to-paint PNGs in `templates/`: `picture_v2_template_transparent.png`, `picture_v2_template_black.png`, and a white-on-black `paint-mask.png` for external editors. The templates color-code chassis, wheel details, and front-wing endplates; `template-info.json` lists the colors. The PNGs contain no labels or panel boxes that could become accidental paint. Keep their 1024×1024 dimensions and white texel at (0, 0). Open them using **Open atlas PNG** in the workbench or **Import atlas** in the mod.

## Renderer fidelity and verification

`exportLiveryWorkbenchModel` runs the production Java `ColoredObjModel` and `OpenwheelCarRenderer` helpers. It exports transformed vertex positions, original normals, half-pixel UV coordinates, paintability, panel rectangles, preset face colors, and first-triangle sample coordinates for face-color comparison. Float32 buffers preserve the Java values; the browser does not implement the atlas packer independently. Quads use Minecraft's `0,1,2,2,3,0` indices, including degenerate triangle quads. Independent UV cells have one texel of padding on every side. Both faces render, as in `entityCutoutNoCull`.

The picture shader uses nearest filtering, no mipmaps, top-left image coordinates, raw texture/face RGB multiplication, and no additional color-space conversion or tone mapping. Its optional directional lighting uses Minecraft 1.21.11's `light.glsl` equation and default overworld light directions, including separate front/back lighting for the no-cull entity pipeline. The browser is a material/UV proof, not a complete Minecraft scene renderer: environment lightmap, fog, overlays, world orientation, resource-pack/shader changes, camera projection, and post-processing can differ. Turn lighting off for a raw color proof. Browser MSAA uses centroid UV interpolation so subpixel triangles do not extrapolate into white gutters; this changes preview edge antialiasing, not the saved atlas or UV layout.

**Face-color comparison** uses the exported first-triangle sample pixel and exported preset fallback color. For an imported transparent atlas, it uses the original alpha to select fallback colors; **Picture** normalizes transparency against white, as `ClientLiveryTextures` does. **Original preset** disables the PNG entirely.

The page checks model buffers, UV bounds, white texels, and Java-generated aspect-fit/alpha-compositing reference vectors at startup. Model and renderer source hashes identify the Java export. The build checks hashes of the model, material, atlas packer, renderer, compositing, and palette sources to reject stale exports. **Pixel proof** performs a GPU readback of the current atlas using the same material shader.

Run checks:

```sh
./gradlew build exportLiveryWorkbenchModel
npm --prefix tools/livery-workbench run build
npm --prefix tools/livery-workbench test
npm --prefix tools/livery-workbench run test:browser
npm --prefix tools/livery-workbench run test:projection
npm --prefix tools/livery-workbench run test:ux
```

Browser tests use Playwright and an installed Google Chrome in a temporary browser profile. They load the final HTML via `file://`, compare every position/UV with the Java buffers and every legacy face color with its Java sample, check GPU texture readback against all 4,194,304 RGBA channels, exercise clipboard image paste and pointer-based tools/transforms, round-trip projects and PNG files, and check desktop/mobile layouts. Screenshots and test export files go under `build/livery/`.

Dependencies are pinned in `package-lock.json`; bundled Three.js and three-mesh-bvh retain their MIT license notices. Sources are under this directory; generated `dist/` and `node_modules/` are ignored.

## Minecraft livery benchmark

The development-only probe compares presets, 512×512 pictures, and 1024×1024 pictures on the same 24-car grid. It also uploads a high-entropy 1024×1024 PNG and checks the hash of the file returned by the dedicated server. The server and client use separate game directories under `build/livery/`.

Configure `build/livery/runtime-server/server.properties` with `server-ip=127.0.0.1`, `server-port=25576`, `online-mode=false`, and a flat test world. After reviewing the Minecraft EULA, accept it for that server. Run `./gradlew runLiveryBenchmarkServer`, then `./gradlew runLiveryBenchmarkClient` in a second terminal. The client connects automatically and writes `runtime-client/client-report.json`, screenshots, and a JFR recording. The server report is `runtime-server/server-report.json`. Frame times include GPU completion and show separate loading and steady samples.

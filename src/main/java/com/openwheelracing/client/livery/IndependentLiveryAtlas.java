package com.openwheelracing.client.livery;

import com.openwheelracing.client.render.ColoredObjModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Version 2: every paintable OBJ face owns a disjoint, padded texel rectangle. */
public final class IndependentLiveryAtlas {
    public static final int SIZE = 1024;
    public record Cell(int x, int y, int size) {}
    private final Cell[] cells;

    public IndependentLiveryAtlas(List<ColoredObjModel.Face> faces) {
        Cell[] packed = null;
        for (double density = 256; packed == null && density >= 1; density *= 0.75) {
            packed = pack(faces, density);
        }
        if (packed == null) throw new IllegalStateException("Too many paintable faces for the independent livery atlas");
        cells = packed;
    }

    private static Cell[] pack(List<ColoredObjModel.Face> faces, double density) {
        record Request(int face, int size) {}
        List<Request> requests = new ArrayList<>();
        for (int i = 0; i < faces.size(); i++) {
            var f = faces.get(i);
            if (!f.hasLiveryRegion() || !LiveryUvMapping.isPaintableMaterial(f.materialRgb())) continue;
            double area = area(f.x0(), f.y0(), f.z0(), f.x1(), f.y1(), f.z1(), f.x2(), f.y2(), f.z2())
                + area(f.x0(), f.y0(), f.z0(), f.x2(), f.y2(), f.z2(), f.x3(), f.y3(), f.z3());
            int side = 4;
            while (side < 128 && side < Math.sqrt(area) * density + 3) side *= 2;
            requests.add(new Request(i, side));
        }
        requests.sort(Comparator.comparingInt(Request::size).reversed().thenComparingInt(Request::face));
        List<List<Cell>> free = new ArrayList<>();
        for (int i = 0; i <= 10; i++) free.add(new ArrayList<>());
        free.get(10).add(new Cell(0, 0, SIZE));
        Cell[] result = new Cell[faces.size()];
        for (Request request : requests) {
            int level = Integer.numberOfTrailingZeros(request.size()), available = level;
            while (available <= 10 && free.get(available).isEmpty()) available++;
            if (available > 10) return null;
            Cell cell = free.get(available).removeLast();
            while (available > level) {
                available--;
                int half = cell.size() / 2;
                free.get(available).add(new Cell(cell.x() + half, cell.y(), half));
                free.get(available).add(new Cell(cell.x(), cell.y() + half, half));
                free.get(available).add(new Cell(cell.x() + half, cell.y() + half, half));
                cell = new Cell(cell.x(), cell.y(), half);
            }
            result[request.face()] = cell;
        }
        return result;
    }

    private static double area(float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz) {
        double ux = bx - ax, uy = by - ay, uz = bz - az, vx = cx - ax, vy = cy - ay, vz = cz - az;
        double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        return Math.sqrt(x * x + y * y + z * z) * 0.5;
    }

    public Cell cell(int face) { return cells[face]; }

    public float[] uvs(int face, int vertexCount) {
        Cell c = cells[face];
        if (c == null) return new float[] {.5f / SIZE, .5f / SIZE, .5f / SIZE, .5f / SIZE, .5f / SIZE, .5f / SIZE, .5f / SIZE, .5f / SIZE};
        float loX = (c.x() + 1.5f) / SIZE, loY = (c.y() + 1.5f) / SIZE;
        float hiX = (c.x() + c.size() - 1.5f) / SIZE, hiY = (c.y() + c.size() - 1.5f) / SIZE;
        return new float[] {loX, loY, hiX, loY, hiX, hiY, vertexCount == 3 ? hiX : loX, hiY};
    }
}

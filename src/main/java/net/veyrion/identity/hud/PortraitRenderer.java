package net.veyrion.identity.hud;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Renders a formal, front-facing, head-to-waist 3D view of a Minecraft skin (head+hat, torso+jacket, both arms+sleeves)
 * with a slight yaw/pitch so depth is visible. Pure Java2D, deterministic, no Bukkit.
 * Output: rows x cols ARGB (0 = transparent), meant to be shown as coloured pixel glyphs.
 */
public final class PortraitRenderer {
    private PortraitRenderer() {}
    public static final int COLS = 36, ROWS = 44;
    private static final double YAW = Math.toRadians(-16), PITCH = Math.toRadians(8), SCALE = 2.0;

    /** Converts legacy 64x32 skins to the 64x64 layout. */
    public static BufferedImage normalize(BufferedImage in) {
        BufferedImage o = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = o.createGraphics(); g.drawImage(in, 0, 0, null);
        if (in.getHeight() == 32) { // mirror right arm/leg into left slots
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) { o.setRGB(32 + (15 - x), 48 + y, in.getRGB(40 + x, 16 + y)); }
            mirrorArm(in, o);
        }
        g.dispose(); return o;
    }
    private static void mirrorArm(BufferedImage in, BufferedImage o) {
        // faces of the right arm (40,16) are 4 wide: top(44,16) bottom(48,16) | right(40,20) front(44,20) left(48,20) back(52,20); mirror front/back, swap sides
        copyFlip(in, o, 44, 20, 36, 52, 4, 12); copyFlip(in, o, 52, 20, 44, 52, 4, 12);
        copyFlip(in, o, 40, 20, 40, 52, 4, 12); copyFlip(in, o, 48, 20, 32, 52, 4, 12); copyFlip(in, o, 44, 16, 36, 48, 4, 4);
    }
    private static void copyFlip(BufferedImage in, BufferedImage o, int sx, int sy, int dx, int dy, int w, int h) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o.setRGB(dx + x, dy + y, in.getRGB(sx + (w - 1 - x), sy + y));
    }

    private record Box(double x0, double x1, double y0, double y1, double z0, double z1, int u, int v, int w, int h, int d, boolean overlay) {}
    private record Face(double[][] corners, double depth, int[] texels, double shade) {} // corners: 4 xyz points of the quad grid origin handled below

    public static int[][] render(BufferedImage skinIn, boolean slim) {
        BufferedImage skin = normalize(skinIn); int aw = slim ? 3 : 4;
        List<Box> boxes = new ArrayList<>();
        boxes.add(new Box(-4 - aw, -4, 0, 12, -2, 2, 40, 16, aw, 12, 4, false));          // character's right arm (viewer's left)
        boxes.add(new Box(4, 4 + aw, 0, 12, -2, 2, 32, 48, aw, 12, 4, false));            // left arm
        boxes.add(new Box(-4, 4, 0, 12, -2, 2, 16, 16, 8, 12, 4, false));                 // torso
        boxes.add(new Box(-4, 4, 12, 20, -4, 4, 0, 0, 8, 8, 8, false));                   // head
        boxes.add(new Box(-4 - aw - .25, -4 + .25, -.25, 12.25, -2.25, 2.25, 40, 32, aw, 12, 4, true));
        boxes.add(new Box(4 - .25, 4 + aw + .25, -.25, 12.25, -2.25, 2.25, 48, 48, aw, 12, 4, true));
        boxes.add(new Box(-4.25, 4.25, -.25, 12.25, -2.25, 2.25, 16, 32, 8, 12, 4, true));
        boxes.add(new Box(-4.5, 4.5, 11.75, 20.5, -4.5, 4.5, 32, 0, 8, 8, 8, true));
        BufferedImage canvas = new BufferedImage(COLS * 4, ROWS * 4, BufferedImage.TYPE_INT_ARGB); // 4x supersample
        Graphics2D g = canvas.createGraphics();
        List<Box> order = new ArrayList<>(boxes);
        order.sort(Comparator.comparingInt((Box b) -> b.overlay ? 1 : 0).thenComparingDouble(b -> depthOf((b.x0 + b.x1) / 2, (b.y0 + b.y1) / 2, (b.z0 + b.z1) / 2)));
        for (Box b : order) drawBox(g, skin, b);
        g.dispose();
        int[][] out = new int[ROWS][COLS];
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++) {
            int cx = c * 4 + 2, cy = r * 4 + 2; int p = canvas.getRGB(cx, cy);
            out[r][c] = (p >>> 24) >= 128 ? (p | 0xFF000000) : 0;
        }
        return out;
    }
    private static double[] proj(double x, double y, double z) {
        double x1 = x * Math.cos(YAW) + z * Math.sin(YAW), z1 = -x * Math.sin(YAW) + z * Math.cos(YAW);
        double y2 = y * Math.cos(PITCH) - z1 * Math.sin(PITCH), z2 = y * Math.sin(PITCH) + z1 * Math.cos(PITCH);
        return new double[]{x1, y2, z2};
    }
    private static double depthOf(double x, double y, double z) { return proj(x, y, z)[2]; }
    private static double[] toCanvas(double[] p) { return new double[]{(COLS / 2.0 + p[0] * SCALE) * 4, (ROWS * 0.5 - (p[1] - 10) * SCALE) * 4}; }

    private static void drawBox(Graphics2D g, BufferedImage skin, Box b) {
        // face definitions: origin, u-axis, v-axis (3D), texture rect, shade
        double w = b.x1 - b.x0, h = b.y1 - b.y0, d = b.z1 - b.z0; int u = b.u, v = b.v, W = b.w, H = b.h, D = b.d;
        double[][][] faces = {
            {{b.x0, b.y1, b.z1}, {w, 0, 0}, {0, -h, 0}, {u + D, v + D, W, H}, {1.0}},      // front (+z)
            {{b.x0, b.y1, b.z0}, {0, 0, d}, {0, -h, 0}, {u + D + W, v + D, D, H}, {0.72}},  // character left side (+x) drawn below as needed
            {{b.x1, b.y1, b.z1}, {0, 0, -d}, {0, -h, 0}, {u, v + D, D, H}, {0.72}},
            {{b.x0, b.y1, b.z0}, {w, 0, 0}, {0, 0, d}, {u + D, v, W, D}, {1.12}},           // top
        };
        // face 1 above is the -x side seen from outside: its u axis runs front->back i.e. +z -> -z
        faces[1] = new double[][]{{b.x0, b.y1, b.z1}, {0, 0, -d}, {0, -h, 0}, {u + D + W, v + D, D, H}, {0.72}};
        faces[2] = new double[][]{{b.x1, b.y1, b.z0}, {0, 0, d}, {0, -h, 0}, {u, v + D, D, H}, {0.72}};
        faces[3] = new double[][]{{b.x0, b.y1, b.z1}, {w, 0, 0}, {0, 0, -d}, {u + D, v, W, D}, {1.12}};
        List<double[][]> vis = new ArrayList<>();
        for (double[][] f : faces) { double[] n = normal(f); if (proj(n[0], n[1], n[2])[2] > 0.001 - 0) vis.add(f); }
        // normals are computed so that outward-facing faces have positive depth component; swap handled in normal()
        for (double[][] f : vis) {
            int[] tr = {(int) f[3][0], (int) f[3][1], (int) f[3][2], (int) f[3][3]};
            for (int ty = 0; ty < tr[3]; ty++) for (int tx = 0; tx < tr[2]; tx++) {
                int argb = skin.getRGB(Math.min(63, tr[0] + tx), Math.min(63, tr[1] + ty));
                int a = argb >>> 24; if (a < 128) continue; if (b.overlay && a < 200) continue;
                Color col = shade(argb, f[4][0]);
                double[] p0 = at(f, tx, ty), p1 = at(f, tx + 1, ty), p2 = at(f, tx + 1, ty + 1), p3 = at(f, tx, ty + 1);
                int[] xs = new int[4], ys = new int[4]; double[][] ps = {p0, p1, p2, p3};
                for (int i = 0; i < 4; i++) { double[] c = toCanvas(proj(ps[i][0], ps[i][1], ps[i][2])); xs[i] = (int) Math.round(c[0]); ys[i] = (int) Math.round(c[1]); }
                g.setColor(col); g.fillPolygon(xs, ys, 4); g.drawPolygon(xs, ys, 4);
            }
        }
    }
    private static double[] normal(double[][] f) {
        double[] a = f[1], b = f[2];
        double[] n = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        double l = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]); if (l == 0) return new double[]{0, 0, 0};
        // u x v points inward for the layouts above when v runs downward; flip so it points outward (checked per face by caller geometry)
        return new double[]{-n[0] / l, -n[1] / l, -n[2] / l};
    }
    private static double[] at(double[][] f, int tx, int ty) {
        double su = tx / f[3][2], sv = ty / f[3][3];
        return new double[]{f[0][0] + f[1][0] * su + f[2][0] * sv, f[0][1] + f[1][1] * su + f[2][1] * sv, f[0][2] + f[1][2] * su + f[2][2] * sv};
    }
    private static Color shade(int argb, double k) {
        int r = (int) Math.min(255, ((argb >> 16) & 255) * k), gg = (int) Math.min(255, ((argb >> 8) & 255) * k), bl = (int) Math.min(255, (argb & 255) * k);
        return new Color(r, gg, bl);
    }
}

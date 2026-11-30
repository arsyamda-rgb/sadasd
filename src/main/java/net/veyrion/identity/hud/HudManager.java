package net.veyrion.identity.hud;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.veyrion.identity.gui.Glyphs;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BiConsumer;

/**
 * KTP as a camera-locked HUD overlay. Java Edition cannot draw arbitrary client HUD from the server, so the card is built from
 * billboarded Display entities that are visible ONLY to the viewer and re-positioned in front of their camera every tick:
 *  1. background: the ItemsAdder glyph "ktp_card" (parchment, borders, logo, labels, seal, footer from the master KTP image)
 *  2. dynamic fields: TextDisplay (name, age, birth, race, number)
 *  3. portrait: 3D skin render shown as tinted pixel glyphs ("ktp_px")
 * Tunables live in config.yml (hud.*) because exact on-screen scale depends on the client's font metrics.
 */
public final class HudManager implements Listener {
    private static final double TEXT_PX = 0.025; // world size of one font pixel at scale 1
    private static final int CARD_W = 380, CARD_H = 240;
    private final Plugin plugin; private final Glyphs glyphs; private final SkinCache skins;
    private final double distance, widthBlocks, fineY; private final int radius;
    private final Map<UUID, Hud> huds = new HashMap<>(); private BukkitTask task; private int tick;
        public interface CloseListener { void closed(UUID viewer, String reason); }
    private CloseListener closeListener = (v, r) -> {};

    private static final class Part { final Display e; final double x, y, depth; Part(Display e, double x, double y, double d) { this.e = e; this.x = x; this.y = y; this.depth = d; } }
    private static final class Hud { Player viewer; UUID owner; boolean radiusBound; final List<Part> parts = new ArrayList<>(); }

    public HudManager(Plugin plugin, Glyphs glyphs, SkinCache skins, double distance, double widthBlocks, double fineY, int radius) {
        this.plugin = plugin; this.glyphs = glyphs; this.skins = skins; this.distance = distance; this.widthBlocks = widthBlocks; this.fineY = fineY; this.radius = radius;
    }
    public void setCloseListener(CloseListener l) { closeListener = l; }
    public void start() { task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L); Bukkit.getPluginManager().registerEvents(this, plugin); }
    public void stop() { if (task != null) task.cancel(); for (UUID u : new ArrayList<>(huds.keySet())) close(u, "shutdown"); }
    public boolean has(UUID viewer) { return huds.containsKey(viewer); }

    /** Show `card` to `viewer`. radiusBound: auto-close when the viewer is farther than the radius from the card owner. */
    public void show(Player viewer, CardData card, boolean radiusBound, LocalDate today) {
        close(viewer.getUniqueId(), "replaced");
        String[] tex = null; Player ownerOnline = Bukkit.getPlayer(card.owner());
        if (ownerOnline != null) tex = SkinCache.textureOf(ownerOnline);
        final String[] fTex = tex; UUID viewerId = viewer.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SkinCache.Skin skin = skins.load(card.owner(), fTex);
            int[][] px = PortraitRenderer.render(skin.image(), skin.slim());
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player v = Bukkit.getPlayer(viewerId); if (v == null || !v.isOnline()) return;
                build(v, card, px, radiusBound, today);
            });
        });
    }

    private void build(Player viewer, CardData card, int[][] px, boolean radiusBound, LocalDate today) {
        close(viewer.getUniqueId(), "replaced");
        Hud h = new Hud(); h.viewer = viewer; h.owner = card.owner(); h.radiusBound = radiusBound;
        double u = widthBlocks / CARD_W, ts = u / TEXT_PX; World w = viewer.getWorld(); Location at = viewer.getEyeLocation();
        // 1 background glyph (glyph centre sits 77.5 card-px above the text anchor, see docs/HUD.md)
        h.parts.add(spawnText(h, w, at, Component.text(glyphs.ktpCard()), ts, 0, 77.5 + fineY / u, 0.000, 0));
        // 2 dynamic text
        TextColor ink = TextColor.color(0x3a2e14), gold = TextColor.color(0xa67a1c);
        String name = card.name().toUpperCase(Locale.ROOT), race = card.race().label.toUpperCase(Locale.ROOT);
        String age = card.age(today) + " TAHUN", birth = net.veyrion.identity.core.AgeCalc.format(card.birth());
        field(h, w, at, name, ink, 187.5, 97, ts, u, 173); field(h, w, at, age, ink, 187.5, 124.5, ts, u, 173);
        field(h, w, at, birth, ink, 187.5, 151.5, ts, u, 173); field(h, w, at, race, gold, 187.5, 179, ts, u, 173);
        field(h, w, at, (card.preview() ? "PRATINJAU - " : "NO. ") + card.idNumber(), ink, 240, 218, ts, u, 95);
        // 3 portrait: pixel glyph grid inside the portrait frame (x 28..99, y 89..191 in card px)
        Component portrait = portraitComponent(px);
        double pts = ts * Math.min(71.0 / (PortraitRenderer.COLS * 10), 102.0 / (PortraitRenderer.ROWS * 9));
        h.parts.add(spawnText(h, w, at, portrait, pts, 63.5 - CARD_W / 2.0, 140 - CARD_H / 2.0, 0.004, 0));
        // 4 instruction
        h.parts.add(spawnText(h, w, at, Component.text("SNEAK UNTUK MENUTUP", TextColor.color(0xf1e9d2)), ts * 1.3, 0, CARD_H / 2.0 + 12, 0.002, 0x99000000));
        huds.put(viewer.getUniqueId(), h);
        viewer.sendActionBar(Component.text("SNEAK UNTUK MENUTUP", TextColor.color(0xb8892b)));
    }

    private void field(Hud h, World w, Location at, String text, TextColor col, double left, double cy, double ts, double u, double maxW) {
        double tw = TextWidths.width(text), s = tw > maxW ? maxW / tw : 1.0, cx = left + tw * s / 2.0;
        h.parts.add(spawnText(h, w, at, Component.text(text, col), ts * s, cx - CARD_W / 2.0, cy - CARD_H / 2.0, 0.002, 0));
    }

    /** Spawn a viewer-only billboarded TextDisplay. x/y are card-px offsets from card centre (y down handled by callers via also()). */
    private Part spawnText(Hud h, World w, Location at, Component text, double scale, double xPx, double yPx, double depth, int bg) {
        double u = widthBlocks / CARD_W;
        TextDisplay td = w.spawn(at, TextDisplay.class, d -> {
            d.setVisibleByDefault(false); d.setPersistent(false);
            d.text(text); d.setBillboard(Display.Billboard.CENTER); d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setLineWidth(100000); d.setShadowed(false); d.setSeeThrough(false); d.setDefaultBackground(false);
            d.setBackgroundColor(Color.fromARGB(bg, 0, 0, 0)); d.setTextOpacity((byte) 255);
            d.setBrightness(new Display.Brightness(15, 15)); d.setViewRange(0.2f); d.setTeleportDuration(1);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f((float) scale, (float) scale, (float) scale), new Quaternionf()));
        });
        h.viewer.showEntity(plugin, td);
        return new Part(td, xPx * u, -yPx * u, depth);
    }

    private Component portraitComponent(int[][] px) {
        String ch = glyphs.ktpPx(); net.kyori.adventure.text.TextComponent.Builder b = Component.text();
        for (int r = 0; r < px.length; r++) {
            int c = 0;
            while (c < px[r].length) { int col = px[r][c], run = 1; while (c + run < px[r].length && px[r][c + run] == col) run++;
                b.append(Component.text(ch.repeat(run), TextColor.color(col == 0 ? 0xF5ECD4 : (col & 0xFFFFFF)))); // transparent texels take the portrait-frame fill colour
                c += run; }
            if (r < px.length - 1) b.append(Component.newline());
        }
        return b.build();
    }

    private void tick() {
        tick++;
        for (Iterator<Map.Entry<UUID, Hud>> it = huds.entrySet().iterator(); it.hasNext();) {
            Hud h = it.next().getValue(); Player v = h.viewer;
            if (!v.isOnline() || v.isDead()) { it.remove(); discard(h); closeListener.closed(v.getUniqueId(), "offline"); continue; }
            if (h.radiusBound && tick % 5 == 0) {
                Player o = Bukkit.getPlayer(h.owner);
                boolean in = o != null && o.isOnline() && !v.getUniqueId().equals(h.owner)
                        ? net.veyrion.identity.core.ShareRules.withinRadius(o.getWorld().equals(v.getWorld()), o.getLocation().getX() - v.getLocation().getX(), o.getLocation().getY() - v.getLocation().getY(), o.getLocation().getZ() - v.getLocation().getZ(), radius)
                        : o != null && o.isOnline() && v.getUniqueId().equals(h.owner);
                if (!in) { it.remove(); discard(h); v.sendActionBar(Component.text("KTP ditutup (di luar radius).", TextColor.color(0xc8b070))); closeListener.closed(v.getUniqueId(), "radius"); continue; }
            }
            if (tick % 20 == 0) v.sendActionBar(Component.text("SNEAK UNTUK MENUTUP", TextColor.color(0xb8892b)));
            Location eye = v.getEyeLocation(); Vector dir = eye.getDirection().normalize();
            Vector right = dir.clone().crossProduct(new Vector(0, 1, 0)); if (right.lengthSquared() < 1e-6) { double yaw = Math.toRadians(eye.getYaw()); right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw)); }
            right.normalize(); Vector up = right.clone().crossProduct(dir); // right x dir = up
            Vector base = eye.toVector().add(dir.clone().multiply(distance));
            for (Part p : h.parts) {
                Vector pos = base.clone().add(right.clone().multiply(p.x)).add(up.clone().multiply(p.y)).add(dir.clone().multiply(-p.depth));
                p.e.teleport(new Location(eye.getWorld(), pos.getX(), pos.getY(), pos.getZ()));
            }
        }
    }

    public void close(UUID viewer, String reason) { Hud h = huds.remove(viewer); if (h != null) { discard(h); closeListener.closed(viewer, reason); } }
    public void closeAllOwnedBy(UUID owner) { for (Hud h : new ArrayList<>(huds.values())) if (h.owner.equals(owner) && !h.viewer.getUniqueId().equals(owner)) close(h.viewer.getUniqueId(), "owner-left"); }
    private void discard(Hud h) { for (Part p : h.parts) p.e.remove(); h.parts.clear(); }
    @EventHandler public void onSneak(PlayerToggleSneakEvent e) { if (e.isSneaking() && huds.containsKey(e.getPlayer().getUniqueId())) close(e.getPlayer().getUniqueId(), "sneak"); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { close(e.getPlayer().getUniqueId(), "quit"); closeAllOwnedBy(e.getPlayer().getUniqueId()); }
}

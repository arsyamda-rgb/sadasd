package net.veyrion.identity.hud;

import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerTextures;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** Skin textures: downloaded from the profile's texture URL (async only) and cached on disk per UUID so offline owners still render. */
public final class SkinCache {
    public record Skin(BufferedImage image, boolean slim) {}
    private final File dir; private final Logger log; private final ConcurrentHashMap<UUID, Skin> mem = new ConcurrentHashMap<>();
    public SkinCache(File dataFolder, Logger log) { this.dir = new File(dataFolder, "skins"); this.log = log; dir.mkdirs(); }

    /** Main thread: remember the URL of an online player's skin. Cheap. Returns URL string or null. */
    public static String[] textureOf(Player p) {
        PlayerTextures t = p.getPlayerProfile().getTextures(); URL u = t.getSkin();
        return u == null ? null : new String[]{u.toString(), t.getSkinModel() == PlayerTextures.SkinModel.SLIM ? "slim" : "classic"};
    }
    /** Async-safe. Never throws; falls back to disk cache then the bundled default skin. */
    public Skin load(UUID uuid, String[] tex) {
        if (tex != null) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(tex[0]).openConnection(); c.setConnectTimeout(4000); c.setReadTimeout(4000);
                try (InputStream in = c.getInputStream()) { BufferedImage img = ImageIO.read(in);
                    if (img != null) { Skin s = new Skin(img, "slim".equals(tex[1])); mem.put(uuid, s);
                        try { ImageIO.write(img, "png", new File(dir, uuid + ".png")); Files.writeString(new File(dir, uuid + ".model").toPath(), tex[1]); } catch (Exception ignored) {}
                        return s; } }
            } catch (Exception e) { log.fine("Skin download failed for " + uuid + ": " + e.getMessage()); }
        }
        Skin m = mem.get(uuid); if (m != null) return m;
        try { File f = new File(dir, uuid + ".png");
            if (f.isFile()) { boolean slim = false; File mf = new File(dir, uuid + ".model"); if (mf.isFile()) slim = Files.readString(mf.toPath()).trim().equals("slim");
                return new Skin(ImageIO.read(f), slim); } } catch (Exception ignored) {}
        try (InputStream in = SkinCache.class.getResourceAsStream("/assets/default_skin.png")) { return new Skin(ImageIO.read(in), false); } catch (Exception e) { return new Skin(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), false); }
    }
}

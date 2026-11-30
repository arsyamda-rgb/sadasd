package net.veyrion.identity;

import net.veyrion.identity.core.*;
import net.veyrion.identity.gui.*;
import net.veyrion.identity.hud.*;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.file.*;
import java.time.Clock;
import java.time.ZoneId;

public final class VeyrionIdentityPlugin extends JavaPlugin {
    private Db db; private HudManager hud; private GuiManager gui; private KiCommand cmd;

    @Override public void onEnable() {
        saveDefaultConfig(); FileConfiguration c = getConfig();
        try { Fmt.zone = ZoneId.of(c.getString("timezone", "Asia/Jakarta")); } catch (Exception e) { getLogger().warning("timezone invalid, using Asia/Jakarta"); }
        boolean ia = Bukkit.getPluginManager().isPluginEnabled("ItemsAdder");
        if (!ia) getLogger().severe("ItemsAdder is not enabled: GUI backgrounds and icons will not render. Install/enable ItemsAdder.");
        installPack(c.getBoolean("itemsadder.auto-install-pack", true));
        try { Class.forName("org.sqlite.JDBC"); db = new Db("jdbc:sqlite:" + new File(getDataFolder(), c.getString("database.file", "veyrion.db")).getAbsolutePath()); }
        catch (Exception e) { getLogger().severe("Database failed to start: " + e); Bukkit.getPluginManager().disablePlugin(this); return; }
        Settings st = new Settings(c.getInt("pending-hours", 24), c.getInt("name-change-cooldown-days", 30), c.getInt("appeal-cooldown-days", 7));
        IdentityService svc = new IdentityService(db, Clock.systemUTC(), st);
        Glyphs glyphs = new Glyphs(ia);
        if (ia && !glyphs.offsetResolvable()) getLogger().warning("ItemsAdder FontImageWrapper not found via reflection; GUI offset may not resolve. See docs/INSTALL.md.");
        hud = new HudManager(this, glyphs, new SkinCache(getDataFolder(), getLogger()), c.getDouble("hud.distance", 1.15), c.getDouble("hud.card-width-blocks", 1.25), c.getDouble("hud.fine-tune-y", 0.0), c.getInt("share.radius", 5));
        hud.start();
        gui = new GuiManager(this, svc, glyphs, new Icons(), hud, new Pages(svc));
        Bukkit.getPluginManager().registerEvents(gui, this);
        ShareRules.Cooldown cd = new ShareRules.Cooldown(Clock.systemUTC(), c.getLong("share.cooldown-seconds", 10) * 1000);
        ShareRules.Consent consent = new ShareRules.Consent(Clock.systemUTC(), c.getLong("view-request.timeout-seconds", 30) * 1000, c.getLong("view-request.spam-seconds", 15) * 1000);
        cmd = new KiCommand(this, svc, gui, hud, cd, consent, c.getInt("share.radius", 5));
        PluginCommand pc = getCommand("ki"); pc.setExecutor(cmd); pc.setTabCompleter(cmd);
        Bukkit.getPluginManager().registerEvents(new Listener2(this, svc, gui), this);
        Bukkit.getScheduler().runTaskTimer(this, () -> { svc.expirePending(); cmd.tickConsent(); }, 20L * 20, 20L * 10);
        getLogger().info("VeyrionIdentity enabled.");
    }
    @Override public void onDisable() { if (hud != null) hud.stop(); if (db != null) db.close(); }

    /** Copies the generated ItemsAdder content pack into plugins/ItemsAdder/contents/veyrion (overwrites when the bundled version changed). */
    private void installPack(boolean enabled) {
        if (!enabled) return;
        try {
            File target = new File(getDataFolder().getParentFile(), "ItemsAdder/contents/veyrion"); File marker = new File(target, ".veyrion-pack-version");
            String ver = getPluginMeta().getVersion(); if (marker.isFile() && Files.readString(marker.toPath()).trim().equals(ver)) return;
            try (InputStream mi = getResource("itemsadder/manifest.txt")) { if (mi == null) return;
                for (String rel : new String(mi.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) { if (rel.isBlank()) continue;
                    try (InputStream in = getResource("itemsadder/contents/veyrion/" + rel)) { if (in == null) continue; Path out = target.toPath().resolve(rel); Files.createDirectories(out.getParent()); Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); } } }
            Files.writeString(marker.toPath(), ver);
            getLogger().warning("VeyrionIdentity ItemsAdder pack installed/updated. Run /iazip (or /iareload) then restart players' resource pack.");
        } catch (Exception e) { getLogger().warning("Could not install ItemsAdder pack: " + e); }
    }
}

package net.veyrion.identity;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.veyrion.identity.core.*;
import net.veyrion.identity.core.Models.Citizen;
import net.veyrion.identity.gui.GuiManager;
import net.veyrion.identity.gui.Pages;
import net.veyrion.identity.hud.CardData;
import net.veyrion.identity.hud.HudManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

/** /ki, /ki daftar|lihat|tunjuk|paksa|trust|untrust — the only commands (citizen features live in the GUI). */
final class KiCommand implements CommandExecutor, TabCompleter {
    private static final TextColor GOLD = TextColor.color(0xb8892b), TXT = TextColor.color(0xf1e9d2), BAD = TextColor.color(0xe07050);
    private final VeyrionIdentityPlugin plugin; private final IdentityService svc; private final GuiManager gui; private final HudManager hud;
    private final ShareRules.Cooldown share; private final ShareRules.Consent consent; private final int radius;
    private final Map<UUID, ShareRules.Req> notified = new HashMap<>();

    KiCommand(VeyrionIdentityPlugin pl, IdentityService s, GuiManager g, HudManager h, ShareRules.Cooldown c, ShareRules.Consent cs, int radius) { plugin = pl; svc = s; gui = g; hud = h; share = c; consent = cs; this.radius = radius; }

    private static void msg(CommandSender s, String m) { s.sendMessage(Component.text("[Veyrion] ", GOLD).append(Component.text(m, TXT))); }
    private static void err(CommandSender s, String m) { s.sendMessage(Component.text("[Veyrion] ", GOLD).append(Component.text(m, BAD))); }
    private Actor actor(Player p) { return svc.actorFor(p.getUniqueId(), p.getName(), p.hasPermission("veyrionidentity.admin")); }

    @Override public boolean onCommand(CommandSender sender, Command c, String label, String[] a) {
        if (!(sender instanceof Player p)) { err(sender, "Perintah ini hanya untuk pemain."); return true; }
        if (!p.hasPermission("veyrionidentity.use") && !p.hasPermission("veyrionidentity.admin")) { err(p, "Kamu tidak memiliki izin."); return true; }
        Pages pg = gui.pages();
        if (a.length == 0) { Actor ac = actor(p); var ctx = gui.contextFor(p); gui.open(p, ac.staff() ? () -> pg.mainAdmin(ctx) : () -> pg.citizenMenu(ctx)); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "daftar" -> daftar(p, a); case "lihat" -> lihat(p, a); case "tunjuk" -> tunjuk(p); case "paksa" -> paksa(p, a);
                case "trust" -> trust(p, a, true); case "untrust" -> trust(p, a, false);
                default -> err(p, "Penggunaan: /ki | daftar <player> | lihat <player> | tunjuk | paksa <target> | trust <player> | untrust <player>");
            }
        } catch (Exception e) { plugin.getLogger().warning("/ki " + sub + " failed: " + e); err(p, "Terjadi kesalahan internal."); }
        return true;
    }

    private void daftar(Player p, String[] a) {
        Actor ac = actor(p); if (!ac.staff()) { err(p, "Hanya admin dan trusted staff."); return; }
        if (a.length < 2) { err(p, "Penggunaan: /ki daftar <player>"); return; }
        Player t = Bukkit.getPlayerExact(a[1]); if (t == null) { err(p, "Pemain harus online."); return; }
        Result<Void> r = svc.startRegistration(ac, t.getUniqueId(), t.getName());
        if (!r.ok()) { err(p, r.message()); return; }
        msg(p, "Pendaftaran dimulai untuk " + t.getName() + ". Ia akan mengisi formulir lewat GUI.");
        msg(t, "Staff memulai pendaftaran KTP-mu. Isi formulir yang terbuka (atau ketik /ki).");
        var tc = gui.contextFor(t); Pages.RegDraft draft = new Pages.RegDraft();
        gui.openStack(t, List.of(() -> gui.pages().citizenMenu(tc), () -> gui.pages().registerForm(tc, draft)));
    }
    private void lihat(Player p, String[] a) {
        if (a.length < 2) { err(p, "Penggunaan: /ki lihat <player>"); return; }
        Player t = Bukkit.getPlayerExact(a[1]); if (t == null) { err(p, "Pemain harus online."); return; }
        Optional<Citizen> z = svc.activeCitizen(t.getUniqueId()); if (z.isEmpty()) { err(p, t.getName() + " tidak memiliki KTP aktif."); return; }
        Result<ShareRules.Req> r = consent.create(p.getUniqueId(), t.getUniqueId()); if (!r.ok()) { err(p, r.message()); return; }
        ShareRules.Req req = r.value();
        ClickCallback.Options o = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(35)).build();
        Component yes = Component.text("[TERIMA]", NamedTextColor.GREEN).clickEvent(ClickEvent.callback(aud -> answer(req, t, true), o));
        Component no = Component.text("[TOLAK]", NamedTextColor.RED).clickEvent(ClickEvent.callback(aud -> answer(req, t, false), o));
        t.sendMessage(Component.text("Pemain " + p.getName() + " ingin melihat kartu identitas milikmu. Apakah kamu bersedia memberikan izin untuk menampilkan KTP-mu?", TXT));
        t.sendMessage(yes.append(Component.text("   ")).append(no));
        msg(p, "Permintaan dikirim ke " + t.getName() + ". Menunggu jawaban (30 detik).");
    }
    private void answer(ShareRules.Req req, Player target, boolean accept) {
        Result<ShareRules.Req> r = consent.respond(req.id(), target.getUniqueId());
        if (!r.ok()) { err(target, r.message()); return; }
        Player requester = Bukkit.getPlayer(req.requester());
        if (!accept) { msg(target, "Kamu menolak permintaan."); if (requester != null) err(requester, target.getName() + " menolak permintaanmu."); return; }
        Optional<Citizen> z = svc.activeCitizen(target.getUniqueId());
        if (z.isEmpty() || requester == null) { err(target, "Permintaan tidak dapat dilanjutkan."); return; }
        msg(target, "Kamu mengizinkan " + requester.getName() + " melihat KTP-mu.");
        Bukkit.getScheduler().runTask(plugin, () -> hud.show(requester, CardData.of(z.get()), false, svc.today()));
        svc.historyExternal(z.get().idNumber(), target.getUniqueId(), "CARD_VIEWED", requester.getName() + " melihat KTP dengan izin", requester.getUniqueId());
    }
    void tickConsent() {
        for (ShareRules.Req r : consent.purge()) {
            Player a = Bukkit.getPlayer(r.requester()), b = Bukkit.getPlayer(r.target());
            if (a != null) err(a, "Permintaan melihat KTP kedaluwarsa (tidak dijawab)."); if (b != null) msg(b, "Permintaan melihat KTP telah kedaluwarsa.");
        }
    }
    private void tunjuk(Player p) {
        Optional<Citizen> z = svc.activeCitizen(p.getUniqueId()); if (z.isEmpty()) { err(p, "Kamu belum memiliki KTP aktif."); return; }
        long rem = share.tryUse(p.getUniqueId()); if (rem > 0) { err(p, "Cooldown: tunggu " + ((rem + 999) / 1000) + " detik lagi."); return; }
        CardData card = CardData.of(z.get()); int n = 0;
        for (Player o : p.getWorld().getPlayers()) {
            boolean in = o.equals(p) || ShareRules.withinRadius(true, o.getLocation().getX() - p.getLocation().getX(), o.getLocation().getY() - p.getLocation().getY(), o.getLocation().getZ() - p.getLocation().getZ(), radius);
            if (!in) continue; hud.show(o, card, !o.equals(p), svc.today()); if (!o.equals(p)) { n++; msg(o, p.getName() + " menunjukkan KTP-nya. Sneak untuk menutup."); }
        }
        svc.historyExternal(z.get().idNumber(), p.getUniqueId(), "CARD_SHOWN", "Ditunjukkan kepada " + n + " pemain dalam radius " + radius + " blok", p.getUniqueId());
        msg(p, "KTP ditunjukkan kepada " + n + " pemain terdekat.");
    }
    private void paksa(Player p, String[] a) {
        Actor ac = actor(p); if (!ac.staff()) { err(p, "Hanya admin dan trusted staff."); return; }
        if (a.length < 2) { err(p, "Penggunaan: /ki paksa <target>"); return; }
        UUID tu = lookup(a[1]); if (tu == null) { err(p, "Pemain tidak ditemukan."); return; }
        Optional<Citizen> z = svc.activeCitizen(tu); if (z.isEmpty()) { err(p, "Target tidak memiliki KTP aktif."); return; }
        hud.show(p, CardData.of(z.get()), false, svc.today());
        svc.auditExternal(ac, "FORCE_VIEW", tu, z.get().idNumber(), "Paksa lihat KTP oleh " + p.getName());
        svc.historyExternal(z.get().idNumber(), tu, "CARD_FORCED", "KTP dilihat paksa oleh " + p.getName(), p.getUniqueId());
        Player t = Bukkit.getPlayer(tu); if (t != null) msg(t, "Staff " + p.getName() + " melihat KTP-mu.");
    }
    private void trust(Player p, String[] a, boolean on) {
        Actor ac = actor(p); if (!ac.admin()) { err(p, "Hanya admin yang dapat mengelola trusted staff."); return; }
        if (a.length < 2) { err(p, "Penggunaan: /ki " + (on ? "trust" : "untrust") + " <player>"); return; }
        UUID tu = lookup(a[1]); if (tu == null) { err(p, "Pemain tidak ditemukan (harus pernah masuk server)."); return; }
        String name = Optional.ofNullable(Bukkit.getOfflinePlayer(tu).getName()).orElse(a[1]);
        Result<Void> r = on ? svc.trust(ac, tu, name) : svc.untrust(ac, tu, name);
        if (!r.ok()) { err(p, r.message()); return; }
        msg(p, name + (on ? " kini trusted staff." : " tidak lagi trusted staff."));
        Player t = Bukkit.getPlayer(tu);
        if (t != null) { if (on) msg(t, "Kamu dijadikan trusted staff Veyrion."); else { gui.closeFor(tu); hud.close(tu, "untrust"); err(t, "Status trusted staff-mu dicabut. Seluruh akses staff hilang."); } }
    }
    private UUID lookup(String name) {
        Player o = Bukkit.getPlayerExact(name); if (o != null) return o.getUniqueId();
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name); return off != null && off.hasPlayedBefore() ? off.getUniqueId() : null;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) return List.of(); Actor ac = actor(p); List<String> out = new ArrayList<>();
        if (a.length == 1) { out.addAll(List.of("lihat", "tunjuk")); if (ac.staff()) out.addAll(List.of("daftar", "paksa")); if (ac.admin()) out.addAll(List.of("trust", "untrust")); }
        else if (a.length == 2 && !a[0].equalsIgnoreCase("tunjuk")) for (Player o : Bukkit.getOnlinePlayers()) out.add(o.getName());
        String pre = a[a.length - 1].toLowerCase(Locale.ROOT); out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(pre)); return out;
    }
}

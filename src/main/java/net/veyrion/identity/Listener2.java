package net.veyrion.identity;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.veyrion.identity.core.IdentityService;
import net.veyrion.identity.gui.GuiManager;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

final class Listener2 implements Listener {
    private final Plugin plugin; private final IdentityService svc; private final GuiManager gui;
    Listener2(Plugin p, IdentityService s, GuiManager g) { plugin = p; svc = s; gui = g; }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            for (String n : svc.takeNotifications(p.getUniqueId())) p.sendMessage(Component.text("[Veyrion] " + n, TextColor.color(0xb8892b)));
            if (svc.invite(p.getUniqueId()).isPresent()) p.sendMessage(Component.text("[Veyrion] Staff memulai pendaftaran KTP-mu. Ketik /ki untuk mengisi formulir.", TextColor.color(0xb8892b)));
        }, 40L);
    }
}

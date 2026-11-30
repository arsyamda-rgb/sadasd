package net.veyrion.identity.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.veyrion.identity.core.Actor;
import net.veyrion.identity.core.IdentityService;
import net.veyrion.identity.hud.CardData;
import net.veyrion.identity.hud.HudManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Chest GUIs using the Diamond GUI technique (painted background glyph in the title, items on top), natively in Java.
 * Every click is cancelled; actions are dispatched to Btn handlers, which call IdentityService (permission checked server side).
 */
public final class GuiManager implements Listener {
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.builder().character('&').hexColors().build();
    private final Plugin plugin; private final IdentityService svc; private final Glyphs glyphs; private final Icons icons; private final HudManager hud; private final Pages pages;
    private final Map<UUID, Session> sessions = new HashMap<>(); private final Map<UUID, Long> lastClick = new HashMap<>();

    private static final class Session { final Deque<Supplier<Page>> stack = new ArrayDeque<>(); boolean switching, renderQueued; Consumer<String> prompt; String promptInitial = ""; boolean promptDone; }
    private static final class VHolder implements InventoryHolder { Page page; Inventory inv; @Override public Inventory getInventory() { return inv; } }
    private static final class PHolder implements InventoryHolder { Inventory inv; @Override public Inventory getInventory() { return inv; } }

    public GuiManager(Plugin plugin, IdentityService svc, Glyphs glyphs, Icons icons, HudManager hud, Pages pages) {
        this.plugin = plugin; this.svc = svc; this.glyphs = glyphs; this.icons = icons; this.hud = hud; this.pages = pages;
    }
    public Pages pages() { return pages; }
    /** Context bound to the player's session (created on demand); pages built from commands need one. */
    public GuiContext contextFor(Player p) { return new Ctx(p, sessions.computeIfAbsent(p.getUniqueId(), k -> new Session())); }

    public void open(Player p, Supplier<Page> page) {
        hud.close(p.getUniqueId(), "gui");
        Session s = sessions.computeIfAbsent(p.getUniqueId(), k -> new Session()); s.stack.clear(); s.stack.push(page); render(p, s);
    }
    public void openStack(Player p, List<Supplier<Page>> bottomToTop) {
        Session s = sessions.computeIfAbsent(p.getUniqueId(), k -> new Session()); s.stack.clear(); for (Supplier<Page> x : bottomToTop) s.stack.push(x); render(p, s);
    }
    public void closeFor(UUID id) { Session s = sessions.remove(id); Player p = Bukkit.getPlayer(id); if (s != null && p != null) { p.closeInventory(); } }
    public boolean hasSession(UUID id) { return sessions.containsKey(id); }

    private void queue(Player p, Session s) { if (s.renderQueued) return; s.renderQueued = true; Bukkit.getScheduler().runTask(plugin, () -> { s.renderQueued = false; if (sessions.get(p.getUniqueId()) == s && p.isOnline()) render(p, s); }); }

    private void render(Player p, Session s) {
        if (s.stack.isEmpty()) { sessions.remove(p.getUniqueId()); p.closeInventory(); return; }
        Page page = new Ctx(p, s).safeBuild(s.stack.peek()); if (page == null) { sessions.remove(p.getUniqueId()); p.closeInventory(); return; }
        VHolder h = new VHolder(); h.page = page;
        Inventory inv = Bukkit.createInventory(h, page.rows * 9, glyphs.title(page.titleKey)); h.inv = inv;
        for (Map.Entry<Integer, Btn> e : page.slots.entrySet()) inv.setItem(e.getKey(), stack(e.getValue()));
        s.switching = true; try { p.openInventory(inv); } finally { s.switching = false; }
    }
    private ItemStack stack(Btn b) {
        ItemStack it = b.head() != null || "head".equals(b.icon()) ? new ItemStack(Material.PLAYER_HEAD) : icons.item(b.icon());
        ItemMeta m = it.getItemMeta();
        if (m instanceof SkullMeta sm && b.head() != null) sm.setOwningPlayer(Bukkit.getOfflinePlayer(b.head()));
        m.displayName(LEG.deserialize(b.name()).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>(); for (String l : b.lore()) lore.add(LEG.deserialize(l).decoration(TextDecoration.ITALIC, false));
        m.lore(lore); m.addItemFlags(org.bukkit.inventory.ItemFlag.values()); it.setItemMeta(m); return it;
    }

    private final class Ctx implements GuiContext {
        final Player p; final Session s;
        Ctx(Player p, Session s) { this.p = p; this.s = s; }
        Page safeBuild(Supplier<Page> sup) { try { return sup.get(); } catch (Exception e) { plugin.getLogger().warning("GUI build failed: " + e); p.sendMessage(Component.text("Terjadi kesalahan saat membuka halaman.", NamedTextColor.RED)); return null; } }
        @Override public UUID viewer() { return p.getUniqueId(); }
        @Override public String viewerName() { return p.getName(); }
        @Override public Actor actor() { return svc.actorFor(p.getUniqueId(), p.getName(), p.hasPermission("veyrionidentity.admin")); }
        @Override public void open(Supplier<Page> page) { s.stack.push(page); queue(p, s); }
        @Override public void replace(Supplier<Page> page) { if (!s.stack.isEmpty()) s.stack.pop(); s.stack.push(page); queue(p, s); }
        @Override public void back() { if (!s.stack.isEmpty()) s.stack.pop(); if (s.stack.isEmpty()) close(); else queue(p, s); }
        @Override public void close() { sessions.remove(p.getUniqueId()); Bukkit.getScheduler().runTask(plugin, p::closeInventory); }
        @Override public void say(String m) { p.sendMessage(LEG.deserialize("&#b8892b[Veyrion] &#f1e9d2" + m)); }
        @Override public void error(String m) { p.sendMessage(LEG.deserialize("&#b8892b[Veyrion] &#e07050" + m)); }
        @Override public void showCard(CardData c) { close(); Bukkit.getScheduler().runTask(plugin, () -> hud.show(p, c, false, svc.today())); }
        @Override public boolean knownPlayer(UUID u) { return Bukkit.getPlayer(u) != null || Bukkit.getOfflinePlayer(u).hasPlayedBefore(); }
        @Override public UUID resolvePlayer(String t) {
            if (t == null) return null; String x = t.trim(); try { return UUID.fromString(x); } catch (IllegalArgumentException ignored) {}
            Player o = Bukkit.getPlayerExact(x); if (o != null) return o.getUniqueId();
            var off = Bukkit.getOfflinePlayerIfCached(x); return off == null ? null : off.getUniqueId();
        }
        @Override public boolean canPromptHere() { return true; }
        @Override public void prompt(String title, String initial, Consumer<String> cb) {
            s.prompt = cb; s.promptInitial = initial == null ? "" : initial; s.promptDone = false;
            Bukkit.getScheduler().runTask(plugin, () -> {
                PHolder ph = new PHolder(); Inventory inv = Bukkit.createInventory(ph, InventoryType.ANVIL, Component.text(title, net.kyori.adventure.text.format.TextColor.color(0xb8892b))); ph.inv = inv;
                ItemStack paper = new ItemStack(Material.PAPER); ItemMeta m = paper.getItemMeta(); m.displayName(Component.text(s.promptInitial.isEmpty() ? " " : s.promptInitial).decoration(TextDecoration.ITALIC, false)); paper.setItemMeta(m);
                inv.setItem(0, paper); s.switching = true; try { p.openInventory(inv); } finally { s.switching = false; }
            });
        }
    }

    // ---------------- events ----------------
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder top = e.getView().getTopInventory().getHolder();
        if (top instanceof PHolder) { handlePromptClick(e); return; }
        if (!(top instanceof VHolder vh)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        ClickType t = e.getClick(); if (t != ClickType.LEFT && t != ClickType.RIGHT && t != ClickType.SHIFT_LEFT && t != ClickType.SHIFT_RIGHT) return;
        long now = System.currentTimeMillis(); Long last = lastClick.get(p.getUniqueId()); if (last != null && now - last < 150) return; lastClick.put(p.getUniqueId(), now);
        Session s = sessions.get(p.getUniqueId()); if (s == null) return;
        Btn b = vh.page.slots.get(e.getSlot()); if (b == null) return;
        try { b.click().accept(new Ctx(p, s)); }
        catch (Exception ex) { plugin.getLogger().warning("GUI action failed: " + ex); p.sendMessage(LEG.deserialize("&#b8892b[Veyrion] &#e07050Terjadi kesalahan internal.")); }
    }
    private void handlePromptClick(InventoryClickEvent e) {
        e.setCancelled(true); if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getRawSlot() != 2) return; Session s = sessions.get(p.getUniqueId()); if (s == null || s.prompt == null || s.promptDone) return;
        String text = e.getView() instanceof AnvilView av ? av.getRenameText() : null;
        if (text == null || text.isBlank()) text = s.promptInitial; if (text != null && text.equals(" ")) text = "";
        s.promptDone = true; Consumer<String> cb = s.prompt; s.prompt = null; String fin = text == null ? "" : text;
        Bukkit.getScheduler().runTask(plugin, () -> { render(p, s); try { cb.accept(fin); } catch (Exception ex) { plugin.getLogger().warning("Prompt callback failed: " + ex); } });
    }
    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof PHolder)) return;
        String name = e.getView().getRenameText(); ItemStack r = new ItemStack(Material.PAPER); ItemMeta m = r.getItemMeta();
        m.displayName(Component.text(name == null || name.isEmpty() ? " " : name).decoration(TextDecoration.ITALIC, false)); r.setItemMeta(m);
        e.setResult(r); e.getView().setRepairCost(0); e.getView().setMaximumRepairCost(1);
    }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) { InventoryHolder h = e.getView().getTopInventory().getHolder(); if (h instanceof VHolder || h instanceof PHolder) e.setCancelled(true); }
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return; InventoryHolder h = e.getInventory().getHolder(); Session s = sessions.get(p.getUniqueId());
        if (s == null || s.switching) return;
        if (h instanceof PHolder) { if (!s.promptDone) { s.prompt = null; queue(p, s); } return; }  // ESC in the anvil returns to the page
        if (h instanceof VHolder) sessions.remove(p.getUniqueId());
    }
    @EventHandler public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) { sessions.remove(e.getPlayer().getUniqueId()); lastClick.remove(e.getPlayer().getUniqueId()); }
}

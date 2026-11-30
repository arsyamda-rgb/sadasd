package net.veyrion.identity.gui;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
/** One clickable cell. icon = ItemsAdder item id inside namespace "veyrion"; head != null renders that player's head. */
public record Btn(String icon, String name, List<String> lore, UUID head, Consumer<GuiContext> click) {
    public Btn(String icon, String name, List<String> lore, Consumer<GuiContext> click) { this(icon, name, lore, null, click); }
}

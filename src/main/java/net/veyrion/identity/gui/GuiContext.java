package net.veyrion.identity.gui;
import net.veyrion.identity.core.Actor;
import net.veyrion.identity.hud.CardData;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
/** What a page may do. Implemented by GuiManager (Bukkit) and by a fake in tests. */
public interface GuiContext {
    UUID viewer();
    String viewerName();
    /** Freshly derived on every call (permission + trusted table); never cached. */
    Actor actor();
    void open(Supplier<Page> page);      // push
    void replace(Supplier<Page> page);   // swap current
    void back();                          // pop and re-render previous (fresh data)
    void close();
    void prompt(String title, String initial, Consumer<String> onText);
    void say(String message);
    void error(String message);
    void showCard(CardData card);
    boolean knownPlayer(UUID uuid);
    UUID resolvePlayer(String nameOrUuid);
    boolean canPromptHere();
}

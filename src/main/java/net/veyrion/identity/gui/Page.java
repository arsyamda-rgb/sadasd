package net.veyrion.identity.gui;
import java.util.LinkedHashMap;
import java.util.Map;
/** A painted page: titleKey selects the repainted background glyph (all share the Veyrion frame system). */
public final class Page {
    public final String titleKey; public final int rows; public final Map<Integer, Btn> slots = new LinkedHashMap<>();
    public Page(String titleKey, int rows) { this.titleKey = titleKey; this.rows = rows; }
    public Page set(int slot, Btn b) { if (slot >= 0 && slot < rows * 9) slots.put(slot, b); return this; }
}

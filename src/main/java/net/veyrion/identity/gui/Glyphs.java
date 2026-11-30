package net.veyrion.identity.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Maps page keys to the repainted background glyph and builds inventory titles exactly like the Diamond GUI (":offset_-48:" + glyph). */
public final class Glyphs {
    private final Map<String, String> chars = new HashMap<>(); private final Map<String, Integer> rows = new HashMap<>();
    private Method replace; private final boolean itemsAdder;
    public static final String OFFSET = ":offset_-48:";
    public Glyphs(boolean itemsAdder) {
        this.itemsAdder = itemsAdder;
        try (InputStream in = Glyphs.class.getResourceAsStream("/glyphs.properties"); BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null;) { int eq = l.indexOf('='); if (eq < 0) continue; String v = l.substring(eq + 1); int c = v.lastIndexOf(':');
                chars.put(l.substring(0, eq), v.substring(0, c)); rows.put(l.substring(0, eq), Integer.parseInt(v.substring(c + 1))); }
        } catch (Exception e) { throw new IllegalStateException("glyphs.properties missing", e); }
        if (itemsAdder) try { Class<?> k = Class.forName("dev.lone.itemsadder.api.FontImages.FontImageWrapper"); replace = k.getMethod("replaceFontImages", String.class); } catch (Throwable ignored) { replace = null; }
    }
    public boolean has(String key) { return chars.containsKey(key); }
    public int rowsOf(String key) { return rows.getOrDefault(key, 6); }
    public String ktpCard() { return chars.get("ktp_card"); }
    public String ktpPx() { return chars.get("ktp_px"); }
    public boolean offsetResolvable() { return replace != null; }
    /** Title component for a page key. ItemsAdder resolves ":offset_-48:" through FontImageWrapper. */
    public Component title(String key) {
        String raw = OFFSET + "&f" + chars.getOrDefault(key, "");
        if (replace != null) try { raw = (String) replace.invoke(null, raw); } catch (Throwable ignored) {}
        if (raw.contains(OFFSET)) raw = raw.replace(OFFSET, "");
        return LegacyComponentSerializer.legacyAmpersand().deserialize(raw);
    }
}

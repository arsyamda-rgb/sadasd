package net.veyrion.identity.hud;
/** Approximate advance widths (px) of Minecraft's default font for upper-case text; used to centre TextDisplays. */
public final class TextWidths {
    private TextWidths() {}
    public static int width(String s) {
        int w = 0;
        for (char ch : s.toCharArray()) w += switch (ch) { case 'I', '[', ']', ' ' -> 4; case ':', '.', ',', '\'', '!', '|' -> 2; case '(', ')' -> 5; default -> 6; };
        return Math.max(0, w - 1);
    }
}

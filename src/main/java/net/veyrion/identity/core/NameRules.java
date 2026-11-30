package net.veyrion.identity.core;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
public final class NameRules {
    private NameRules() {}
    public static final int MAX_LENGTH = 32;
    private static final Pattern ALLOWED = Pattern.compile("^[\\p{L}\\p{Nl}0-9 '\\-]+$");
    private static final Pattern HAS_LETTER = Pattern.compile(".*[\\p{L}\\p{Nl}].*");
    /** NFC, typographic apostrophes -> ', whitespace collapsed and trimmed. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFC)
                .replace('\u2019', '\'').replace('\u2018', '\'').replace('`', '\'').replace('\u00B4', '\'')
                .replace('\u2010', '-').replace('\u2011', '-').replace('\u2013', '-');
        return s.replaceAll("\\s+", " ").trim();
    }
    /** Case-insensitive uniqueness key of an already-normalized name. */
    public static String key(String normalized) { return normalized.toLowerCase(Locale.ROOT); }
    /** @return normalized name, or throws Biz(BAD_NAME). Does NOT check uniqueness. */
    public static String validate(String raw) {
        String n = normalize(raw);
        if (n.isEmpty()) throw new Biz("BAD_NAME", "Nama karakter tidak boleh kosong.");
        if (n.length() > MAX_LENGTH) throw new Biz("BAD_NAME", "Nama karakter maksimal " + MAX_LENGTH + " karakter (termasuk spasi).");
        if (!ALLOWED.matcher(n).matches())
            throw new Biz("BAD_NAME", "Nama hanya boleh berisi huruf, angka, spasi, tanda hubung (-), dan apostrof (').");
        String[] words = n.split(" ");
        int letterWords = 0;
        for (String w : words) {
            if (!HAS_LETTER.matcher(w).matches() && !w.matches("[0-9]+"))
                throw new Biz("BAD_NAME", "Setiap kata harus berisi huruf atau angka.");
            if (HAS_LETTER.matcher(w).matches()) letterWords++;
        }
        if (words.length < 2 || letterWords < 2)
            throw new Biz("BAD_NAME", "Nama karakter minimal 2 kata (angka tidak menggantikan kata).");
        return n;
    }
}

package net.veyrion.identity.core;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;
public final class AgeCalc {
    private AgeCalc() {}
    private static final Pattern FMT = Pattern.compile("\\d{2}-\\d{2}-\\d{4}");
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT);
    /** Strict DD-MM-YYYY; must be a real calendar date, year >= 1, not in the future. */
    public static LocalDate parse(String raw, LocalDate today) {
        if (raw == null) throw new Biz("BAD_DATE", "Format tanggal lahir harus DD-MM-YYYY.");
        String s = raw.trim();
        if (!FMT.matcher(s).matches()) throw new Biz("BAD_DATE", "Format tanggal lahir harus DD-MM-YYYY.");
        LocalDate d;
        try { d = LocalDate.parse(s, F); } catch (Exception e) { throw new Biz("BAD_DATE", "Tanggal lahir tidak valid."); }
        if (d.getYear() < 1) throw new Biz("BAD_DATE", "Tanggal lahir tidak valid.");
        if (d.isAfter(today)) throw new Biz("BAD_DATE", "Tanggal lahir tidak boleh di masa depan.");
        return d;
    }
    public static int age(LocalDate birth, LocalDate today) { return Period.between(birth, today).getYears(); }
    public static String format(LocalDate d) { return d.format(F); }
}

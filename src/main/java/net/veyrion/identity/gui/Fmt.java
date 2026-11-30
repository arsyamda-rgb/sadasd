package net.veyrion.identity.gui;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
public final class Fmt {
    private Fmt() {}
    public static volatile ZoneId zone = ZoneId.of("Asia/Jakarta");
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    public static String time(long ms) { return ms <= 0 ? "-" : F.format(Instant.ofEpochMilli(ms).atZone(zone)); }
    /** Word-wrap for tooltip lines. */
    public static List<String> wrap(String s, int width) {
        List<String> out = new ArrayList<>(); if (s == null) return out; StringBuilder cur = new StringBuilder();
        for (String w : s.split(" ")) { if (cur.length() + w.length() + 1 > width && cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); } if (cur.length() > 0) cur.append(' '); cur.append(w); }
        if (cur.length() > 0) out.add(cur.toString()); return out;
    }
    public static String historyLabel(String type) {
        return switch (type) {
            case "ISSUED" -> "KTP Diterbitkan"; case "APPROVED" -> "Pengajuan Disetujui"; case "REJECTED" -> "Pengajuan Ditolak";
            case "APPLICATION_SUBMITTED" -> "Pengajuan KTP"; case "REGISTRATION_STARTED" -> "Pendaftaran Dimulai";
            case "NAME_CHANGE_REQUESTED" -> "Ajuan Ganti Nama"; case "NAME_CHANGE_APPROVED" -> "Ganti Nama Disetujui"; case "NAME_CHANGE_REJECTED" -> "Ganti Nama Ditolak";
            case "DATA_EDITED" -> "Data Diubah"; case "REVOKED" -> "KTP Dicabut"; case "REVOKED_PERMANENT" -> "Pencabutan Permanen";
            case "APPEAL_FILED" -> "Banding Diajukan"; case "APPEAL_ACCEPTED" -> "Banding Diterima"; case "APPEAL_REJECTED" -> "Banding Ditolak";
            case "UUID_MOVED" -> "UUID Dipindahkan"; case "CARD_FORCED" -> "KTP Dilihat Paksa"; case "CARD_SHOWN" -> "KTP Ditunjukkan"; case "CARD_VIEWED" -> "KTP Dilihat";
            default -> type;
        };
    }
}

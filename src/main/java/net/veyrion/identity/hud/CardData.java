package net.veyrion.identity.hud;
import net.veyrion.identity.core.AgeCalc;
import net.veyrion.identity.core.Models.Citizen;
import net.veyrion.identity.core.Race;
import java.time.LocalDate;
import java.util.UUID;
/** Everything printed on a KTP. Fully dynamic; preview=true marks an unissued card. */
public record CardData(String idNumber, String name, LocalDate birth, Race race, UUID owner, boolean preview) {
    public static CardData of(Citizen c) { return new CardData(c.idNumber(), c.name(), c.birth(), c.race(), c.uuid(), false); }
    public static CardData preview(UUID owner, String name, LocalDate birth, Race race) { return new CardData("BELUM TERBIT", name, birth, race, owner, true); }
    public int age(LocalDate today) { return AgeCalc.age(birth, today); }
}

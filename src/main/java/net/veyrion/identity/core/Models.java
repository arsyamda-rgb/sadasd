package net.veyrion.identity.core;
import java.time.LocalDate;
import java.util.UUID;
public final class Models {
    private Models() {}
    public record Citizen(String idNumber, UUID uuid, String name, LocalDate birth, Race race, Status status,
                          long issuedAt, long revokedAt, String revokeReason) {}
    public record Application(int id, UUID uuid, String name, LocalDate birth, Race race, String status,
                              long createdAt, long expiresAt, UUID decidedBy, long decidedAt, String rejectReason, String idNumber) {}
    public record NameChange(int id, String idNumber, String oldName, String newName, String status,
                             long requestedAt, long decidedAt, UUID decidedBy, String rejectReason) {}
    public record Appeal(int id, UUID uuid, String idNumber, String text, String status,
                         long createdAt, long decidedAt, UUID decidedBy, String note) {}
    public record Block(int id, UUID uuid, String idNumber, String reason, UUID by, long at) {}
    public record HistoryEntry(long id, long at, String idNumber, UUID uuid, String type, String detail, UUID actor) {}
    public record AuditEntry(long id, long at, UUID actor, String actorName, String action, UUID target, String idNumber, String detail) {}
    public record Invite(UUID uuid, UUID startedBy, long createdAt, long expiresAt) {}
}

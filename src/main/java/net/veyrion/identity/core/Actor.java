package net.veyrion.identity.core;
import java.util.UUID;
/** Who performs an operation. Role is re-verified by the service against the database on every call. */
public record Actor(UUID uuid, String name, Role role) {
    public boolean staff() { return role == Role.ADMIN || role == Role.TRUSTED; }
    public boolean admin() { return role == Role.ADMIN; }
}

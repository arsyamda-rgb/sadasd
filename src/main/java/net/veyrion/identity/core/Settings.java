package net.veyrion.identity.core;
public record Settings(int pendingHours, int nameChangeCooldownDays, int appealCooldownDays) {
    public static Settings defaults() { return new Settings(24, 30, 7); }
}

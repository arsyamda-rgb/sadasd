package net.veyrion.identity.core;
public record Result<T>(boolean ok, T value, String code, String message) {
    public static <T> Result<T> ok(T v) { return new Result<>(true, v, "OK", ""); }
    public static <T> Result<T> err(String code, String msg) { return new Result<>(false, null, code, msg); }
}

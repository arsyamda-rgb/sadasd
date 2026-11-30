package net.veyrion.identity.core;
/** Business-rule violation; thrown inside a transaction to roll it back. */
public final class Biz extends RuntimeException {
    public final String code;
    public Biz(String code, String message) { super(message, null, false, false); this.code = code; }
}

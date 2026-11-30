package net.veyrion.identity.core;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/** Single SQLite connection (WAL) serialised by a lock; every write runs in a transaction. */
public final class Db implements AutoCloseable {
    @FunctionalInterface public interface Fn<T> { T apply(Connection c) throws SQLException; }
    @FunctionalInterface public interface Mapper<T> { T map(ResultSet rs) throws SQLException; }
    private static final String[] MIGRATIONS = {"/db/V1__init.sql"};
    private final Connection conn;
    private final ReentrantLock lock = new ReentrantLock(true);

    public Db(String jdbcUrl) throws SQLException {
        conn = DriverManager.getConnection(jdbcUrl);
        try (Statement s = conn.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON"); s.execute("PRAGMA busy_timeout=5000");
            try { s.execute("PRAGMA journal_mode=WAL"); } catch (SQLException ignored) { /* in-memory */ }
            s.execute("PRAGMA synchronous=FULL");
        }
        migrate();
    }
    private void migrate() throws SQLException {
        conn.setAutoCommit(true);
        try (Statement s = conn.createStatement()) { s.execute("CREATE TABLE IF NOT EXISTS schema_version(version INTEGER NOT NULL)"); }
        int cur = 0;
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery("SELECT COALESCE(MAX(version),0) FROM schema_version")) { if (rs.next()) cur = rs.getInt(1); }
        for (int i = cur; i < MIGRATIONS.length; i++) {
            String sql = readResource(MIGRATIONS[i]);
            conn.setAutoCommit(false);
            try (Statement s = conn.createStatement()) {
                for (String stmt : sql.split(";\\s*(\\r?\\n|$)")) if (!stmt.isBlank()) s.execute(stmt);
                try (PreparedStatement p = conn.prepareStatement("INSERT INTO schema_version(version) VALUES(?)")) { p.setInt(1, i + 1); p.executeUpdate(); }
                conn.commit();
            } catch (SQLException e) { conn.rollback(); throw e; } finally { conn.setAutoCommit(true); }
        }
    }
    private static String readResource(String p) throws SQLException {
        try (var in = Db.class.getResourceAsStream(p)) {
            if (in == null) throw new SQLException("Missing migration " + p);
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().collect(Collectors.joining("\n"));
        } catch (java.io.IOException e) { throw new SQLException(e); }
    }
    public <T> T tx(Fn<T> fn) throws SQLException {
        lock.lock();
        try {
            conn.setAutoCommit(false);
            try { T r = fn.apply(conn); conn.commit(); return r; }
            catch (Throwable t) { try { conn.rollback(); } catch (SQLException ignored) {} throw t; }
            finally { conn.setAutoCommit(true); }
        } finally { lock.unlock(); }
    }
    public <T> T read(Fn<T> fn) throws SQLException { lock.lock(); try { return fn.apply(conn); } finally { lock.unlock(); } }

    public static int exec(Connection c, String sql, Object... a) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) { bind(p, a); return p.executeUpdate(); }
    }
    public static <T> List<T> list(Connection c, String sql, Mapper<T> m, Object... a) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            bind(p, a); List<T> out = new ArrayList<>();
            try (ResultSet rs = p.executeQuery()) { while (rs.next()) out.add(m.map(rs)); }
            return out;
        }
    }
    public static <T> Optional<T> one(Connection c, String sql, Mapper<T> m, Object... a) throws SQLException {
        List<T> l = list(c, sql, m, a); return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }
    public static long insertId(Connection c, String sql, Object... a) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(p, a); p.executeUpdate();
            try (ResultSet k = p.getGeneratedKeys()) { return k.next() ? k.getLong(1) : -1; }
        }
    }
    private static void bind(PreparedStatement p, Object[] a) throws SQLException {
        for (int i = 0; i < a.length; i++) {
            Object v = a[i];
            if (v instanceof UUID u) p.setString(i + 1, u.toString());
            else if (v instanceof Enum<?> e) p.setString(i + 1, e.name());
            else p.setObject(i + 1, v);
        }
    }
    @Override public void close() { lock.lock(); try { conn.close(); } catch (SQLException ignored) {} finally { lock.unlock(); } }
}

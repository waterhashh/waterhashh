package lite.auction;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.logging.Logger;

/** All database work. Every public method is synchronized and must be called off the main thread. */
public final class Storage {
    private final Logger log;
    private final String url;
    private final Properties props = new Properties();
    private final String t; // listings table
    private final String n; // notices table
    private final boolean mysql;
    private Connection conn;

    public Storage(LiteAuction plugin) throws Exception {
        this.log = plugin.getLogger();
        ConfigurationSection db = plugin.getConfig().getConfigurationSection("database");
        String prefix = db.getString("table-prefix", "auction_");
        this.t = prefix + "listings";
        this.n = prefix + "notices";
        String type = db.getString("type", "mysql").toLowerCase(Locale.ROOT);
        this.mysql = type.equals("mysql");
        if (mysql) {
            String host, database, user, pass, extra;
            int port;
            String from = db.getString("credentials-from", "");
            if (!from.isEmpty()) {
                File f = new File(plugin.getDataFolder().getParentFile(), from);
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                ConfigurationSection m = y.getConfigurationSection("storage.mysql");
                if (m == null) throw new IllegalStateException("No storage.mysql in " + f);
                host = m.getString("host"); port = m.getInt("port", 3306); database = m.getString("database");
                user = m.getString("username"); pass = m.getString("password"); extra = m.getString("properties", "");
            } else {
                ConfigurationSection m = db.getConfigurationSection("mysql");
                host = m.getString("host"); port = m.getInt("port", 3306); database = m.getString("database");
                user = m.getString("username"); pass = m.getString("password"); extra = m.getString("properties", "");
            }
            String params = "useSSL=false&characterEncoding=utf8&useUnicode=true&autoReconnect=true";
            if (extra != null && !extra.isBlank()) params += "&" + extra;
            this.url = "jdbc:mysql://" + host + ":" + port + "/" + database + "?" + params;
            props.setProperty("user", user == null ? "" : user);
            props.setProperty("password", pass == null ? "" : pass);
            try { Class.forName("com.mysql.cj.jdbc.Driver"); } catch (ClassNotFoundException e) { Class.forName("com.mysql.jdbc.Driver"); }
        } else {
            File f = new File(plugin.getDataFolder(), db.getString("sqlite-file", "auction.db"));
            this.url = "jdbc:sqlite:" + f.getAbsolutePath();
            Class.forName("org.sqlite.JDBC");
        }
        createTables();
    }

    String table() { return t; }
    String prefix() { return t.substring(0, t.length() - "listings".length()); }

    Connection c() throws SQLException {
        if (conn == null || conn.isClosed() || !conn.isValid(3)) {
            try { if (conn != null) conn.close(); } catch (SQLException ignored) {}
            conn = props.isEmpty() ? DriverManager.getConnection(url) : DriverManager.getConnection(url, props);
        }
        return conn;
    }

    private synchronized void createTables() throws SQLException {
        String ai = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        String text = mysql ? "MEDIUMTEXT" : "TEXT";
        try (Statement s = c().createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + t + " (" +
                    "id " + ai + "," +
                    "seller_uuid VARCHAR(36) NOT NULL," +
                    "seller_name VARCHAR(32) NOT NULL," +
                    "item " + text + " NOT NULL," +
                    "material VARCHAR(64) NOT NULL," +
                    "category VARCHAR(16) NOT NULL," +
                    "amount INT NOT NULL," +
                    "price DOUBLE NOT NULL," +
                    "created BIGINT NOT NULL," +
                    "expires BIGINT NOT NULL," +
                    "status VARCHAR(12) NOT NULL," +
                    "server VARCHAR(32) NOT NULL DEFAULT ''," +
                    "buyer VARCHAR(32) NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS " + n + " (" +
                    "id " + ai + "," +
                    "player_uuid VARCHAR(36) NOT NULL," +
                    "message " + text + " NOT NULL," +
                    "created BIGINT NOT NULL)");
            try { s.executeUpdate("CREATE INDEX " + t + "_status ON " + t + " (status)"); } catch (SQLException ignored) {}
            try { s.executeUpdate("CREATE INDEX " + t + "_seller ON " + t + " (seller_uuid)"); } catch (SQLException ignored) {}
            try { s.executeUpdate("CREATE INDEX " + n + "_player ON " + n + " (player_uuid)"); } catch (SQLException ignored) {}
        }
    }

    private Listing read(ResultSet rs) throws SQLException {
        ItemStack item;
        try {
            item = ItemStack.deserializeBytes(Base64.getDecoder().decode(rs.getString("item")));
        } catch (Exception e) {
            log.warning("Bad item data in listing #" + rs.getLong("id") + ": " + e.getMessage());
            return null;
        }
        int amount = rs.getInt("amount");
        item.setAmount(Math.max(1, amount));
        return new Listing(rs.getLong("id"), UUID.fromString(rs.getString("seller_uuid")), rs.getString("seller_name"),
                item, rs.getString("material"), rs.getString("category"), amount, rs.getDouble("price"),
                rs.getLong("created"), rs.getLong("expires"), rs.getString("status"));
    }

    public synchronized List<Listing> loadActive(long now) throws SQLException {
        List<Listing> out = new ArrayList<>();
        try (PreparedStatement p = c().prepareStatement("SELECT * FROM " + t + " WHERE status='ACTIVE' AND expires>? AND amount>0")) {
            p.setLong(1, now);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) { Listing l = read(rs); if (l != null) out.add(l); }
            }
        }
        return out;
    }

    /** Active and returnable (expired / cancelled-not-taken) listings of one seller. */
    public synchronized List<Listing> loadOwn(UUID seller) throws SQLException {
        List<Listing> out = new ArrayList<>();
        try (PreparedStatement p = c().prepareStatement("SELECT * FROM " + t +
                " WHERE seller_uuid=? AND status IN ('ACTIVE','EXPIRED') AND amount>0 ORDER BY created DESC")) {
            p.setString(1, seller.toString());
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) { Listing l = read(rs); if (l != null) out.add(l); }
            }
        }
        return out;
    }

    public synchronized int countActive(UUID seller, long now) throws SQLException {
        try (PreparedStatement p = c().prepareStatement("SELECT COUNT(*) FROM " + t + " WHERE seller_uuid=? AND status='ACTIVE' AND expires>?")) {
            p.setString(1, seller.toString());
            p.setLong(2, now);
            try (ResultSet rs = p.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }

    public synchronized long insert(UUID seller, String name, ItemStack item, String category, double price,
                                    long created, long expires, String server) throws SQLException {
        return insertStatus(seller, name, item, category, price, created, expires, server, "ACTIVE");
    }

    public synchronized long insertStatus(UUID seller, String name, ItemStack item, String category, double price,
                                    long created, long expires, String server, String status) throws SQLException {
        ItemStack one = item.clone();
        int amount = one.getAmount();
        String data = Base64.getEncoder().encodeToString(one.serializeAsBytes());
        try (PreparedStatement p = c().prepareStatement("INSERT INTO " + t +
                " (seller_uuid,seller_name,item,material,category,amount,price,created,expires,status,server) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1, seller.toString());
            p.setString(2, name);
            p.setString(3, data);
            p.setString(4, item.getType().name());
            p.setString(5, category);
            p.setInt(6, amount);
            p.setDouble(7, price);
            p.setLong(8, created);
            p.setLong(9, expires);
            p.setString(10, status);
            p.setString(11, server);
            p.executeUpdate();
            try (ResultSet rs = p.getGeneratedKeys()) { return rs.next() ? rs.getLong(1) : -1; }
        }
    }

    /**
     * Atomically takes {@code count} items out of an active listing for {@code cost}.
     * Returns the listing state before the purchase, or null if it was gone / changed.
     */
    public synchronized Listing claimPurchase(long id, int count, double cost, String buyer, long now) throws SQLException {
        Connection c = c();
        Listing before;
        try (PreparedStatement p = c.prepareStatement("SELECT * FROM " + t + " WHERE id=?")) {
            p.setLong(1, id);
            try (ResultSet rs = p.executeQuery()) { before = rs.next() ? read(rs) : null; }
        }
        if (before == null || !"ACTIVE".equals(before.status) || before.expires <= now || before.amount < count) return null;
        int left = before.amount - count;
        double newPrice = left <= 0 ? 0 : Math.max(0, before.price - cost);
        try (PreparedStatement p = c.prepareStatement("UPDATE " + t +
                " SET amount=?, price=?, status=?, buyer=? WHERE id=? AND status='ACTIVE' AND amount=? AND expires>?")) {
            p.setInt(1, left);
            p.setDouble(2, newPrice);
            p.setString(3, left <= 0 ? "SOLD" : "ACTIVE");
            p.setString(4, buyer);
            p.setLong(5, id);
            p.setInt(6, before.amount);
            p.setLong(7, now);
            if (p.executeUpdate() != 1) return null;
        }
        return before;
    }

    /** Puts items back after a failed payment. */
    public synchronized void undoPurchase(Listing before) throws SQLException {
        try (PreparedStatement p = c().prepareStatement("UPDATE " + t + " SET amount=?, price=?, status='ACTIVE' WHERE id=?")) {
            p.setInt(1, before.amount);
            p.setDouble(2, before.price);
            p.setLong(3, before.id);
            p.executeUpdate();
        }
    }

    /** Seller takes back an active (cancel) or expired listing. Returns the listing or null. */
    public synchronized Listing takeBack(long id, UUID seller) throws SQLException {
        Connection c = c();
        Listing l;
        try (PreparedStatement p = c.prepareStatement("SELECT * FROM " + t + " WHERE id=? AND seller_uuid=?")) {
            p.setLong(1, id);
            p.setString(2, seller.toString());
            try (ResultSet rs = p.executeQuery()) { l = rs.next() ? read(rs) : null; }
        }
        if (l == null || l.amount <= 0 || !("ACTIVE".equals(l.status) || "EXPIRED".equals(l.status))) return null;
        try (PreparedStatement p = c.prepareStatement("UPDATE " + t + " SET status='TAKEN' WHERE id=? AND status=? AND amount=?")) {
            p.setLong(1, id);
            p.setString(2, l.status);
            p.setInt(3, l.amount);
            if (p.executeUpdate() != 1) return null;
        }
        return l;
    }

    public synchronized int countReturnable(UUID seller) throws SQLException {
        try (PreparedStatement p = c().prepareStatement("SELECT COUNT(*) FROM " + t + " WHERE seller_uuid=? AND status='EXPIRED' AND amount>0")) {
            p.setString(1, seller.toString());
            try (ResultSet rs = p.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }

    public synchronized int expireOld(long now) throws SQLException {
        try (PreparedStatement p = c().prepareStatement("UPDATE " + t + " SET status='EXPIRED' WHERE status='ACTIVE' AND expires<=?")) {
            p.setLong(1, now);
            return p.executeUpdate();
        }
    }

    public synchronized void addNotice(UUID player, String message, long now) throws SQLException {
        try (PreparedStatement p = c().prepareStatement("INSERT INTO " + n + " (player_uuid,message,created) VALUES (?,?,?)")) {
            p.setString(1, player.toString());
            p.setString(2, message);
            p.setLong(3, now);
            p.executeUpdate();
        }
    }

    /** Takes all notices of the given players (deleting them). */
    public synchronized Map<UUID, List<String>> takeNotices(Collection<UUID> players) throws SQLException {
        Map<UUID, List<String>> out = new HashMap<>();
        if (players.isEmpty()) return out;
        StringBuilder q = new StringBuilder("SELECT id,player_uuid,message FROM " + n + " WHERE player_uuid IN (");
        int i = 0;
        for (UUID ignored : players) q.append(i++ == 0 ? "?" : ",?");
        q.append(") ORDER BY id");
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement p = c().prepareStatement(q.toString())) {
            int k = 1;
            for (UUID u : players) p.setString(k++, u.toString());
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong(1);
                    try (PreparedStatement d = c().prepareStatement("DELETE FROM " + n + " WHERE id=?")) {
                        d.setLong(1, id);
                        if (d.executeUpdate() != 1) continue; // another server took it
                    }
                    ids.add(id);
                    out.computeIfAbsent(UUID.fromString(rs.getString(2)), x -> new ArrayList<>()).add(rs.getString(3));
                }
            }
        }
        return out;
    }

    public synchronized void close() {
        try { if (conn != null) conn.close(); } catch (SQLException ignored) {}
    }
}

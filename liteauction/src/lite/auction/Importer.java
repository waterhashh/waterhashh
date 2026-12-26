package lite.auction;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;

import java.io.ByteArrayInputStream;
import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

/** One-time import of DonutAuctionHouse listings from the same database. Run off the main thread. */
final class Importer {
    private final LiteAuction pl;
    private final Storage st;
    private final String src;

    Importer(LiteAuction pl, Storage st) {
        this.pl = pl;
        this.st = st;
        this.src = pl.getConfig().getString("import.donut-table", "auctions");
    }

    static ItemStack decode(String data) {
        if (data == null || data.isBlank()) return null;
        byte[] raw = null;
        try { raw = Base64.getDecoder().decode(data.trim()); } catch (Exception ignored) {}
        if (raw == null) try { raw = Base64.getMimeDecoder().decode(data.trim()); } catch (Exception ignored) {}
        if (raw != null) {
            try { return ItemStack.deserializeBytes(raw); } catch (Throwable ignored) {}
            try (BukkitObjectInputStream in = new BukkitObjectInputStream(new ByteArrayInputStream(raw))) {
                Object o = in.readObject();
                if (o instanceof ItemStack i) return i;
                if (o instanceof ItemStack[] a && a.length > 0) return a[0];
            } catch (Throwable ignored) {}
        }
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(data);
            for (String k : y.getKeys(false)) { ItemStack i = y.getItemStack(k); if (i != null) return i; }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean b(ResultSet rs, String c) throws SQLException { return rs.getBoolean(c); }

    /** Reports what is in the old table. Writes nothing. */
    void check(Consumer<String> out) throws SQLException {
        synchronized (st) {
            Connection c = st.c();
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                    "SELECT status, listing_type, seller_claimed, buyer_claimed, purchase_completed, (buyer_uuid IS NULL) nb, COUNT(*) n, SUM(price) p FROM " + src +
                            " GROUP BY status, listing_type, seller_claimed, buyer_claimed, purchase_completed, nb")) {
                while (rs.next()) out.accept("status=" + rs.getString(1) + " type=" + rs.getString(2) + " sellerClaimed=" + rs.getBoolean(3)
                        + " buyerClaimed=" + rs.getBoolean(4) + " completed=" + rs.getBoolean(5) + " noBuyer=" + rs.getBoolean(6)
                        + " -> " + rs.getInt(7) + " lots, sum " + rs.getDouble(8));
            }
            int ok = 0, bad = 0, amtDiff = 0, bids = 0;
            long now = System.currentTimeMillis(); int future = 0;
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT auction_id, item_data, item_amount, status, expiration_time, current_bidder FROM " + src)) {
                while (rs.next()) {
                    ItemStack i = decode(rs.getString(2));
                    if (i == null) { bad++; if (bad <= 3) out.accept("BAD item " + rs.getString(1) + ": " + String.valueOf(rs.getString(2)).substring(0, Math.min(40, String.valueOf(rs.getString(2)).length()))); }
                    else { ok++; if (i.getAmount() != rs.getInt(3)) amtDiff++; }
                    if (rs.getString(6) != null) bids++;
                    if (rs.getLong(5) > now) future++;
                }
            }
            out.accept("items ok=" + ok + " bad=" + bad + " amountDiff=" + amtDiff + " withBidder=" + bids + " notExpiredYet=" + future);
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + st.table())) {
                if (rs.next()) out.accept("current " + st.table() + " rows: " + rs.getInt(1));
            }
        }
    }

    /**
     * Copies everything players still own:
     * ACTIVE (not sold) -> ACTIVE until its old end time (or EXPIRED if over, so the seller takes it from /ah my);
     * EXPIRED / CANCELLED not taken back -> EXPIRED for the seller;
     * SOLD not yet collected by the buyer -> EXPIRED for the buyer;
     * SOLD money not yet collected by the seller -> paid out (only when pay=true).
     * Each old lot is imported once (table &lt;prefix&gt;imported).
     */
    void run(boolean pay, Consumer<String> out) throws SQLException {
        String imp = st.prefix() + "imported";
        String server = pl.getConfig().getString("server-name", "");
        long now = System.currentTimeMillis();
        int active = 0, returned = 0, toBuyer = 0, paid = 0, skipped = 0, bad = 0, already = 0;
        double paidSum = 0;
        Map<String, Integer> other = new TreeMap<>();
        List<Object[]> payouts = new ArrayList<>();
        synchronized (st) {
            Connection c = st.c();
            try (Statement s = c.createStatement()) {
                s.executeUpdate("CREATE TABLE IF NOT EXISTS " + imp + " (donut_id VARCHAR(36) PRIMARY KEY, kind VARCHAR(16) NOT NULL, created BIGINT NOT NULL)");
            }
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + src)) {
                while (rs.next()) {
                    String id = rs.getString("auction_id");
                    String status = String.valueOf(rs.getString("status")).toUpperCase(Locale.ROOT);
                    boolean hasBuyer = rs.getString("buyer_uuid") != null;
                    String kind; UUID owner; String ownerName; String newStatus;
                    long exp = rs.getLong("expiration_time");
                    if (status.equals("ACTIVE") && !hasBuyer) {
                        kind = "active"; owner = UUID.fromString(rs.getString("seller_uuid")); ownerName = rs.getString("seller_name");
                        newStatus = exp > now ? "ACTIVE" : "EXPIRED";
                    } else if ((status.equals("EXPIRED") || status.equals("CANCELLED") || status.equals("CANCELED") || status.equals("ACTIVE")) && !b(rs, "seller_claimed")) {
                        kind = "return"; owner = UUID.fromString(rs.getString("seller_uuid")); ownerName = rs.getString("seller_name"); newStatus = "EXPIRED";
                    } else if (status.equals("SOLD") && hasBuyer && !b(rs, "buyer_claimed")) {
                        kind = "buyer"; owner = UUID.fromString(rs.getString("buyer_uuid")); ownerName = rs.getString("buyer_name"); newStatus = "EXPIRED";
                    } else {
                        kind = null; owner = null; ownerName = null; newStatus = null;
                    }
                    if (status.equals("SOLD") && !b(rs, "seller_claimed") && pay) {
                        double money = Math.max(0, rs.getDouble("price") - rs.getDouble("tax"));
                        if (markImported(c, imp, id + "$", "pay", now) && money > 0)
                            payouts.add(new Object[]{UUID.fromString(rs.getString("seller_uuid")), money, rs.getString("seller_name")});
                    }
                    if (kind == null) { other.merge(status, 1, Integer::sum); skipped++; continue; }
                    ItemStack item = decode(rs.getString("item_data"));
                    if (item == null) { bad++; pl.getLogger().severe("IMPORT: cannot read item of " + id + " owner " + ownerName); continue; }
                    if (ownerName == null || ownerName.isBlank()) {
                        OfflinePlayer op = Bukkit.getOfflinePlayer(owner);
                        ownerName = op.getName() == null ? "?" : op.getName();
                    }
                    double price = rs.getDouble("price");
                    if ("AUCTION".equalsIgnoreCase(rs.getString("listing_type"))) price = Math.max(price, rs.getDouble("current_bid"));
                    if (price <= 0) price = 10;
                    long created = rs.getLong("listing_time");
                    c.setAutoCommit(false);
                    try {
                        if (!markImported(c, imp, id, kind, now)) { c.rollback(); already++; continue; }
                        st.insertStatus(owner, ownerName, item, Util.categoryOf(item), price, created > 0 ? created : now,
                                newStatus.equals("ACTIVE") ? exp : Math.min(exp, now), server, newStatus);
                        c.commit();
                    } catch (SQLException e) {
                        c.rollback();
                        throw e;
                    } finally {
                        c.setAutoCommit(true);
                    }
                    switch (kind) { case "active" -> { if (newStatus.equals("ACTIVE")) active++; else returned++; } case "return" -> returned++; default -> toBuyer++; }
                }
            }
        }
        for (Object[] po : payouts) {
            UUID u = (UUID) po[0]; double m = (double) po[1];
            pl.economy().depositPlayer(Bukkit.getOfflinePlayer(u), m);
            pl.getLogger().info("IMPORT payout " + po[2] + " +" + m);
            paid++; paidSum += m;
        }
        out.accept("on sale: " + active + ", returned to sellers: " + returned + ", to buyers: " + toBuyer
                + ", payouts: " + paid + " (" + paidSum + "), already imported: " + already + ", unreadable: " + bad + ", not needed: " + skipped + " " + other);
    }

    private static boolean markImported(Connection c, String imp, String id, String kind, long now) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO " + imp + " (donut_id, kind, created) VALUES (?,?,?)")) {
            p.setString(1, id); p.setString(2, kind); p.setLong(3, now);
            p.executeUpdate();
            return true;
        } catch (SQLIntegrityConstraintViolationException e) {
            return false;
        } catch (SQLException e) {
            if (e.getSQLState() != null && e.getSQLState().startsWith("23")) return false;
            throw e;
        }
    }
}

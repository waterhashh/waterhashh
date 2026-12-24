package lite.auction;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Util {
    private Util() {}

    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    /** Translates &-codes and &#RRGGBB into section codes. */
    public static String c(String s) {
        if (s == null) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            StringBuilder r = new StringBuilder("§x");
            for (char ch : m.group(1).toCharArray()) r.append('§').append(ch);
            m.appendReplacement(sb, Matcher.quoteReplacement(r.toString()));
        }
        m.appendTail(sb);
        char[] b = sb.toString().toCharArray();
        for (int i = 0; i < b.length - 1; i++) {
            if (b[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx".indexOf(b[i + 1]) > -1) {
                b[i] = '§';
                b[i + 1] = Character.toLowerCase(b[i + 1]);
            }
        }
        return new String(b);
    }

    public static List<String> c(List<String> l) {
        List<String> out = new ArrayList<>(l.size());
        for (String s : l) out.add(c(s));
        return out;
    }

    private static final DecimalFormat INT;
    private static final DecimalFormat DEC;
    static {
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.ROOT);
        s.setGroupingSeparator(' ');
        s.setDecimalSeparator('.');
        INT = new DecimalFormat("#,##0", s);
        DEC = new DecimalFormat("#,##0.##", s);
    }

    public static String money(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return INT.format(Math.rint(v));
        return DEC.format(v);
    }

    /** Parses 1500, 1.5k, 2m, 3b. Returns -1 when invalid. */
    public static double parsePrice(String s) {
        if (s == null || s.isEmpty()) return -1;
        s = s.toLowerCase(Locale.ROOT).replace(",", ".").replace("_", "");
        double mul = 1;
        char last = s.charAt(s.length() - 1);
        if (last == 'k' || last == 'к') mul = 1_000;
        else if (last == 'm' || last == 'м') mul = 1_000_000;
        else if (last == 'b') mul = 1_000_000_000;
        if (mul != 1) s = s.substring(0, s.length() - 1);
        try {
            double v = Double.parseDouble(s) * mul;
            if (Double.isNaN(v) || Double.isInfinite(v) || v <= 0) return -1;
            return Math.floor(v * 100) / 100.0;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String plural(long n, String one, String few, String many) {
        long a = Math.abs(n) % 100, b = a % 10;
        if (a > 10 && a < 20) return many;
        if (b == 1) return one;
        if (b >= 2 && b <= 4) return few;
        return many;
    }

    public static String timeLeft(long ms) {
        if (ms <= 0) return "0 минут";
        long min = ms / 60_000;
        long d = min / 1440, h = (min % 1440) / 60, m = min % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(' ').append(plural(d, "день", "дня", "дней")).append(' ');
        if (h > 0) sb.append(h).append(' ').append(plural(h, "час", "часа", "часов")).append(' ');
        if (m > 0 || sb.length() == 0) sb.append(Math.max(1, m)).append(' ').append(plural(Math.max(1, m), "минута", "минуты", "минут"));
        return sb.toString().trim();
    }

    public static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta m = it.getItemMeta();
        if (m != null) {
            if (name != null) m.setDisplayName(c(name));
            if (lore != null) m.setLore(c(lore));
            m.addItemFlags(org.bukkit.inventory.ItemFlag.values());
            it.setItemMeta(m);
        }
        return it;
    }

    public static ItemStack pane(Material mat) {
        ItemStack it = new ItemStack(mat);
        ItemMeta m = it.getItemMeta();
        if (m != null) {
            m.setHideTooltip(true);
            it.setItemMeta(m);
        }
        return it;
    }

    public static String itemName(ItemStack it) {
        ItemMeta m = it.getItemMeta();
        if (m != null && m.hasDisplayName()) return m.getDisplayName();
        String n = it.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    // ---------- categories ----------
    public static final String[] CATEGORY_IDS = {"all", "blocks", "tools", "weapons", "armor", "food", "potions", "other"};
    public static final String[] CATEGORY_NAMES = {"Все товары", "Блоки", "Инструменты", "Оружие", "Броня", "Еда", "Зелья и книги", "Прочее"};

    public static String categoryOf(ItemStack it) {
        Material m = it.getType();
        String n = m.name();
        if (n.endsWith("_SWORD") || m == Material.BOW || m == Material.CROSSBOW
                || m == Material.TRIDENT || m == Material.MACE || n.endsWith("_SPEAR") || m == Material.ARROW
                || m == Material.SPECTRAL_ARROW || m == Material.TIPPED_ARROW || m == Material.SHIELD) return "weapons";
        if (n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")
                || m == Material.ELYTRA || m == Material.TURTLE_HELMET || n.endsWith("_HORSE_ARMOR")) return "armor";
        if (n.endsWith("_PICKAXE") || n.endsWith("_AXE") || n.endsWith("_SHOVEL") || n.endsWith("_HOE")
                || m == Material.SHEARS || m == Material.FISHING_ROD || m == Material.FLINT_AND_STEEL
                || m == Material.BRUSH || m == Material.SPYGLASS || m == Material.COMPASS || m == Material.CLOCK) return "tools";
        if (m == Material.POTION || m == Material.SPLASH_POTION || m == Material.LINGERING_POTION
                || m == Material.ENCHANTED_BOOK || m == Material.EXPERIENCE_BOTTLE || m == Material.BOOK) return "potions";
        if (m.isEdible()) return "food";
        if (m.isBlock()) return "blocks";
        return "other";
    }
}

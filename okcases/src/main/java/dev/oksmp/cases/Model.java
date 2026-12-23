package dev.oksmp.cases;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

final class Model {

    static final class Reward {
        String id, name;
        Material material = Material.CHEST;
        double chance;
        boolean broadcast, giveItem, glow;
        int amount = 1;
        List<String> commands = new ArrayList<>();
        ItemStack item; // serialized custom item (loot add)

        ItemStack displayItem() {
            if (item != null) {
                ItemStack i = item.clone();
                i.setAmount(1);
                return i;
            }
            return new ItemStack(material == null || !material.isItem() ? Material.CHEST : material);
        }
    }

    static final class CaseDef {
        String id, title, displayName, menuTitle, winMessage;
        boolean oneTimeKey;
        String animation; // circle | lift
        final Map<String, Reward> rewards = new LinkedHashMap<>();

        double totalChance() {
            double t = 0;
            for (Reward r : rewards.values()) t += Math.max(0, r.chance);
            return t;
        }

        Reward roll() {
            double total = totalChance();
            if (total <= 0) return null;
            double x = ThreadLocalRandom.current().nextDouble(total);
            for (Reward r : rewards.values()) {
                if (r.chance <= 0) continue;
                x -= r.chance;
                if (x < 0) return r;
            }
            return null;
        }

        String percent(Reward r) {
            double t = totalChance();
            return t <= 0 ? "0" : String.format(Locale.ROOT, "%.1f", r.chance * 100.0 / t);
        }
    }

    static Map<String, CaseDef> load(ConfigurationSection cases) {
        Map<String, CaseDef> map = new LinkedHashMap<>();
        if (cases == null) return map;
        for (String id : cases.getKeys(false)) {
            ConfigurationSection c = cases.getConfigurationSection(id);
            if (c == null) continue;
            CaseDef d = new CaseDef();
            d.id = id;
            d.title = c.getString("title", id);
            d.displayName = c.getString("display-name", d.title);
            d.menuTitle = c.getString("menu-title", d.title);
            d.winMessage = c.getString("win-message", null);
            d.oneTimeKey = c.getBoolean("one-time-key", false);
            d.animation = c.getString("animation", id.equalsIgnoreCase("donate") ? "circle" : "lift").toLowerCase(Locale.ROOT);
            ConfigurationSection rs = c.getConfigurationSection("rewards");
            if (rs != null) {
                for (String rid : rs.getKeys(false)) {
                    ConfigurationSection r = rs.getConfigurationSection(rid);
                    if (r == null) continue;
                    Reward w = new Reward();
                    w.id = rid;
                    w.name = r.getString("name", rid);
                    String mat = r.getString("material", "CHEST");
                    Material m = Material.matchMaterial(mat == null ? "CHEST" : mat);
                    w.material = m == null ? Material.CHEST : m;
                    w.chance = r.getDouble("chance", r.getDouble("weight", 0));
                    w.broadcast = r.getBoolean("broadcast", false);
                    w.giveItem = r.getBoolean("give-item", false);
                    w.glow = r.getBoolean("glow", false);
                    w.amount = Math.max(1, r.getInt("amount", 1));
                    w.commands = new ArrayList<>(r.getStringList("commands"));
                    w.item = r.getItemStack("item");
                    if (w.item != null) {
                        w.giveItem = true;
                        w.material = w.item.getType();
                    }
                    d.rewards.put(rid, w);
                }
            }
            map.put(id, d);
        }
        return map;
    }

    private Model() {}
}

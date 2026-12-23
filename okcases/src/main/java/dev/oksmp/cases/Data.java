package dev.oksmp.cases;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** data.yml in the same format as the old CasesPlugin (blocks, keys, opens, history, starter-keys). */
final class Data {
    record HistoryEntry(String player, String reward, String material, String time) {}

    private final OKCasesPlugin plugin;
    private final File file;
    final Map<String, String> blocks = new LinkedHashMap<>();       // "world;x;y;z" -> case
    final Map<UUID, Map<String, Integer>> keys = new HashMap<>();
    final Map<UUID, Map<String, Integer>> opens = new HashMap<>();
    final Map<UUID, Map<String, Boolean>> starter = new HashMap<>();
    final Map<String, List<HistoryEntry>> history = new HashMap<>();
    final Map<UUID, List<ItemStack>> pending = new HashMap<>();
    boolean defaultCasesInstalled;
    private boolean dirty;

    Data(OKCasesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    static String key(Block b) {
        return b.getWorld().getName() + ";" + b.getX() + ";" + b.getY() + ";" + b.getZ();
    }

    static Location loc(String k) {
        String[] p = k.split(";");
        World w = Bukkit.getWorld(p[0]);
        if (w == null) return null;
        return new Location(w, Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
    }

    void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        defaultCasesInstalled = y.getBoolean("default-cases-installed", false);
        blocks.clear();
        for (String s : y.getStringList("blocks")) {
            String[] p = s.split(";");
            if (p.length == 5) blocks.put(p[1] + ";" + p[2] + ";" + p[3] + ";" + p[4], p[0]);
        }
        readCounts(y.getConfigurationSection("keys"), keys);
        readCounts(y.getConfigurationSection("opens"), opens);
        starter.clear();
        ConfigurationSection st = y.getConfigurationSection("starter-keys");
        if (st != null) for (String u : st.getKeys(false)) {
            ConfigurationSection s = st.getConfigurationSection(u);
            if (s == null) continue;
            Map<String, Boolean> m = new HashMap<>();
            for (String c : s.getKeys(false)) m.put(c, s.getBoolean(c));
            try { starter.put(UUID.fromString(u), m); } catch (IllegalArgumentException ignored) {}
        }
        history.clear();
        ConfigurationSection h = y.getConfigurationSection("history");
        if (h != null) for (String c : h.getKeys(false)) {
            List<HistoryEntry> list = new ArrayList<>();
            for (Map<?, ?> m : h.getMapList(c)) {
                list.add(new HistoryEntry(str(m.get("player")), str(m.get("reward")), str(m.get("material")), str(m.get("time"))));
            }
            history.put(c, list);
        }
        pending.clear();
        ConfigurationSection pd = y.getConfigurationSection("pending");
        if (pd != null) for (String u : pd.getKeys(false)) {
            List<ItemStack> items = new ArrayList<>();
            for (Object o : pd.getList(u, List.of())) if (o instanceof ItemStack is) items.add(is);
            try { pending.put(UUID.fromString(u), items); } catch (IllegalArgumentException ignored) {}
        }
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static void readCounts(ConfigurationSection sec, Map<UUID, Map<String, Integer>> into) {
        into.clear();
        if (sec == null) return;
        for (String u : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(u);
            if (s == null) continue;
            Map<String, Integer> m = new HashMap<>();
            for (String c : s.getKeys(false)) m.put(c, s.getInt(c));
            try { into.put(UUID.fromString(u), m); } catch (IllegalArgumentException ignored) {}
        }
    }

    void markDirty() {
        dirty = true;
    }

    void saveIfDirty() {
        if (dirty) save();
    }

    void save() {
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        y.set("default-cases-installed", defaultCasesInstalled);
        List<String> bl = new ArrayList<>();
        for (Map.Entry<String, String> e : blocks.entrySet()) bl.add(e.getValue() + ";" + e.getKey());
        y.set("blocks", bl);
        for (Map.Entry<UUID, Map<String, Boolean>> e : starter.entrySet())
            for (Map.Entry<String, Boolean> c : e.getValue().entrySet()) y.set("starter-keys." + e.getKey() + "." + c.getKey(), c.getValue());
        for (Map.Entry<UUID, Map<String, Integer>> e : keys.entrySet())
            for (Map.Entry<String, Integer> c : e.getValue().entrySet()) y.set("keys." + e.getKey() + "." + c.getKey(), c.getValue());
        for (Map.Entry<String, List<HistoryEntry>> e : history.entrySet()) {
            List<Map<String, Object>> list = new ArrayList<>();
            for (HistoryEntry h : e.getValue()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("player", h.player());
                m.put("reward", h.reward());
                m.put("material", h.material());
                m.put("time", h.time());
                list.add(m);
            }
            y.set("history." + e.getKey(), list);
        }
        for (Map.Entry<UUID, Map<String, Integer>> e : opens.entrySet())
            for (Map.Entry<String, Integer> c : e.getValue().entrySet()) y.set("opens." + e.getKey() + "." + c.getKey(), c.getValue());
        for (Map.Entry<UUID, List<ItemStack>> e : pending.entrySet())
            if (!e.getValue().isEmpty()) y.set("pending." + e.getKey(), e.getValue());
        try {
            y.save(file);
        } catch (Exception ex) {
            plugin.getLogger().severe("Не удалось сохранить data.yml: " + ex.getMessage());
        }
    }

    int keys(UUID u, String c) {
        return keys.getOrDefault(u, Map.of()).getOrDefault(c, 0);
    }

    void addKeys(UUID u, String c, int amount) {
        keys.computeIfAbsent(u, k -> new HashMap<>()).merge(c, amount, Integer::sum);
        if (keys.get(u).get(c) < 0) keys.get(u).put(c, 0);
        markDirty();
    }

    int opens(UUID u, String c) {
        return opens.getOrDefault(u, Map.of()).getOrDefault(c, 0);
    }

    void addOpen(UUID u, String c) {
        opens.computeIfAbsent(u, k -> new HashMap<>()).merge(c, 1, Integer::sum);
        markDirty();
    }

    void addHistory(String c, HistoryEntry e, int limit) {
        List<HistoryEntry> list = history.computeIfAbsent(c, k -> new ArrayList<>());
        list.add(0, e);
        while (list.size() > limit) list.remove(list.size() - 1);
        markDirty();
    }
}

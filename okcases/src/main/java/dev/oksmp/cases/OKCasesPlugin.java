package dev.oksmp.cases;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Registry;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class OKCasesPlugin extends JavaPlugin implements Listener {

    private Map<String, Model.CaseDef> cases = new HashMap<>();
    Data data;
    private final Map<String, Opening> openings = new HashMap<>();   // block key -> running animation
    private final Map<String, TextDisplay> holograms = new HashMap<>();
    private final Map<UUID, Long> clickCooldown = new HashMap<>();
    private Object expansion;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        migrateFromCasesPlugin();
        saveDefaultConfig();
        mergeDefaults();
        reloadAll();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::checkHolograms, 100L, 100L);
        Bukkit.getScheduler().runTaskTimer(this, () -> data.saveIfDirty(), 600L, 600L);
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                Expansion e = new Expansion(this);
                e.register();
                expansion = e;
            } catch (Throwable t) {
                getLogger().warning("Не удалось зарегистрировать плейсхолдеры: " + t);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) grantStarterKeys(p);
        getLogger().info("Кейсов: " + cases.size() + ", блоков: " + data.blocks.size());
    }

    @Override
    public void onDisable() {
        for (Opening o : new ArrayList<>(openings.values())) o.finish();
        openings.clear();
        for (TextDisplay d : holograms.values()) if (d.isValid()) d.remove();
        holograms.clear();
        if (expansion instanceof Expansion e) {
            try { e.unregister(); } catch (Throwable ignored) {}
        }
        if (data != null) data.save();
    }

    /** First start: take config.yml and data.yml of the old CasesPlugin so keys, blocks and rewards stay. */
    private void migrateFromCasesPlugin() {
        File dir = getDataFolder();
        File old = new File(dir.getParentFile(), "CasesPlugin");
        if (!old.isDirectory() || new File(dir, "data.yml").exists()) return;
        try {
            dir.mkdirs();
            File oc = new File(old, "config.yml"), od = new File(old, "data.yml");
            if (oc.exists() && !new File(dir, "config.yml").exists())
                Files.copy(oc.toPath(), new File(dir, "config.yml").toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (od.exists())
                Files.copy(od.toPath(), new File(dir, "data.yml").toPath(), StandardCopyOption.REPLACE_EXISTING);
            getLogger().info("Перенесены config.yml и data.yml из CasesPlugin (ключи, блоки, история).");
        } catch (Exception e) {
            getLogger().severe("Не удалось перенести данные CasesPlugin: " + e.getMessage());
        }
    }

    /** Adds new settings (animations, sounds, messages) to an existing config without touching cases. */
    private void mergeDefaults() {
        try (var in = getResource("config.yml")) {
            if (in == null) return;
            YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "config.yml"));
            boolean changed = false;
            for (String k : def.getKeys(true)) {
                if (k.startsWith("cases")) continue;
                if (def.isConfigurationSection(k)) continue;
                if (!cfg.contains(k)) { cfg.set(k, def.get(k)); changed = true; }
            }
            if (changed) cfg.save(new File(getDataFolder(), "config.yml"));
        } catch (Exception e) {
            getLogger().warning("Не удалось дополнить config.yml: " + e.getMessage());
        }
    }

    void reloadAll() {
        reloadConfig();
        cases = Model.load(getConfig().getConfigurationSection("cases"));
        if (data == null) data = new Data(this);
        data.load();
        respawnHolograms();
    }

    // ------------------------------------------------------------------ messages & sounds

    private static final Map<String, String> DEFAULT_MSG = Map.ofEntries(
            Map.entry("prefix", "<gray>[Кейсы] </gray>"),
            Map.entry("win", "<green>Вам выпало: <reset>%reward%"),
            Map.entry("broadcast", "<yellow>%player% выбил из кейса %case%<yellow>: <reset>%reward%"),
            Map.entry("in-use", "<red>Кейс уже открывается."),
            Map.entry("no-keys", "<red>У вас нет ключей от этого кейса."),
            Map.entry("no-rewards", "<red>В этом кейсе пока нет наград."),
            Map.entry("zero-chance", "<red>У всех наград шанс 0. Проверьте config.yml."),
            Map.entry("players-only", "<red>Только для игроков."),
            Map.entry("no-permission", "<red>Нет прав."),
            Map.entry("keys-header", "<yellow>Ваши ключи:"),
            Map.entry("keys-line", "<white>%case%<gray>: <green>%keys%"),
            Map.entry("usage-give", "<red>/case give <ник> <кейс> [кол-во]"),
            Map.entry("unknown-player", "<red>Игрок не найден."),
            Map.entry("unknown-case", "<red>Такого кейса нет в config.yml."),
            Map.entry("amount-nan", "<red>Количество должно быть числом."),
            Map.entry("amount-positive", "<red>Количество ключей должно быть больше нуля."),
            Map.entry("keys-given", "<green>Выдано ключей: %amount% игроку %player% (кейс %case%)"),
            Map.entry("keys-received", "<green>Вы получили ключей: %amount% (кейс %case%<green>)"),
            Map.entry("usage-set", "<red>/case set <кейс>  (кейс должен быть в config.yml)"),
            Map.entry("look-block", "<red>Посмотрите на блок (до 6 блоков)."),
            Map.entry("set-done", "<green>Блок привязан к кейсу <white>%case%<green>. ПКМ/ЛКМ — меню кейса."),
            Map.entry("not-case", "<red>Вы смотрите не на блок-кейс."),
            Map.entry("removed", "<green>Кейс убран с этого блока."),
            Map.entry("is-case", "<red>Это кейс. Убрать его: <white>/case remove"),
            Map.entry("reloaded", "<green>Конфиг перезагружен."),
            Map.entry("starter-key", "<green>Вам выдан один бесплатный ключ от кейса %case%<green>."),
            Map.entry("no-space", "<yellow>Для награды не хватило места. Освободите инвентарь и введите /case claim."),
            Map.entry("nothing-to-claim", "<gray>Наград на выдачу нет."),
            Map.entry("claimed", "<green>Сохранённые награды выданы."));

    String msgRaw(String key) {
        return getConfig().getString("messages." + key, DEFAULT_MSG.getOrDefault(key, key));
    }

    void msg(CommandSender to, String key, Map<String, String> vars) {
        String s = Text.apply(msgRaw(key), vars);
        if (s.isEmpty()) return;
        to.sendMessage(Text.parse(msgRaw("prefix")).append(Text.parse(s)));
    }

    void msg(CommandSender to, String key) {
        msg(to, key, Map.of());
    }

    Sound sound(String key) {
        String name = getConfig().getString("animations.sounds." + key, "");
        if (name == null || name.isBlank()) return null;
        try {
            Object o = Sound.class.getField(name.toUpperCase(Locale.ROOT)).get(null);
            if (o instanceof Sound s) return s;
        } catch (Exception ignored) {}
        try {
            NamespacedKey k = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
            if (k != null) return Registry.SOUNDS.get(k);
        } catch (Exception ignored) {}
        return null;
    }

    // ------------------------------------------------------------------ holograms

    private void respawnHolograms() {
        for (TextDisplay d : holograms.values()) if (d.isValid()) d.remove();
        holograms.clear();
        for (String k : data.blocks.keySet()) spawnHologram(k);
    }

    private void spawnHologram(String k) {
        if (!getConfig().getBoolean("hologram.enabled", true)) return;
        Model.CaseDef def = cases.get(data.blocks.get(k));
        Location l = Data.loc(k);
        if (def == null || l == null || !l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) return;
        double h = getConfig().getDouble("hologram.height", 1.5);
        String text = Text.apply(getConfig().getString("hologram.message", "%casetitle%"),
                Map.of("%casetitle%", def.title, "%casedisplayname%", def.displayName));
        TextDisplay d = l.getWorld().spawn(l.clone().add(0.5, h, 0.5), TextDisplay.class, e -> {
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.CENTER);
            e.setShadowed(true);
            e.setDefaultBackground(false);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.text(Text.parse(text));
        });
        holograms.put(k, d);
    }

    private void checkHolograms() {
        for (String k : data.blocks.keySet()) {
            if (openings.containsKey(k)) continue;
            TextDisplay d = holograms.get(k);
            if (d == null || !d.isValid()) spawnHologram(k);
        }
    }

    // ------------------------------------------------------------------ opening

    void openingDone(Block b) {
        String k = Data.key(b);
        openings.remove(k);
        spawnHologram(k);
        data.saveIfDirty();
    }

    private void tryOpen(Player p, Block b, Model.CaseDef def) {
        String k = Data.key(b);
        if (openings.containsKey(k)) { msg(p, "in-use"); return; }
        if (def.rewards.isEmpty()) { msg(p, "no-rewards"); return; }
        if (def.totalChance() <= 0) { msg(p, "zero-chance"); return; }
        if (data.keys(p.getUniqueId(), def.id) <= 0) { msg(p, "no-keys"); return; }
        Model.Reward win = def.roll();
        if (win == null) { msg(p, "zero-chance"); return; }
        data.addKeys(p.getUniqueId(), def.id, -1);
        data.addOpen(p.getUniqueId(), def.id);
        data.save();
        p.closeInventory();
        TextDisplay holo = holograms.remove(k);
        if (holo != null && holo.isValid()) holo.remove();
        Sound open = sound("open");
        if (open != null) b.getWorld().playSound(b.getLocation().add(0.5, 0.5, 0.5), open, 1f, 1f);
        boolean animate = getConfig().getBoolean("animation", true);
        Opening o = "circle".equals(def.animation) ? new CircleOpening(this, p, b, def, win) : new LiftOpening(this, p, b, def, win);
        openings.put(k, o);
        if (animate) o.start();
        else o.finish();
    }

    /** Gives the reward (called once by the animation). */
    void grant(Player p, Model.CaseDef def, Model.Reward r) {
        String pname = p.getName();
        for (String c : r.commands) {
            String cmd = c.replace("%player%", pname).replace("%player_name%", pname);
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            } catch (Exception e) {
                getLogger().warning("Команда награды не выполнилась: " + cmd + " (" + e.getMessage() + ")");
            }
        }
        if (r.giveItem) {
            ItemStack it = r.item != null ? r.item.clone() : new ItemStack(r.material);
            it.setAmount(r.item != null ? Math.max(1, r.item.getAmount()) : r.amount);
            giveOrStore(p, it);
        }
        Map<String, String> vars = Map.of("%reward%", r.name, "%player%", pname, "%case%", def.displayName);
        String win = def.winMessage != null ? def.winMessage : msgRaw("win");
        p.sendMessage(Text.parse(msgRaw("prefix")).append(Text.parse(Text.apply(win, vars))));
        if (r.broadcast) {
            Component c = Text.parse(Text.apply(msgRaw("broadcast"), vars));
            for (Player o : Bukkit.getOnlinePlayers()) if (o != p) o.sendMessage(c);
        }
        String time = new SimpleDateFormat(getConfig().getString("menu.date-format", "dd.MM HH:mm")).format(new Date());
        data.addHistory(def.id, new Data.HistoryEntry(pname, r.name, r.material.name(), time), getConfig().getInt("history-size", 28));
        data.saveIfDirty();
    }

    private void giveOrStore(Player p, ItemStack it) {
        Map<Integer, ItemStack> left = p.isOnline() ? p.getInventory().addItem(it) : Map.of(0, it);
        if (!left.isEmpty()) {
            data.pending.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>()).addAll(left.values());
            data.markDirty();
            msg(p, "no-space");
        }
    }

    private void grantStarterKeys(Player p) {
        boolean changed = false;
        for (Model.CaseDef d : cases.values()) {
            if (!d.oneTimeKey) continue;
            Map<String, Boolean> m = data.starter.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
            if (Boolean.TRUE.equals(m.get(d.id))) continue;
            m.put(d.id, true);
            data.addKeys(p.getUniqueId(), d.id, 1);
            msg(p, "starter-key", Map.of("%case%", d.displayName));
            changed = true;
        }
        if (changed) data.save();
    }

    // ------------------------------------------------------------------ menus

    static final class MenuHolder implements InventoryHolder {
        final String block, caseId;
        final boolean preview;
        Inventory inv;

        MenuHolder(String block, String caseId, boolean preview) {
            this.block = block;
            this.caseId = caseId;
            this.preview = preview;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }
    }

    private ItemStack named(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Text.item(name));
        if (lore != null && !lore.isEmpty()) meta.lore(Text.lines(lore));
        it.setItemMeta(meta);
        return it;
    }

    private void openMenu(Player p, String blockKey, Model.CaseDef def) {
        MenuHolder h = new MenuHolder(blockKey, def.id, false);
        Inventory inv = Bukkit.createInventory(h, 54, Text.parse(def.menuTitle));
        h.inv = inv;
        ConfigurationSection m = getConfig().getConfigurationSection("menu");
        Map<String, String> vars = Map.of("%casetitle%", def.title, "%casedisplayname%", def.displayName);
        ItemStack border = named(Material.matchMaterial(getConfig().getString("menu.border-material", "ORANGE_STAINED_GLASS_PANE")) == null
                ? Material.ORANGE_STAINED_GLASS_PANE : Material.matchMaterial(getConfig().getString("menu.border-material", "ORANGE_STAINED_GLASS_PANE")),
                Text.apply(m == null ? " " : m.getString("border-name", " "), vars), null);
        for (int i = 0; i < 54; i++) {
            int r = i / 9, c = i % 9;
            if (r == 0 || r == 5 || c == 0 || c == 8 || r == 3) inv.setItem(i, border);
        }
        // open button
        int keys = data.keys(p.getUniqueId(), def.id);
        List<String> lore = new ArrayList<>();
        String chanceLine = getConfig().getString("menu.chance-line", "&8▸ %reward% &7- &f%chance%%");
        for (String line : m == null ? List.<String>of() : m.getStringList("open-lore")) {
            if (line.contains("%rewards%")) {
                for (Model.Reward rw : def.rewards.values()) {
                    if (rw.chance <= 0) continue;
                    lore.add(Text.apply(chanceLine, Map.of("%reward%", rw.name, "%chance%", def.percent(rw))));
                }
            } else {
                lore.add(Text.apply(line, Map.of("%keys%", String.valueOf(keys), "%casetitle%", def.title, "%casedisplayname%", def.displayName)));
            }
        }
        inv.setItem(13, named(Material.TRIPWIRE_HOOK, Text.apply(m == null ? "&bОткрыть кейс" : m.getString("open-name", "&bОткрыть кейс"), vars), lore));
        inv.setItem(22, named(Material.CHEST, getConfig().getString("menu.preview-name", "&#7DD3FCВсе награды"),
                List.of("&7Посмотреть, что может выпасть")));
        // history (rows 4-5)
        List<Data.HistoryEntry> hist = data.history.getOrDefault(def.id, List.of());
        int[] slots = {37, 38, 39, 40, 41, 42, 43};
        String hn = m == null ? "&c%player%" : m.getString("history-name", "&c%player%");
        List<String> hl = m == null ? List.of() : m.getStringList("history-lore");
        for (int i = 0; i < slots.length && i < hist.size(); i++) {
            Data.HistoryEntry e = hist.get(i);
            Map<String, String> hv = Map.of("%player%", e.player(), "%groupdisplayname%", e.reward(), "%reward%", e.reward(), "%time%", e.time());
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) head.getItemMeta();
            try { sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.player())); } catch (Exception ignored) {}
            sm.displayName(Text.item(Text.apply(hn, hv)));
            sm.lore(Text.lines(hl.stream().map(s -> Text.apply(s, hv)).toList()));
            head.setItemMeta(sm);
            inv.setItem(slots[i], head);
        }
        p.openInventory(inv);
    }

    private void openPreview(Player p, String blockKey, Model.CaseDef def) {
        MenuHolder h = new MenuHolder(blockKey, def.id, true);
        Inventory inv = Bukkit.createInventory(h, 54, Text.parse(def.menuTitle));
        h.inv = inv;
        int i = 0;
        for (Model.Reward r : def.rewards.values()) {
            if (i >= 45) break;
            ItemStack it = r.displayItem();
            ItemMeta meta = it.getItemMeta();
            meta.displayName(Text.item(r.name));
            meta.lore(Text.lines(List.of("", "&7Шанс: &f" + def.percent(r) + "%")));
            if (r.glow) meta.setEnchantmentGlintOverride(true);
            it.setItemMeta(meta);
            inv.setItem(i++, it);
        }
        inv.setItem(49, named(Material.ARROW, "&7Назад", null));
        p.openInventory(inv);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof MenuHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        Model.CaseDef def = cases.get(h.caseId);
        if (def == null) { p.closeInventory(); return; }
        int slot = e.getRawSlot();
        if (h.preview) {
            if (slot == 49) openMenu(p, h.block, def);
            return;
        }
        if (slot == 22) { openPreview(p, h.block, def); return; }
        if (slot == 13) {
            Location l = Data.loc(h.block);
            if (l != null) tryOpen(p, l.getBlock(), def);
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof MenuHolder) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ world events

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null || e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
        String k = Data.key(e.getClickedBlock());
        String id = data.blocks.get(k);
        if (id == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        Long last = clickCooldown.get(p.getUniqueId());
        if (last != null && now - last < 300) return;
        clickCooldown.put(p.getUniqueId(), now);
        Model.CaseDef def = cases.get(id);
        if (def == null) return;
        if (openings.containsKey(k)) { msg(p, "in-use"); return; }
        openMenu(p, k, def);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (data.blocks.containsKey(Data.key(e.getBlock()))) {
            e.setCancelled(true);
            msg(e.getPlayer(), "is-case");
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (e.getPlayer().isOnline()) grantStarterKeys(e.getPlayer());
        }, 40L);
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String @NotNull [] a) {
        String sub = a.length == 0 ? "keys" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission("cases.admin");
        switch (sub) {
            case "keys" -> {
                if (!(s instanceof Player p)) { msg(s, "players-only"); return true; }
                msg(p, "keys-header");
                for (Model.CaseDef d : cases.values())
                    msg(p, "keys-line", Map.of("%case%", d.displayName, "%keys%", String.valueOf(data.keys(p.getUniqueId(), d.id))));
            }
            case "claim" -> {
                if (!(s instanceof Player p)) { msg(s, "players-only"); return true; }
                List<ItemStack> list = data.pending.remove(p.getUniqueId());
                if (list == null || list.isEmpty()) { msg(p, "nothing-to-claim"); return true; }
                data.markDirty();
                for (ItemStack it : list) giveOrStore(p, it);
                msg(p, "claimed");
                data.saveIfDirty();
            }
            case "give" -> {
                if (!admin) { msg(s, "no-permission"); return true; }
                if (a.length < 3) { msg(s, "usage-give"); return true; }
                Model.CaseDef d = cases.get(a[2]);
                if (d == null) { msg(s, "unknown-case"); return true; }
                int amount = 1;
                if (a.length >= 4) {
                    try { amount = Integer.parseInt(a[3]); } catch (NumberFormatException ex) { msg(s, "amount-nan"); return true; }
                }
                if (amount <= 0) { msg(s, "amount-positive"); return true; }
                OfflinePlayer t = Bukkit.getPlayerExact(a[1]);
                if (t == null) t = Bukkit.getOfflinePlayerIfCached(a[1]);
                if (t == null) { msg(s, "unknown-player"); return true; }
                data.addKeys(t.getUniqueId(), d.id, amount);
                data.save();
                Map<String, String> v = Map.of("%amount%", String.valueOf(amount), "%player%", a[1], "%case%", d.displayName);
                msg(s, "keys-given", v);
                if (t instanceof Player op) msg(op, "keys-received", v);
            }
            case "set" -> {
                if (!admin) { msg(s, "no-permission"); return true; }
                if (!(s instanceof Player p)) { msg(s, "players-only"); return true; }
                if (a.length < 2 || !cases.containsKey(a[1])) { msg(s, "usage-set"); return true; }
                Block b = p.getTargetBlockExact(6);
                if (b == null || b.getType().isAir()) { msg(s, "look-block"); return true; }
                String k = Data.key(b);
                data.blocks.put(k, a[1]);
                data.save();
                TextDisplay old = holograms.remove(k);
                if (old != null && old.isValid()) old.remove();
                spawnHologram(k);
                msg(s, "set-done", Map.of("%case%", a[1]));
            }
            case "remove" -> {
                if (!admin) { msg(s, "no-permission"); return true; }
                if (!(s instanceof Player p)) { msg(s, "players-only"); return true; }
                Block b = p.getTargetBlockExact(6);
                if (b == null) { msg(s, "look-block"); return true; }
                String k = Data.key(b);
                if (data.blocks.remove(k) == null) { msg(s, "not-case"); return true; }
                TextDisplay old = holograms.remove(k);
                if (old != null && old.isValid()) old.remove();
                data.save();
                msg(s, "removed");
            }
            case "reload" -> {
                if (!admin) { msg(s, "no-permission"); return true; }
                data.save();
                mergeDefaults();
                reloadAll();
                msg(s, "reloaded");
            }
            case "loot" -> {
                if (!admin) { msg(s, "no-permission"); return true; }
                handleLoot(s, a);
            }
            default -> {
                for (String line : List.of("<white>/case keys <gray>- мои ключи", "<white>/case claim <gray>- забрать сохранённые предметы",
                        "<white>/case give <ник> <кейс> [кол-во]", "<white>/case set <кейс> <gray>- привязать блок, на который смотрите",
                        "<white>/case remove <gray>- отвязать блок", "<white>/case loot add|remove|chance|rename|list", "<white>/case reload"))
                    s.sendMessage(Text.parse(line));
            }
        }
        return true;
    }

    private void handleLoot(CommandSender s, String[] a) {
        String usage = "<yellow>/case loot add <кейс> [вес] | remove <кейс> <id> | chance <кейс> <id> <вес> | rename <кейс> <id> <имя> | list <кейс>";
        if (a.length < 3) { s.sendMessage(Text.parse(usage)); return; }
        String act = a[1].toLowerCase(Locale.ROOT), caseId = a[2];
        if (!cases.containsKey(caseId)) { msg(s, "unknown-case"); return; }
        String base = "cases." + caseId + ".rewards";
        switch (act) {
            case "add" -> {
                if (!(s instanceof Player p)) { msg(s, "players-only"); return; }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) { s.sendMessage(Text.parse("<red>Возьмите предмет в основную руку.")); return; }
                double w = 1;
                if (a.length >= 4) try { w = Double.parseDouble(a[3].replace(',', '.')); } catch (NumberFormatException ignored) {}
                int n = 1;
                while (getConfig().contains(base + ".item_" + n)) n++;
                String id = "item_" + n;
                getConfig().set(base + "." + id + ".name", hand.getItemMeta() != null && hand.getItemMeta().hasDisplayName()
                        ? net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(hand.getItemMeta().displayName())
                        : "<white>" + hand.getType().name().toLowerCase(Locale.ROOT).replace('_', ' '));
                getConfig().set(base + "." + id + ".item", hand.clone());
                getConfig().set(base + "." + id + ".chance", w);
                getConfig().set(base + "." + id + ".give-item", true);
                saveConfig();
                cases = Model.load(getConfig().getConfigurationSection("cases"));
                s.sendMessage(Text.parse("<green>Предмет добавлен в кейс " + caseId + ": <white>" + id + " <gray>(вес " + w + ")."));
            }
            case "remove", "chance", "rename" -> {
                if (a.length < 4 || !getConfig().contains(base + "." + a[3])) { s.sendMessage(Text.parse("<red>Такой награды нет.")); return; }
                String path = base + "." + a[3];
                if (act.equals("remove")) getConfig().set(path, null);
                else if (act.equals("chance")) {
                    if (a.length < 5) { s.sendMessage(Text.parse(usage)); return; }
                    try { getConfig().set(path + ".chance", Double.parseDouble(a[4].replace(',', '.'))); }
                    catch (NumberFormatException ex) { s.sendMessage(Text.parse("<red>Неверное число.")); return; }
                } else {
                    if (a.length < 5) { s.sendMessage(Text.parse(usage)); return; }
                    getConfig().set(path + ".name", String.join(" ", java.util.Arrays.copyOfRange(a, 4, a.length)));
                }
                saveConfig();
                cases = Model.load(getConfig().getConfigurationSection("cases"));
                s.sendMessage(Text.parse("<green>Готово."));
            }
            case "list" -> {
                Model.CaseDef d = cases.get(caseId);
                for (Model.Reward r : d.rewards.values())
                    s.sendMessage(Text.parse("<white>" + r.id + " <gray>— ").append(Text.parse(r.name)).append(Text.parse(" <gray>(вес " + r.chance + ", " + d.percent(r) + "%)")));
            }
            default -> s.sendMessage(Text.parse(usage));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command c, @NotNull String alias, String @NotNull [] a) {
        boolean admin = s.hasPermission("cases.admin");
        if (a.length == 1) return admin ? List.of("keys", "claim", "give", "set", "remove", "loot", "reload") : List.of("keys", "claim");
        if (!admin) return List.of();
        if (a.length == 2 && a[0].equalsIgnoreCase("give")) return null;
        if (a.length == 2 && a[0].equalsIgnoreCase("set")) return new ArrayList<>(cases.keySet());
        if (a.length == 3 && a[0].equalsIgnoreCase("give")) return new ArrayList<>(cases.keySet());
        if (a.length == 2 && a[0].equalsIgnoreCase("loot")) return List.of("add", "remove", "chance", "rename", "list");
        if (a.length == 3 && a[0].equalsIgnoreCase("loot")) return new ArrayList<>(cases.keySet());
        return List.of();
    }

    // ------------------------------------------------------------------ placeholders

    Map<String, Model.CaseDef> cases() {
        return cases;
    }
}

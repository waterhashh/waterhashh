package dev.oksmp.topboard;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class TopBoardPlugin extends JavaPlugin implements Listener {

    static final String[] TAB_IDS = {"rich", "time", "kills"};

    private Board board;
    private final Map<UUID, Integer> playerTab = new HashMap<>();
    private BukkitTask tickTask;
    private long nextRefreshAt;
    private boolean papi;
    private static java.lang.reflect.Method papiMethod;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Glyphs.load(this);
        papi = getServer().getPluginManager().getPlugin("PlaceholderAPI") != null;
        if (!papi) getLogger().warning("PlaceholderAPI не найден — топы будут пустыми.");
        getServer().getPluginManager().registerEvents(this, this);
        // let the world and other plugins load first
        Bukkit.getScheduler().runTaskLater(this, this::start, 40L);
    }

    @Override
    public void onDisable() {
        if (tickTask != null) tickTask.cancel();
        if (board != null) board.destroy();
        board = null;
    }

    private void start() {
        if (board != null) board.destroy();
        board = null;
        Location loc = readLocation();
        if (loc == null) {
            getLogger().info("Табло не поставлено. Встань на место табло лицом к игрокам и введи /oktop create");
            return;
        }
        board = new Board(this, loc, (float) getConfig().getDouble("scale", 0.75));
        board.spawn();
        refreshData();
        for (Player p : Bukkit.getOnlinePlayers()) board.showTo(p, tabOf(p));
        if (tickTask != null) tickTask.cancel();
        tickTask = Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    private void tick() {
        if (board == null) return;
        if (!board.isAlive()) {
            if (board.isChunkLoaded()) {
                board.destroy();
                board.spawn();
                board.applyData(lastData);
                for (Player p : Bukkit.getOnlinePlayers()) board.showTo(p, tabOf(p));
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= nextRefreshAt) refreshData();
        int left = (int) Math.max(0, (nextRefreshAt - System.currentTimeMillis() + 999) / 1000);
        board.setCountdown(left);

        double dist = getConfig().getDouble("personal-distance", 24);
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean near = board.isNear(p, dist);
            if (near) board.ensurePersonal(p, tabOf(p), personalFor(p, tabOf(p)));
            else board.removePersonal(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ data

    record Entry(String name, String value) {}

    record Personal(String position, String value) {}

    private Map<String, List<Entry>> lastData = new HashMap<>();
    private Map<String, Integer> richRanks = new HashMap<>();

    private void refreshData() {
        int seconds = Math.max(10, getConfig().getInt("refresh-seconds", 300));
        nextRefreshAt = System.currentTimeMillis() + seconds * 1000L;
        Map<String, List<Entry>> data = new HashMap<>();
        for (String id : TAB_IDS) data.put(id, fetchTop(id));
        lastData = data;
        richRanks = scanRichRanks();
        if (board != null) {
            board.applyData(data);
            for (UUID id : board.personalOwners()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) board.updatePersonal(p, tabOf(p), personalFor(p, tabOf(p)));
            }
        }
    }

    private List<Entry> fetchTop(String tab) {
        ConfigurationSection s = getConfig().getConfigurationSection("tabs." + tab);
        List<Entry> list = new ArrayList<>();
        if (s == null || !papi) return list;
        String nameP = s.getString("name", ""), valueP = s.getString("value", "");
        for (int place = 1; place <= 10; place++) {
            String n = clean(parse(null, nameP.replace("{place}", String.valueOf(place))));
            if (n.isEmpty()) { list.add(null); continue; }
            String v = formatNumber(parse(null, valueP.replace("{place}", String.valueOf(place))));
            list.add(new Entry(n, v));
        }
        return list;
    }

    private Map<String, Integer> scanRichRanks() {
        Map<String, Integer> map = new HashMap<>();
        ConfigurationSection s = getConfig().getConfigurationSection("tabs.rich");
        if (s == null || !papi) return map;
        String pos = s.getString("personal-position", "");
        if (pos != null && !pos.isBlank()) return map;
        String nameP = s.getString("name", "");
        int limit = getConfig().getInt("rich-scan-limit", 3000);
        for (int i = 1; i <= limit; i++) {
            String n = clean(parse(null, nameP.replace("{place}", String.valueOf(i))));
            if (n.isEmpty()) break;
            map.putIfAbsent(n.toLowerCase(Locale.ROOT), i);
        }
        return map;
    }

    Personal personalFor(Player p, int tab) {
        String id = TAB_IDS[tab];
        ConfigurationSection s = getConfig().getConfigurationSection("tabs." + id);
        if (s == null || !papi) return new Personal("—", "0");
        String value = formatNumber(parse(p, s.getString("personal-value", "")));
        String posP = s.getString("personal-position", "");
        String pos;
        if (posP == null || posP.isBlank()) {
            Integer r = richRanks.get(p.getName().toLowerCase(Locale.ROOT));
            pos = r == null ? "—" : String.valueOf(r);
        } else {
            String raw = parse(p, posP).replaceAll("[^0-9]", "");
            pos = raw.isEmpty() || raw.equals("0") ? "—" : raw;
        }
        return new Personal(pos, value);
    }

    private String parse(OfflinePlayer p, String s) {
        if (s == null || s.isEmpty()) return "";
        try {
            if (papiMethod == null) {
                papiMethod = Class.forName("me.clip.placeholderapi.PlaceholderAPI")
                        .getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            }
            Object r = papiMethod.invoke(null, p, s);
            return r == null ? "" : r.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("§.", "").trim();
        if (s.isEmpty() || s.equals("---") || s.equals("—") || s.contains("%")) return "";
        return s;
    }

    static String formatNumber(String raw) {
        if (raw == null) return "0";
        String s = raw.replaceAll("§.", "").replace(",", "").replace(" ", "").trim();
        String digits = s.replaceAll("[^0-9.\\-]", "");
        if (digits.isEmpty() || digits.equals("-") || digits.equals(".")) return "0";
        try {
            long v = (long) Math.floor(Double.parseDouble(digits));
            return String.format(Locale.ROOT, "%,d", v).replace(',', ' ');
        } catch (NumberFormatException e) {
            return "0";
        }
    }

    int tabOf(Player p) {
        return playerTab.getOrDefault(p.getUniqueId(), 0);
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (board != null) Bukkit.getScheduler().runTaskLater(this, () -> {
            if (board != null && e.getPlayer().isOnline()) board.showTo(e.getPlayer(), tabOf(e.getPlayer()));
        }, 10L);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        if (board != null) board.showTo(e.getPlayer(), tabOf(e.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        playerTab.remove(e.getPlayer().getUniqueId());
        if (board != null) board.removePersonal(e.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent e) {
        if (handleClick(e.getPlayer(), e.getRightClicked())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeftClick(PrePlayerAttackEntityEvent e) {
        if (handleClick(e.getPlayer(), e.getAttacked())) e.setCancelled(true);
    }

    private final Map<UUID, Long> clickCooldown = new HashMap<>();

    private boolean handleClick(Player p, Entity clicked) {
        if (board == null || !(clicked instanceof Interaction)) return false;
        int tab = board.buttonIndex(clicked.getUniqueId());
        if (tab < 0) return false;
        long now = System.currentTimeMillis();
        Long last = clickCooldown.get(p.getUniqueId());
        if (last != null && now - last < 250) return true;
        clickCooldown.put(p.getUniqueId(), now);
        int old = tabOf(p);
        if (old != tab) {
            playerTab.put(p.getUniqueId(), tab);
            board.switchTab(p, old, tab);
            if (board.hasPersonal(p.getUniqueId())) board.updatePersonal(p, tab, personalFor(p, tab));
            p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.0f);
        } else {
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
        }
        return true;
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        if (!sender.hasPermission("oksmp.top.admin")) {
            sender.sendMessage(msg("Нет прав.", true));
            return true;
        }
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "help";
        switch (sub) {
            case "create" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage(msg("Только в игре.", true)); return true; }
                Location l = p.getLocation();
                float yaw = Math.round(l.getYaw() / 90f) * 90f;
                saveLocation(new Location(l.getWorld(), l.getBlockX() + 0.5, l.getBlockY(), l.getBlockZ() + 0.5, yaw, 0));
                start();
                sender.sendMessage(msg("Табло поставлено. Повернуть: /oktop rotate, сдвинуть: /oktop move <up|down|forward|back|left|right> <блоки>", false));
            }
            case "remove" -> {
                getConfig().set("board.world", "");
                saveConfig();
                start();
                sender.sendMessage(msg("Табло убрано.", false));
            }
            case "rotate" -> {
                Location l = readLocation();
                if (l == null) { sender.sendMessage(msg("Табло не поставлено.", true)); return true; }
                l.setYaw((l.getYaw() + 180f) % 360f);
                saveLocation(l);
                start();
                sender.sendMessage(msg("Табло развёрнуто.", false));
            }
            case "move" -> {
                Location l = readLocation();
                if (l == null || args.length < 3) { sender.sendMessage(msg("/oktop move <up|down|forward|back|left|right> <блоки>", true)); return true; }
                double d;
                try { d = Double.parseDouble(args[2].replace(',', '.')); } catch (NumberFormatException ex) { sender.sendMessage(msg("Неверное число.", true)); return true; }
                double yawR = Math.toRadians(l.getYaw());
                double fx = -Math.sin(yawR), fz = Math.cos(yawR);   // facing (towards viewers)
                double rx = Math.cos(yawR), rz = Math.sin(yawR);    // viewer's right
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "up" -> l.add(0, d, 0);
                    case "down" -> l.add(0, -d, 0);
                    case "forward" -> l.add(fx * d, 0, fz * d);
                    case "back" -> l.add(-fx * d, 0, -fz * d);
                    case "right" -> l.add(rx * d, 0, rz * d);
                    case "left" -> l.add(-rx * d, 0, -rz * d);
                    default -> { sender.sendMessage(msg("Направление: up, down, forward, back, left, right", true)); return true; }
                }
                saveLocation(l);
                start();
                sender.sendMessage(msg("Табло сдвинуто.", false));
            }
            case "refresh" -> {
                refreshData();
                sender.sendMessage(msg("Топы обновлены.", false));
            }
            case "reload" -> {
                reloadConfig();
                Glyphs.load(this);
                start();
                sender.sendMessage(msg("Конфиг перезагружен.", false));
            }
            default -> sender.sendMessage(msg("/oktop create | remove | rotate | move | refresh | reload", false));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String @NotNull [] args) {
        if (args.length == 1) return List.of("create", "remove", "rotate", "move", "refresh", "reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("move")) return List.of("up", "down", "forward", "back", "left", "right");
        if (args.length == 3 && args[0].equalsIgnoreCase("move")) return List.of("0.1", "0.5", "1");
        return List.of();
    }

    private static Component msg(String text, boolean error) {
        return Component.text("Топы ", TextColor.color(0x7DD3FC))
                .append(Component.text("» ", NamedTextColor.DARK_GRAY))
                .append(Component.text(text, error ? NamedTextColor.RED : NamedTextColor.GRAY));
    }

    private Location readLocation() {
        String w = getConfig().getString("board.world", "");
        if (w == null || w.isEmpty()) return null;
        World world = Bukkit.getWorld(w);
        if (world == null) return null;
        return new Location(world, getConfig().getDouble("board.x"), getConfig().getDouble("board.y"),
                getConfig().getDouble("board.z"), (float) getConfig().getDouble("board.yaw"), 0);
    }

    private void saveLocation(Location l) {
        getConfig().set("board.world", l.getWorld().getName());
        getConfig().set("board.x", l.getX());
        getConfig().set("board.y", l.getY());
        getConfig().set("board.z", l.getZ());
        getConfig().set("board.yaw", (double) l.getYaw());
        saveConfig();
    }
}

package lite.auction;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class LiteAuction extends JavaPlugin implements Listener {
    private Storage storage;
    private Economy eco;
    private volatile List<Listing> cache = new ArrayList<>();
    private final Map<UUID, int[]> prefs = new ConcurrentHashMap<>();
    private final Set<UUID> selling = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) eco = rsp.getProvider();
        } catch (Throwable t) {
            getLogger().severe("Vault economy API not found: " + t);
        }
        if (eco == null) {
            getLogger().severe("No economy provider (xMoney/Vault). Disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            storage = new Storage(this);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Database connection failed. Disabling.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("Economy: " + eco.getName() + ", database ready (prefix " + getConfig().getString("database.table-prefix") + ")");
        getServer().getPluginManager().registerEvents(this, this);
        long refresh = Math.max(1, getConfig().getLong("refresh-seconds", 3)) * 20L;
        refresh(null);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> reloadCache(null), refresh, refresh);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
            try {
                int n = storage.expireOld(System.currentTimeMillis());
                if (n > 0) getLogger().info("Expired listings: " + n);
            } catch (Exception e) { getLogger().warning("expire: " + e.getMessage()); }
        }, 200L, 1200L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::deliverNotices, 100L, 100L);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menus.Menu) p.closeInventory();
        }
        if (storage != null) storage.close();
    }

    // ------------------------------------------------------------ accessors
    List<Listing> cache() { return cache; }
    Economy economy() { return eco; }
    void addNotice(UUID u, String m) { try { storage.addNotice(u, m, System.currentTimeMillis()); } catch (Exception e) { getLogger().warning("notice: " + e.getMessage()); } }
    int[] prefs(UUID u) { return prefs.computeIfAbsent(u, k -> new int[]{0, 0}); }
    String headBack() { return getConfig().getString("heads.back", ""); }
    String headNext() { return getConfig().getString("heads.next", ""); }
    String title(String key, String def) { return getConfig().getString("titles." + key, def); }

    void msg(CommandSender s, String text) {
        s.sendMessage(Util.c(getConfig().getString("prefix", "&#00d2f9Аукцион &8» ") + "&f" + text));
    }

    void sound(Player p, String key) {
        switch (key) {
            case "error" -> p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
            case "buy" -> p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.6f);
            case "success" -> p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.3f);
            default -> p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.2f);
        }
    }

    private void async(Runnable r) { Bukkit.getScheduler().runTaskAsynchronously(this, r); }
    private void sync(Runnable r) { Bukkit.getScheduler().runTask(this, r); }

    private void reloadCache(Runnable after) {
        try {
            cache = storage.loadActive(System.currentTimeMillis());
        } catch (Exception e) {
            getLogger().warning("load listings: " + e.getMessage());
        }
        if (after != null) sync(after);
    }

    void refresh(Runnable after) { async(() -> reloadCache(after)); }

    int limit(Player p) {
        if (p.hasPermission("auction.limit.unlimited") || p.hasPermission("donutauction.limit.unlimited")) return Integer.MAX_VALUE;
        int best = getConfig().getInt("default-limit", 5);
        for (int n : new int[]{10, 25, 50, 100}) {
            if (p.hasPermission("auction.limit." + n) || p.hasPermission("donutauction.limit." + n)) best = Math.max(best, n);
        }
        return best;
    }

    String limitText(Player p) { int l = limit(p); return l == Integer.MAX_VALUE ? "∞" : String.valueOf(l); }

    // ------------------------------------------------------------ menus
    void openMain(Player p, int page) {
        new Menus.Main(this, p, page).open(true);
    }

    void openMine(Player p) {
        UUID u = p.getUniqueId();
        async(() -> {
            try {
                List<Listing> own = storage.loadOwn(u);
                sync(() -> { if (p.isOnline()) new Menus.Mine(this, p, own).open(); });
            } catch (Exception e) {
                getLogger().warning("load own: " + e.getMessage());
                sync(() -> msg(p, "&cНе удалось загрузить товары, попробуйте позже."));
            }
        });
    }

    // ------------------------------------------------------------ actions
    void buy(Player p, Listing l, int n, Menus.Main back) {
        if (l.seller.equals(p.getUniqueId())) { sound(p, "error"); back.open(false); return; }
        final double cost = n >= l.amount ? l.price : Math.round(l.unitPrice() * n * 100) / 100.0;
        if (eco.getBalance(p) + 1e-6 < cost) {
            msg(p, "&cНедостаточно монет. Нужно: &#00d2f9" + Util.money(cost));
            sound(p, "error");
            back.open(false);
            return;
        }
        final String name = p.getName();
        async(() -> {
            Listing before;
            try {
                before = storage.claimPurchase(l.id, n, cost, name, System.currentTimeMillis());
            } catch (Exception e) {
                getLogger().warning("claim #" + l.id + ": " + e.getMessage());
                before = null;
            }
            final Listing got = before;
            reloadCache(null);
            sync(() -> {
                if (got == null) {
                    if (p.isOnline()) { msg(p, "&cЭтот товар уже купили или сняли с продажи."); sound(p, "error"); back.open(true); }
                    return;
                }
                EconomyResponse r = p.isOnline() ? eco.withdrawPlayer(p, cost) : null;
                if (r == null || !r.transactionSuccess()) {
                    async(() -> { try { storage.undoPurchase(got); } catch (Exception e) { getLogger().severe("UNDO FAILED #" + got.id + ": " + e.getMessage()); } reloadCache(null); });
                    if (p.isOnline()) { msg(p, "&cНе удалось списать монеты, покупка отменена."); sound(p, "error"); back.open(false); }
                    return;
                }
                ItemStack give = got.item.clone();
                give.setAmount(n);
                giveItem(p, give);
                OfflinePlayer seller = Bukkit.getOfflinePlayer(got.seller);
                EconomyResponse d = eco.depositPlayer(seller, cost);
                if (d == null || !d.transactionSuccess()) getLogger().severe("Seller payout failed: " + got.sellerName + " " + cost + " (listing #" + got.id + ")");
                getLogger().info(name + " bought " + n + "x " + got.material + " from " + got.sellerName + " for " + cost + " (#" + got.id + ")");
                String itemName = Util.itemName(give);
                msg(p, "&fВы купили &#00d2f9" + itemName + " &fx" + n + " за &#00d2f9" + Util.money(cost) + " монет");
                sound(p, "buy");
                String sellerMsg = "&fИгрок &#00d2f9" + name + " &fкупил ваш товар &#00d2f9" + itemName + " &fx" + n + " за &#00d2f9" + Util.money(cost) + " монет";
                Player sp = seller.getPlayer();
                if (sp != null && sp.isOnline()) { msg(sp, sellerMsg); sound(sp, "success"); }
                else async(() -> { try { storage.addNotice(got.seller, sellerMsg, System.currentTimeMillis()); } catch (Exception ignored) {} });
                back.open(true);
            });
        });
    }

    void takeBack(Player p, Listing l, Menus.Mine menu) {
        UUID u = p.getUniqueId();
        async(() -> {
            Listing got;
            try { got = storage.takeBack(l.id, u); } catch (Exception e) { getLogger().warning("take back: " + e.getMessage()); got = null; }
            final Listing g = got;
            reloadCache(null);
            sync(() -> {
                if (!p.isOnline()) return;
                if (g == null) { msg(p, "&cЭтот товар уже купили или забрали."); sound(p, "error"); openMine(p); return; }
                ItemStack it = g.item.clone();
                it.setAmount(g.amount);
                giveItem(p, it);
                msg(p, "&fВы забрали &#00d2f9" + Util.itemName(it) + " &fx" + g.amount);
                sound(p, "success");
                openMine(p);
            });
        });
    }

    private void giveItem(Player p, ItemStack it) {
        int max = Math.max(1, it.getMaxStackSize());
        int left = it.getAmount();
        while (left > 0) {
            ItemStack part = it.clone();
            int a = Math.min(max, left);
            part.setAmount(a);
            left -= a;
            for (ItemStack rest : p.getInventory().addItem(part).values()) p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    private void sell(Player p, String priceArg) {
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) { msg(p, "&cВ этом режиме игры продавать нельзя."); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR || hand.getAmount() <= 0) { msg(p, "&cВозьмите предмет в руку."); sound(p, "error"); return; }
        if (getConfig().getStringList("blacklist").contains(hand.getType().name())) { msg(p, "&cЭтот предмет нельзя продавать на аукционе."); sound(p, "error"); return; }
        double price = Util.parsePrice(priceArg);
        double min = getConfig().getDouble("min-price", 10), max = getConfig().getDouble("max-price", 1e9);
        if (price < 0) { msg(p, "&cНеверная цена. Пример: &#00d2f9/ah sell 1500 &cили &#00d2f9/ah sell 2.5k"); sound(p, "error"); return; }
        if (price < min) { msg(p, "&cМинимальная цена: &#00d2f9" + Util.money(min)); sound(p, "error"); return; }
        if (price > max) { msg(p, "&cМаксимальная цена: &#00d2f9" + Util.money(max)); sound(p, "error"); return; }
        if (!selling.add(p.getUniqueId())) return;
        int lim = limit(p);
        ItemStack item = hand.clone();
        int slot = p.getInventory().getHeldItemSlot();
        p.getInventory().setItem(slot, null);
        UUID u = p.getUniqueId();
        String name = p.getName();
        long now = System.currentTimeMillis();
        long exp = now + getConfig().getLong("listing-hours", 48) * 3_600_000L;
        String server = getConfig().getString("server-name", "");
        async(() -> {
            String err = null;
            try {
                if (storage.countActive(u, now) >= lim) err = "&cУ вас уже максимум лотов: &#00d2f9" + (lim == Integer.MAX_VALUE ? "∞" : lim);
                else storage.insert(u, name, item, Util.categoryOf(item), price, now, exp, server);
            } catch (Exception e) {
                getLogger().warning("sell: " + e.getMessage());
                err = "&cНе удалось выставить товар, попробуйте позже.";
            }
            final String error = err;
            reloadCache(null);
            sync(() -> {
                selling.remove(u);
                if (error != null) {
                    if (p.isOnline()) { giveItem(p, item); msg(p, error); sound(p, "error"); }
                    else getLogger().severe("Could not return item to offline " + name + ": " + item);
                    return;
                }
                getLogger().info(name + " listed " + item.getAmount() + "x " + item.getType() + " for " + price);
                if (p.isOnline()) {
                    msg(p, "&fВы выставили &#00d2f9" + Util.itemName(item) + " &fx" + item.getAmount() + " за &#00d2f9" + Util.money(price) + " монет");
                    sound(p, "success");
                }
            });
        });
    }

    private void deliverNotices() {
        List<UUID> online = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) online.add(p.getUniqueId());
        if (online.isEmpty()) return;
        try {
            Map<UUID, List<String>> n = storage.takeNotices(online);
            if (n.isEmpty()) return;
            sync(() -> n.forEach((u, list) -> {
                Player p = Bukkit.getPlayer(u);
                if (p == null) return;
                for (String m : list) msg(p, m);
                sound(p, "success");
            }));
        } catch (Exception e) {
            getLogger().warning("notices: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ commands
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("auction.admin")) { msg(sender, "&cНет прав."); return true; }
            reloadConfig();
            refresh(null);
            msg(sender, "&aКонфиг перезагружен.");
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("importdonut")) {
            if (!sender.hasPermission("auction.admin")) { msg(sender, "&cНет прав."); return true; }
            String mode = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "check";
            msg(sender, "&fИмпорт (" + mode + ")...");
            async(() -> {
                try {
                    Importer im = new Importer(this, storage);
                    if (mode.equals("run")) im.run(line -> { getLogger().info("IMPORT " + line); });
                    else im.check(line -> getLogger().info("IMPORT " + line));
                } catch (Exception e) {
                    getLogger().log(Level.SEVERE, "import", e);
                }
                reloadCache(null);
            });
            return true;
        }
        if (!(sender instanceof Player p)) { msg(sender, "Только для игроков."); return true; }
        if (args.length == 0) { openMain(p, 0); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "sell", "продать" -> {
                if (args.length < 2) { msg(p, "&fИспользование: &#00d2f9/ah sell <цена>"); return true; }
                sell(p, args[1]);
            }
            case "my", "mine", "collect", "мои" -> openMine(p);
            default -> {
                try { openMain(p, Math.max(0, Integer.parseInt(args[0]) - 1)); }
                catch (NumberFormatException e) { msg(p, "&fКоманды: &#00d2f9/ah&f, &#00d2f9/ah sell <цена>&f, &#00d2f9/ah my"); }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> l = new ArrayList<>(List.of("sell", "my"));
            if (sender.hasPermission("auction.admin")) l.add("reload");
            l.removeIf(s -> !s.startsWith(args[0].toLowerCase(Locale.ROOT)));
            return l;
        }
        return Collections.emptyList();
    }

    // ------------------------------------------------------------ events
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (!(h instanceof Menus.Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        try { m.click(e); } catch (Exception ex) { getLogger().log(Level.WARNING, "menu click", ex); }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menus.Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Menus.Menu m) m.closed();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        Bukkit.getScheduler().runTaskLaterAsynchronously(this, () -> {
            try {
                int n = storage.countReturnable(u);
                if (n > 0) sync(() -> { if (p.isOnline()) msg(p, "&fУ вас &#00d2f9" + n + " &fнепроданных товаров. Заберите их: &#00d2f9/ah my"); });
            } catch (Exception ignored) {}
        }, 80L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        prefs.remove(e.getPlayer().getUniqueId());
    }
}

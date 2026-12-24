package lite.auction;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public final class Menus {
    private Menus() {}

    public abstract static class Menu implements InventoryHolder {
        protected Inventory inv;
        protected final Player player;
        protected final LiteAuction pl;
        Menu(LiteAuction pl, Player player) { this.pl = pl; this.player = player; }
        @Override public Inventory getInventory() { return inv; }
        public abstract void click(InventoryClickEvent e);
        public void closed() {}
    }

    // ---------------------------------------------------------------- helpers
    static ItemStack head(String base64, String name, List<String> lore) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta m = (SkullMeta) it.getItemMeta();
        try {
            PlayerProfile pr = Bukkit.createProfile(UUID.nameUUIDFromBytes(base64.getBytes()), "h");
            pr.setProperty(new ProfileProperty("textures", base64));
            m.setPlayerProfile(pr);
        } catch (Throwable ignored) {}
        if (name != null) m.setDisplayName(Util.c(name));
        if (lore != null) m.setLore(Util.c(lore));
        m.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        it.setItemMeta(m);
        return it;
    }

    /** Listing item with the auction lines appended. */
    static ItemStack lotItem(Listing l, int count, boolean own, boolean buyLines) {
        ItemStack it = l.item.clone();
        it.setAmount(Math.max(1, Math.min(count, 99)));
        ItemMeta m = it.getItemMeta();
        if (m == null) return it;
        List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
        double cost = count >= l.amount ? l.price : Math.round(l.unitPrice() * count * 100) / 100.0;
        lore.add("");
        lore.add(Util.c("&8▍ &fПродавец: &6" + l.sellerName));
        lore.add(Util.c("&8▍ &fЦена: &e" + Util.money(cost) + " монет"));
        lore.add(Util.c("&8▍ &fЦена за 1 шт.: &e" + Util.money(l.unitPrice()) + "⛃"));
        if ("ACTIVE".equals(l.status)) {
            lore.add(Util.c("&8▍ &fДо снятия с продажи:"));
            lore.add(Util.c("&a[" + Util.timeLeft(l.expires - System.currentTimeMillis()) + "]"));
        }
        if (buyLines) {
            lore.add("");
            if (own) {
                lore.add(Util.c("&#FF5E62Это ваш товар"));
            } else {
                lore.add(Util.c("&fЛКМ &7- &fКупить полностью"));
                if (l.amount > 1) lore.add(Util.c("&fШифт + ЛКМ &7- &fКупить часть"));
            }
        }
        m.setLore(lore);
        it.setItemMeta(m);
        return it;
    }

    // ---------------------------------------------------------------- main menu
    public static final String[] SORT_NAMES = {"Сначала новые", "Сначала старые", "Сначала дорогие", "Сначала дешёвые",
            "Сначала дорогие за 1 шт.", "Сначала дешёвые за 1 шт."};

    public static final class Main extends Menu {
        int page;
        final ItemStack[] content = new ItemStack[45];
        final Listing[] lots = new Listing[45];
        boolean animating;
        BukkitTask anim;
        int pages = 1;

        Main(LiteAuction pl, Player player, int page) {
            super(pl, player);
            this.page = page;
            this.inv = Bukkit.createInventory(this, 54, Util.c(pl.title("main", "&#01D2F8А&#01D9E9у&#01E0DBк&#01E6CCц&#01EDBDи&#01F4AEо&#01F8A4н")));
        }

        int[] prefs() { return pl.prefs(player.getUniqueId()); }

        List<Listing> view() {
            int[] pr = prefs();
            String cat = Util.CATEGORY_IDS[pr[1]];
            List<Listing> l = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (Listing x : pl.cache()) {
                if (x.expired(now) || x.amount <= 0) continue;
                if (!cat.equals("all") && !cat.equals(x.category)) continue;
                l.add(x);
            }
            Comparator<Listing> cmp = switch (pr[0]) {
                case 1 -> Comparator.comparingLong(x -> x.created);
                case 2 -> Comparator.comparingDouble((Listing x) -> x.price).reversed();
                case 3 -> Comparator.comparingDouble(x -> x.price);
                case 4 -> Comparator.comparingDouble(Listing::unitPrice).reversed();
                case 5 -> Comparator.comparingDouble(Listing::unitPrice);
                default -> Comparator.comparingLong((Listing x) -> x.created).reversed();
            };
            l.sort(cmp.thenComparingLong(x -> x.id));
            return l;
        }

        void open(boolean animate) {
            List<Listing> v = view();
            pages = Math.max(1, (v.size() + 44) / 45);
            if (page >= pages) page = pages - 1;
            if (page < 0) page = 0;
            Arrays.fill(content, null);
            Arrays.fill(lots, null);
            for (int i = 0; i < 45; i++) {
                int idx = page * 45 + i;
                if (idx >= v.size()) break;
                Listing l = v.get(idx);
                lots[i] = l;
                content[i] = lotItem(l, l.amount, l.seller.equals(player.getUniqueId()), true);
            }
            drawBottom();
            if (player.getOpenInventory().getTopInventory().getHolder() != this) player.openInventory(inv);
            if (anim != null) anim.cancel();
            if (!animate) {
                for (int i = 0; i < 45; i++) inv.setItem(i, content[i]);
                animating = false;
                return;
            }
            for (int i = 0; i < 45; i++) inv.setItem(i, null);
            animating = true;
            final ItemStack wave = Util.pane(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
            final float[] pitch = {0.5f, 0.53f, 0.56f, 0.6f, 0.63f, 0.67f, 0.75f, 0.8f, 0.84f, 0.9f, 1.0f, 1.06f, 1.12f, 1.19f};
            anim = new org.bukkit.scheduler.BukkitRunnable() {
                int step = 0;
                @Override public void run() {
                    if (player.getOpenInventory().getTopInventory().getHolder() != Main.this) { cancel(); animating = false; return; }
                    for (int i = 0; i < 45; i++) {
                        int d = i / 9 + i % 9;
                        if (d == step) inv.setItem(i, wave);
                        else if (d == step - 1) inv.setItem(i, content[i]);
                    }
                    if (step <= 12) player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.3f, pitch[Math.min(step, pitch.length - 1)]);
                    step++;
                    if (step > 13) { animating = false; cancel(); }
                }
            }.runTaskTimer(pl, 0L, 1L);
        }

        void drawBottom() {
            ItemStack filler = Util.pane(Material.GRAY_STAINED_GLASS_PANE);
            for (int i = 45; i < 54; i++) inv.setItem(i, filler);
            if (page > 0) inv.setItem(45, head(pl.headBack(), "&e[«] Предыдущая страница", null));
            if (page < pages - 1) inv.setItem(53, head(pl.headNext(), "&eСледующая страница [»]", null));
            inv.setItem(47, Util.item(Material.ENDER_CHEST, "&eМои товары", List.of("",
                    "&fВыставить предмет на продажу:", "&a/ah sell <цена>", "", "&6➥ &fНажмите, чтобы открыть")));
            int[] pr = prefs();
            List<String> sl = new ArrayList<>();
            sl.add("");
            for (int i = 0; i < SORT_NAMES.length; i++) sl.add((i == pr[0] ? "&a- " : "&7- ") + SORT_NAMES[i]);
            sl.add("");
            sl.add("&fСледующая сортировка - &aЛКМ");
            sl.add("&fПредыдущая сортировка - &cПКМ");
            inv.setItem(48, Util.item(Material.JIGSAW, "&eСортировка", sl));
            inv.setItem(49, Util.item(Material.SUNFLOWER, "&e[⟳] Обновить", null));
            List<String> cl = new ArrayList<>();
            cl.add("");
            for (int i = 0; i < Util.CATEGORY_NAMES.length; i++) cl.add((i == pr[1] ? "&a- " : "&7- ") + Util.CATEGORY_NAMES[i]);
            cl.add("");
            cl.add("&6➥ &fНажмите, чтобы изменить");
            cl.add("&7ЛКМ - дальше, ПКМ - назад");
            inv.setItem(50, Util.item(Material.CHEST, "&e" + Util.CATEGORY_NAMES[pr[1]], cl));
            ItemStack info = Util.item(Material.PAPER, "&eСтраница " + (page + 1) + " из " + pages,
                    List.of("", "&fТоваров на аукционе: &e" + view().size()));
            inv.setItem(51, info);
        }

        @Override public void click(InventoryClickEvent e) {
            int s = e.getRawSlot();
            if (s < 0 || s >= 54) return;
            ClickType ct = e.getClick();
            if (s < 45) {
                if (animating) return;
                Listing l = lots[s];
                if (l == null) return;
                if (l.seller.equals(player.getUniqueId())) {
                    pl.msg(player, "&fЭто ваш товар. Снять его можно в &eМоих товарах&f.");
                    pl.sound(player, "error");
                    return;
                }
                if (ct == ClickType.SHIFT_LEFT && l.amount > 1) { pl.sound(player, "click"); new Quantity(pl, player, l, 1, this).open(); }
                else if (ct == ClickType.LEFT || ct == ClickType.SHIFT_LEFT) { pl.sound(player, "click"); new Confirm(pl, player, l, l.amount, this).open(); }
                return;
            }
            int[] pr = prefs();
            switch (s) {
                case 45 -> { if (page > 0) { page--; pl.sound(player, "click"); open(true); } }
                case 53 -> { if (page < pages - 1) { page++; pl.sound(player, "click"); open(true); } }
                case 47 -> { pl.sound(player, "click"); pl.openMine(player); }
                case 48 -> {
                    pr[0] = (pr[0] + (ct.isRightClick() ? SORT_NAMES.length - 1 : 1)) % SORT_NAMES.length;
                    pl.sound(player, "click"); page = 0; open(true);
                }
                case 49 -> { pl.sound(player, "click"); pl.refresh(() -> { if (player.isOnline()) open(true); }); }
                case 50 -> {
                    pr[1] = (pr[1] + (ct.isRightClick() ? Util.CATEGORY_IDS.length - 1 : 1)) % Util.CATEGORY_IDS.length;
                    pl.sound(player, "click"); page = 0; open(true);
                }
                default -> {}
            }
        }

        @Override public void closed() { if (anim != null) anim.cancel(); animating = false; }
    }

    // ---------------------------------------------------------------- quantity
    public static final class Quantity extends Menu {
        final Listing l; int n; final Main back;
        Quantity(LiteAuction pl, Player p, Listing l, int n, Main back) {
            super(pl, p); this.l = l; this.n = n; this.back = back;
            this.inv = Bukkit.createInventory(this, 27, Util.c("Выберите количество"));
        }
        void open() { draw(); player.openInventory(inv); }
        void draw() {
            inv.clear();
            int[] d = {-10, -5, -1};
            for (int i = 0; i < 3; i++) {
                ItemStack r = Util.item(Material.RED_STAINED_GLASS_PANE, "&c" + d[i], List.of("", "&fКликните, чтобы изменить количество"));
                r.setAmount(-d[i]); inv.setItem(10 + i, r);
                ItemStack g = Util.item(Material.LIME_STAINED_GLASS_PANE, "&a+" + (-d[2 - i]), List.of("", "&fКликните, чтобы изменить количество"));
                g.setAmount(-d[2 - i]); inv.setItem(14 + i, g);
            }
            ItemStack show = lotItem(l, n, false, false);
            ItemMeta m = show.getItemMeta();
            List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
            lore.add("");
            lore.add(Util.c("&fВыбрано: &e" + n + " &fиз &e" + l.amount));
            lore.add(Util.c("&6➥ &fНажмите, чтобы продолжить"));
            m.setLore(lore); show.setItemMeta(m);
            show.setAmount(Math.min(n, show.getMaxStackSize()));
            inv.setItem(13, show);
            inv.setItem(22, Util.item(Material.BARRIER, "&cОтмена", List.of("", "&fНажмите, чтобы отказаться от покупки")));
        }
        @Override public void click(InventoryClickEvent e) {
            int s = e.getRawSlot();
            int[] delta = {0,0,0,0,0,0,0,0,0,0,-10,-5,-1,0,1,5,10};
            if (s >= 10 && s <= 16 && s != 13) {
                int nn = Math.max(1, Math.min(l.amount, n + delta[s]));
                if (nn != n) { n = nn; pl.sound(player, "click"); draw(); }
            } else if (s == 13) { pl.sound(player, "click"); new Confirm(pl, player, l, n, back).open(); }
            else if (s == 22) { pl.sound(player, "click"); back.open(false); }
        }
    }

    // ---------------------------------------------------------------- confirm
    public static final class Confirm extends Menu {
        final Listing l; final int n; final Main back; boolean busy;
        Confirm(LiteAuction pl, Player p, Listing l, int n, Main back) {
            super(pl, p); this.l = l; this.n = n; this.back = back;
            this.inv = Bukkit.createInventory(this, 27, Util.c("Подтвердите покупку"));
        }
        void open() {
            inv.setItem(11, Util.item(Material.LIME_STAINED_GLASS_PANE, "&aКупить", List.of("", "&fНажмите, чтобы подтвердить покупку")));
            ItemStack show = lotItem(l, n, false, false);
            show.setAmount(Math.min(n, show.getMaxStackSize()));
            inv.setItem(13, show);
            inv.setItem(15, Util.item(Material.RED_STAINED_GLASS_PANE, "&cОтмена", List.of("", "&fНажмите, чтобы отказаться от покупки")));
            player.openInventory(inv);
        }
        @Override public void click(InventoryClickEvent e) {
            int s = e.getRawSlot();
            if (s == 11 && !busy) { busy = true; pl.buy(player, l, n, back); }
            else if (s == 15) { pl.sound(player, "click"); back.open(false); }
        }
    }

    // ---------------------------------------------------------------- my items
    public static final class Mine extends Menu {
        final List<Listing> own; int page; final Listing[] lots = new Listing[45]; boolean busy;
        Mine(LiteAuction pl, Player p, List<Listing> own) {
            super(pl, p); this.own = own;
            this.inv = Bukkit.createInventory(this, 54, Util.c("Мои товары"));
        }
        void open() {
            inv.clear();
            Arrays.fill(lots, null);
            int pages = Math.max(1, (own.size() + 44) / 45);
            if (page >= pages) page = pages - 1;
            long now = System.currentTimeMillis();
            for (int i = 0; i < 45; i++) {
                int idx = page * 45 + i;
                if (idx >= own.size()) break;
                Listing l = own.get(idx);
                lots[i] = l;
                boolean active = "ACTIVE".equals(l.status) && l.expires > now;
                ItemStack it = lotItem(l, l.amount, true, false);
                ItemMeta m = it.getItemMeta();
                List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
                lore.add("");
                if (active) lore.add(Util.c("&6➥ &fНажмите, чтобы &cснять с продажи"));
                else { lore.add(Util.c("&7Срок продажи истёк")); lore.add(Util.c("&6➥ &fНажмите, чтобы &aзабрать")); }
                m.setLore(lore); it.setItemMeta(m);
                inv.setItem(i, it);
            }
            ItemStack filler = Util.pane(Material.GRAY_STAINED_GLASS_PANE);
            for (int i = 45; i < 54; i++) inv.setItem(i, filler);
            if (page > 0) inv.setItem(45, head(pl.headBack(), "&e[«] Предыдущая страница", null));
            if (page < pages - 1) inv.setItem(53, head(pl.headNext(), "&eСледующая страница [»]", null));
            inv.setItem(49, head(pl.headBack(), "&eНазад", List.of("", "&6➥ &fВернуться на аукцион")));
            inv.setItem(47, Util.item(Material.BOOK, "&eКак продать", List.of("",
                    "&fВозьмите предмет в руку и введите:", "&a/ah sell <цена>", "",
                    "&fЛотов на продаже: &e" + own.stream().filter(x -> "ACTIVE".equals(x.status)).count() + "&7/&e" + pl.limitText(player))));
            if (player.getOpenInventory().getTopInventory().getHolder() != this) player.openInventory(inv);
        }
        @Override public void click(InventoryClickEvent e) {
            int s = e.getRawSlot();
            if (s < 0 || s >= 54) return;
            if (s < 45) {
                Listing l = lots[s];
                if (l == null || busy) return;
                busy = true;
                pl.takeBack(player, l, this);
                return;
            }
            if (s == 45 && page > 0) { page--; pl.sound(player, "click"); open(); }
            else if (s == 53) { page++; pl.sound(player, "click"); open(); }
            else if (s == 49) { pl.sound(player, "click"); pl.openMain(player, 0); }
        }
    }
}

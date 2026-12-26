package gold.block;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GoldBlock extends JavaPlugin implements Listener {
    private static final String REGION = "goldblock_event";

    enum Stage { IDLE, SEARCHING, ACTIVE, LOOT }

    private Economy eco;
    private WG wg;
    private File dataFile;
    private YamlConfiguration data;
    private File lootFile;
    private YamlConfiguration loot;

    private Stage stage = Stage.IDLE;
    private Location center;          // the gold block, later the gilded blackstone
    private long endsAt;              // ACTIVE: explosion time; LOOT: blackstone vanishes
    private long nextAt;
    private boolean warned60;
    private boolean booming;          // our explosion is running (skip protection / vanilla damage)
    private BossBar bar;
    private String holderName = "";
    private boolean lootTaken;
    private boolean blackstonePlaced;
    private final Map<UUID, HoldMenu> holding = new HashMap<>();
    private UUID hurting;
    private int[] hurtArmor;
    private Material[] hurtTypes;

    private static int dur(ItemStack it) {
        if (it == null || !(it.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable d)) return -1;
        return d.getDamage();
    }

    private static void setDur(ItemStack it, int v) {
        if (v < 0 || it == null || !(it.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable d)) return;
        d.setDamage(v);
        it.setItemMeta(d);
    }

    private static Material[] types(ItemStack[] a) {
        Material[] t = new Material[a.length];
        for (int i = 0; i < a.length; i++) t[i] = a[i] == null ? Material.AIR : a[i].getType();
        return t;
    }

    /** Our blast never takes durability: armor and shield stay as they were. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemDamage(org.bukkit.event.player.PlayerItemDamageEvent e) {
        if (hurting != null && hurting.equals(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    /** If our blast kills someone, their armor drops undamaged. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent e) {
        if (hurting == null || !hurting.equals(e.getEntity().getUniqueId()) || hurtArmor == null) return;
        boolean[] used = new boolean[hurtTypes.length];
        for (ItemStack it : e.getDrops()) {
            for (int i = 0; i < hurtTypes.length; i++) {
                if (!used[i] && it != null && it.getType() == hurtTypes[i] && hurtArmor[i] >= 0) { setDur(it, hurtArmor[i]); used[i] = true; break; }
            }
        }
    }

    // ------------------------------------------------------------ lifecycle
    @Override
    public void onEnable() {
        saveDefaultConfig();
        wg = new WG(getClassLoader());
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) eco = rsp.getProvider();
        if (eco == null) getLogger().warning("Vault economy not found: coins will not be paid!");
        if (!wg.present()) getLogger().warning("WorldGuard not found: only built-in protection is used.");
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        lootFile = new File(getDataFolder(), "loot.yml");
        loot = YamlConfiguration.loadConfiguration(lootFile);
        cleanupLeftovers();
        nextAt = data.getLong("next-at", 0);
        if (nextAt <= 0) { nextAt = System.currentTimeMillis() + intervalMs(); saveData(); }
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::effects, 5L, 5L);
        getLogger().info("Economy: " + (eco == null ? "none" : eco.getName()) + ", WorldGuard: " + wg.present()
                + ", next event in " + fmt((nextAt - System.currentTimeMillis()) / 1000));
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof HoldMenu || h instanceof LootMenu) p.closeInventory();
        }
        if (bar != null) bar.removeAll();
        if ((stage == Stage.ACTIVE || stage == Stage.LOOT) && center != null && !lootTaken) {
            // keep the event: it continues after a reload or restart
            data.set("active.stage", stage.name());
            data.set("active.ends", endsAt);
            data.set("active.placed", blackstonePlaced);
            data.set("active.warned", warned60);
            saveData();
            return;
        }
        endEverything(true);
    }

    /** If the server stopped mid-event, put the world back. */
    private void cleanupLeftovers() {
        String w = data.getString("active.world");
        if (w == null) return;
        World world = Bukkit.getWorld(w);
        String st = data.getString("active.stage", "");
        long ends = data.getLong("active.ends", 0);
        if (world != null && ends > System.currentTimeMillis() && (st.equals("ACTIVE") || st.equals("LOOT"))) {
            center = new Location(world, data.getInt("active.x"), data.getInt("active.y"), data.getInt("active.z"));
            stage = Stage.valueOf(st);
            endsAt = ends;
            blackstonePlaced = data.getBoolean("active.placed");
            warned60 = data.getBoolean("active.warned");
            if (stage == Stage.ACTIVE) {
                center.getBlock().setType(Material.GOLD_BLOCK, false);
                bar = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SEGMENTED_20);
                for (Player p : Bukkit.getOnlinePlayers()) bar.addPlayer(p);
            } else if (blackstonePlaced) {
                center.getBlock().setType(Material.GILDED_BLACKSTONE, false);
            } else {
                Bukkit.getScheduler().runTaskLater(this, this::placeBlackstone, 20L);
            }
            getLogger().info("Resumed event " + st + " at " + xyz());
            return;
        }
        if (world != null) {
            wg.remove(world, REGION);
            Block b = world.getBlockAt(data.getInt("active.x"), data.getInt("active.y"), data.getInt("active.z"));
            if (b.getType() == Material.GOLD_BLOCK || b.getType() == Material.GILDED_BLACKSTONE) b.setType(Material.AIR);
        }
        data.set("active", null);
        saveData();
    }

    private void saveData() {
        data.set("next-at", nextAt);
        try { data.save(dataFile); } catch (Exception e) { getLogger().warning("save data: " + e.getMessage()); }
    }

    private long intervalMs() { return (long) (getConfig().getDouble("interval-hours", 3) * 3_600_000L); }

    // ------------------------------------------------------------ text
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    static String c(String s) {
        if (s == null) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            StringBuilder r = new StringBuilder("§x");
            for (char ch : m.group(1).toCharArray()) r.append('§').append(ch);
            m.appendReplacement(sb, Matcher.quoteReplacement(r.toString()));
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }

    private String msgRaw(String key, String def) { return getConfig().getString("messages." + key, def); }

    private String msg(String key, String def, String... kv) {
        String s = msgRaw(key, def);
        for (int i = 0; i + 1 < kv.length; i += 2) s = s.replace(kv[i], kv[i + 1]);
        return c(getConfig().getString("messages.prefix", "&#FFD700Золотой блок &8» &f") + s);
    }

    static String fmt(long sec) {
        if (sec < 0) sec = 0;
        return String.format("%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60);
    }

    static String mmss(long sec) {
        if (sec < 0) sec = 0;
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    static String money(double v) {
        String s = String.format(Locale.US, "%,.0f", v);
        return s.replace(',', ' ');
    }

    private String xyz() { return center == null ? "?" : center.getBlockX() + " " + center.getBlockY() + " " + center.getBlockZ(); }

    // ------------------------------------------------------------ start
    void start(CommandSender by) {
        if (stage != Stage.IDLE) { if (by != null) by.sendMessage(msg("already", "&cИвент уже идёт.")); return; }
        World w = Bukkit.getWorld(getConfig().getString("world", "world"));
        if (w == null) { getLogger().warning("World not found: " + getConfig().getString("world")); return; }
        stage = Stage.SEARCHING;
        nextAt = System.currentTimeMillis() + intervalMs();
        saveData();
        if (by != null) by.sendMessage(msg("searching", "&7Ищу место для Золотого блока..."));
        search(w, 0, by);
    }

    private void search(World w, int attempt, CommandSender by) {
        int max = getConfig().getInt("search-attempts", 60);
        if (attempt >= max) {
            stage = Stage.IDLE;
            getLogger().warning("No place found for the gold block after " + max + " attempts");
            if (by != null) by.sendMessage(msg("no-place", "&cНе нашёл подходящее место, попробуй ещё раз."));
            return;
        }
        int min = getConfig().getInt("coords.min", 500), mx = getConfig().getInt("coords.max", 1500);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int x = r.nextInt(min, mx + 1) * (r.nextBoolean() ? 1 : -1);
        int z = r.nextInt(min, mx + 1) * (r.nextBoolean() ? 1 : -1);
        w.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Location found = check(w, x, z);
            if (found == null) { search(w, attempt + 1, by); return; }
            begin(found);
        });
    }

    /** Surface spot: open sky, solid dry ground, no regions around. */
    private Location check(World w, int x, int z) {
        Block top = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Material t = top.getType();
        if (!t.isSolid() || top.isLiquid() || t == Material.ICE || t == Material.PACKED_ICE || t == Material.BLUE_ICE
                || t == Material.MAGMA_BLOCK || t == Material.CACTUS || t == Material.POWDER_SNOW || t.name().endsWith("_LEAVES"))
            return null;
        Block above = top.getRelative(0, 1, 0);
        if (!above.getType().isAir() && !above.isReplaceable()) return null;
        if (w.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE) > above.getY()) return null; // must see the sky
        if (above.getY() < w.getSeaLevel() - 2) return null;
        int rad = getConfig().getInt("region.radius", 15);
        try {
            if (wg.overlaps(w, x - rad - 5, w.getMinHeight(), z - rad - 5, x + rad + 5, w.getMaxHeight() - 1, z + rad + 5)) return null;
        } catch (Exception e) {
            getLogger().warning("WorldGuard check: " + e);
        }
        return above.getLocation();
    }

    private void begin(Location loc) {
        center = loc;
        World w = loc.getWorld();
        Block b = loc.getBlock();
        b.setType(Material.GOLD_BLOCK, false);
        int rad = getConfig().getInt("region.radius", 15);
        int up = getConfig().getInt("region.up", 300), down = getConfig().getInt("region.down", 300);
        int y1 = Math.max(w.getMinHeight(), loc.getBlockY() - down), y2 = Math.min(w.getMaxHeight() - 1, loc.getBlockY() + up);
        try {
            wg.remove(w, REGION);
            wg.create(w, REGION, loc.getBlockX() - rad, y1, loc.getBlockZ() - rad, loc.getBlockX() + rad, y2, loc.getBlockZ() + rad);
        } catch (Exception e) {
            getLogger().warning("WorldGuard region: " + e);
        }
        stage = Stage.ACTIVE;
        endsAt = System.currentTimeMillis() + getConfig().getLong("duration-minutes", 20) * 60_000L;
        warned60 = false;
        holderName = "";
        lootTaken = false;
        blackstonePlaced = false;
        data.set("active.world", w.getName());
        data.set("active.x", loc.getBlockX());
        data.set("active.y", loc.getBlockY());
        data.set("active.z", loc.getBlockZ());
        saveData();
        if (bar != null) bar.removeAll();
        bar = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SEGMENTED_20);
        for (Player p : Bukkit.getOnlinePlayers()) bar.addPlayer(p);
        Bukkit.broadcastMessage(msg("start", "&fНа координатах &#FFD700%xyz% &fпоявился &#FFD700Золотой блок&f! Стой к нему ближе всех и получай монеты каждую секунду.",
                "%xyz%", xyz(), "%min%", String.valueOf(getConfig().getLong("duration-minutes", 20))));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.4f);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.5f, 1.2f);
        }
        w.strikeLightningEffect(loc.clone().add(0.5, 0, 0.5));
        getLogger().info("Gold block at " + w.getName() + " " + xyz());
    }

    // ------------------------------------------------------------ every second
    private void tick() {
        long now = System.currentTimeMillis();
        if (stage == Stage.IDLE) {
            if (now >= nextAt) start(null);
            return;
        }
        if (stage == Stage.ACTIVE) activeTick(now);
        else if (stage == Stage.LOOT) lootTick(now);
    }

    private void activeTick(long now) {
        if (center == null) return;
        if (center.getBlock().getType() != Material.GOLD_BLOCK) center.getBlock().setType(Material.GOLD_BLOCK, false);
        long left = (endsAt - now + 999) / 1000;
        Player best = nearest();
        int online = Bukkit.getOnlinePlayers().size();
        double coins = Math.max(getConfig().getDouble("coins.min-per-second", 0), online * getConfig().getDouble("coins.per-online-player", 100));
        if (best != null && eco != null && coins > 0) {
            eco.depositPlayer(best, coins);
            best.sendActionBar(c(msgRaw("actionbar", "&#FFD700+%coins% монет &7— ты ближе всех к Золотому блоку").replace("%coins%", money(coins))));
            best.playSound(best.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.25f, 1.8f);
        }
        holderName = best == null ? "" : best.getName();
        if (bar != null) {
            long total = getConfig().getLong("duration-minutes", 20) * 60L;
            bar.setProgress(Math.max(0, Math.min(1, left / (double) total)));
            bar.setColor(left <= 60 ? BarColor.RED : BarColor.YELLOW);
            bar.setTitle(c(msgRaw("bossbar", "&#FFD700Золотой блок &f%xyz% &8| &f%holder%")
                    .replace("%xyz%", center.getBlockX() + " " + center.getBlockZ()).replace("%time%", mmss(left))
                    .replace("%holder%", best == null ? "&7никого рядом" : "&#00d2f9" + best.getName() + " &7(+" + money(coins) + "/сек)")));
        }
        if (left == 60 && !warned60) {
            warned60 = true;
            Bukkit.broadcastMessage(msg("one-minute", "&fЗолотой блок взорвётся через &c1 минуту&f! Это довольно взрывная штучка) &7%xyz%", "%xyz%", xyz()));
            for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 0.6f);
        }
        if (left <= 10 && left > 0) {
            String s = msg("countdown", "&fЗолотой блок взорвётся через &c%sec% сек&f!", "%sec%", String.valueOf(left));
            for (Player p : near(150)) {
                p.sendMessage(s);
                p.playSound(center, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 2f, 0.5f + (10 - left) * 0.08f);
                if (left <= 3) p.playSound(center, Sound.ENTITY_TNT_PRIMED, 2f, 0.6f);
            }
        }
        if (now >= endsAt) explode();
    }

    private Player nearest() {
        int rad = getConfig().getInt("payout.radius", 15), vert = getConfig().getInt("payout.vertical", 15);
        Location c0 = center.clone().add(0.5, 0.5, 0.5);
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (Player p : center.getWorld().getPlayers()) {
            if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
            if (p.hasMetadata("vanished") && p.getMetadata("vanished").stream().anyMatch(m -> m.asBoolean())) continue;
            Location l = p.getLocation();
            if (Math.abs(l.getX() - c0.getX()) > rad + 0.5 || Math.abs(l.getZ() - c0.getZ()) > rad + 0.5 || Math.abs(l.getY() - c0.getY()) > vert + 0.5) continue;
            double d = l.distanceSquared(c0);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private List<Player> near(double r) {
        List<Player> out = new ArrayList<>();
        if (center == null) return out;
        for (Player p : center.getWorld().getPlayers()) if (p.getLocation().distanceSquared(center) <= r * r) out.add(p);
        return out;
    }

    /** Glow and sparks so the block can be seen from afar. */
    private void effects() {
        if (center == null) return;
        World w = center.getWorld();
        Location c0 = center.clone().add(0.5, 0.5, 0.5);
        if (stage == Stage.ACTIVE) {
            long left = (endsAt - System.currentTimeMillis()) / 1000;
            w.spawnParticle(Particle.WAX_ON, c0, 6, 0.4, 0.4, 0.4, 0.5);
            w.spawnParticle(Particle.END_ROD, c0.clone().add(0, 1 + ThreadLocalRandom.current().nextDouble(6), 0), 2, 0.05, 0.4, 0.05, 0.01);
            if (left <= 10) {
                w.spawnParticle(Particle.FLAME, c0, 25, 0.6, 0.6, 0.6, 0.05);
                w.spawnParticle(Particle.LARGE_SMOKE, c0, 10, 0.5, 0.5, 0.5, 0.03);
                w.spawnParticle(Particle.ELECTRIC_SPARK, c0, 15, 0.7, 0.7, 0.7, 0.2);
            } else if (left <= 60) {
                w.spawnParticle(Particle.SMOKE, c0, 6, 0.4, 0.4, 0.4, 0.02);
            }
        } else if (stage == Stage.LOOT && !lootTaken) {
            w.spawnParticle(Particle.WAX_ON, c0, 4, 0.4, 0.4, 0.4, 0.3);
            w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, c0.clone().add(0, 0.6, 0), 1, 0.1, 0.1, 0.1, 0.01);
        }
    }

    // ------------------------------------------------------------ explosion
    private void explode() {
        World w = center.getWorld();
        Location c0 = center.clone().add(0.5, 0.5, 0.5);
        stage = Stage.LOOT; // stops payouts; blackstone appears a bit later
        wg.remove(w, REGION);
        if (bar != null) { bar.removeAll(); bar = null; }
        center.getBlock().setType(Material.AIR, false);
        boolean breakBlocks = getConfig().getBoolean("explosion.break-blocks", true);
        float power = (float) getConfig().getDouble("explosion.power", 9);

        // debris: sample blocks around before they are destroyed
        List<org.bukkit.block.data.BlockData> debris = new ArrayList<>();
        if (breakBlocks) {
            for (int i = 0; i < 400 && debris.size() < getConfig().getInt("explosion.debris", 45); i++) {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                Block b = center.getBlock().getRelative(r.nextInt(-4, 5), r.nextInt(-4, 2), r.nextInt(-4, 5));
                if (b.getType().isSolid() && b.getType().getHardness() >= 0 && b.getType().getHardness() < 50 && !(b.getState() instanceof InventoryHolder))
                    debris.add(b.getBlockData());
            }
        }

        // sound and light for the whole area
        for (Player p : w.getPlayers()) {
            double d = p.getLocation().distance(c0);
            if (d <= 48) {
                p.playSound(c0, Sound.ENTITY_GENERIC_EXPLODE, 6f, 0.5f);
                p.playSound(c0, Sound.ENTITY_WARDEN_SONIC_BOOM, 4f, 0.6f);
                p.playSound(c0, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 4f, 0.5f);
            } else if (d <= 600) {
                float vol = (float) Math.max(0.15, 1.0 - d / 600.0);
                p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, vol, 0.45f);
                p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, vol * 0.7f, 0.4f);
            }
        }
        w.strikeLightningEffect(c0);

        booming = true;
        try {
            w.createExplosion(c0, power, false, breakBlocks);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            int extra = getConfig().getInt("explosion.extra-blasts", 4);
            for (int i = 0; i < extra; i++) {
                Location l = c0.clone().add(r.nextDouble(-4, 4), r.nextDouble(-2, 1), r.nextDouble(-4, 4));
                w.createExplosion(l, power * 0.55f, false, breakBlocks);
            }
        } finally {
            booming = false;
        }
        hurtPlayers(c0);

        w.spawnParticle(Particle.EXPLOSION_EMITTER, c0, 12, 3, 2, 3, 0);
        w.spawnParticle(Particle.FLAME, c0, 350, 4, 3, 4, 0.25);
        w.spawnParticle(Particle.LAVA, c0, 120, 3, 2, 3, 0);
        w.spawnParticle(Particle.LARGE_SMOKE, c0, 500, 5, 3, 5, 0.12);
        w.spawnParticle(Particle.WAX_ON, c0, 200, 4, 3, 4, 1.5);

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (org.bukkit.block.data.BlockData bd : debris) {
            Location l = c0.clone().add(rnd.nextDouble(-2, 2), rnd.nextDouble(0.5, 2), rnd.nextDouble(-2, 2));
            FallingBlock fb = w.spawnFallingBlock(l, bd);
            fb.setDropItem(false);
            fb.setHurtEntities(false);
            Vector v = l.toVector().subtract(c0.toVector()).setY(0);
            if (v.lengthSquared() < 0.01) v = new Vector(rnd.nextDouble(-1, 1), 0, rnd.nextDouble(-1, 1));
            v.normalize().multiply(rnd.nextDouble(0.4, 1.3)).setY(rnd.nextDouble(0.7, 1.6));
            fb.setVelocity(v);
        }

        // smoke column that slowly fades
        new org.bukkit.scheduler.BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (++t > 30) { cancel(); return; }
                double s = 1.0 - t / 30.0;
                w.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, c0.clone().add(0, 1, 0), (int) (25 * s) + 2, 2.5, 1, 2.5, 0.06);
                w.spawnParticle(Particle.LARGE_SMOKE, c0, (int) (40 * s) + 2, 4, 1.5, 4, 0.05);
                if (t % 4 == 0) w.spawnParticle(Particle.LAVA, c0, 6, 2.5, 0.5, 2.5, 0);
            }
        }.runTaskTimer(this, 2L, 4L);

        Bukkit.broadcastMessage(msg("exploded", "&fЗолотой блок &cвзорвался&f! На его месте появится &#FFD700Озолоченный чернит &f— нажми по нему ПКМ и продержись &#FFD70030 секунд&f, чтобы забрать награду. &7%xyz%", "%xyz%", xyz()));
        Bukkit.getScheduler().runTaskLater(this, this::placeBlackstone, 60L);
    }

    /** Full damage up to inner radius, flat until "full-radius", then fades to zero at "max-radius". */
    private void hurtPlayers(Location c0) {
        double inner = getConfig().getDouble("explosion.lethal-radius", 10);
        double full = getConfig().getDouble("explosion.full-radius", 15);
        double max = getConfig().getDouble("explosion.max-radius", 30);
        double lethal = getConfig().getDouble("explosion.lethal-damage", 2000);
        double edge = getConfig().getDouble("explosion.damage-at-full-radius", 150);
        DamageSource src = DamageSource.builder(DamageType.EXPLOSION).withDamageLocation(c0).build();
        for (Player p : c0.getWorld().getPlayers()) {
            if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
            double d = p.getLocation().add(0, 1, 0).distance(c0);
            if (d > max) continue;
            double dmg;
            if (d <= inner) dmg = lethal;
            else if (d <= full) dmg = lethal + (edge - lethal) * ((d - inner) / (full - inner));
            else { double f = 1 - (d - full) / (max - full); dmg = edge * f * f; }
            if (dmg > 0.5) {
                ItemStack[] armor = p.getInventory().getArmorContents();
                int[] before = new int[armor.length];
                for (int i = 0; i < armor.length; i++) before[i] = dur(armor[i]);
                int offBefore = dur(p.getInventory().getItemInOffHand());
                hurting = p.getUniqueId(); hurtArmor = before; hurtTypes = types(armor);
                try { p.damage(dmg, src); } finally { hurting = null; }
                if (!p.isDead()) {
                    ItemStack[] now = p.getInventory().getArmorContents();
                    for (int i = 0; i < now.length && i < before.length; i++) setDur(now[i], before[i]);
                    p.getInventory().setArmorContents(now);
                    ItemStack off = p.getInventory().getItemInOffHand();
                    if (offBefore >= 0 && off.getType() == Material.SHIELD) { setDur(off, offBefore); p.getInventory().setItemInOffHand(off); }
                }
            }
            Vector push = p.getLocation().toVector().subtract(c0.toVector());
            if (push.lengthSquared() < 0.01) push = new Vector(0, 1, 0);
            double k = Math.max(0, 1 - d / max) * getConfig().getDouble("explosion.knockback", 3.0);
            p.setVelocity(p.getVelocity().add(push.normalize().multiply(k).setY(Math.max(0.4, k * 0.45))));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        // our blast hurts players with its own falloff (see hurtPlayers), not the vanilla one
        if (booming && e.getEntity() instanceof Player
                && (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION))
            e.setCancelled(true);
    }

    private void placeBlackstone() {
        if (stage != Stage.LOOT || center == null) return;
        World w = center.getWorld();
        int x = center.getBlockX(), z = center.getBlockZ();
        Block b = center.getBlock();
        // sink to the bottom of the crater
        while (b.getY() > w.getMinHeight() + 1 && (b.getRelative(0, -1, 0).getType().isAir() || b.getRelative(0, -1, 0).isLiquid()))
            b = b.getRelative(0, -1, 0);
        if (!b.getType().isAir() && !b.isReplaceable()) b = w.getHighestBlockAt(x, z).getRelative(0, 1, 0);
        b.setType(Material.GILDED_BLACKSTONE, false);
        center = b.getLocation();
        data.set("active.y", center.getBlockY());
        saveData();
        endsAt = System.currentTimeMillis() + getConfig().getLong("loot.wait-minutes", 10) * 60_000L;
        blackstonePlaced = true;
        w.spawnParticle(Particle.WAX_ON, center.clone().add(0.5, 0.5, 0.5), 80, 0.6, 0.6, 0.6, 1);
        w.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 2f, 0.7f);
    }

    private void lootTick(long now) {
        if (!blackstonePlaced) return;
        if (center != null && !lootTaken && center.getBlock().getType().isAir()) center.getBlock().setType(Material.GILDED_BLACKSTONE, false);
        // hold progress
        for (Iterator<Map.Entry<UUID, HoldMenu>> it = holding.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, HoldMenu> en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            HoldMenu m = en.getValue();
            if (p == null || !p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != m || lootTaken
                    || p.getLocation().distanceSquared(center) > 8 * 8) {
                it.remove();
                if (p != null && p.getOpenInventory().getTopInventory().getHolder() == m) p.closeInventory();
                continue;
            }
            m.left--;
            m.render();
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.6f, 0.8f + (30 - m.left) * 0.04f);
            if (m.left <= 0) {
                it.remove();
                win(p);
            }
        }
        if (!lootTaken && now >= endsAt) {
            Bukkit.broadcastMessage(msg("loot-expired", "&7Озолоченный чернит рассыпался — награду никто не забрал."));
            endEverything(true);
        }
    }

    private void win(Player p) {
        lootTaken = true;
        for (UUID u : new ArrayList<>(holding.keySet())) {
            Player o = Bukkit.getPlayer(u);
            if (o != null && o.getOpenInventory().getTopInventory().getHolder() instanceof HoldMenu) {
                o.closeInventory();
                o.sendMessage(msg("too-late", "&cНаграду уже забрал &#00d2f9%player%&c.", "%player%", p.getName()));
            }
        }
        holding.clear();
        LootMenu lm = new LootMenu(rollLoot());
        p.openInventory(lm.inv);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        Bukkit.broadcastMessage(msg("won", "&#00d2f9%player% &fзабрал награду Золотого блока!", "%player%", p.getName()));
        getLogger().info(p.getName() + " took the gold block loot");
        center.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, center.clone().add(0.5, 1, 0.5), 120, 0.5, 1, 0.5, 0.5);
        endEverything(true);
    }

    /** Removes the block/region and schedules the next event. */
    private void endEverything(boolean save) {
        if (center != null) {
            Block b = center.getBlock();
            if (b.getType() == Material.GOLD_BLOCK || b.getType() == Material.GILDED_BLACKSTONE) b.setType(Material.AIR, false);
            wg.remove(center.getWorld(), REGION);
        }
        if (bar != null) { bar.removeAll(); bar = null; }
        stage = Stage.IDLE;
        center = null;
        holding.clear();
        data.set("active", null);
        if (save) saveData();
    }

    // ------------------------------------------------------------ loot
    private List<ItemStack> rollLoot() {
        List<ItemStack> out = new ArrayList<>();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<Object[]> pool = new ArrayList<>(); // item, chance, min, max
        for (Map<?, ?> m : getConfig().getMapList("loot.items")) {
            try {
                Material mat = Material.matchMaterial(String.valueOf(m.get("item")));
                if (mat == null) continue;
                int[] am = range(String.valueOf(m.containsKey("amount") ? m.get("amount") : "1"));
                pool.add(new Object[]{new ItemStack(mat), Double.parseDouble(String.valueOf(m.containsKey("chance") ? m.get("chance") : "100")), am[0], am[1]});
            } catch (Exception ignored) {}
        }
        ConfigurationSection cs = loot.getConfigurationSection("items");
        if (cs != null) for (String k : cs.getKeys(false)) {
            ItemStack it = cs.getItemStack(k + ".item");
            if (it == null) continue;
            int[] am = range(cs.getString(k + ".amount", String.valueOf(it.getAmount())));
            pool.add(new Object[]{it, cs.getDouble(k + ".chance", 100), am[0], am[1]});
        }
        for (Object[] e : pool) {
            if (r.nextDouble(100) < (double) e[1]) out.add(withAmount((ItemStack) e[0], (int) e[2], (int) e[3]));
        }
        if (out.isEmpty() && !pool.isEmpty()) {
            Object[] e = pool.get(r.nextInt(pool.size()));
            out.add(withAmount((ItemStack) e[0], (int) e[2], (int) e[3]));
        }
        return out;
    }

    private static ItemStack withAmount(ItemStack base, int min, int max) {
        ItemStack it = base.clone();
        it.setAmount(Math.max(1, min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1)));
        return it;
    }

    private static int[] range(String s) {
        s = s.trim();
        if (s.contains("-")) { String[] p = s.split("-"); return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())}; }
        int v = Integer.parseInt(s);
        return new int[]{v, v};
    }

    // ------------------------------------------------------------ menus
    final class HoldMenu implements InventoryHolder {
        final Inventory inv;
        int left;

        HoldMenu() {
            left = getConfig().getInt("loot.hold-seconds", 30);
            inv = Bukkit.createInventory(this, 9, c(msgRaw("hold-title", "&8Держись... &#FFD700%sec% сек").replace("%sec%", String.valueOf(left))));
            render();
        }

        void render() {
            // spread the remaining seconds over 9 slots as compass stacks, the last slots empty first
            int base = left / 9, extra = left % 9;
            for (int i = 0; i < 9; i++) {
                int n = base + (i < extra ? 1 : 0);
                if (n <= 0) { inv.setItem(i, null); continue; }
                ItemStack it = new ItemStack(Material.RECOVERY_COMPASS, n);
                ItemMeta m = it.getItemMeta();
                m.setDisplayName(c("&#FFD700Не закрывай окно!"));
                m.setLore(List.of(c("&7Осталось: &#FFD700" + left + " сек"), c("&7Закроешь — придётся начинать заново")));
                it.setItemMeta(m);
                inv.setItem(i, it);
            }
        }

        @Override public Inventory getInventory() { return inv; }
    }

    final class LootMenu implements InventoryHolder {
        final Inventory inv;

        LootMenu(List<ItemStack> items) {
            inv = Bukkit.createInventory(this, 27, c(msgRaw("loot-title", "&8Награда Золотого блока")));
            for (ItemStack it : items) inv.addItem(it);
        }

        @Override public Inventory getInventory() { return inv; }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null || center == null) return;
        if (!e.getClickedBlock().getLocation().equals(center)) return;
        e.setCancelled(true);
        if (stage == Stage.ACTIVE) { e.getPlayer().sendMessage(msg("not-yet", "&7Стой рядом — монеты капают каждую секунду. После взрыва здесь будет награда.")); return; }
        if (stage != Stage.LOOT || lootTaken || !blackstonePlaced || e.getClickedBlock().getType() != Material.GILDED_BLACKSTONE) return;
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (holding.containsKey(p.getUniqueId())) return;
        HoldMenu m = new HoldMenu();
        holding.put(p.getUniqueId(), m);
        p.openInventory(m.inv);
        p.playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.8f, 0.7f);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (h instanceof HoldMenu) e.setCancelled(true);
        else if (h instanceof LootMenu && e.getClickedInventory() != null && e.getClickedInventory() != e.getView().getTopInventory() && e.isShiftClick())
            e.setCancelled(true); // can take out, but not put in
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (h instanceof HoldMenu) e.setCancelled(true);
        else if (h instanceof LootMenu) {
            int top = e.getView().getTopInventory().getSize();
            for (int s : e.getRawSlots()) if (s < top) { e.setCancelled(true); return; }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (h instanceof HoldMenu) {
            if (holding.remove(e.getPlayer().getUniqueId()) != null && !lootTaken)
                e.getPlayer().sendMessage(msg("hold-reset", "&cТы закрыл окно — прогресс сброшен. Нажми по чернит ещё раз."));
        } else if (h instanceof LootMenu && e.getPlayer() instanceof Player p) {
            // whatever was left goes to the player
            for (ItemStack it : e.getInventory().getContents()) {
                if (it == null || it.getType().isAir()) continue;
                for (ItemStack rest : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), rest);
            }
            e.getInventory().clear();
        }
    }

    // ------------------------------------------------------------ protection
    private boolean inZone(Location l) {
        if (stage != Stage.ACTIVE || center == null || l.getWorld() != center.getWorld()) return false;
        int rad = getConfig().getInt("region.radius", 15);
        return Math.abs(l.getBlockX() - center.getBlockX()) <= rad && Math.abs(l.getBlockZ() - center.getBlockZ()) <= rad
                && l.getBlockY() >= center.getBlockY() - getConfig().getInt("region.down", 300)
                && l.getBlockY() <= center.getBlockY() + getConfig().getInt("region.up", 300);
    }

    private boolean isEventBlock(Block b) {
        return center != null && stage != Stage.IDLE && b.getLocation().equals(center);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMace(EntityDamageByEntityEvent e) {
        if (stage != Stage.ACTIVE || !(e.getDamager() instanceof Player p)) return;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType() != Material.MACE || !getConfig().getBoolean("ban-mace", true)) return;
        if (!inZone(p.getLocation()) && !inZone(e.getEntity().getLocation())) return;
        e.setCancelled(true);
        p.sendActionBar(c(msgRaw("no-mace", "&cБулава запрещена рядом с Золотым блоком")));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent e) {
        if (isEventBlock(e.getBlock()) || inZone(e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (booming) return;
        e.blockList().removeIf(b -> isEventBlock(b) || inZone(b.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (booming) return;
        e.blockList().removeIf(b -> isEventBlock(b) || inZone(b.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBurn(BlockBurnEvent e) { if (inZone(e.getBlock().getLocation())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) if (isEventBlock(b)) { e.setCancelled(true); return; }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) if (isEventBlock(b)) { e.setCancelled(true); return; }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChange(EntityChangeBlockEvent e) { if (isEventBlock(e.getBlock()) && !(e.getEntity() instanceof FallingBlock)) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(BlockPlaceEvent e) {
        if (isEventBlock(e.getBlockReplacedState().getBlock())) { e.setCancelled(true); return; }
        if (inZone(e.getBlock().getLocation()) && !e.getPlayer().hasPermission("goldblock.admin")) {
            e.setCancelled(true);
            e.getPlayer().sendActionBar(c(msgRaw("no-build", "&cВозле Золотого блока нельзя ставить блоки")));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBucket(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (inZone(e.getBlock().getLocation()) && !e.getPlayer().hasPermission("goldblock.admin")) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (stage == Stage.IDLE || stage == Stage.SEARCHING || center == null) return;
        Player p = e.getPlayer();
        if (p.getWorld() != center.getWorld()) return;
        double dist = getConfig().getDouble("sethome-distance", 20);
        Location l = p.getLocation();
        double dx = l.getX() - (center.getX() + 0.5), dz = l.getZ() - (center.getZ() + 0.5);
        if (dx * dx + dz * dz > dist * dist) return;
        String m = e.getMessage().substring(1).toLowerCase(Locale.ROOT).trim();
        int sp = m.indexOf(' ');
        String first = sp < 0 ? m : m.substring(0, sp);
        if (first.contains(":")) m = m.substring(first.indexOf(':') + 1);
        for (String blocked : getConfig().getStringList("blocked-commands")) {
            String b = blocked.toLowerCase(Locale.ROOT).trim();
            if (m.equals(b) || m.startsWith(b + " ")) {
                e.setCancelled(true);
                p.sendMessage(msg("no-sethome", "&cДом можно поставить только дальше &#FFD700%d% блоков &cот Золотого блока.", "%d%", String.valueOf((int) dist)));
                return;
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { if (bar != null) bar.addPlayer(e.getPlayer()); }

    // ------------------------------------------------------------ commands
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        boolean admin = s.hasPermission("goldblock.admin");
        if (a.length == 0 || !admin) {
            long now = System.currentTimeMillis();
            switch (stage) {
                case ACTIVE -> s.sendMessage(msg("status-active", "&fЗолотой блок сейчас на &#FFD700%xyz%", "%xyz%", xyz()));
                case LOOT -> s.sendMessage(msg("status-loot", "&fОзолоченный чернит ждёт на &#FFD700%xyz%&f — забери награду!", "%xyz%", xyz()));
                case SEARCHING -> s.sendMessage(msg("status-search", "&fЗолотой блок вот-вот появится!"));
                default -> s.sendMessage(msg("next", "&fСледующий Золотой блок через: &#FFD700%time%", "%time%", fmt((nextAt - now) / 1000)));
            }
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "start" -> start(s);
            case "stop" -> {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
                    if (h instanceof HoldMenu) p.closeInventory();
                }
                endEverything(true);
                s.sendMessage(msg("stopped", "&fИвент остановлен, блок и регион убраны."));
            }
            case "boom" -> {
                if (stage == Stage.ACTIVE) { endsAt = System.currentTimeMillis() + 11_000; warned60 = true; s.sendMessage(msg("boom", "&fВзрыв через 10 секунд.")); }
                else s.sendMessage(msg("not-active", "&cСейчас нет Золотого блока."));
            }
            case "boom2" -> {
                if (stage == Stage.ACTIVE) { endsAt = System.currentTimeMillis() + 91_000; warned60 = false; s.sendMessage(msg("boom2", "&fВзрыв через 1 минуту 30 секунд.")); }
                else s.sendMessage(msg("not-active", "&cСейчас нет Золотого блока."));
            }
            case "next" -> {
                if (a.length < 2) { s.sendMessage(msg("next", "&fСледующий Золотой блок через: &#FFD700%time%", "%time%", fmt((nextAt - System.currentTimeMillis()) / 1000))); return true; }
                try {
                    nextAt = System.currentTimeMillis() + (long) (Double.parseDouble(a[1]) * 60_000L);
                    saveData();
                    s.sendMessage(msg("next-set", "&fСледующий Золотой блок через: &#FFD700%time%", "%time%", fmt((nextAt - System.currentTimeMillis()) / 1000)));
                } catch (NumberFormatException ex) { s.sendMessage(c("&c/zb next <минуты>")); }
            }
            case "tp" -> {
                if (s instanceof Player p && center != null) p.teleport(center.clone().add(0.5, 1, 0.5));
            }
            case "loot" -> lootCmd(s, a);
            case "reload" -> {
                reloadConfig();
                loot = YamlConfiguration.loadConfiguration(lootFile);
                s.sendMessage(msg("reloaded", "&aКонфиг перезагружен."));
            }
            default -> s.sendMessage(c("&#FFD700/zb &7— время до ивента\n&#FFD700/zb start &7| &#FFD700stop &7| &#FFD700boom &7(взрыв через 10 сек) | &#FFD700boom2 &7(через 1:30) | &#FFD700next <мин> &7| &#FFD700tp\n&#FFD700/zb loot add <шанс%> [кол-во или 1-5] &7— предмет из руки\n&#FFD700/zb loot list &7| &#FFD700/zb loot remove <номер> &7| &#FFD700/zb reload"));
        }
        return true;
    }

    private void lootCmd(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "list";
        ConfigurationSection cs = loot.getConfigurationSection("items");
        if (cs == null) cs = loot.createSection("items");
        switch (sub) {
            case "add" -> {
                if (!(s instanceof Player p) || a.length < 3) { s.sendMessage(c("&c/zb loot add <шанс%> [кол-во или 1-5] &7(предмет в руке)")); return; }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) { s.sendMessage(c("&cВозьми предмет в руку.")); return; }
                double chance;
                try { chance = Double.parseDouble(a[2].replace("%", "")); } catch (NumberFormatException ex) { s.sendMessage(c("&cШанс — число, например 25")); return; }
                String amount = a.length > 3 ? a[3] : String.valueOf(hand.getAmount());
                try { range(amount); } catch (Exception ex) { s.sendMessage(c("&cКоличество: число или диапазон 1-5")); return; }
                int id = 1;
                while (cs.contains(String.valueOf(id))) id++;
                ItemStack one = hand.clone();
                one.setAmount(1);
                cs.set(id + ".item", one);
                cs.set(id + ".chance", chance);
                cs.set(id + ".amount", amount);
                saveLoot();
                s.sendMessage(msg("loot-added", "&fДобавлено #%id%: &#FFD700%item% &fx%amount%, шанс &#FFD700%chance%%", "%id%", String.valueOf(id),
                        "%item%", one.getType().name(), "%amount%", amount, "%chance%", String.valueOf(chance)));
            }
            case "remove" -> {
                if (a.length < 3 || !cs.contains(a[2])) { s.sendMessage(c("&c/zb loot remove <номер из /zb loot list>")); return; }
                cs.set(a[2], null);
                saveLoot();
                s.sendMessage(msg("loot-removed", "&fУдалено #%id%", "%id%", a[2]));
            }
            default -> {
                s.sendMessage(c("&#FFD700Награды из конфига (loot.items):"));
                for (Map<?, ?> m : getConfig().getMapList("loot.items"))
                    s.sendMessage(c("&7- &f" + m.get("item") + " &7x" + m.get("amount") + " &7шанс &#FFD700" + m.get("chance") + "%"));
                s.sendMessage(c("&#FFD700Добавленные командой (loot.yml):"));
                for (String k : cs.getKeys(false)) {
                    ItemStack it = cs.getItemStack(k + ".item");
                    s.sendMessage(c("&7#" + k + " &f" + (it == null ? "?" : it.getType().name() + (it.hasItemMeta() && it.getItemMeta().hasDisplayName() ? " (" + it.getItemMeta().getDisplayName() + "&f)" : ""))
                            + " &7x" + cs.getString(k + ".amount") + " шанс &#FFD700" + cs.getDouble(k + ".chance") + "%"));
                }
            }
        }
    }

    private void saveLoot() {
        try { loot.save(lootFile); } catch (Exception e) { getLogger().warning("save loot: " + e.getMessage()); }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (!s.hasPermission("goldblock.admin")) return Collections.emptyList();
        List<String> l = new ArrayList<>();
        if (a.length == 1) l.addAll(List.of("start", "stop", "boom", "boom2", "next", "tp", "loot", "reload"));
        else if (a.length == 2 && a[0].equalsIgnoreCase("loot")) l.addAll(List.of("add", "list", "remove"));
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        l.removeIf(x -> !x.startsWith(last));
        return l;
    }
}

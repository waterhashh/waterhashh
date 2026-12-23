package dev.oksmp.cases;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lidded;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Base for case opening animations (all entities are temporary, non-persistent displays). */
abstract class Opening extends BukkitRunnable {
    protected final OKCasesPlugin plugin;
    protected final Player player;
    protected final Block block;
    protected final Model.CaseDef def;
    protected final Model.Reward winner;
    protected final World world;
    protected final Location center; // block top centre
    protected final List<Entity> spawned = new ArrayList<>();
    protected int tick;
    private boolean finished, granted;

    Opening(OKCasesPlugin plugin, Player player, Block block, Model.CaseDef def, Model.Reward winner) {
        this.plugin = plugin;
        this.player = player;
        this.block = block;
        this.def = def;
        this.winner = winner;
        this.world = block.getWorld();
        this.center = block.getLocation().add(0.5, 1.0, 0.5);
    }

    void start() {
        lid(true);
        runTaskTimer(plugin, 1L, 1L);
    }

    @Override
    public final void run() {
        try {
            if (!step()) finish();
        } catch (Throwable t) {
            plugin.getLogger().severe("Ошибка анимации кейса: " + t);
            finish();
        }
        tick++;
    }

    /** @return false when the animation is over */
    protected abstract boolean step();

    protected void grant() {
        if (granted) return;
        granted = true;
        plugin.grant(player, def, winner);
    }

    void finish() {
        if (finished) return;
        finished = true;
        try { cancel(); } catch (IllegalStateException ignored) {}
        for (Entity e : spawned) if (e.isValid()) e.remove();
        spawned.clear();
        lid(false);
        grant(); // safety: reward is never lost
        plugin.openingDone(block);
    }

    // ------------------------------------------------------------------ helpers

    protected void lid(boolean open) {
        BlockState st = block.getState();
        if (st instanceof Lidded l) {
            if (open) l.open(); else l.close();
        }
    }

    protected ItemDisplay item(Location l, ItemStack stack, float scale) {
        ItemDisplay d = world.spawn(l, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            e.setBillboard(Display.Billboard.FIXED);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTeleportDuration(2);
            e.setTransformation(tr(scale, 0));
        });
        spawned.add(d);
        return d;
    }

    protected TextDisplay text(Location l, Component c, float scale) {
        TextDisplay d = world.spawn(l, TextDisplay.class, e -> {
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.CENTER);
            e.setShadowed(true);
            e.setSeeThrough(false);
            e.setDefaultBackground(false);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTeleportDuration(2);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
            e.setTransformation(tr(scale, 0));
            e.text(c);
        });
        spawned.add(d);
        return d;
    }

    protected static Transformation tr(float scale, float spinDeg) {
        return new Transformation(new Vector3f(), new Quaternionf(new AxisAngle4f((float) Math.toRadians(spinDeg), 0, 1, 0)),
                new Vector3f(scale, scale, scale), new Quaternionf());
    }

    protected static void animate(Display d, Transformation t, int ticks) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(t);
    }

    protected void sound(Sound s, float volume, float pitch) {
        if (s != null) world.playSound(center, s, volume, pitch);
    }

    protected void sound(String key, float volume, float pitch) {
        Sound s = plugin.sound(key);
        if (s != null) sound(s, volume, pitch);
    }

    protected void burst(Location l) {
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, l, 40, 0.3, 0.3, 0.3, 0.35);
        world.spawnParticle(Particle.END_ROD, l, 20, 0.25, 0.25, 0.25, 0.08);
    }

    /** Horizontal angle (deg) from the case centre towards the player. */
    protected double angleToPlayer() {
        Vector v = player.getLocation().toVector().subtract(center.toVector());
        return Math.toDegrees(Math.atan2(v.getZ(), v.getX()));
    }

    protected static double ease(double t) { // easeInOutSine
        return -(Math.cos(Math.PI * Math.max(0, Math.min(1, t))) - 1) / 2;
    }

    protected Component winnerName() {
        return Text.parse(winner.name);
    }
}

package dev.oksmp.cases;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Titles / coins animation: an item rises above the case and spins while the reward under it flips
 * faster-then-slower (with a name above it); the last one is the prize, shown big, then it sinks back.
 */
final class LiftOpening extends Opening {
    private final int liftTicks, holdTicks, dropTicks;
    private final double liftHeight;
    private final List<Integer> changes = new ArrayList<>(); // ticks (from spin start) when the reward flips
    private final int spinTicks;
    private ItemDisplay item;
    private TextDisplay name;
    private Model.Reward shown;
    private int phase, phaseStart, nextChange, flips;
    private float yaw;

    LiftOpening(OKCasesPlugin plugin, Player player, Block block, Model.CaseDef def, Model.Reward winner) {
        super(plugin, player, block, def, winner);
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("animations.lift");
        liftTicks = c == null ? 30 : c.getInt("lift-ticks", 30);
        liftHeight = c == null ? 1.3 : c.getDouble("lift-height", 1.3);
        holdTicks = c == null ? 60 : c.getInt("hold-ticks", 60);
        dropTicks = c == null ? 16 : c.getInt("drop-ticks", 16);
        double first = c == null ? 2 : c.getDouble("first-interval", 2);
        double growth = c == null ? 1.13 : c.getDouble("interval-growth", 1.13);
        int maxSpin = c == null ? 100 : c.getInt("spin-ticks", 100);
        double interval = first, at = 0;
        while (at + interval <= maxSpin) {
            at += interval;
            changes.add((int) Math.round(at));
            interval *= growth;
        }
        spinTicks = changes.isEmpty() ? 0 : changes.get(changes.size() - 1);
    }

    private Location itemPos(double lift) {
        Location l = center.clone().add(0, 0.15 + lift, 0);
        l.setYaw(yaw);
        return l;
    }

    private Model.Reward randomOther() {
        List<Model.Reward> all = new ArrayList<>(def.rewards.values());
        if (all.size() > 1 && shown != null) all.remove(shown);
        return all.get(ThreadLocalRandom.current().nextInt(all.size()));
    }

    private void show(Model.Reward r) {
        shown = r;
        item.setItemStack(r.displayItem());
        item.setGlowing(r.glow);
        name.text(Text.parse(r.name));
    }

    @Override
    protected boolean step() {
        int t = tick - phaseStart;
        yaw = (yaw + (phase <= 1 ? 9f : 4f)) % 360f;
        switch (phase) {
            case 0 -> { // rise
                if (t == 0) {
                    shown = randomOther();
                    item = item(itemPos(0), shown.displayItem(), 0.01f);
                    item.setTeleportDuration(1);
                    animate(item, tr(0.7f, 0), 8);
                    name = text(itemPos(0.55), Text.parse(shown.name), 0.01f);
                    name.setTeleportDuration(1);
                    animate(name, tr(0.8f, 0), 8);
                    sound("lift", 0.9f, 1.0f);
                }
                double h = liftHeight * ease((double) t / liftTicks);
                item.teleport(itemPos(h));
                name.teleport(itemPos(h + 0.6));
                if (t % 3 == 0) world.spawnParticle(Particle.END_ROD, itemPos(h), 1, 0.15, 0.05, 0.15, 0.0);
                if (t >= liftTicks) next();
            }
            case 1 -> { // flip rewards, slowing down
                item.teleport(itemPos(liftHeight + 0.06 * Math.sin(tick / 5.0)));
                name.teleport(itemPos(liftHeight + 0.6));
                if (nextChange < changes.size() && t >= changes.get(nextChange)) {
                    boolean last = nextChange == changes.size() - 1;
                    show(last ? winner : randomOther());
                    flips++;
                    sound("lift-tick", 0.7f, 0.7f + 1.1f * nextChange / Math.max(1, changes.size()));
                    nextChange++;
                }
                if (t >= spinTicks) next();
            }
            case 2 -> { // reveal
                if (t == 0) {
                    show(winner);
                    item.setGlowing(true);
                    animate(item, tr(0.95f, 0), 8);
                    animate(name, tr(1.45f, 0), 8);
                    burst(itemPos(liftHeight));
                    sound("win", 1f, 1f);
                    sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.2f);
                    grant();
                }
                item.teleport(itemPos(liftHeight + 0.06 * Math.sin(tick / 5.0)));
                name.teleport(itemPos(liftHeight + 0.75));
                if (t % 10 == 0) world.spawnParticle(Particle.END_ROD, itemPos(liftHeight), 4, 0.3, 0.3, 0.3, 0.02);
                if (t >= holdTicks) next();
            }
            case 3 -> { // back into the case
                if (t == 0) {
                    animate(name, tr(0.0f, 0), 6);
                    animate(item, tr(0.25f, 0), dropTicks);
                    sound("close", 0.9f, 1.0f);
                }
                double h = liftHeight * (1 - ease((double) t / dropTicks)) - 0.4 * ease((double) t / dropTicks);
                item.teleport(itemPos(h));
                if (t >= dropTicks) return false;
            }
            default -> { return false; }
        }
        return true;
    }

    private void next() {
        phase++;
        phaseStart = tick + 1;
    }
}

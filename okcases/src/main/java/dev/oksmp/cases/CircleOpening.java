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
import java.util.Collections;
import java.util.List;

/**
 * Donate-case animation: rewards appear one by one on a circle around the case, the circle spins and
 * slows down so that the winning reward stops right in front of the player, then it rises above the case.
 */
final class CircleOpening extends Opening {
    private final int count, spawnInterval, spinTicks, revealTicks, holdTicks, downTicks;
    private final double radius, height, startSpeed;
    private final List<Model.Reward> ring = new ArrayList<>();
    private final ItemDisplay[] items;
    private final TextDisplay[] names;
    private final double[] base; // base angle per spin tick
    private final double spacing, target;
    private int phase = 0, phaseStart = 0, lastSlot = Integer.MIN_VALUE;
    private TextDisplay bigName;

    CircleOpening(OKCasesPlugin plugin, Player player, Block block, Model.CaseDef def, Model.Reward winner) {
        super(plugin, player, block, def, winner);
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("animations.circle");
        radius = c == null ? 1.5 : c.getDouble("radius", 1.5);
        height = c == null ? 0.55 : c.getDouble("height", 0.55);
        spawnInterval = c == null ? 3 : c.getInt("spawn-interval", 3);
        spinTicks = c == null ? 130 : c.getInt("spin-ticks", 130);
        startSpeed = c == null ? 14 : c.getDouble("start-speed", 14);
        revealTicks = c == null ? 16 : c.getInt("reveal-ticks", 16);
        holdTicks = c == null ? 60 : c.getInt("hold-ticks", 60);
        downTicks = c == null ? 12 : c.getInt("down-ticks", 12);
        int max = c == null ? 8 : c.getInt("max-items", 8);

        // the ring: winner first, then other rewards (distinct), shuffled order on the circle
        List<Model.Reward> others = new ArrayList<>(def.rewards.values());
        others.remove(winner);
        Collections.shuffle(others);
        ring.add(winner);
        for (Model.Reward r : others) {
            if (ring.size() >= max) break;
            ring.add(r);
        }
        while (ring.size() < 4 && !def.rewards.isEmpty()) ring.add(ring.get(ring.size() % Math.max(1, ring.size())));
        Collections.shuffle(ring);
        count = ring.size();
        items = new ItemDisplay[count];
        names = new TextDisplay[count];
        spacing = 360.0 / count;
        target = angleToPlayer();

        // deceleration curve; total rotation S is known, so the start angle is chosen to land on the winner
        base = new double[spinTicks + 1];
        double s = 0;
        double[] speed = new double[spinTicks];
        for (int t = 0; t < spinTicks; t++) {
            double k = 1.0 - (double) t / spinTicks;
            speed[t] = startSpeed * k * k + 0.15 * k;
            s += speed[t];
        }
        int w = ring.indexOf(winner);
        double start = target - s - w * spacing;
        base[0] = start;
        for (int t = 0; t < spinTicks; t++) base[t + 1] = base[t] + speed[t];
    }

    private Location pos(int i, double baseAngle, double y) {
        double a = Math.toRadians(baseAngle + i * spacing);
        return center.clone().add(Math.cos(a) * radius, y, Math.sin(a) * radius);
    }

    private float facing(Location l) { // item faces outwards
        return (float) Math.toDegrees(Math.atan2(-(l.getX() - center.getX()), l.getZ() - center.getZ()));
    }

    @Override
    protected boolean step() {
        int t = tick - phaseStart;
        switch (phase) {
            case 0 -> { // appear one by one
                if (t % spawnInterval == 0) {
                    int i = t / spawnInterval;
                    if (i < count) {
                        Model.Reward r = ring.get(i);
                        Location l = pos(i, base[0], height);
                        l.setYaw(facing(l));
                        items[i] = item(l, r.displayItem(), 0.01f);
                        animate(items[i], tr(0.6f, 0), 5);
                        if (r.glow) items[i].setGlowing(true);
                        names[i] = text(l.clone().add(0, 0.5, 0), Text.parse(r.name), 0.01f);
                        animate(names[i], tr(0.55f, 0), 5);
                        world.spawnParticle(Particle.END_ROD, l, 6, 0.1, 0.1, 0.1, 0.02);
                        sound("circle-appear", 0.8f, 0.8f + 0.1f * i);
                    }
                    if (i >= count + 2) next();
                }
            }
            case 1 -> { // spin
                if (t > spinTicks) { next(); break; }
                double b = base[Math.min(t, spinTicks)];
                for (int i = 0; i < count; i++) {
                    Location l = pos(i, b, height + 0.08 * Math.sin((tick + i * 7) / 6.0));
                    l.setYaw(facing(l));
                    items[i].teleport(l);
                    names[i].teleport(l.clone().add(0, 0.5, 0));
                }
                int slot = (int) Math.floor((target - b) / spacing + 0.5);
                if (slot != lastSlot && t > 0) sound("circle-tick", 0.7f, 1.3f + 0.4f * (float) t / spinTicks);
                lastSlot = slot;
            }
            case 2 -> { // reveal winner
                if (t == 0) {
                    int w = -1;
                    for (int i = 0; i < count; i++) if (ring.get(i) == winner && (w < 0 || dist(i) < dist(w))) w = i;
                    for (int i = 0; i < count; i++) {
                        names[i].remove();
                        if (i == w) continue;
                        animate(items[i], tr(0.0f, 0), 8);
                    }
                    ItemDisplay win = items[w];
                    items[0] = win; // keep a reference for the next phases
                    win.setGlowing(true);
                    win.setTeleportDuration(revealTicks);
                    Location top = center.clone().add(0, 1.05, 0);
                    top.setYaw(facing(pos(w, base[spinTicks], 0)));
                    win.teleport(top);
                    animate(win, tr(0.95f, 0), revealTicks);
                    sound("circle-reveal", 1f, 1f);
                }
                if (t == revealTicks) {
                    Location top = center.clone().add(0, 1.05, 0);
                    bigName = text(top.clone().add(0, 0.75, 0), winnerName(), 0.01f);
                    animate(bigName, tr(1.6f, 0), 6);
                    burst(top);
                    sound("win", 1f, 1f);
                    sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.2f);
                    grant();
                    for (int i = 1; i < count; i++) if (items[i] != null && items[i].isValid() && items[i] != items[0]) items[i].remove();
                }
                if (t >= revealTicks + holdTicks) next();
                if (t > revealTicks && t % 4 == 0) {
                    Location top = center.clone().add(0, 1.05, 0);
                    top.setYaw((float) ((tick * 6) % 360));
                    items[0].setTeleportDuration(4);
                    items[0].teleport(top);
                }
            }
            case 3 -> { // back into the case
                if (t == 0) {
                    if (bigName != null) animate(bigName, tr(0.0f, 0), 6);
                    items[0].setTeleportDuration(downTicks);
                    items[0].teleport(center.clone().add(0, -0.4, 0));
                    animate(items[0], tr(0.2f, 0), downTicks);
                    sound("close", 1f, 1f);
                }
                if (t >= downTicks) return false;
            }
            default -> { return false; }
        }
        return true;
    }

    private double dist(int i) {
        double a = (base[spinTicks] + i * spacing - target) % 360;
        if (a < 0) a += 360;
        return Math.min(a, 360 - a);
    }

    private void next() {
        phase++;
        phaseStart = tick + 1;
    }
}

package gold.block;

import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.Collection;

/** Minimal WorldGuard access through reflection (WorldGuard is on the server, not needed to compile). */
final class WG {
    private final ClassLoader cl;
    private final boolean present;

    WG(ClassLoader cl) {
        this.cl = cl;
        boolean p;
        try { Class.forName("com.sk89q.worldguard.WorldGuard", false, cl); p = true; } catch (Throwable t) { p = false; }
        this.present = p;
    }

    boolean present() { return present; }

    private Class<?> c(String n) throws ClassNotFoundException { return Class.forName(n, true, cl); }

    private Object manager(World w) throws Exception {
        Object inst = c("com.sk89q.worldguard.WorldGuard").getMethod("getInstance").invoke(null);
        Object platform = c("com.sk89q.worldguard.WorldGuard").getMethod("getPlatform").invoke(inst);
        Object container = c("com.sk89q.worldguard.internal.platform.WorldGuardPlatform").getMethod("getRegionContainer").invoke(platform);
        Object weWorld = c("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", World.class).invoke(null, w);
        return c("com.sk89q.worldguard.protection.regions.RegionContainer")
                .getMethod("get", c("com.sk89q.worldedit.world.World")).invoke(container, weWorld);
    }

    private Object vec(int x, int y, int z) throws Exception {
        return c("com.sk89q.worldedit.math.BlockVector3").getMethod("at", int.class, int.class, int.class).invoke(null, x, y, z);
    }

    private Object cuboid(String id, int x1, int y1, int z1, int x2, int y2, int z2) throws Exception {
        Class<?> bv = c("com.sk89q.worldedit.math.BlockVector3");
        return c("com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion")
                .getConstructor(String.class, bv, bv).newInstance(id, vec(x1, y1, z1), vec(x2, y2, z2));
    }

    /** True if any real region (not __global__) touches the box. */
    boolean overlaps(World w, int x1, int y1, int z1, int x2, int y2, int z2) throws Exception {
        if (!present) return false;
        Object m = manager(w);
        if (m == null) return false;
        Class<?> rm = c("com.sk89q.worldguard.protection.managers.RegionManager");
        Class<?> pr = c("com.sk89q.worldguard.protection.regions.ProtectedRegion");
        Object set = rm.getMethod("getApplicableRegions", pr).invoke(m, cuboid("goldblock_probe", x1, y1, z1, x2, y2, z2));
        Collection<?> regions = (Collection<?>) c("com.sk89q.worldguard.protection.ApplicableRegionSet").getMethod("getRegions").invoke(set);
        Method getId = pr.getMethod("getId");
        for (Object r : regions) if (!"__global__".equals(getId.invoke(r))) return true;
        return false;
    }

    /** Creates the event region: PvP on, breaking off, everything else (placing, pistons, buttons) allowed. */
    void create(World w, String id, int x1, int y1, int z1, int x2, int y2, int z2) throws Exception {
        if (!present) return;
        Object m = manager(w);
        if (m == null) return;
        Class<?> pr = c("com.sk89q.worldguard.protection.regions.ProtectedRegion");
        Object region = cuboid(id, x1, y1, z1, x2, y2, z2);
        Class<?> flags = c("com.sk89q.worldguard.protection.flags.Flags");
        Class<?> flag = c("com.sk89q.worldguard.protection.flags.Flag");
        Class<?> state = c("com.sk89q.worldguard.protection.flags.StateFlag$State");
        Object allow = state.getField("ALLOW").get(null), deny = state.getField("DENY").get(null);
        Method set = pr.getMethod("setFlag", flag, Object.class);
        set.invoke(region, flags.getField("PASSTHROUGH").get(null), allow);
        set.invoke(region, flags.getField("PVP").get(null), allow);
        set.invoke(region, flags.getField("BLOCK_BREAK").get(null), deny);
        try { set.invoke(region, flags.getField("FIRE_SPREAD").get(null), deny); } catch (NoSuchFieldException ignored) {}
        pr.getMethod("setPriority", int.class).invoke(region, 1000);
        c("com.sk89q.worldguard.protection.managers.RegionManager").getMethod("addRegion", pr).invoke(m, region);
    }

    void remove(World w, String id) {
        if (!present) return;
        try {
            Object m = manager(w);
            if (m != null) c("com.sk89q.worldguard.protection.managers.RegionManager").getMethod("removeRegion", String.class).invoke(m, id);
        } catch (Exception ignored) {}
    }
}

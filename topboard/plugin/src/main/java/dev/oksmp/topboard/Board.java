package dev.oksmp.topboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The board is built from fixed TextDisplay entities. Every element is a single line whose
 * background is a pixel-exact glyph from the resource pack; text is positioned with space glyphs.
 * 1 px = 0.025 * scale blocks. Layout is in px, x from the left edge (0..256), y up from the bottom.
 */
final class Board {
    // vertical layout (baseline of each line, px from the bottom of the board)
    private static final int B_FOOTER = 5, B_BUTTONS = 24, B_PERSONAL = 46, B_HEADER = 189, B_TITLE = 208;
    private static final int BUTTONS_BOTTOM = 20, BUTTON_H = 15, BUTTON_GAP = 5;
    private static final double K = 2; // baseline height above the entity origin (same for all lines)
    private static final double CENTER = 128.5;
    // columns
    private static final int PLACE_C = 16, HEAD_C = 38, NAME_X = 46, NAME_MAX = 104, VALUE_R = 238, ICON_X = 240;

    private static final TextColor WHITE = NamedTextColor.WHITE;
    private static final TextColor DIM = TextColor.color(0x8A8270);

    private final TopBoardPlugin plugin;
    private final Location origin;
    private final World world;
    private final float scale;
    private final double u;
    private final double fx, fz, rx, rz;

    private final List<Entity> all = new ArrayList<>();
    private TextDisplay title, footer;
    private final TextDisplay[] headers = new TextDisplay[3];
    private final TextDisplay[][] rows = new TextDisplay[3][10];
    private final TextDisplay[][] heads = new TextDisplay[3][10];
    private final TextDisplay[] buttons = new TextDisplay[3];
    private final Map<UUID, Integer> interactions = new HashMap<>();
    private final Map<UUID, Personal> personal = new HashMap<>();

    private static final class Personal {
        TextDisplay row, head;
        int tab;
    }

    Board(TopBoardPlugin plugin, Location origin, float scale) {
        this.plugin = plugin;
        this.origin = origin.clone();
        this.world = origin.getWorld();
        this.scale = scale;
        this.u = 0.025 * scale;
        double yaw = Math.toRadians(origin.getYaw());
        this.fx = -Math.sin(yaw);
        this.fz = Math.cos(yaw);
        this.rx = Math.cos(yaw);
        this.rz = Math.sin(yaw);
    }

    // ------------------------------------------------------------ geometry

    private Location at(double px, double baseline, double depth) {
        double x = (px - CENTER) * u;
        double y = (baseline - K) * u;
        Location l = origin.clone().add(rx * x + fx * depth, y, rz * x + fz * depth);
        l.setYaw(origin.getYaw());
        l.setPitch(0);
        return l;
    }

    private TextDisplay text(Location l, Component c, boolean visibleToAll) {
        TextDisplay d = world.spawn(l, TextDisplay.class, e -> {
            e.setPersistent(false);
            e.setVisibleByDefault(visibleToAll);
            e.setBillboard(Display.Billboard.FIXED);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setDefaultBackground(false);
            e.setShadowed(true);
            e.setSeeThrough(false);
            e.setLineWidth(4000);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setViewRange(0.5f);
            e.setRotation(origin.getYaw(), 0);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
            e.text(c);
        });
        all.add(d);
        return d;
    }

    // ------------------------------------------------------------ build

    void spawn() {
        if (!world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) {
            world.getChunkAt(origin);
        }
        title = text(at(CENTER, B_TITLE, 0), new Glyphs.Line().glyph(Glyphs.TITLE, Glyphs.TITLE_W).build(Glyphs.TITLE_W + 1), true);
        footer = text(at(CENTER, B_FOOTER, 0), footerLine(0), true);

        for (int t = 0; t < 3; t++) {
            headers[t] = text(at(CENTER, B_HEADER, 0), headerLine(t), false);
            for (int i = 0; i < 10; i++) {
                rows[t][i] = text(at(CENTER, rowBaseline(i), 0), rowLine(i, null), false);
                heads[t][i] = text(at(HEAD_C, rowBaseline(i), 0.004), Component.empty(), false);
            }
            buttons[t] = text(at(CENTER, B_BUTTONS, 0), buttonsLine(t), false);
        }

        // click areas over the buttons
        int total = buttonsTotal();
        double left = CENTER - total / 2.0;
        for (int k = 0; k < 3; k++) {
            int w = Glyphs.BUTTON_W[k];
            double cx = left + w / 2.0;
            Location l = at(cx, 0, 0.02);
            l.setY(origin.getY() + BUTTONS_BOTTOM * u);
            final int index = k;
            Interaction in = world.spawn(l, Interaction.class, e -> {
                e.setPersistent(false);
                e.setInteractionWidth((float) (w * u));
                e.setInteractionHeight((float) (BUTTON_H * u));
                e.setResponsive(true);
            });
            all.add(in);
            interactions.put(in.getUniqueId(), index);
            left += w + 1 + BUTTON_GAP;
        }
    }

    private static int rowBaseline(int i) {
        return 59 + (9 - i) * 13; // i = 0..9 (place 1..10)
    }

    void destroy() {
        for (Entity e : all) if (e.isValid()) e.remove();
        for (Personal p : personal.values()) {
            if (p.row != null && p.row.isValid()) p.row.remove();
            if (p.head != null && p.head.isValid()) p.head.remove();
        }
        all.clear();
        personal.clear();
        interactions.clear();
    }

    boolean isAlive() {
        return title != null && title.isValid();
    }

    boolean isChunkLoaded() {
        return world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4);
    }

    boolean isNear(Player p, double dist) {
        return p.getWorld().equals(world) && p.getLocation().distanceSquared(origin) <= dist * dist;
    }

    int buttonIndex(UUID entity) {
        return interactions.getOrDefault(entity, -1);
    }

    // ------------------------------------------------------------ lines

    private static Component txt(String s, TextColor c) {
        return Component.text(s, c);
    }

    private Component headerLine(int tab) {
        String id = TopBoardPlugin.TAB_IDS[tab];
        String h = plugin.getConfig().getString("tabs." + id + ".header", "значение");
        char icon = Glyphs.icon(plugin.getConfig().getString("tabs." + id + ".icon", "coin"));
        Glyphs.Line l = new Glyphs.Line().glyph(Glyphs.HEADER, Glyphs.BOARD_W).moveTo(0);
        String no = "№";
        int nw = Glyphs.width(no);
        l.moveTo(PLACE_C - nw / 2).text(txt(no, WHITE), nw);
        l.moveTo(34).glyph(Glyphs.I_PERSON, Glyphs.ICON_W);
        int iw = Glyphs.width("игрок");
        l.moveTo(45).text(txt("игрок", WHITE), iw);
        int hw = Glyphs.width(h);
        l.moveTo(248 - hw - 10).glyph(icon, Glyphs.ICON_W);
        l.moveTo(248 - hw).text(txt(h, WHITE), hw);
        return l.build(Glyphs.BOARD_W + 1);
    }

    private Component rowLine(int i, TopBoardPlugin.Entry e) {
        char bg = switch (i) {
            case 0 -> Glyphs.ROW_GOLD;
            case 1 -> Glyphs.ROW_SILVER;
            case 2 -> Glyphs.ROW_BRONZE;
            default -> Glyphs.ROW_NORMAL;
        };
        return entryLine(bg, String.valueOf(i + 1), e == null ? null : e.name(), e == null ? null : e.value(), currentIcon);
    }

    private char currentIcon = Glyphs.I_COIN;

    private Component entryLine(char bg, String place, String name, String value, char icon) {
        Glyphs.Line l = new Glyphs.Line().glyph(bg, Glyphs.BOARD_W).moveTo(0);
        boolean empty = name == null;
        int pw = Glyphs.width(place);
        l.moveTo(PLACE_C - pw / 2).text(txt(place, empty ? DIM : WHITE), pw);
        String n = empty ? "—" : Glyphs.fit(name, NAME_MAX);
        int nw = Glyphs.width(n);
        l.moveTo(NAME_X).text(txt(n, empty ? DIM : WHITE), nw);
        String v = empty ? "—" : value;
        int vw = Glyphs.width(v);
        l.moveTo(VALUE_R - vw).text(txt(v, empty ? DIM : WHITE), vw);
        l.moveTo(ICON_X).glyph(icon, Glyphs.ICON_W);
        return l.build(Glyphs.BOARD_W + 1);
    }

    private int buttonsTotal() {
        int total = 0;
        for (int k = 0; k < 3; k++) total += Glyphs.BUTTON_W[k] + 1;
        return total + 2 * BUTTON_GAP;
    }

    private Component buttonsLine(int selected) {
        Glyphs.Line l = new Glyphs.Line();
        int x = 0;
        for (int k = 0; k < 3; k++) {
            l.moveTo(x).glyph(Glyphs.button(k, k == selected), Glyphs.BUTTON_W[k]);
            x += Glyphs.BUTTON_W[k] + 1 + BUTTON_GAP;
        }
        return l.build(buttonsTotal());
    }

    private Component footerLine(int secondsLeft) {
        String s;
        if (secondsLeft >= 60) s = "Обновление через " + (secondsLeft / 60) + " мин " + (secondsLeft % 60) + " сек";
        else s = "Обновление через " + secondsLeft + " сек";
        int tw = Glyphs.width(s);
        int cw = Glyphs.ICON_W + 1 + 2 + tw;
        int start = (Glyphs.FOOTER_W + 1 - cw) / 2;
        Glyphs.Line l = new Glyphs.Line().glyph(Glyphs.FOOTER, Glyphs.FOOTER_W).moveTo(start)
                .glyph(Glyphs.I_REFRESH, Glyphs.ICON_W).moveTo(start + Glyphs.ICON_W + 1 + 2)
                .text(txt(s, TextColor.color(0xF0F0F0)), tw);
        return l.build(Glyphs.FOOTER_W + 1);
    }

    private static Component head(String name) {
        if (name == null || name.isEmpty()) return Component.empty();
        try {
            Component c = MiniMessage.miniMessage().deserialize("<head:" + name + ">");
            String plain = PlainTextComponentSerializer.plainText().serialize(c);
            if (plain.contains("<head")) return Component.empty();
            return c.shadowColor(ShadowColor.none());
        } catch (Throwable t) {
            return Component.empty();
        }
    }

    private char iconOf(int tab) {
        return Glyphs.icon(plugin.getConfig().getString("tabs." + TopBoardPlugin.TAB_IDS[tab] + ".icon", "coin"));
    }

    // ------------------------------------------------------------ updates

    void applyData(Map<String, List<TopBoardPlugin.Entry>> data) {
        if (!isAlive()) return;
        for (int t = 0; t < 3; t++) {
            List<TopBoardPlugin.Entry> list = data.getOrDefault(TopBoardPlugin.TAB_IDS[t], List.of());
            currentIcon = iconOf(t);
            for (int i = 0; i < 10; i++) {
                TopBoardPlugin.Entry e = i < list.size() ? list.get(i) : null;
                rows[t][i].text(rowLine(i, e));
                heads[t][i].text(head(e == null ? null : e.name()));
            }
            headers[t].text(headerLine(t));
        }
    }

    void setCountdown(int seconds) {
        if (footer != null && footer.isValid()) footer.text(footerLine(seconds));
    }

    private Set<Entity> tabEntities(int t) {
        Set<Entity> s = new HashSet<>();
        s.add(headers[t]);
        s.add(buttons[t]);
        for (int i = 0; i < 10; i++) { s.add(rows[t][i]); s.add(heads[t][i]); }
        return s;
    }

    void showTo(Player p, int tab) {
        if (!isAlive()) return;
        for (int t = 0; t < 3; t++) {
            for (Entity e : tabEntities(t)) {
                if (t == tab) p.showEntity(plugin, e);
                else p.hideEntity(plugin, e);
            }
        }
    }

    void switchTab(Player p, int from, int to) {
        for (Entity e : tabEntities(to)) p.showEntity(plugin, e);
        for (Entity e : tabEntities(from)) p.hideEntity(plugin, e);
        Personal pr = personal.get(p.getUniqueId());
        if (pr != null) pr.tab = to;
    }

    Set<UUID> personalOwners() {
        return new HashSet<>(personal.keySet());
    }

    boolean hasPersonal(UUID id) {
        return personal.containsKey(id);
    }

    void ensurePersonal(Player p, int tab, TopBoardPlugin.Personal data) {
        Personal pr = personal.get(p.getUniqueId());
        if (pr != null && pr.row != null && pr.row.isValid()) {
            if (pr.tab != tab) updatePersonal(p, tab, data);
            return;
        }
        pr = new Personal();
        pr.tab = tab;
        pr.row = text(at(CENTER, B_PERSONAL, 0), personalLine(p, tab, data), false);
        pr.head = text(at(HEAD_C, B_PERSONAL, 0.004), head(p.getName()), false);
        all.remove(pr.row);
        all.remove(pr.head);
        p.showEntity(plugin, pr.row);
        p.showEntity(plugin, pr.head);
        personal.put(p.getUniqueId(), pr);
    }

    void updatePersonal(Player p, int tab, TopBoardPlugin.Personal data) {
        Personal pr = personal.get(p.getUniqueId());
        if (pr == null || pr.row == null || !pr.row.isValid()) return;
        pr.tab = tab;
        pr.row.text(personalLine(p, tab, data));
    }

    private Component personalLine(Player p, int tab, TopBoardPlugin.Personal d) {
        return entryLine(Glyphs.PERSONAL, d.position(), p.getName(), d.value(), iconOf(tab));
    }

    void removePersonal(UUID id) {
        Personal pr = personal.remove(id);
        if (pr == null) return;
        if (pr.row != null && pr.row.isValid()) pr.row.remove();
        if (pr.head != null && pr.head.isValid()) pr.head.remove();
    }
}

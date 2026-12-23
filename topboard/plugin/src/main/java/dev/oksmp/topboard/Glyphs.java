package dev.oksmp.topboard;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Glyphs from the resource pack (font oksmp:board) and Minecraft default-font metrics. */
final class Glyphs {
    static final Key FONT = Key.key("oksmp", "board");

    static final char ROW_NORMAL = '\ue100', ROW_GOLD = '\ue101', ROW_SILVER = '\ue102', ROW_BRONZE = '\ue103';
    static final char HEADER = '\ue104', PERSONAL = '\ue105', FOOTER = '\ue106', TITLE = '\ue110';
    static final char I_PERSON = '\ue120', I_COIN = '\ue121', I_CLOCK = '\ue122', I_SWORD = '\ue123', I_REFRESH = '\ue124';

    /** Texture widths in px (must match the resource pack). Advance of a bitmap glyph = width + 1. */
    static final int BOARD_W = 256, FOOTER_W = 170, TITLE_W = 152, ICON_W = 8;
    static final int[] BUTTON_W = {57, 85, 64};

    static char button(int index, boolean selected) {
        return (char) (0xE130 + index * 2 + (selected ? 1 : 0));
    }

    static char icon(String name) {
        return switch (name == null ? "" : name.toLowerCase()) {
            case "coin" -> I_COIN;
            case "clock" -> I_CLOCK;
            case "sword" -> I_SWORD;
            case "refresh" -> I_REFRESH;
            default -> I_PERSON;
        };
    }

    private static final Map<Integer, Integer> WIDTHS = new HashMap<>();

    static void load(TopBoardPlugin plugin) {
        WIDTHS.clear();
        try (InputStream in = plugin.getResource("widths.properties")) {
            if (in == null) return;
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String k : p.stringPropertyNames()) {
                WIDTHS.put(Integer.parseInt(k.trim()), Integer.parseInt(p.getProperty(k).trim()));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Не удалось прочитать ширины символов: " + e.getMessage());
        }
    }

    /** Advance of a string in the default Minecraft font (px, non-bold). */
    static int width(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == ' ') { w += 4; continue; }
            w += WIDTHS.getOrDefault(cp, 6);
        }
        return w;
    }

    static String fit(String s, int maxWidth) {
        if (width(s) <= maxWidth) return s;
        StringBuilder b = new StringBuilder(s);
        while (b.length() > 1 && width(b + "…") > maxWidth) b.setLength(b.length() - 1);
        return b + "…";
    }

    static Component glyph(char c) {
        return Component.text(String.valueOf(c)).font(FONT).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
    }

    /** Horizontal move by px using the space provider (\ue001.. = -1,-2,-4..; \ue011.. = +1,+2,+4..). */
    static Component space(int px) {
        if (px == 0) return Component.empty();
        int base = px < 0 ? 0xE001 : 0xE011;
        int v = Math.abs(px);
        StringBuilder sb = new StringBuilder();
        for (int bit = 8; bit >= 0; bit--) {
            int step = 1 << bit;
            while (v >= step) { sb.append((char) (base + bit)); v -= step; }
        }
        return Component.text(sb.toString()).font(FONT);
    }

    /** Builds one line with absolute pixel positions. */
    static final class Line {
        private final TextComponent.Builder b = Component.text();
        private int x;

        Line glyph(char c, int textureWidth) {
            b.append(Glyphs.glyph(c));
            x += textureWidth + 1;
            return this;
        }

        Line moveTo(int nx) {
            if (nx != x) { b.append(space(nx - x)); x = nx; }
            return this;
        }

        Line text(Component c, int width) {
            b.append(c);
            x += width;
            return this;
        }

        Component build(int total) {
            moveTo(total);
            return b.build();
        }
    }

    private Glyphs() {}
}

package dev.oksmp.cases;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses strings that mix legacy codes (&a, &l, &#RRGGBB, &x&R&R..) and MiniMessage tags. */
final class Text {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern BUKKIT_HEX = Pattern.compile("[&§]x([&§][0-9a-fA-F]){6}");
    private static final Map<Character, String> CODES = Map.ofEntries(
            Map.entry('0', "<black>"), Map.entry('1', "<dark_blue>"), Map.entry('2', "<dark_green>"),
            Map.entry('3', "<dark_aqua>"), Map.entry('4', "<dark_red>"), Map.entry('5', "<dark_purple>"),
            Map.entry('6', "<gold>"), Map.entry('7', "<gray>"), Map.entry('8', "<dark_gray>"),
            Map.entry('9', "<blue>"), Map.entry('a', "<green>"), Map.entry('b', "<aqua>"),
            Map.entry('c', "<red>"), Map.entry('d', "<light_purple>"), Map.entry('e', "<yellow>"),
            Map.entry('f', "<white>"), Map.entry('l', "<bold>"), Map.entry('o', "<italic>"),
            Map.entry('n', "<underlined>"), Map.entry('m', "<strikethrough>"), Map.entry('k', "<obfuscated>"),
            Map.entry('r', "<reset>"));

    static String toMini(String s) {
        if (s == null) return "";
        Matcher bm = BUKKIT_HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (bm.find()) {
            String hex = bm.group().replaceAll("[&§x]", "");
            bm.appendReplacement(sb, "<#" + hex + ">");
        }
        bm.appendTail(sb);
        s = HEX.matcher(sb.toString()).replaceAll("<#$1>");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < s.length()) {
                String tag = CODES.get(Character.toLowerCase(s.charAt(i + 1)));
                if (tag != null) {
                    out.append(tag);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    static Component parse(String s) {
        try {
            return MM.deserialize(toMini(s));
        } catch (Exception e) {
            return Component.text(s == null ? "" : s);
        }
    }

    /** For item names / lore: no default italic. */
    static Component item(String s) {
        return parse(s).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    static String plain(String s) {
        return PlainTextComponentSerializer.plainText().serialize(parse(s));
    }

    static String apply(String s, Map<String, String> vars) {
        if (s == null) return "";
        for (Map.Entry<String, String> e : vars.entrySet()) s = s.replace(e.getKey(), e.getValue());
        return s;
    }

    static List<Component> lines(List<String> list) {
        return list.stream().map(Text::item).toList();
    }

    private Text() {}
}

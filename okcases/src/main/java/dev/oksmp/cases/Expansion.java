package dev.oksmp.cases;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/** %casesplugin_keys%, %casesplugin_keys_<case>%, %casesplugin_keys_<case>_format% (same as the old CasesPlugin). */
final class Expansion extends PlaceholderExpansion {
    private final OKCasesPlugin plugin;

    Expansion(OKCasesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override public String getIdentifier() { return "casesplugin"; }
    @Override public String getAuthor() { return "OKSMP"; }
    @Override public String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer p, String params) {
        if (p == null) return "0";
        if (params.equalsIgnoreCase("keys")) {
            int sum = 0;
            for (String c : plugin.cases().keySet()) sum += plugin.data.keys(p.getUniqueId(), c);
            return String.valueOf(sum);
        }
        if (params.startsWith("keys_")) {
            String rest = params.substring(5);
            boolean format = rest.endsWith("_format");
            if (format) rest = rest.substring(0, rest.length() - 7);
            int k = plugin.data.keys(p.getUniqueId(), rest);
            return format ? String.format(Locale.ROOT, "%,d", k).replace(',', ' ') : String.valueOf(k);
        }
        return null;
    }
}

package me.clip.placeholderapi.expansion;

import org.bukkit.OfflinePlayer;

/** Compile-time stub only (not packaged). The real class comes from PlaceholderAPI at runtime. */
public abstract class PlaceholderExpansion {
    public abstract String getIdentifier();
    public abstract String getAuthor();
    public abstract String getVersion();
    public boolean persist() { return false; }
    public String onRequest(OfflinePlayer player, String params) { return null; }
    public boolean register() { return false; }
    public boolean unregister() { return false; }
}

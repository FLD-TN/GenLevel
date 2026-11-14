package com.dex.genlevel;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * {@code %genlevel_level%}, {@code %genlevel_exp%} (12/340 or MAX), {@code %genlevel_bar%},
 * {@code %genlevel_rebirths%}, {@code %genlevel_claimable%}.
 */
public final class PapiHook extends PlaceholderExpansion {

    private final GenLevelPlugin plugin;

    private final com.dex.gencore.hook.MainThreadCache cache;

    public PapiHook(GenLevelPlugin plugin) {
        this.plugin = plugin;
        this.cache = com.dex.gencore.api.GenMenuApi.placeholderCache(plugin, this::compute);
    }

    public void stopCache() {
        cache.stop();
    }

    @Override
    public String getIdentifier() {
        return "genlevel";
    }

    @Override
    public String getAuthor() {
        return "Dex";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        return cache.get(player, params);
    }

    private String compute(OfflinePlayer player, String params) {
        if (player == null) return "";
        Store.Data d = plugin.store().get(player.getUniqueId());
        return switch (params.toLowerCase()) {
            case "level" -> String.valueOf(d.level);
            case "rebirths" -> String.valueOf(d.rebirths);
            case "killstreak" -> String.valueOf(plugin.killstreaks().current(player.getUniqueId()));
            case "exp" -> player instanceof Player p ? plugin.expText(p) : String.valueOf(d.exp);
            case "bar" -> player instanceof Player p ? com.dex.gencore.util.Text.legacy(plugin.progressBar(p)) : "";
            case "claimable" -> player instanceof Player p ? String.valueOf(plugin.claimable(p)) : "0";
            default -> null;
        };
    }
}

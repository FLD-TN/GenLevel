package com.dex.genlevel;

import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;
import java.util.UUID;

/** Small menu helpers: player heads, glint, names. */
final class Ui {

    private Ui() {
    }

    static ItemStack head(UUID player, String name, List<String> lore) {
        ItemStack head = Icons.of(Material.PLAYER_HEAD, name, lore);
        if (head.getItemMeta() instanceof SkullMeta sm) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(player);
            com.dex.gencore.util.Heads.owner(sm, player, op.getName());
            head.setItemMeta(sm);
        }
        return head;
    }

    static ItemStack glint(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    static String name(UUID player) {
        String n = Bukkit.getOfflinePlayer(player).getName();
        return n == null ? player.toString().substring(0, 8) : n;
    }

    static List<String> fill(List<String> lines, Object... ph) {
        return Text.fill(lines, ph);
    }

    static <T> List<T> page(List<T> all, int page, int per) {
        int from = Math.max(0, page * per);
        if (from >= all.size()) return List.of();
        return all.subList(from, Math.min(all.size(), from + per));
    }

    static int pages(int size, int per) {
        return Math.max(1, (size + per - 1) / per);
    }
}

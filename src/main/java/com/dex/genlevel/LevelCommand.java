package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /level [người]}: show a level. {@code /genlevel}: staff - exp give / set level / reset player / wipe
 * season / reload.
 */
public final class LevelCommand implements TabExecutor {

    private final GenLevelPlugin plugin;

    public LevelCommand(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String t) {
        s.sendMessage(Text.color(t));
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (command.getName().equalsIgnoreCase("level")) {
            // /level rebirth: back to level 1 at the max level (the Pika menu has no rebirth button)
            if (a.length > 0 && a[0].equalsIgnoreCase("rebirth") && s instanceof Player rp) {
                switch (plugin.rebirth(rp)) {
                    case NOT_MAX -> plugin.messages().send(rp, "rebirth-not-max", "max", plugin.math().maxLevel());
                    case MAX_REBIRTHS -> plugin.messages().send(rp, "rebirth-max");
                    default -> { }
                }
                return true;
            }
            Player target = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : s instanceof Player p ? p : null;
            if (target == null) {
                say(s, "&#FF6B6B✘ /level <người>");
                return true;
            }
            if (a.length == 0 && s instanceof Player p) {
                GenMenuApi.openMenu(p);
                return true;
            }
            Store.Data d = plugin.store().get(target.getUniqueId());
            plugin.messages().send(s, "level-show", "player", target.getName(), "level", d.level,
                    "exp", plugin.expText(target), "rebirths", d.rebirths);
            return true;
        }
        if (!s.hasPermission("genlevel.admin")) {
            say(s, "&#FF6B6B✘ Bạn không có quyền");
            return true;
        }
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "exp", "setlevel", "reset" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) {
                    say(s, "&#FF6B6B✘ Người chơi không online");
                    return true;
                }
                Store.Data d = plugin.store().get(t.getUniqueId());
                if (sub.equals("exp")) {
                    plugin.addExp(t, a.length > 2 ? parse(a[2]) : 0);
                } else if (sub.equals("setlevel")) {
                    d.level = Math.max(1, Math.min(plugin.math().maxLevel(), a.length > 2 ? (int) parse(a[2]) : 1));
                    d.exp = 0;
                    plugin.store().save(t.getUniqueId());
                } else {
                    d.level = 1;
                    d.exp = 0;
                    d.rebirths = 0;
                    d.freeClaimed.clear();
                    d.premiumClaimed.clear();
                    plugin.store().save(t.getUniqueId());
                }
                say(s, "&#7CFC9A✔ " + t.getName() + ": level " + d.level + " (" + plugin.expText(t) + ")");
            }
            case "wipe" -> {
                if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
                    say(s, "&#FFD166(!) Xoá level / EXP / rebirth / BattlePass của mọi người (mùa mới): /genlevel wipe confirm");
                } else {
                    plugin.store().wipe();
                    say(s, "&#7CFC9A✔ Đã xoá dữ liệu level");
                }
            }
            case "reload" -> {
                plugin.reload();
                say(s, "&#7CFC9A✔ Đã nạp lại GenLevel");
            }
            default -> {
                say(s, "&#FFD166GenLevel");
                say(s, "&e/genlevel exp <người> <số> &7| &esetlevel <người> <level> &7| &ereset <người>");
                say(s, "&e/genlevel wipe confirm &7| &ereload");
            }
        }
        return true;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (command.getName().equalsIgnoreCase("level")) {
            if (a.length == 1) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (s.hasPermission("genlevel.admin")) {
            if (a.length == 1) out.addAll(List.of("exp", "setlevel", "reset", "wipe", "reload"));
            else if (a.length == 2) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}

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

    /** Players who typed /rebirth once: the second /rebirth before this time (ms) does it. */
    private final java.util.Map<java.util.UUID, Long> confirm = new java.util.HashMap<>();

    private void rebirth(Player p) {
        GenLevelPlugin.RebirthResult why = plugin.canRebirth(p);
        if (why == GenLevelPlugin.RebirthResult.OK) {
            Long until = confirm.get(p.getUniqueId());
            int seconds = Math.max(0, plugin.cfg().integer("rebirth.confirm-seconds", 15));
            if (seconds > 0 && (until == null || until < System.currentTimeMillis())) {
                confirm.put(p.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
                plugin.messages().send(p, "rebirth-confirm", "seconds", seconds,
                        "rebirths", plugin.store().get(p.getUniqueId()).rebirths + 1);
                return;
            }
            confirm.remove(p.getUniqueId());
            why = plugin.rebirth(p);
        }
        switch (why) {
            case NOT_MAX -> plugin.messages().send(p, "rebirth-not-max", "max", plugin.math().maxLevel());
            case UNCLAIMED -> plugin.messages().send(p, "rebirth-unclaimed", "count", plugin.claimable(p));
            case MAX_REBIRTHS -> plugin.messages().send(p, "rebirth-max");
            case TODAY -> plugin.messages().send(p, "rebirth-today",
                    "time", com.dex.gencore.season.WeekClock.duration(plugin.daily().msToMidnight()));
            default -> { }
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (command.getName().equalsIgnoreCase("rebirth")) {
            if (s instanceof Player rp) rebirth(rp);
            else say(s, "&#FF6B6B✘ Chỉ người chơi dùng được lệnh này");
            return true;
        }
        if (command.getName().equalsIgnoreCase("level")) {
            // /level rebirth = /rebirth: back to level 1 at the max level with every reward claimed
            if (a.length > 0 && a[0].equalsIgnoreCase("rebirth") && s instanceof Player rp) {
                rebirth(rp);
                return true;
            }
            Player target = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : s instanceof Player p ? p : null;
            if (target == null) {
                say(s, "&#FF6B6B✘ /level <người>");
                return true;
            }
            if (a.length == 0 && s instanceof Player p) {
                if (!GenMenuApi.openTab(p, "level")) GenMenuApi.openMenu(p);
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
                    d.rebirthDay = -1;
                    d.freeClaimed.clear();
                    d.premiumClaimed.clear();
                    plugin.store().save(t.getUniqueId());
                }
                say(s, "&#7CFC9A✔ " + t.getName() + ": level " + d.level + " (" + plugin.expText(t) + ")");
            }
            case "killstreak", "ks" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) {
                    say(s, "&#FF6B6B✘ /genlevel killstreak <người> <số|reset> &7(người phải online)");
                    return true;
                }
                if (a.length > 2) {
                    int n = a[2].equalsIgnoreCase("reset") ? 0 : (int) Math.max(0, parse(a[2]));
                    plugin.killstreaks().set(t, n);
                }
                say(s, "&#7CFC9AKill streak của &f" + t.getName() + "&#7CFC9A: &f"
                        + plugin.killstreaks().current(t.getUniqueId()));
            }
            case "daily" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) {
                    say(s, "&#FF6B6B✘ /genlevel daily <người> <kills <số>|streak <số>|reset> &7(người phải online)");
                    return true;
                }
                DailyKills dk = plugin.daily();
                String op = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
                int n = a.length > 3 ? (int) Math.max(0, parse(a[3])) : 0;
                switch (op) {
                    case "kills" -> dk.setKills(t.getUniqueId(), n);
                    case "streak" -> dk.setStreak(t.getUniqueId(), n);
                    case "reset" -> dk.reset(t.getUniqueId());
                    default -> {
                    }
                }
                int c = dk.challenge(t.getUniqueId());
                say(s, "&#7CFC9ADaily Kill của &f" + t.getName() + "&#7CFC9A: thử thách &f" + c + " &7- &f"
                        + dk.killsToday(t.getUniqueId()) + "/" + dk.target(t.getUniqueId(), c) + " kill &7- chuỗi &f"
                        + dk.streak(t.getUniqueId()) + " ngày" + (dk.doneToday(t.getUniqueId()) ? " &a(xong hôm nay)" : ""));
            }
            case "premium" -> {
                if (a.length < 2) {
                    say(s, "&#FF6B6B✘ /genlevel premium <người> [on|off]");
                    return true;
                }
                org.bukkit.OfflinePlayer t = Bukkit.getPlayerExact(a[1]);
                if (t == null) t = Bukkit.getOfflinePlayerIfCached(a[1]);
                if (t == null) {
                    say(s, "&#FF6B6B✘ Không tìm thấy người chơi: &f" + a[1]);
                    return true;
                }
                if (a.length > 2) {
                    String v = a[2].toLowerCase(Locale.ROOT);
                    if (!v.equals("on") && !v.equals("off")) {
                        say(s, "&#FF6B6B✘ /genlevel premium <người> [on|off]");
                        return true;
                    }
                    plugin.premium(t.getUniqueId(), v.equals("on"));
                }
                say(s, "&#7CFC9APremium Pass mùa này của &f" + t.getName() + "&#7CFC9A: &f"
                        + (plugin.store().get(t.getUniqueId()).premium ? "có" : "không"));
            }
            case "wipe" -> {
                if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
                    say(s, "&#FFD166(!) Xoá level / EXP / rebirth / quà pass / Premium của mọi người (mùa mới, tự chạy khi "
                            + "/genadmin season end): /genlevel wipe confirm");
                } else {
                    plugin.wipeSeason();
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
                say(s, "&e/genlevel killstreak <người> <số|reset> &7- chuỗi hạ gục hiện tại (chỉ là số, không có quà)");
                say(s, "&e/genlevel daily <người> <kills <số>|streak <số>|reset> &7- Daily Kill (kills đủ số = xong"
                        + " thử thách hôm nay, người chơi vào menu nhận; streak chỉ ghi số ngày, không có quà)");
                say(s, "&e/genlevel premium <người> [on|off] &7- Premium Pass mùa này");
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
            if (a.length == 1) out.addAll(List.of("exp", "setlevel", "reset", "killstreak", "daily", "premium", "wipe", "reload"));
            else if (a.length == 2) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            else if (a.length == 3 && a[0].equalsIgnoreCase("daily")) out.addAll(List.of("kills", "streak", "reset"));
            else if (a.length == 3 && a[0].equalsIgnoreCase("premium")) out.addAll(List.of("on", "off"));
            else if (a.length == 3 && a[0].toLowerCase(Locale.ROOT).startsWith("k")) out.add("reset");
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}

package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Daily Kill Challenge ({@code daily.yml}): one kill target per day, growing with the level. Completing days in a
 * row moves through challenges 1-7 (then starts again); missing a day goes back to challenge 1. A new day starts at
 * 00:00 of {@code daily.yml timezone}. Reaching the target only makes the reward claimable: the player claims it in
 * the tab (rewards roll their chance then). Stored in GenCore's lifetime profile ({@code daily.*}).
 */
public final class DailyKills {

    private static final String DATE = "daily.date";
    private static final String KILLS = "daily.kills";
    private static final String STREAK = "daily.streak";
    private static final String DONE = "daily.done";
    /** Completed challenges not claimed yet ("3,4"). */
    private static final String PENDING = "daily.pending";
    public static final String HIGHEST = "highest-daily-streak";

    private final GenLevelPlugin plugin;

    public DailyKills(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.dailyCfg();
    }

    /** "challenges" (each reward rolls its own chance) or the hand-edited old "days" (pick: one / all). */
    private String root() {
        return plugin.dailyRoot();
    }

    private boolean oldDays() {
        return root().equals("days");
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(cfg().str("timezone", "Asia/Ho_Chi_Minh"));
        } catch (Exception ex) {
            return ZoneId.systemDefault();
        }
    }

    long today() {
        return LocalDate.now(zone()).toEpochDay();
    }

    /** Milliseconds until the next 00:00 of the timezone (a new day). */
    long msToMidnight() {
        var now = java.time.ZonedDateTime.now(zone());
        return java.time.Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(zone())).toMillis();
    }

    private long num(UUID p, String k, long fallback) {
        String v = GenMenuApi.profile(p, k);
        if (v == null) return fallback;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ admin (/genlevel daily)

    /** Kills of today's challenge; reaching its target completes it (claimable in the tab, nothing given). */
    public void setKills(UUID p, int kills) {
        GenMenuApi.profile(p, DATE, today());
        GenMenuApi.profile(p, KILLS, Math.max(0, kills));
        if (!doneToday(p) && kills >= target(p, challenge(p))) complete(p);
    }

    /** Days completed in a row; today's challenge becomes number streak + 1 (not completed today). */
    public void setStreak(UUID p, int streak) {
        GenMenuApi.profile(p, STREAK, Math.max(0, streak));
        GenMenuApi.profile(p, DONE, streak > 0 ? today() - 1 : null);
    }

    public void reset(UUID p) {
        for (String k : new String[]{DATE, KILLS, STREAK, DONE, PENDING}) GenMenuApi.profile(p, k, null);
    }

    /** Completed challenges waiting to be claimed (a number twice = claimable twice). */
    public List<Integer> pending(UUID p) {
        List<Integer> out = new ArrayList<>();
        String s = GenMenuApi.profile(p, PENDING);
        if (s == null || s.isBlank()) return out;
        for (String x : s.split(",")) {
            try {
                out.add(Integer.parseInt(x.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return out;
    }

    private void pending(UUID p, List<Integer> list) {
        StringBuilder sb = new StringBuilder();
        for (int i : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i);
        }
        GenMenuApi.profile(p, PENDING, sb.length() == 0 ? null : sb.toString());
    }

    /** Today's challenge is done: streak +1, the reward becomes claimable in the tab. */
    private void complete(UUID u) {
        int challenge = challenge(u);
        int streak = streak(u) + 1;
        GenMenuApi.profile(u, STREAK, streak);
        GenMenuApi.profile(u, DONE, today());
        GenMenuApi.maxStat(u, HIGHEST, streak);
        GenMenuApi.addStat(u, "daily-completed", 1);
        List<Integer> p = pending(u);
        p.add(challenge);
        pending(u, p);
        Player online = Bukkit.getPlayer(u);
        if (online != null) plugin.messages().send(online, "daily-complete", "challenge", challenge, "streak", streak);
    }

    /** Claims a completed challenge: rolls and gives its rewards (and the 7-day bonus for challenge 7). */
    private boolean claim(Player player, int challenge) {
        UUID u = player.getUniqueId();
        List<Integer> p = pending(u);
        if (!p.remove((Integer) challenge)) return false;
        pending(u, p);
        for (Cfg r : roll(challenge)) {
            for (String c : r.list("commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", player.getName()));
            }
            plugin.messages().send(player, "daily-reward", "reward", r.str("name", "?"));
        }
        if (challenge == 7) {
            for (String c : cfg().list(oldDays() ? "streak-bonus.commands" : "week-bonus.commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", player.getName()));
            }
            plugin.messages().send(player, "daily-bonus");
        }
        return true;
    }

    /** Days completed in a row (0 after a missed day). */
    public int streak(UUID p) {
        long done = num(p, DONE, Long.MIN_VALUE);
        if (done < today() - 1) return 0;
        return (int) num(p, STREAK, 0);
    }

    public boolean doneToday(UUID p) {
        return num(p, DONE, Long.MIN_VALUE) == today();
    }

    public int killsToday(UUID p) {
        return num(p, DATE, Long.MIN_VALUE) == today() ? (int) num(p, KILLS, 0) : 0;
    }

    /** The challenge number of today (1-7). */
    public int challenge(UUID p) {
        int s = streak(p);
        if (doneToday(p)) s--;
        return Math.floorMod(s, 7) + 1;
    }

    public int target(UUID p, int challenge) {
        int level = plugin.store().get(p).level;
        int t = cfg().integer("target.base", 5) + cfg().integer("target.per-level", 1) * (level - 1)
                + cfg().integer("target.per-day", 2) * (challenge - 1);
        return Math.max(1, Math.min(cfg().integer("target.max", 75), t));
    }

    public void kill(Player killer) {
        UUID u = killer.getUniqueId();
        if (doneToday(u)) return;
        long day = today();
        int kills = killsToday(u) + 1;
        GenMenuApi.profile(u, DATE, day);
        GenMenuApi.profile(u, KILLS, kills);
        int challenge = challenge(u);
        int target = target(u, challenge);
        if (kills < target) {
            if (cfg().bool("actionbar", true)) plugin.messages().actionbar(killer, "daily-progress", "kills", kills, "target", target);
            return;
        }
        complete(u);
    }

    /**
     * Rewards won: {@code pick: one} (Pika: the chances are weights, one reward is drawn), otherwise every reward
     * rolls its own chance.
     */
    private List<Cfg> roll(int challenge) {
        List<Cfg> all = new ArrayList<>();
        for (String id : cfg().keys(root() + "." + challenge + ".rewards")) {
            Cfg r = cfg().section(root() + "." + challenge + ".rewards." + id);
            if (r != null) all.add(r);
        }
        List<Cfg> out = new ArrayList<>();
        if (oldDays() && cfg().str("pick", "one").equalsIgnoreCase("one")) {
            double total = 0;
            for (Cfg r : all) total += Math.max(0, r.num("chance", 0));
            double x = ThreadLocalRandom.current().nextDouble(Math.max(total, 1e-9));
            for (Cfg r : all) {
                x -= Math.max(0, r.num("chance", 0));
                if (x < 0) {
                    out.add(r);
                    break;
                }
            }
            return out;
        }
        for (Cfg r : all) if (ThreadLocalRandom.current().nextDouble(100) < r.num("chance", 100)) out.add(r);
        return out;
    }

    // ------------------------------------------------------------------ tab

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "daily-kill";
            }

            @Override
            public ItemStack icon(Player viewer) {
                UUID u = viewer.getUniqueId();
                return Icons.of(plugin.gui(), "tabs.daily-kill", Material.CROSSBOW, "streak", streak(u),
                        "highest", (long) GenMenuApi.stat(u, HIGHEST),
                        "ks", plugin.killstreaks().current(u), "ks_highest", (long) GenMenuApi.stat(u, Killstreaks.HIGHEST));
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("tabs.daily-kill.title", "Quà thử thách hạ gục");
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                var lay = com.dex.gencore.gui.Layout.tab(plugin.gui(), "daily");
                UUID u = viewer.getUniqueId();
                int today = challenge(u);
                boolean done = doneToday(u);
                List<Integer> pending = pending(u);
                for (int day = 1; day <= 7; day++) {
                    int target = target(u, day);
                    String state = pending.contains(day) ? "ready"
                            : day < today || (day == today && done) ? "done" : day == today ? "today" : "locked";
                    Object[] ph = {"day", day, "kills", day == today ? killsToday(u) : target, "target", target};
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("daily.lore-" + state), ph));
                    if (!state.equals("locked")) {
                        for (String id : cfg().keys(root() + "." + day + ".rewards")) {
                            Cfg r = cfg().section(root() + "." + day + ".rewards." + id);
                            lore.add(Text.fill(plugin.gui().str("daily.reward-line", " &7&l◦&7 &6(%chance%%) %name%"),
                                    "chance", com.dex.gencore.util.Numbers.format(r.num("chance", 100)),
                                    "name", r.str("name", id)));
                        }
                        if (day == 7 && !oldDays()) {
                            for (String n : cfg().list("week-bonus.names")) {
                                lore.add(Text.fill(plugin.gui().str("daily.bonus-line", " &7&l◦&7 &6(thưởng 7 ngày) %name%"),
                                        "name", n));
                            }
                        }
                    }
                    Material fallback = switch (state) {
                        case "done" -> Material.LIME_STAINED_GLASS_PANE;
                        case "today" -> Material.MINECART;
                        case "ready" -> Material.CHEST_MINECART;
                        default -> Material.RED_STAINED_GLASS_PANE;
                    };
                    Material m = Icons.material(plugin.gui().str("daily.material-" + state, fallback.name()), fallback);
                    ItemStack item = Icons.of(m, Text.fill(plugin.gui().str("daily.name-" + state,
                            "&eThử thách hạ gục: %day%"), ph), lore);
                    if (state.equals("ready")) Ui.glint(item);
                    final int d = day;
                    pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('D', day - 1)), item, click -> {
                        if (click != org.bukkit.event.inventory.ClickType.LEFT) return;
                        if (claim(viewer, d)) {
                            com.dex.gencore.GenCorePlugin.instance().sounds().success(viewer);
                        } else {
                            plugin.messages().send(viewer, "daily-not-ready");
                            com.dex.gencore.GenCorePlugin.instance().sounds().error(viewer);
                        }
                        pane.redraw();
                    });
                }
                pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('I')), Icons.of(plugin.gui(), "daily.info", Material.BOOK), null);
                pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('S')), Icons.of(plugin.gui(), "daily.stats", Material.ENCHANTED_BOOK, "streak", streak(u),
                        "highest", (long) GenMenuApi.stat(u, HIGHEST)), null);
            }
        };
    }
}

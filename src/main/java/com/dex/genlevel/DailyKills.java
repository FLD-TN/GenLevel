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
 * row moves through challenges 1-7 (then starts again); missing a day goes back to challenge 1. Rewards roll their
 * chance when the target is reached. Stored in GenCore's lifetime profile ({@code daily.*}).
 */
public final class DailyKills {

    private static final String DATE = "daily.date";
    private static final String KILLS = "daily.kills";
    private static final String STREAK = "daily.streak";
    private static final String DONE = "daily.done";
    public static final String HIGHEST = "highest-daily-streak";

    private final GenLevelPlugin plugin;

    public DailyKills(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.dailyCfg();
    }

    private long today() {
        ZoneId z;
        try {
            z = ZoneId.of(cfg().str("timezone", "Asia/Ho_Chi_Minh"));
        } catch (Exception ex) {
            z = ZoneId.systemDefault();
        }
        return LocalDate.now(z).toEpochDay();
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

    /** Kills of today's challenge (the challenge completes on the next kill if it reaches the target). */
    public void setKills(UUID p, int kills) {
        GenMenuApi.profile(p, DATE, today());
        GenMenuApi.profile(p, KILLS, Math.max(0, kills));
    }

    /** Days completed in a row; today's challenge becomes number streak + 1 (not completed today). */
    public void setStreak(UUID p, int streak) {
        GenMenuApi.profile(p, STREAK, Math.max(0, streak));
        GenMenuApi.profile(p, DONE, streak > 0 ? today() - 1 : null);
    }

    public void reset(UUID p) {
        for (String k : new String[]{DATE, KILLS, STREAK, DONE}) GenMenuApi.profile(p, k, null);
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
        int streak = streak(u) + 1;
        GenMenuApi.profile(u, STREAK, streak);
        GenMenuApi.profile(u, DONE, day);
        GenMenuApi.maxStat(u, HIGHEST, streak);
        GenMenuApi.addStat(u, "daily-completed", 1);
        plugin.messages().send(killer, "daily-complete", "challenge", challenge, "streak", streak);
        for (Cfg r : roll(challenge)) {
            for (String c : r.list("commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", killer.getName()));
            }
            plugin.messages().send(killer, "daily-reward", "reward", r.str("name", "?"));
        }
        if (challenge == 7) {
            for (String c : cfg().list("streak-bonus.commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", killer.getName()));
            }
            plugin.messages().send(killer, "daily-bonus");
        }
    }

    /**
     * Rewards won: {@code pick: one} (Pika: the chances are weights, one reward is drawn), otherwise every reward
     * rolls its own chance.
     */
    private List<Cfg> roll(int challenge) {
        List<Cfg> all = new ArrayList<>();
        for (String id : cfg().keys("days." + challenge + ".rewards")) {
            Cfg r = cfg().section("days." + challenge + ".rewards." + id);
            if (r != null) all.add(r);
        }
        List<Cfg> out = new ArrayList<>();
        if (cfg().str("pick", "one").equalsIgnoreCase("one")) {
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
                return plugin.gui().str("tabs.daily-kill.title", "Kill Challenge Rewards");
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                var lay = com.dex.gencore.gui.Layout.tab(plugin.gui(), "daily");
                UUID u = viewer.getUniqueId();
                int today = challenge(u);
                boolean done = doneToday(u);
                for (int day = 1; day <= 7; day++) {
                    int target = target(u, day);
                    String state = day < today || (day == today && done) ? "done" : day == today ? "today" : "locked";
                    Object[] ph = {"day", day, "kills", day == today ? killsToday(u) : target, "target", target};
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("daily.lore-" + state), ph));
                    if (!state.equals("locked")) {
                        for (String id : cfg().keys("days." + day + ".rewards")) {
                            Cfg r = cfg().section("days." + day + ".rewards." + id);
                            lore.add(Text.fill(plugin.gui().str("daily.reward-line", " &7⬩ &6(%chance%%) %name%"),
                                    "chance", com.dex.gencore.util.Numbers.format(r.num("chance", 100)),
                                    "name", r.str("name", id)));
                        }
                    }
                    Material fallback = switch (state) {
                        case "done" -> Material.LIME_STAINED_GLASS_PANE;
                        case "today" -> Material.MINECART;
                        default -> Material.RED_STAINED_GLASS_PANE;
                    };
                    Material m = Icons.material(plugin.gui().str("daily.material-" + state, fallback.name()), fallback);
                    ItemStack item = Icons.of(m, Text.fill(plugin.gui().str("daily.name-" + state,
                            "&e&lKill Challenge: %day%"), ph), lore);
                    pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('D', day - 1)), item, null);
                }
                pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('I')), Icons.of(plugin.gui(), "daily.info", Material.BOOK), null);
                pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('S')), Icons.of(plugin.gui(), "daily.stats", Material.ENCHANTED_BOOK, "streak", streak(u),
                        "highest", (long) GenMenuApi.stat(u, HIGHEST)), null);
            }
        };
    }
}

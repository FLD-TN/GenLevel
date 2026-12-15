package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Messages;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * GenPvP levels: ELO-style EXP from kills, level rewards (armor trims...), Weekly Top points for level-ups, a free
 * and a premium BattlePass track (the pass gives no EXP), rebirth at the top level. Everything ends with the season.
 */
public final class GenLevelPlugin extends JavaPlugin implements Listener {

    /** data/{@code name}: written by the plugin, not edited by hand; a file of the old flat layout is moved there. */
    public java.io.File dataFile(String name) {
        java.io.File data = new java.io.File(getDataFolder(), "data");
        java.io.File now = new java.io.File(data, name);
        if (!now.exists()) {
            for (String s : new String[]{"", "-wal", "-shm", "-journal"}) {
                java.io.File old = new java.io.File(getDataFolder(), name + s);
                if (!old.isFile()) continue;
                try {
                    java.nio.file.Files.createDirectories(data.toPath());
                    java.nio.file.Files.move(old.toPath(), new java.io.File(data, name + s).toPath());
                } catch (java.io.IOException ex) {
                    getLogger().warning("Cannot move " + name + s + " to data/: " + ex.getMessage());
                }
            }
            if (!data.exists() && !data.mkdirs()) getLogger().warning("Cannot create the data folder");
        }
        return now;
    }


    /** A reward of the pass: shown item and console commands. */
    public record Reward(String name, Material material, List<String> lore, List<String> commands) {
    }

    private volatile Cfg cfg;
    private volatile Cfg gui;
    private volatile Messages messages;
    private volatile LevelMath math;
    private volatile Cfg dailyCfg;
    /** "challenges" (rewards of 19/11/2026) or "days" when the server's old days section was edited by hand. */
    private volatile String dailyRoot = "challenges";
    private Killstreaks killstreaks;
    private DailyKills daily;
    private Bounties bounties;
    private final Map<Integer, Reward> free = new HashMap<>();
    private final Map<Integer, Reward> premium = new HashMap<>();
    private Store store;
    /** killer|victim -> kill times (anti farm) */
    private final Map<String, Deque<Long>> recentKills = new HashMap<>();
    private Object papi;

    @Override
    public void onEnable() {
        store = new Store(getLogger());
        try {
            store.open(dataFile("genlevel.db"));
        } catch (Exception ex) {
            getLogger().log(Level.SEVERE, "Could not open genlevel.db, GenLevel is disabled", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        reload();
        killstreaks = new Killstreaks(this);
        daily = new DailyKills(this);
        bounties = new Bounties(this);
        getServer().getPluginManager().registerEvents(this, this);
        // reminder of unclaimed level / daily kill rewards (owner 30/11/2026): on join and every reminder.minutes
        getServer().getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
                Player p = event.getPlayer();
                getServer().getScheduler().runTaskLater(GenLevelPlugin.this, () -> remind(p),
                        Math.max(1, cfg.integer("reminder.join-delay-seconds", 5)) * 20L);
            }
        }, this);
        long every = Math.max(1, cfg.integer("reminder.minutes", 10)) * 1200L;
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(this::remind), every, every);
        for (var e : java.util.Map.<String, org.bukkit.command.TabExecutor>of("bounty", bounties).entrySet()) {
            var pc = getCommand(e.getKey());
            if (pc != null) {
                pc.setExecutor(e.getValue());
                pc.setTabCompleter(e.getValue());
            }
        }
        LevelCommand cmd = new LevelCommand(this);
        for (String c : List.of("level", "genlevel", "rebirth")) {
            var pc = getCommand(c);
            if (pc != null) {
                pc.setExecutor(cmd);
                pc.setTabCompleter(cmd);
            }
        }
        GenMenuApi.onSeasonEnd(seasonEnd);
        for (Player p : Bukkit.getOnlinePlayers()) passPermission(p);
        String group = cfg.str("menu.group", "progression");
        GenMenuApi.registerTab(group, new LevelTab(this));
        GenMenuApi.registerTab(group, daily.tab());
        GenMenuApi.registerTab(group, bounties.tab());
        ProfileTab profile = new ProfileTab(this);
        GenMenuApi.registerTab(group, profile);
        var pcmd = getCommand("profile");
        if (pcmd != null) {
            pcmd.setExecutor(profile);
            pcmd.setTabCompleter(profile);
        }
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                PapiHook hook = new PapiHook(this);
                if (hook.register()) papi = hook;
            } catch (Throwable t) {
                getLogger().log(Level.WARNING, "Could not register PlaceholderAPI expansion", t);
            }
        }
        getLogger().info("GenLevel " + getPluginMeta().getVersion() + " enabled: max level " + math.maxLevel());
    }

    @Override
    public void onDisable() {
        try {
            GenMenuApi.removeSeasonEndHook(seasonEnd);
            for (String id : List.of("level", "killstreak", "daily-kill", "bounty", "profile")) {
                GenMenuApi.unregisterTab(id);
            }
        } catch (Throwable ignored) {
            // GenCore already gone
        }
        if (papi != null) {
            try {
                ((PapiHook) papi).stopCache();
                ((PapiHook) papi).unregister();
            } catch (Throwable ignored) {
                // gone
            }
        }
        if (store != null) store.close();
    }

    public void reload() {
        cfg = Cfg.load(this, "config.yml");
        gui = Cfg.load(this, "gui.yml");
        messages = new Messages(Cfg.load(this, "messages.yml"));
        dailyCfg = Cfg.load(this, "daily.yml");
        dailyRoot = pickDailyRoot();
        math = new LevelMath(cfg.num("levels.base-exp", 100), cfg.num("levels.exponent", 1.4),
                Math.max(2, cfg.integer("levels.max-level", 50)), cfg.num("exp.kill", 25),
                Math.max(1, cfg.integer("exp.no-exp-level-gap", 7)), cfg.num("exp.step-per-level", 0.1),
                cfg.num("exp.min-factor", 0.3), cfg.num("exp.max-factor", 2));
        Cfg pass = Cfg.load(this, "battlepass.yml");
        free.clear();
        premium.clear();
        for (String k : pass.keys("levels")) {
            try {
                int level = Integer.parseInt(k.trim());
                Reward f = reward(pass.section("levels." + k + ".free"));
                Reward p = reward(pass.section("levels." + k + ".premium"));
                if (f != null) free.put(level, f);
                if (p != null) premium.put(level, p);
            } catch (NumberFormatException ex) {
                getLogger().warning("[battlepass.yml] level '" + k + "' is not a number");
            }
        }
    }

    private static Reward reward(Cfg c) {
        if (c == null) return null;
        Material m = Material.matchMaterial(c.str("material", "CHEST"));
        return new Reward(c.str("name", "Reward"), m == null ? Material.CHEST : m, c.list("lore"), c.list("commands"));
    }

    // ------------------------------------------------------------------ streaks, daily challenge, bounties

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathExtras(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        try {
            killstreaks.died(victim);
            if (killer == null || killer.equals(victim)) return;
            boolean ip = sameIp(killer, victim) && cfg.bool("exp.block-same-ip", true);
            bounties.killed(victim, killer, ip);
            if (ip) return;
            // the same victim again and again (alts, boosting): no streak, no daily kill, no EXP
            if (farming(killer.getUniqueId(), victim.getUniqueId())) {
                messages.actionbar(killer, "exp-farm");
                return;
            }
            killstreaks.kill(killer);
            daily.kill(killer);
            long exp = math.killExp(store.get(killer.getUniqueId()).level, store.get(victim.getUniqueId()).level);
            if (exp <= 0) {
                messages.actionbar(killer, "exp-too-weak");
                return;
            }
            addExp(killer, exp);
            messages.actionbar(killer, "exp-gained", "exp", exp);
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Kill rewards failed", t);
        }
    }

    // ------------------------------------------------------------------ EXP

    private static boolean sameIp(Player a, Player b) {
        InetSocketAddress x = a.getAddress();
        InetSocketAddress y = b.getAddress();
        return x != null && y != null && x.getAddress() != null && y.getAddress() != null
                && x.getAddress().getHostAddress().equals(y.getAddress().getHostAddress());
    }

    /** More than {@code exp.pair-max-kills} kills of the same victim in {@code exp.pair-window-minutes}. */
    private boolean farming(UUID killer, UUID victim) {
        long window = cfg.integer("exp.pair-window-minutes", 10) * 60_000L;
        int max = cfg.integer("exp.pair-max-kills", 3);
        long now = System.currentTimeMillis();
        if (recentKills.size() > 500) {
            // pairs with no kill in the window are forgotten (the map never grows for ever)
            recentKills.values().removeIf(d -> d.isEmpty() || now - d.peekLast() > window);
        }
        Deque<Long> times = recentKills.computeIfAbsent(killer + "|" + victim, k -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() > window) times.pollFirst();
        times.addLast(now);
        return times.size() > max;
    }

    /** Adds EXP (kills, staff); levels up and runs the level rewards. */
    public void addExp(Player p, long amount) {
        Store.Data d = store.get(p.getUniqueId());
        LevelMath.Progress r = math.add(d.level, d.exp, amount);
        int from = d.level;
        d.level = r.level();
        d.exp = r.exp();
        store.save(p.getUniqueId());
        for (int lv = from + 1; lv <= r.level(); lv++) levelUp(p, lv);
    }

    /** "(/level) ..." / "(/dailykill) ..." while rewards wait, "(/rebirth) ..." at the max level. */
    private void remind(Player p) {
        if (!p.isOnline() || !cfg.bool("reminder.enabled", true)) return;
        if (claimable(p) > 0) messages.send(p, "remind-level");
        if (daily != null && !daily.pending(p.getUniqueId()).isEmpty()) messages.send(p, "remind-daily");
        // owner 15/12/2026: at the max level (not after the last rebirth allowed), same schedule as above
        RebirthResult why = canRebirth(p);
        if (why == RebirthResult.OK || why == RebirthResult.UNCLAIMED) {
            messages.send(p, "remind-rebirth", "max", math.maxLevel());
        }
    }

    private void levelUp(Player p, int level) {
        messages.send(p, "level-up", "level", level);
        // a level with a reward of the pass (free, or premium for a pass owner)
        if (free.containsKey(level) || (premium.containsKey(level) && premium(p))) {
            messages.send(p, "level-reward-unlocked", "level", level);
        }
        messages.title(p, "level-up-title", "level", level);
        p.playSound(p.getLocation(), "minecraft:entity.player.levelup", 1f, 1f);
        for (String c : cfg.list("levels.every-level-commands")) run(c, p, level);
        for (String c : cfg.list("levels.rewards." + level)) run(c, p, level);
        if (level == math.maxLevel()) messages.send(p, "max-level");
    }

    private void run(String command, Player p, int level) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(command, "player", p.getName(),
                "level", level, "rebirths", store.get(p.getUniqueId()).rebirths));
    }

    // ------------------------------------------------------------------ rebirth / pass

    public enum RebirthResult { OK, NOT_MAX, UNCLAIMED, MAX_REBIRTHS, TODAY }

    /** Why the player cannot rebirth now ({@code OK} = allowed): max level reached and every reward claimed. */
    public RebirthResult canRebirth(Player p) {
        Store.Data d = store.get(p.getUniqueId());
        if (d.level < math.maxLevel()) return RebirthResult.NOT_MAX;
        int max = cfg.integer("rebirth.max", 10);
        if (max > 0 && d.rebirths >= max) return RebirthResult.MAX_REBIRTHS;
        // one rebirth a day, back at 00:00 of daily.yml timezone (owner 15/12/2026)
        if (cfg.bool("rebirth.once-per-day", true) && daily != null && d.rebirthDay == daily.today()) return RebirthResult.TODAY;
        // every reward of the pass first (free, and premium for a pass owner) - rebirth wipes them (owner 12/12/2026)
        if (cfg.bool("rebirth.require-all-claimed", true) && claimable(p) > 0) return RebirthResult.UNCLAIMED;
        return RebirthResult.OK;
    }

    public RebirthResult rebirth(Player p) {
        RebirthResult why = canRebirth(p);
        if (why != RebirthResult.OK) return why;
        Store.Data d = store.get(p.getUniqueId());
        d.rebirths++;
        if (daily != null) d.rebirthDay = daily.today();
        d.level = 1;
        d.exp = 0;
        if (cfg.bool("rebirth.reset-pass", true)) {
            d.freeClaimed.clear();
            d.premiumClaimed.clear();
        }
        store.save(p.getUniqueId());
        for (String c : cfg.list("rebirth.commands")) run(c, p, 1);
        messages.broadcast("rebirth-done", "player", p.getName(), "rebirths", d.rebirths);
        return RebirthResult.OK;
    }

    /** Premium Pass: bought this season (genlevel.db), or the genlevel.premium permission. */
    public boolean premium(Player p) {
        return store.get(p.getUniqueId()).premium || p.hasPermission("genlevel.premium");
    }

    private final Map<UUID, org.bukkit.permissions.PermissionAttachment> passPerms = new HashMap<>();

    /** Premium of this season on / off; online players get genlevel.premium while they have it (Shop Xu "owned"). */
    public void premium(UUID player, boolean on) {
        store.get(player).premium = on;
        store.save(player);
        Player p = Bukkit.getPlayer(player);
        if (p != null) passPermission(p);
    }

    private void passPermission(Player p) {
        org.bukkit.permissions.PermissionAttachment a = passPerms.remove(p.getUniqueId());
        if (a != null) {
            try {
                p.removeAttachment(a);
            } catch (IllegalArgumentException ignored) {
                // already gone
            }
        }
        if (store.get(p.getUniqueId()).premium) {
            passPerms.put(p.getUniqueId(), p.addAttachment(this, "genlevel.premium", true));
        }
    }

    @EventHandler
    public void onPassJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        passPermission(event.getPlayer());
    }

    @EventHandler
    public void onPassQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        passPerms.remove(event.getPlayer().getUniqueId());
    }

    /** New season: levels, EXP, rebirths, claimed rewards and Premium of everybody wiped. */
    public void wipeSeason() {
        store.wipe();
        for (Player p : Bukkit.getOnlinePlayers()) passPermission(p);
    }

    private final Runnable seasonEnd = this::wipeSeason;

    public enum ClaimResult { OK, LOCKED, CLAIMED, NO_PREMIUM, NONE, PREVIOUS }

    /** The lowest level of a tier whose reward is not claimed yet ({@code Integer.MAX_VALUE} when all are). */
    public int nextUnclaimed(Player p, boolean premiumTrack) {
        Store.Data d = store.get(p.getUniqueId());
        java.util.Set<Integer> claimed = premiumTrack ? d.premiumClaimed : d.freeClaimed;
        int next = Integer.MAX_VALUE;
        for (int lv : (premiumTrack ? premium : free).keySet()) {
            if (!claimed.contains(lv) && lv < next) next = lv;
        }
        return next;
    }

    public ClaimResult claim(Player p, int level, boolean premiumTrack) {
        Reward r = (premiumTrack ? premium : free).get(level);
        if (r == null) return ClaimResult.NONE;
        Store.Data d = store.get(p.getUniqueId());
        if (d.level < level) return ClaimResult.LOCKED;
        if (premiumTrack && !premium(p)) return ClaimResult.NO_PREMIUM;
        if ((premiumTrack ? d.premiumClaimed : d.freeClaimed).contains(level)) return ClaimResult.CLAIMED;
        // rewards go in order: the lower levels of the tier first
        if (nextUnclaimed(p, premiumTrack) < level) return ClaimResult.PREVIOUS;
        (premiumTrack ? d.premiumClaimed : d.freeClaimed).add(level);
        store.save(p.getUniqueId());
        for (String c : r.commands()) run(c, p, level);
        messages.send(p, "pass-claimed", "reward", r.name(), "level", level);
        return ClaimResult.OK;
    }

    /** Rewards ready to claim (for the tab icon). */
    public int claimable(Player p) {
        Store.Data d = store.get(p.getUniqueId());
        int n = 0;
        for (int lv : free.keySet()) if (lv <= d.level && !d.freeClaimed.contains(lv)) n++;
        if (premium(p)) for (int lv : premium.keySet()) if (lv <= d.level && !d.premiumClaimed.contains(lv)) n++;
        return n;
    }

    public String progressBar(Player p) {
        Store.Data d = store.get(p.getUniqueId());
        if (d.level >= math.maxLevel()) return gui.str("bar-max", "&a■■■■■■■■■■");
        long need = math.expToNext(d.level);
        int filled = (int) Math.min(10, Math.floor(d.exp * 10.0 / need));
        return "&a" + "■".repeat(filled) + "&7" + "■".repeat(10 - filled);
    }

    public String expText(Player p) {
        Store.Data d = store.get(p.getUniqueId());
        return d.level >= math.maxLevel() ? "MAX" : Numbers.grouped(d.exp) + "/" + Numbers.grouped(math.expToNext(d.level));
    }

    // ------------------------------------------------------------------ accessors

    public Cfg cfg() {
        return cfg;
    }

    public Cfg gui() {
        return gui;
    }

    public Messages messages() {
        return messages;
    }


    /**
     * The daily rewards in use: the new "challenges", unless the server's daily.yml still has an old "days" section
     * changed by hand (an untouched one equals old-text/daily-days.yml and is ignored).
     */
    private String pickDailyRoot() {
        File f = new File(getDataFolder(), "daily.yml");
        if (!f.isFile()) return "challenges";
        org.bukkit.configuration.file.YamlConfiguration file =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(f);
        org.bukkit.configuration.ConfigurationSection days = file.getConfigurationSection("days");
        if (days == null || file.isConfigurationSection("challenges")) return "challenges";
        org.bukkit.configuration.file.YamlConfiguration old = new org.bukkit.configuration.file.YamlConfiguration();
        try (var in = getResource("old-text/daily-days.yml")) {
            if (in != null) old.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return "challenges";
        }
        org.bukkit.configuration.ConfigurationSection was = old.getConfigurationSection("days");
        if (was == null) return "challenges";
        boolean same = leaves(days).equals(leaves(was));
        if (!same) getLogger().info("daily.yml: your edited 'days' rewards are kept (delete 'days' to use the new ones)");
        return same ? "challenges" : "days";
    }

    private static java.util.Map<String, String> leaves(org.bukkit.configuration.ConfigurationSection s) {
        java.util.Map<String, String> out = new java.util.TreeMap<>();
        for (java.util.Map.Entry<String, Object> e : s.getValues(true).entrySet()) {
            if (e.getValue() instanceof org.bukkit.configuration.ConfigurationSection) continue;
            // the English name of an older jar counts as untouched too
            if (e.getKey().equals("3.rewards.mining.name")) continue;
            out.put(e.getKey(), String.valueOf(e.getValue()));
        }
        return out;
    }

    public String dailyRoot() {
        return dailyRoot;
    }

    public Cfg dailyCfg() {
        return dailyCfg;
    }

    public Killstreaks killstreaks() {
        return killstreaks;
    }

    public DailyKills daily() {
        return daily;
    }

    public LevelMath math() {
        return math;
    }

    public Store store() {
        return store;
    }

    public Map<Integer, Reward> freeRewards() {
        return free;
    }

    public Map<Integer, Reward> premiumRewards() {
        return premium;
    }
}

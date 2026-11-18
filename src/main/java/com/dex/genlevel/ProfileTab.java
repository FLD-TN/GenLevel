package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code profile} (Pika "Profile of &lt;name&gt;"): 4 = the head, 6 = view other profiles ({@code /profile <player>}),
 * 21 Personal, 22 Wealth, 23 Usable Items, 24 Combat, 25 Progression, 32 Team, 50 Time Range. Stats are read in the
 * chosen time range ({@code profile.time-ranges}: lifetime / daily / weekly / monthly, GenCore keeps all of them).
 * A click on a stat item shows the leaderboards ({@code profile.boards}).
 */
public final class ProfileTab implements MenuTab, TabExecutor {

    private final GenLevelPlugin plugin;
    /** viewer -> board shown ("" = the list of boards). Absent = the profile. */
    private final Map<UUID, String> board = new HashMap<>();
    /** viewer -> player whose profile is shown (absent = own). */
    private final Map<UUID, UUID> target = new HashMap<>();
    /** viewer -> index in profile.time-ranges. */
    private final Map<UUID, Integer> range = new HashMap<>();

    public ProfileTab(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "profile";
    }

    @Override
    public void left(Player viewer) {
        board.remove(viewer.getUniqueId());
        target.remove(viewer.getUniqueId());
    }

    private UUID who(Player viewer) {
        return target.getOrDefault(viewer.getUniqueId(), viewer.getUniqueId());
    }

    @Override
    public ItemStack icon(Player viewer) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        return Ui.head(viewer.getUniqueId(), gui().str("tabs.profile.name", "&bHồ sơ"),
                Ui.fill(gui().list("tabs.profile.lore"), "level", d.level, "exp", Numbers.grouped(d.exp)));
    }

    @Override
    public String title(Player viewer) {
        return Text.fill(gui().str("tabs.profile.title", "Hồ sơ của %player%"), "player", Ui.name(who(viewer)));
    }

    // ------------------------------------------------------------------ /profile [player]

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        UUID t = p.getUniqueId();
        if (args.length > 0) {
            OfflinePlayer o = Bukkit.getPlayerExact(args[0]);
            if (o == null) o = Bukkit.getOfflinePlayerIfCached(args[0]);
            if (o == null || (!o.hasPlayedBefore() && !o.isOnline())) {
                plugin.messages().send(p, "profile-no-player", "player", args[0]);
                return true;
            }
            t = o.getUniqueId();
        }
        // close first: closing the old menu calls left(), which forgets the shown player
        p.closeInventory();
        board.remove(p.getUniqueId());
        if (!t.equals(p.getUniqueId())) target.put(p.getUniqueId(), t);
        GenMenuApi.openTab(p, "profile");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o.getName().toLowerCase().startsWith(args[0].toLowerCase())) out.add(o.getName());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ stats

    private List<String> ranges() {
        List<String> r = gui().list("profile.time-ranges");
        return r.isEmpty() ? List.of("lifetime") : r;
    }

    private String rangeKey(Player viewer) {
        List<String> r = ranges();
        return r.get(Math.floorMod(range.getOrDefault(viewer.getUniqueId(), 0), r.size()));
    }

    /** lifetime / daily / weekly / monthly -> GenCore period. */
    private static String period(String range) {
        return switch (range) {
            case "daily" -> "day";
            case "weekly" -> "week";
            case "monthly" -> "month";
            default -> "lifetime";
        };
    }

    private long totalExp(Store.Data d) {
        long t = 0;
        for (int l = 1; l < d.level; l++) t += plugin.math().expToNext(l);
        return t + d.exp;
    }

    private static String hm(long seconds) {
        long h = seconds / 3600;
        long m = seconds % 3600 / 60;
        return h > 0 ? h + "h " + m + "m" : m + "m";
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        UUID me = viewer.getUniqueId();
        String b = board.get(me);
        if (b != null) {
            renderBoards(viewer, b, pane);
            return;
        }
        UUID u = who(viewer);
        OfflinePlayer op = Bukkit.getOfflinePlayer(u);
        String rk = rangeKey(viewer);
        String per = period(rk);
        String rangeName = gui().str("profile.range-names." + rk, rk);
        java.util.function.Function<String, Double> st = k -> GenMenuApi.stat(u, k, per);
        java.util.function.Function<String, String> n = k -> Numbers.grouped((long) (double) st.apply(k));
        Store.Data d = plugin.store().get(u);

        var lay = com.dex.gencore.gui.Layout.tab(gui(), "profile");
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('H')), Ui.head(u, Text.fill(gui().str("profile.head.name", "&eHồ sơ của %player%"), "player", Ui.name(u)),
                gui().list("profile.head.lore")), null);
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('O')), Icons.of(gui(), "profile.others", Material.RECOVERY_COMPASS), null);

        String first = op.getFirstPlayed() <= 0 ? "-" : DateTimeFormatter.ofPattern(gui().str("profile.date-format", "dd.MM.yyyy"))
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(op.getFirstPlayed()));
        Object[] personal = {"range", rangeName, "rank", rank(op), "first_join", first, "votes", n.apply("votes"),
                "playtime", hm((long) (double) st.apply("playtime")), "online", hm((long) (double) st.apply("online-time")),
                "keys_voting", n.apply("keys-voting"), "keys_divine", n.apply("keys-divine")};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('P')), item("profile.personal", Material.NAME_TAG, op, personal), null);

        Object[] wealth = {"range", rangeName, "balance", Numbers.money(GenMenuApi.money().balance(op)),
                "earned", Numbers.money(st.apply("money-earned")), "drops", n.apply("drops-sold")};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('W')), item("profile.wealth", Material.EMERALD, op, wealth), click -> boards(me, pane));

        Object[] usable = {"range", rangeName, "bombs", n.apply("bombs-thrown"), "tnt", n.apply("bombs-thrown.tnt"),
                "rpg", n.apply("bombs-thrown.rpg"), "c4", n.apply("bombs-thrown.c4"),
                "grenade", n.apply("bombs-thrown.grenade"), "nuke", n.apply("bombs-thrown.nuke"),
                "consumables", n.apply("tactical-used"), "bunker", n.apply("tactical-used.corner-bunker"),
                "wall", n.apply("tactical-used.defence-wall"), "tower", n.apply("tactical-used.escape-tower"),
                "recall", n.apply("tactical-used.recall-beacon"), "smoke", n.apply("tactical-used.smoke-bomb")};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('U')), item("profile.usable", Material.TNT, op, usable), click -> boards(me, pane));

        double kills = st.apply("kills");
        double deaths = st.apply("deaths");
        Object[] combat = {"range", rangeName, "kills", Numbers.grouped((long) kills), "deaths", Numbers.grouped((long) deaths),
                "kdr", Numbers.format(deaths <= 0 ? kills : Math.round(kills / deaths * 100) / 100.0),
                "koth_joined", n.apply("koth-joined"), "koth_won", n.apply("koth-won"),
                "outpost_time", outpost((long) (double) st.apply("outpost-seconds")),
                "stronghold_joined", n.apply("stronghold-joined"), "stronghold_won", n.apply("stronghold-won")};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('C')), item("profile.combat", Material.IRON_SWORD, op, combat), click -> boards(me, pane));

        Object[] progression = {"range", rangeName, "level", d.level, "exp", Numbers.grouped(totalExp(d)),
                "ks", plugin.killstreaks().current(u), "ks_highest", n.apply(Killstreaks.HIGHEST)};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('G')), item("profile.progression", Material.EXPERIENCE_BOTTLE, op, progression), click -> boards(me, pane));

        UUID clan = GenMenuApi.clanOf(u);
        long tk = 0;
        long td = 0;
        for (UUID m : GenMenuApi.clanMembers(clan)) {
            tk += (long) GenMenuApi.stat(m, "kills", per);
            td += (long) GenMenuApi.stat(m, "deaths", per);
        }
        long[] standing = clan == null ? null : GenMenuApi.teamStanding(clan);
        long shield = clan == null ? 0 : GenMenuApi.shieldLeft(clan);
        String none = gui().str("profile.none", "Không có");
        Object[] team = {"range", rangeName, "team", clan == null ? none : Text.plain(GenMenuApi.clanName(clan)),
                "points", standing == null ? "0" : Numbers.grouped(standing[0]),
                "place", standing == null || standing[1] <= 0 ? "-" : "#" + Numbers.grouped(standing[1]),
                "kills", Numbers.grouped(tk), "deaths", Numbers.grouped(td),
                "event_wins", clan == null ? "0" : orZero(GenMenuApi.profile(clan, "event-wins")),
                "shield", shield > 0 ? GenMenuApi.duration(shield) : none};
        pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('T')), item(clan == null ? "profile.team-none" : "profile.team", Material.WHITE_BANNER, op, team), null);

        List<String> rlore = new ArrayList<>(Ui.fill(gui().list("profile.range.lore"), "range", rangeName));
        List<String> rs = ranges();
        if (rs.size() > 1) {
            String next = rs.get(Math.floorMod(range.getOrDefault(me, 0) + 1, rs.size()));
            rlore.addAll(Ui.fill(gui().list("profile.range.switch"), "next", gui().str("profile.range-names." + next, next)));
        }
        pane.slot(50, Icons.of(Icons.material(gui().str("profile.range.material", "CLOCK"), Material.CLOCK),
                gui().str("profile.range.name", "&bKhoảng thời gian"), rlore), click -> {
            if (rs.size() <= 1) return;
            range.put(me, Math.floorMod(range.getOrDefault(me, 0) + 1, rs.size()));
            pane.redraw();
        });
    }

    private static String orZero(String v) {
        return v == null ? "0" : v;
    }

    private String outpost(long seconds) {
        return seconds <= 0 ? "0" : com.dex.gencore.season.WeekClock.duration(seconds * 1000);
    }

    /** Rank shown in Personal: {@code profile.rank-placeholder} (PlaceholderAPI) for the player. */
    private String rank(OfflinePlayer p) {
        String ph = gui().str("profile.rank-placeholder", "%luckperms_prefix%");
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return gui().str("profile.rank-none", "Thành viên");
        try {
            String v = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(p, ph);
            return v == null || v.isBlank() || v.equals(ph) ? gui().str("profile.rank-none", "Thành viên") : v;
        } catch (Throwable ex) {
            return gui().str("profile.rank-none", "Thành viên");
        }
    }

    /** gui.yml item with placeholders, then PlaceholderAPI for the shown player (votes, keys from other plugins). */
    private ItemStack item(String path, Material fallback, OfflinePlayer p, Object[] ph) {
        ItemStack it = Icons.of(gui(), path, fallback, ph);
        boolean papi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        try {
            var meta = it.getItemMeta();
            List<String> lore = new ArrayList<>();
            for (String l : Text.fill(withoutRemoved(gui().list(path + ".lore")), ph)) {
                lore.add(papi ? me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(p, l) : l);
            }
            meta.lore(Text.color(lore));
            it.setItemMeta(meta);
        } catch (Throwable ignored) {
            // keep the plain item
        }
        return it;
    }

    /** Coin flips and duels were removed: their stats are no longer shown (also in old gui.yml copies). */
    private static final java.util.Set<String> REMOVED_STATS = java.util.Set.of("flips-won", "flips-played",
            "duels-won", "duels-fought");

    /**
     * Lore of an old gui.yml without the lines of removed features ({@code %flips_*%}, {@code %duels*%}), their now
     * empty headers ("Duels:") and the double blank lines left behind.
     */
    static List<String> withoutRemoved(List<String> lines) {
        List<String> kept = new ArrayList<>();
        for (String l : lines) if (!l.contains("%flips_") && !l.contains("%duels")) kept.add(l);
        if (kept.size() == lines.size()) return lines;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < kept.size(); i++) {
            String plain = Text.plain(kept.get(i)).trim();
            boolean nextEmpty = i + 1 >= kept.size() || Text.plain(kept.get(i + 1)).isBlank();
            if (plain.endsWith(":") && nextEmpty) continue;
            if (plain.isEmpty() && !out.isEmpty() && Text.plain(out.get(out.size() - 1)).isBlank()) continue;
            out.add(kept.get(i));
        }
        return out;
    }

    private void boards(UUID viewer, Pane pane) {
        board.put(viewer, "");
        pane.redraw();
    }

    // ------------------------------------------------------------------ leaderboards

    private void renderBoards(Player viewer, String b, Pane pane) {
        UUID u = viewer.getUniqueId();
        Cfg boards = gui().section("profile.boards");
        pane.slot(48, Icons.of(gui(), "profile.back", Material.ARROW), click -> {
            if (b.isEmpty()) board.remove(u);
            else board.put(u, "");
            pane.redraw();
        });
        if (boards == null) return;
        if (b.isEmpty()) {
            int[] cells = com.dex.gencore.gui.Layout.tab(gui(), "profile.boards-menu").all('O');
            int i = 0;
            for (String id : boards.keys()) {
                Cfg c = boards.section(id);
                if (c == null || i >= cells.length || REMOVED_STATS.contains(c.str("stat", id))) continue;
                int rank = GenMenuApi.statRank(u, c.str("stat", id));
                List<String> lore = new ArrayList<>(c.list("lore"));
                lore.addAll(Ui.fill(gui().list("profile.board-lore"), "rank", rank == 0 ? "-" : "#" + rank,
                        "value", value(c, GenMenuApi.stat(u, c.str("stat", id)))));
                pane.content(cells[i++], Icons.of(Icons.material(c.str("material", "PAPER"), Material.PAPER),
                        c.str("name", id), lore), click -> {
                    board.put(u, id);
                    pane.redraw();
                });
            }
            return;
        }
        Cfg c = boards.section(b);
        if (c == null || REMOVED_STATS.contains(c.str("stat", b))) {
            board.put(u, "");
            return;
        }
        var top = com.dex.gencore.gui.Layout.tab(gui(), "profile.top-menu");
        int[] ranks = top.all('R');
        int rank = 0;
        for (Map.Entry<UUID, Double> e : GenMenuApi.topStat(c.str("stat", b), Math.max(1, ranks.length)).entrySet()) {
            rank++;
            int slot = ranks[rank - 1];
            pane.content(slot, Ui.head(e.getKey(), Ui.fill(List.of(gui().str("profile.top-name", "&e#%rank% &f%player%")),
                    "rank", rank, "player", Ui.name(e.getKey())).get(0), Ui.fill(gui().list("profile.top-lore"),
                    "value", value(c, e.getValue()), "stat", Text.plain(c.str("name", b)))), null);
        }
        if (rank == 0) pane.content(top.middle('R'), Icons.of(Material.BARRIER, gui().str("profile.top-empty", "&7Nobody yet"),
                List.of()), null);
    }

    private static String value(Cfg c, double v) {
        return switch (c.str("format", "number")) {
            case "money" -> Numbers.money(v);
            case "time" -> com.dex.gencore.season.WeekClock.duration((long) v * 1000);
            default -> Numbers.grouped((long) v);
        };
    }
}

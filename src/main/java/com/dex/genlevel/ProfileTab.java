package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code profile} (Pika "Profile of <name>"): the player's head, Combat (lifetime) and Wealth (lifetime) stats from
 * GenCore's stats; a click shows the leaderboards ({@code gui.yml profile.boards}: one item per stat, a click shows
 * its top 10).
 */
public final class ProfileTab implements MenuTab {

    private final GenLevelPlugin plugin;
    /** viewer -> board shown ("" = the list of boards). Absent = the profile. */
    private final Map<UUID, String> board = new HashMap<>();

    public ProfileTab(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "profile";
    }

    @Override
    public ItemStack icon(Player viewer) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        return Icons.of(plugin.gui(), "tabs.profile", Material.PLAYER_HEAD, "level", d.level, "exp", plugin.expText(viewer));
    }

    @Override
    public String title(Player viewer) {
        return Text.fill(plugin.gui().str("tabs.profile.title", "Profile of %player%"), "player", viewer.getName());
    }

    private static String rate(double won, double total) {
        return total <= 0 ? "0" : Numbers.format(Math.round(won / total * 1000) / 10.0);
    }

    private static long l(UUID u, String k) {
        return (long) GenMenuApi.stat(u, k);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        UUID u = viewer.getUniqueId();
        String b = board.get(u);
        if (b != null) {
            renderBoards(viewer, b, pane);
            return;
        }
        Store.Data d = plugin.store().get(u);
        double kills = GenMenuApi.stat(u, "kills");
        double deaths = GenMenuApi.stat(u, "deaths");
        pane.content(10, Ui.head(u, Text.fill(plugin.gui().str("profile.head.name", "&e%player%"), "player",
                viewer.getName()), Ui.fill(plugin.gui().list("profile.head.lore"), "level", d.level,
                "exp", plugin.expText(viewer), "bar", plugin.progressBar(viewer), "rebirths", d.rebirths,
                "rank", GenMenuApi.statRank(u, "kills") == 0 ? "-" : "#" + GenMenuApi.statRank(u, "kills"))), null);
        double duels = GenMenuApi.stat(u, "duels-fought");
        double duelsWon = GenMenuApi.stat(u, "duels-won");
        pane.content(12, Icons.of(plugin.gui(), "profile.combat", Material.DIAMOND_SWORD,
                "kills", (long) kills, "deaths", (long) deaths,
                "kdr", Numbers.format(deaths <= 0 ? kills : Math.round(kills / deaths * 100) / 100.0),
                "highest_streak", l(u, Killstreaks.HIGHEST),
                "koth_joined", l(u, "koth-joined"), "koth_won", l(u, "koth-won"),
                "outpost_time", com.dex.gencore.season.WeekClock.duration(l(u, "outpost-seconds") * 1000),
                "stronghold_joined", l(u, "stronghold-joined"), "stronghold_won", l(u, "stronghold-won"),
                "duels_won", (long) duelsWon, "duels", (long) duels, "duels_rate", rate(duelsWon, duels),
                "bounty_kills", l(u, Bounties.KILLS)), click -> {
            board.put(u, "");
            pane.redraw();
        });
        double flips = GenMenuApi.stat(u, Coinflips.PLAYED);
        double flipsWon = GenMenuApi.stat(u, Coinflips.WON);
        pane.content(14, Icons.of(plugin.gui(), "profile.wealth", Material.GOLD_INGOT,
                "balance", Numbers.money(GenMenuApi.money().balance(viewer)),
                "earned", Numbers.money(GenMenuApi.stat(u, "money-earned")),
                "drops", Numbers.grouped(l(u, "drops-sold")), "souls", Numbers.grouped(GenMenuApi.souls(u)),
                "flips_won", (long) flipsWon, "flips_rate", rate(flipsWon, flips),
                "playtime", com.dex.gencore.season.WeekClock.duration(l(u, "playtime") * 1000)), click -> {
            board.put(u, "");
            pane.redraw();
        });
        pane.content(16, Icons.of(plugin.gui(), "profile.leaderboards", Material.OAK_SIGN), click -> {
            board.put(u, "");
            pane.redraw();
        });
    }

    private void renderBoards(Player viewer, String b, Pane pane) {
        UUID u = viewer.getUniqueId();
        Cfg boards = plugin.gui().section("profile.boards");
        pane.footer(1, Icons.of(plugin.gui(), "profile.back", Material.ARROW), click -> {
            if (b.isEmpty()) board.remove(u);
            else board.put(u, "");
            pane.redraw();
        });
        if (boards == null) return;
        if (b.isEmpty()) {
            int i = 0;
            for (String id : boards.keys()) {
                Cfg c = boards.section(id);
                if (c == null || i >= CONTENT) continue;
                int rank = GenMenuApi.statRank(u, c.str("stat", id));
                List<String> lore = new ArrayList<>(c.list("lore"));
                lore.addAll(Ui.fill(plugin.gui().list("profile.board-lore"), "rank", rank == 0 ? "-" : "#" + rank,
                        "value", value(c, GenMenuApi.stat(u, c.str("stat", id)))));
                pane.content(i++, Icons.of(Icons.material(c.str("material", "PAPER"), Material.PAPER),
                        c.str("name", id), lore), click -> {
                    board.put(u, id);
                    pane.redraw();
                });
            }
            return;
        }
        Cfg c = boards.section(b);
        if (c == null) {
            board.put(u, "");
            return;
        }
        int rank = 0;
        // top 10 on rows 1-2
        for (Map.Entry<UUID, Double> e : GenMenuApi.topStat(c.str("stat", b), 10).entrySet()) {
            rank++;
            int slot = rank <= 5 ? 8 + rank : 15 + rank - 5;
            pane.content(slot, Ui.head(e.getKey(), Ui.fill(List.of(plugin.gui().str("profile.top-name", "&e#%rank% &f%player%")),
                    "rank", rank, "player", Ui.name(e.getKey())).get(0), Ui.fill(plugin.gui().list("profile.top-lore"),
                    "value", value(c, e.getValue()), "stat", Text.plain(c.str("name", b)))), null);
        }
        if (rank == 0) pane.content(17, Icons.of(Material.BARRIER, plugin.gui().str("profile.top-empty", "&7Nobody yet"),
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

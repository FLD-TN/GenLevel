package com.dex.genlevel;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bounties ({@code /bounty <player> <amount>}): money is taken at once and added to the target's head; whoever
 * kills the target (not a clanmate or ally, not from the same IP) collects it minus the tax. Kept in GenCore's
 * lifetime profile ({@code bounty.total}, {@code bounty.by.<uuid>}); hunters in the stats.
 */
public final class Bounties implements TabExecutor {

    private static final String TOTAL = "bounty.total";
    private static final String BY = "bounty.by.";
    public static final String KILLS = "bounty-kills";
    public static final String COLLECTED = "bounty-collected";

    private final GenLevelPlugin plugin;

    public Bounties(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.cfg();
    }

    public double on(UUID p) {
        String v = GenMenuApi.profile(p, TOTAL);
        if (v == null) return 0;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Targets, highest bounty first. */
    public List<Map.Entry<UUID, Double>> targets() {
        List<Map.Entry<UUID, Double>> out = new ArrayList<>();
        for (Map.Entry<UUID, String> e : GenMenuApi.profilesWith(TOTAL).entrySet()) {
            try {
                double v = Double.parseDouble(e.getValue());
                if (v > 0) out.add(Map.entry(e.getKey(), v));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        out.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        return out;
    }

    /** Contributors of a bounty, highest first. */
    private List<Map.Entry<UUID, Double>> contributors(UUID target) {
        List<Map.Entry<UUID, Double>> out = new ArrayList<>();
        GenCorePlugin core = GenCorePlugin.instance();
        for (Map.Entry<String, String> e : core.profiles().startingWith(target, BY).entrySet()) {
            try {
                out.add(Map.entry(UUID.fromString(e.getKey()), Double.parseDouble(e.getValue())));
            } catch (IllegalArgumentException ignored) {
                // skip
            }
        }
        out.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        return out;
    }

    private static double parseAmount(String s) {
        String t = s.trim().toLowerCase();
        double mult = 1;
        if (t.endsWith("k")) mult = 1e3;
        else if (t.endsWith("m")) mult = 1e6;
        else if (t.endsWith("b")) mult = 1e9;
        if (mult > 1) t = t.substring(0, t.length() - 1).replace(",", ".");
        else t = t.replace(",", "").replace(".", "");
        return Double.parseDouble(t) * mult;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        if (args.length < 2) {
            if (!GenMenuApi.openTab(p, "bounty")) plugin.messages().send(p, "bounty-usage");
            return true;
        }
        OfflinePlayer target = Bukkit.getPlayerExact(args[0]);
        if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null || target.getName() == null) {
            plugin.messages().send(p, "bounty-no-player", "player", args[0]);
            return true;
        }
        if (target.getUniqueId().equals(p.getUniqueId())) {
            plugin.messages().send(p, "bounty-self");
            return true;
        }
        double amount;
        try {
            amount = parseAmount(args[1]);
        } catch (NumberFormatException ex) {
            plugin.messages().send(p, "bounty-usage");
            return true;
        }
        double min = cfg().num("bounty.min", 100000);
        if (amount < min) {
            plugin.messages().send(p, "bounty-min", "min", Numbers.money(min));
            return true;
        }
        if (!GenMenuApi.money().take(p, amount)) {
            plugin.messages().send(p, "bounty-no-money", "amount", Numbers.money(amount));
            return true;
        }
        UUID t = target.getUniqueId();
        double total = on(t) + amount;
        GenMenuApi.profile(t, TOTAL, total);
        String key = BY + p.getUniqueId();
        double mine = 0;
        try {
            String v = GenMenuApi.profile(t, key);
            mine = v == null ? 0 : Double.parseDouble(v);
        } catch (NumberFormatException ignored) {
            // 0
        }
        GenMenuApi.profile(t, key, mine + amount);
        plugin.messages().broadcast("bounty-placed", "player", p.getName(), "target", target.getName(),
                "amount", Numbers.money(amount), "total", Numbers.money(total));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(args[0].toLowerCase())) out.add(p.getName());
            }
        } else if (args.length == 2) {
            out.add(String.valueOf((long) cfg().num("bounty.min", 100000)));
        }
        return out;
    }

    /** The target died: the killer collects. */
    public void killed(Player victim, Player killer, boolean sameIp) {
        UUID v = victim.getUniqueId();
        double total = on(v);
        if (total <= 0 || sameIp) return;
        GenCorePlugin core = GenCorePlugin.instance();
        UUID kc = core.clans().clanOf(killer.getUniqueId());
        UUID vc = core.clans().clanOf(v);
        if (kc != null && vc != null && core.clans().friendly(kc, vc)) return;
        double tax = Math.max(0, Math.min(100, cfg().num("bounty.tax-percent", 0)));
        double prize = total * (100 - tax) / 100.0;
        GenMenuApi.money().give(killer, prize);
        GenMenuApi.profile(v, TOTAL, null);
        core.profiles().clearPrefix(v, BY);
        GenMenuApi.addStat(killer.getUniqueId(), KILLS, 1);
        GenMenuApi.addStat(killer.getUniqueId(), COLLECTED, prize);
        plugin.messages().broadcast("bounty-claimed", "player", killer.getName(), "target", victim.getName(),
                "amount", Numbers.money(prize));
    }

    // ------------------------------------------------------------------ tab

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "bounty";
            }

            @Override
            public ItemStack icon(Player viewer) {
                List<Map.Entry<UUID, Double>> all = targets();
                return Icons.of(plugin.gui(), "tabs.bounty", Material.SKELETON_SKULL,
                        "on_you", Numbers.money(on(viewer.getUniqueId())),
                        "top", all.isEmpty() ? "-" : Ui.name(all.get(0).getKey()) + " (" + Numbers.money(all.get(0).getValue()) + ")");
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("tabs.bounty.title", "Bounties");
            }

            @Override
            public int pages(Player viewer) {
                return Ui.pages(targets().size(), 28);
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                int i = 0;
                for (Map.Entry<UUID, Double> e : Ui.page(targets(), page, 28)) {
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("bounty.entry-lore"),
                            "amount", Numbers.money(e.getValue())));
                    int n = 0;
                    for (Map.Entry<UUID, Double> c : contributors(e.getKey())) {
                        if (n++ >= 3) break;
                        lore.add(Ui.fill(List.of(plugin.gui().str("bounty.contributor", "&7- &f%player% &7(%amount%)")),
                                "player", Ui.name(c.getKey()), "amount", Numbers.money(c.getValue())).get(0));
                    }
                    pane.content(i++, Ui.head(e.getKey(), Ui.fill(List.of(plugin.gui().str("bounty.entry-name",
                            "&c%player%")), "player", Ui.name(e.getKey())).get(0), lore), null);
                }
                if (i == 0) pane.content(17, Icons.of(plugin.gui(), "bounty.empty", Material.BARRIER), null);
                List<String> hunters = new ArrayList<>(plugin.gui().list("bounty.hunters.lore-top"));
                int rank = 0;
                for (Map.Entry<UUID, Double> h : GenMenuApi.topStat(COLLECTED, 10).entrySet()) {
                    rank++;
                    hunters.add(Ui.fill(List.of(plugin.gui().str("bounty.hunters.line",
                                    "&e#%rank% &f%player% &7- %amount% collected")), "rank", rank,
                            "player", Ui.name(h.getKey()), "amount", Numbers.money(h.getValue()),
                            "kills", (long) GenMenuApi.stat(h.getKey(), KILLS)).get(0));
                }
                if (rank == 0) hunters.add(plugin.gui().str("bounty.hunters.none", "&7Nobody yet"));
                pane.footer(0, Icons.of(Material.GOLDEN_SWORD, plugin.gui().str("bounty.hunters.name",
                        "&6Bounty Hunters"), hunters), null);
                UUID u = viewer.getUniqueId();
                pane.footer(1, Icons.of(plugin.gui(), "bounty.mine", Material.PLAYER_HEAD,
                        "on_you", Numbers.money(on(u)), "kills", (long) GenMenuApi.stat(u, KILLS),
                        "collected", Numbers.money(GenMenuApi.stat(u, COLLECTED)),
                        "min", Numbers.money(cfg().num("bounty.min", 100000))), null);
            }
        };
    }
}

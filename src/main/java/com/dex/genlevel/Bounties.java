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
        // Pika: /bounty create [player] [amount]
        if (args.length > 0 && args[0].equalsIgnoreCase("create")) args = java.util.Arrays.copyOfRange(args, 1, args.length);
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

    /** Pika: 15 targets per page on 12-16, 21-25, 30-34, highest bounty first; empty slots of the last page red. */
    /** bounty.layout (content 5 x 7): O = one target per cell. */
    private int[] slots() {
        return com.dex.gencore.gui.Layout.tab(plugin.gui(), "bounty").virtualAll('O');
    }

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "bounty";
            }

            @Override
            public ItemStack icon(Player viewer) {
                List<Map.Entry<UUID, Double>> all = targets();
                return Icons.of(plugin.gui(), "tabs.bounty", Material.TARGET,
                        "on_you", Numbers.money(on(viewer.getUniqueId())), "active", all.size(),
                        "top", all.isEmpty() ? "-" : Ui.name(all.get(0).getKey()) + " (" + Numbers.money(all.get(0).getValue()) + ")");
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("tabs.bounty.title", "Bounties");
            }

            @Override
            public int pages(Player viewer) {
                return Ui.pages(targets().size(), Math.max(1, slots().length));
            }

            @Override
            public boolean framePaging(Player viewer) {
                return false;
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                List<Map.Entry<UUID, Double>> all = targets();
                int[] SLOTS = slots();
                int pages = Ui.pages(all.size(), Math.max(1, SLOTS.length));
                List<Map.Entry<UUID, Double>> shown = Ui.page(all, page, Math.max(1, SLOTS.length));
                for (int i = 0; i < SLOTS.length; i++) {
                    if (i >= shown.size()) {
                        pane.slot(SLOTS[i], Icons.filler(Material.RED_STAINED_GLASS_PANE), null);
                        continue;
                    }
                    Map.Entry<UUID, Double> e = shown.get(i);
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("bounty.entry-lore"),
                            "amount", Numbers.money(e.getValue())));
                    List<Map.Entry<UUID, Double>> contrib = contributors(e.getKey());
                    int max = plugin.gui().integer("bounty.contributors-shown", 5);
                    for (int n = 0; n < contrib.size() && n < max; n++) {
                        lore.add(Ui.fill(List.of(plugin.gui().str("bounty.contributor", " &7▪ &f%player%: &a%amount%")),
                                "player", Ui.name(contrib.get(n).getKey()),
                                "amount", Numbers.money(contrib.get(n).getValue())).get(0));
                    }
                    if (contrib.size() > max) lore.add(Ui.fill(List.of(plugin.gui().str("bounty.more", "&fand %count% more...")),
                            "count", contrib.size() - max).get(0));
                    pane.slot(SLOTS[i], Ui.head(e.getKey(), Ui.fill(List.of(plugin.gui().str("bounty.entry-name",
                            "&e&l%player%")), "player", Ui.name(e.getKey())).get(0), lore), null);
                }
                if (page > 0) pane.slot(48, Icons.of(plugin.gui(), "bounty.previous", Material.ARROW), click -> pane.page(page - 1));
                if (page + 1 < pages) pane.slot(52, Icons.of(plugin.gui(), "bounty.next", Material.ARROW), click -> pane.page(page + 1));
                UUID u = viewer.getUniqueId();
                List<String> hunters = new ArrayList<>(Ui.fill(plugin.gui().list("bounty.hunters.lore-top"),
                        "kills", (long) GenMenuApi.stat(u, KILLS), "collected", Numbers.money(GenMenuApi.stat(u, COLLECTED))));
                int rank = 0;
                for (Map.Entry<UUID, Double> h : GenMenuApi.topStat(COLLECTED, plugin.gui().integer("bounty.hunters.shown", 3)).entrySet()) {
                    rank++;
                    hunters.add(Ui.fill(List.of(plugin.gui().str("bounty.hunters.line",
                                    " &e⬩ &e#%rank% &f%player%: &a%amount% &fcollected")), "rank", rank,
                            "player", Ui.name(h.getKey()), "amount", Numbers.money(h.getValue())).get(0));
                }
                if (rank == 0) hunters.add(plugin.gui().str("bounty.hunters.none", " &7Nobody yet"));
                hunters.addAll(plugin.gui().list("bounty.hunters.lore-bottom"));
                pane.slot(49, Icons.of(Icons.material(plugin.gui().str("bounty.hunters.material", "OAK_SIGN"), Material.OAK_SIGN),
                        plugin.gui().str("bounty.hunters.name", "&e&lBounty Hunters"), hunters), click -> top10(viewer));
                pane.slot(50, Icons.of(plugin.gui(), "bounty.info", Material.BOOK,
                        "on_you", Numbers.money(on(u)), "active", all.size()), null);
                pane.slot(51, Icons.of(plugin.gui(), "bounty.create", Material.PAPER), click -> {
                    viewer.closeInventory();
                    plugin.messages().send(viewer, "bounty-create-how", "min", Numbers.money(cfg().num("bounty.min", 100000)));
                });
            }
        };
    }

    /** "Click view the leaderboard": the top 10 hunters in chat. */
    private void top10(Player p) {
        p.closeInventory();
        plugin.messages().send(p, "bounty-top-header");
        int rank = 0;
        for (Map.Entry<UUID, Double> h : GenMenuApi.topStat(COLLECTED, 10).entrySet()) {
            rank++;
            plugin.messages().send(p, "bounty-top-line", "rank", rank, "player", Ui.name(h.getKey()),
                    "amount", Numbers.money(h.getValue()), "kills", (long) GenMenuApi.stat(h.getKey(), KILLS));
        }
        if (rank == 0) plugin.messages().send(p, "bounty-top-none");
    }
}

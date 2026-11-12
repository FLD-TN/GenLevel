package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Money flips ({@code /cf <amount> [heads|tails]}): the creator's bet is taken at once; anyone accepts it from the
 * Flips tab with the same bet, a coin decides, the winner gets both bets minus the tax. One open flip per player;
 * a click on one's own flip cancels it (refund). Open flips are refunded when the plugin stops.
 */
public final class Coinflips implements TabExecutor {

    public enum Side { HEADS, TAILS }

    public record Flip(UUID creator, String name, double amount, Side side, long createdAt) {
    }

    public static final String PLAYED = "flips-played";
    public static final String WON = "flips-won";
    public static final String MONEY_WON = "flips-money-won";
    public static final String MONEY_LOST = "flips-money-lost";

    private final GenLevelPlugin plugin;
    private final Map<UUID, Flip> flips = new LinkedHashMap<>();

    public Coinflips(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.cfg();
    }

    public int active() {
        return flips.size();
    }

    public void refundAll() {
        for (Flip f : flips.values()) GenMenuApi.money().give(Bukkit.getOfflinePlayer(f.creator()), f.amount());
        flips.clear();
    }

    private static double parseAmount(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        boolean suffix = t.endsWith("k") || t.endsWith("m") || t.endsWith("b");
        // "1.000.000" = dot thousands; "1.5m" = decimal with a suffix
        t = suffix ? t.replace(",", ".") : t.replace(",", "").replace(".", "");
        double mult = 1;
        if (t.endsWith("k")) {
            mult = 1e3;
            t = t.substring(0, t.length() - 1);
        } else if (t.endsWith("m")) {
            mult = 1e6;
            t = t.substring(0, t.length() - 1);
        } else if (t.endsWith("b")) {
            mult = 1e9;
            t = t.substring(0, t.length() - 1);
        }
        return Double.parseDouble(t) * mult;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        if (args.length == 0) {
            if (!GenMenuApi.openTab(p, "flips")) plugin.messages().send(p, "flip-usage");
            return true;
        }
        if (args[0].equalsIgnoreCase("cancel")) {
            cancel(p);
            return true;
        }
        double amount;
        try {
            amount = parseAmount(args[0]);
        } catch (NumberFormatException ex) {
            plugin.messages().send(p, "flip-usage");
            return true;
        }
        Side side = args.length > 1 && args[1].toLowerCase(Locale.ROOT).startsWith("t") ? Side.TAILS : Side.HEADS;
        create(p, amount, side);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("cancel", "100k", "1m", "10m");
        if (args.length == 2) return List.of("heads", "tails");
        return List.of();
    }

    public void create(Player p, double amount, Side side) {
        double min = cfg().num("flips.min-bet", 10000);
        double max = cfg().num("flips.max-bet", 0);
        if (amount < min || (max > 0 && amount > max)) {
            plugin.messages().send(p, "flip-bad-amount", "min", Numbers.money(min), "max", max > 0 ? Numbers.money(max) : "-");
            return;
        }
        if (flips.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "flip-already");
            return;
        }
        if (!GenMenuApi.money().take(p, amount)) {
            plugin.messages().send(p, "flip-no-money", "amount", Numbers.money(amount));
            return;
        }
        flips.put(p.getUniqueId(), new Flip(p.getUniqueId(), p.getName(), amount, side, System.currentTimeMillis()));
        if (amount >= cfg().num("flips.broadcast-from", 1000000)) {
            plugin.messages().broadcast("flip-created", "player", p.getName(), "amount", Numbers.money(amount));
        } else {
            plugin.messages().send(p, "flip-created", "player", p.getName(), "amount", Numbers.money(amount));
        }
    }

    public void cancel(Player p) {
        Flip f = flips.remove(p.getUniqueId());
        if (f == null) {
            plugin.messages().send(p, "flip-none");
            return;
        }
        GenMenuApi.money().give(p, f.amount());
        plugin.messages().send(p, "flip-cancelled", "amount", Numbers.money(f.amount()));
    }

    private void accept(Player p, Flip f) {
        if (flips.get(f.creator()) != f) return;
        if (f.creator().equals(p.getUniqueId())) {
            cancel(p);
            return;
        }
        if (!GenMenuApi.money().take(p, f.amount())) {
            plugin.messages().send(p, "flip-no-money", "amount", Numbers.money(f.amount()));
            return;
        }
        flips.remove(f.creator());
        Side result = ThreadLocalRandom.current().nextBoolean() ? Side.HEADS : Side.TAILS;
        boolean creatorWins = result == f.side();
        UUID winner = creatorWins ? f.creator() : p.getUniqueId();
        UUID loser = creatorWins ? p.getUniqueId() : f.creator();
        String winnerName = creatorWins ? f.name() : p.getName();
        String loserName = creatorWins ? p.getName() : f.name();
        double tax = Math.max(0, Math.min(100, cfg().num("flips.tax-percent", 5)));
        double prize = f.amount() * 2 * (100 - tax) / 100.0;
        GenMenuApi.money().give(Bukkit.getOfflinePlayer(winner), prize);
        for (UUID u : List.of(winner, loser)) GenMenuApi.addStat(u, PLAYED, 1);
        GenMenuApi.addStat(winner, WON, 1);
        GenMenuApi.addStat(winner, MONEY_WON, prize - f.amount());
        GenMenuApi.addStat(loser, MONEY_LOST, f.amount());
        String key = f.amount() >= cfg().num("flips.broadcast-from", 1000000) ? "broadcast" : "send";
        Object[] ph = {"winner", winnerName, "loser", loserName, "amount", Numbers.money(f.amount()),
                "prize", Numbers.money(prize), "side", plugin.gui().str("flips.side-" + result.name().toLowerCase(), result.name())};
        if (key.equals("broadcast")) {
            plugin.messages().broadcast("flip-result", ph);
        } else {
            plugin.messages().send(p, "flip-result", ph);
            Player c = Bukkit.getPlayer(f.creator());
            if (c != null) plugin.messages().send(c, "flip-result", ph);
        }
    }

    // ------------------------------------------------------------------ tab

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "flips";
            }

            @Override
            public ItemStack icon(Player viewer) {
                return Icons.of(plugin.gui(), "tabs.flips", Material.SUNFLOWER, "active", active());
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("tabs.flips.title", "All Coin Flips");
            }

            @Override
            public int pages(Player viewer) {
                return Ui.pages(flips.size(), 28);
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                int i = 0;
                for (Flip f : Ui.page(new ArrayList<>(flips.values()), page, 28)) {
                    double played = GenMenuApi.stat(f.creator(), PLAYED);
                    double won = GenMenuApi.stat(f.creator(), WON);
                    Object[] ph = {"player", f.name(), "amount", Numbers.money(f.amount()),
                            "side", plugin.gui().str("flips.side-" + f.side().name().toLowerCase(), f.side().name()),
                            "won", (long) won, "lost", (long) (played - won),
                            "money_won", Numbers.money(GenMenuApi.stat(f.creator(), MONEY_WON)),
                            "money_lost", Numbers.money(GenMenuApi.stat(f.creator(), MONEY_LOST))};
                    boolean own = f.creator().equals(viewer.getUniqueId());
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("flips.entry-lore"), ph));
                    lore.addAll(Ui.fill(plugin.gui().list(own ? "flips.entry-own" : "flips.entry-click"), ph));
                    pane.content(i++, Ui.head(f.creator(), Ui.fill(List.of(plugin.gui().str("flips.entry-name",
                            "&e%player%'s Game")), ph).get(0), lore), click -> {
                        if (click != ClickType.LEFT) return;
                        accept(viewer, f);
                        pane.redraw();
                    });
                }
                if (flips.isEmpty()) pane.content(17, Icons.of(plugin.gui(), "flips.empty", Material.BARRIER), null);
                UUID u = viewer.getUniqueId();
                double played = GenMenuApi.stat(u, PLAYED);
                double won = GenMenuApi.stat(u, WON);
                pane.footer(0, Icons.of(plugin.gui(), "flips.create", Material.GOLD_NUGGET,
                        "min", Numbers.money(cfg().num("flips.min-bet", 10000)),
                        "tax", Numbers.format(cfg().num("flips.tax-percent", 5))), null);
                pane.footer(1, Icons.of(plugin.gui(), "flips.stats", Material.PAPER, "played", (long) played,
                        "won", (long) won, "rate", played <= 0 ? "0" : Numbers.format(Math.round(won / played * 1000) / 10.0),
                        "money_won", Numbers.money(GenMenuApi.stat(u, MONEY_WON)),
                        "money_lost", Numbers.money(GenMenuApi.stat(u, MONEY_LOST))), null);
            }
        };
    }
}

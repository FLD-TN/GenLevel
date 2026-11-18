package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Killstreak rewards ({@code killstreak.yml}): kills without dying reach tiers; each tier reached gives its rewards,
 * at once with auto-claim, otherwise kept as pending until claimed in the tab (even after dying). Stored in
 * GenCore's lifetime profile ({@code ks.*}), highest streak in the stats ({@code highest-killstreak}).
 */
public final class Killstreaks {

    public static final String CURRENT = "ks.current";
    public static final String PENDING = "ks.pending";
    public static final String AUTO = "ks.auto";
    public static final String HIGHEST = "highest-killstreak";

    private final GenLevelPlugin plugin;

    public Killstreaks(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.killstreakCfg();
    }

    public int current(UUID p) {
        return (int) parse(GenMenuApi.profile(p, CURRENT));
    }

    private static long parse(String s) {
        if (s == null) return 0;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    public List<Integer> tiers() {
        List<Integer> out = new ArrayList<>();
        for (String k : cfg().keys("tiers")) {
            try {
                out.add(Integer.parseInt(k.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        out.sort(Integer::compare);
        return out;
    }

    public Set<Integer> pending(UUID p) {
        Set<Integer> out = new LinkedHashSet<>();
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

    private void pending(UUID p, Set<Integer> set) {
        StringBuilder sb = new StringBuilder();
        for (int i : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i);
        }
        GenMenuApi.profile(p, PENDING, sb.length() == 0 ? null : sb.toString());
    }

    public boolean auto(UUID p) {
        return "1".equals(GenMenuApi.profile(p, AUTO));
    }

    public Integer next(UUID p) {
        int c = current(p);
        for (int t : tiers()) if (t > c) return t;
        return null;
    }

    /** A kill: +1 streak, tier rewards. */
    public void kill(Player killer) {
        UUID u = killer.getUniqueId();
        int c = current(u) + 1;
        GenMenuApi.profile(u, CURRENT, c);
        GenMenuApi.maxStat(u, HIGHEST, c);
        Cfg t = cfg().section("tiers." + c);
        if (t == null) return;
        if (t.bool("broadcast", true)) {
            plugin.messages().broadcast("killstreak-broadcast", "player", killer.getName(), "streak", c);
        }
        give(killer, c);
    }

    /**
     * Staff sets the streak ({@code /genlevel killstreak}). Going up gives the tiers passed like real kills (the tab
     * shows every tier up to the streak as received); going down gives nothing. Returns the tiers given.
     */
    public List<Integer> set(Player p, int streak) {
        UUID u = p.getUniqueId();
        int from = current(u);
        int to = Math.max(0, streak);
        GenMenuApi.profile(u, CURRENT, to == 0 ? null : to);
        GenMenuApi.maxStat(u, HIGHEST, to);
        List<Integer> given = new ArrayList<>();
        for (int t : tiers()) {
            if (t > from && t <= to) {
                give(p, t);
                given.add(t);
            }
        }
        return given;
    }

    public void died(Player victim) {
        int c = current(victim.getUniqueId());
        if (c >= cfg().integer("announce-end-from", 5)) {
            Player killer = victim.getKiller();
            plugin.messages().broadcast("killstreak-ended", "player", victim.getName(), "streak", c,
                    "killer", killer == null ? "?" : killer.getName());
        }
        GenMenuApi.profile(victim.getUniqueId(), CURRENT, null);
    }

    private void give(Player p, int tier) {
        Cfg t = cfg().section("tiers." + tier);
        if (t == null) return;
        for (String c : t.list("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName(), "streak", tier));
        }
        plugin.messages().send(p, "killstreak-claimed", "streak", tier, "name", t.str("name", "Chuỗi " + tier + " hạ gục"));
    }

    // ------------------------------------------------------------------ tab

    /** Pika path: down column 2, across, up, across... (gui.yml killstreak.slots). */
    private List<Integer> slots() {
        List<Integer> out = new ArrayList<>();
        for (String x : plugin.gui().list("killstreak.slots")) {
            try {
                out.add(Integer.parseInt(x.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (out.isEmpty()) {
            for (int x : new int[]{2, 11, 20, 29, 38, 39, 40, 31, 22, 13, 4, 5, 6, 15, 24, 33, 42, 43, 44, 35, 26, 17, 8}) {
                out.add(x);
            }
        }
        return out;
    }

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "killstreak";
            }

            @Override
            public ItemStack icon(Player viewer) {
                Integer next = next(viewer.getUniqueId());
                return Icons.of(plugin.gui(), "tabs.killstreak", Material.GOLDEN_SWORD,
                        "current", current(viewer.getUniqueId()), "next", next == null ? "-" : next,
                        "highest", (long) GenMenuApi.stat(viewer.getUniqueId(), HIGHEST));
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("tabs.killstreak.title", "Quà chuỗi hạ gục");
            }

            @Override
            public int pages(Player viewer) {
                return Ui.pages(tiers().size(), slots().size());
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                UUID u = viewer.getUniqueId();
                int current = current(u);
                Integer next = next(u);
                Set<Integer> pending = pending(u);
                List<Integer> slots = slots();
                int i = 0;
                for (int tier : Ui.page(tiers(), page, slots.size())) {
                    Cfg t = cfg().section("tiers." + tier);
                    String state = pending.contains(tier) ? "pending" : current >= tier ? "reached"
                            : next != null && next == tier ? "next" : "locked";
                    Object[] ph = {"streak", tier, "current", current};
                    List<String> lore = new ArrayList<>(Ui.fill(plugin.gui().list("killstreak.tier-top"), ph));
                    for (String r : t.list("rewards")) {
                        lore.add(Text.fill(plugin.gui().str("killstreak.reward-line", " &e⬩ %reward% &f(tỉ lệ 100%)"),
                                "reward", r, "chance", Numbers.format(t.num("chance", 100))));
                    }
                    lore.addAll(Ui.fill(plugin.gui().list("killstreak.state-" + state), ph));
                    Material fallback = switch (state) {
                        case "reached" -> Material.LIME_STAINED_GLASS_PANE;
                        case "next", "pending" -> Material.CHEST_MINECART;
                        default -> Material.RED_STAINED_GLASS_PANE;
                    };
                    Material m = Icons.material(plugin.gui().str("killstreak.material-" + state, fallback.name()), fallback);
                    ItemStack item = Icons.of(m, Text.fill(plugin.gui().str("killstreak.tier-name",
                            "&#FF5A5AChuỗi %streak% hạ gục"), ph), lore);
                    if (state.equals("pending")) Ui.glint(item);
                    pane.slot(slots.get(i++), item, click -> {
                        if (click != ClickType.LEFT || !pending(u).contains(tier)) return;
                        Set<Integer> p = pending(u);
                        p.remove(tier);
                        pending(u, p);
                        give(viewer, tier);
                        com.dex.gencore.GenCorePlugin.instance().sounds().success(viewer);
                        pane.redraw();
                    });
                }
                pane.slot(49, Icons.of(plugin.gui(), "killstreak.info", Material.BOOK), null);
                pane.slot(50, Ui.head(u, plugin.gui().str("killstreak.stats.name", "&#55D8FFThống kê chuỗi hạ gục"),
                        Ui.fill(plugin.gui().list("killstreak.stats.lore"),
                                "kills", Numbers.grouped((long) GenMenuApi.stat(u, "kills")), "current", current,
                                "highest", (long) GenMenuApi.stat(u, HIGHEST))), null);
            }
        };
    }
}

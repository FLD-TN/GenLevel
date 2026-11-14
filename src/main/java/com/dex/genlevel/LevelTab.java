package com.dex.genlevel;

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
import java.util.List;

/**
 * {@code level} (Pika "GenPvP Levels"): seven levels per page, every level 1..max. Row 2 (20-26) = Standard Tier,
 * row 3 (29-35) = Premium Tier ({@code genlevel.premium}); arrows on 13 / 15 turn the page; 49 = Levels Information,
 * 50 = Premium Pass. Progress = total EXP / total EXP needed for that level. Click a reward to claim it.
 */
public final class LevelTab implements MenuTab {

    /** pass.layout (content 5 x 7): F free rewards, P premium rewards (same count), < > pages. */
    private com.dex.gencore.gui.Layout layout() {
        return com.dex.gencore.gui.Layout.tab(plugin.gui(), "pass");
    }

    private final GenLevelPlugin plugin;

    public LevelTab(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "level";
    }

    @Override
    public ItemStack icon(Player viewer) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        return Icons.of(plugin.gui(), "tabs.level", Material.EXPERIENCE_BOTTLE, "level", d.level,
                "exp", plugin.expText(viewer), "count", plugin.claimable(viewer));
    }

    @Override
    public String title(Player viewer) {
        return plugin.gui().str("tabs.level.title", "GenPvP Levels");
    }

    @Override
    public int pages(Player viewer) {
        return Math.max(1, (plugin.math().maxLevel() + Math.max(1, layout().count('F')) - 1) / Math.max(1, layout().count('F')));
    }

    @Override
    public boolean framePaging(Player viewer) {
        return false;
    }

    /** Total EXP needed to reach {@code level} from level 1. */
    private long totalFor(int level) {
        long t = 0;
        for (int l = 1; l < level; l++) t += plugin.math().expToNext(l);
        return t;
    }

    private String color(int level) {
        return plugin.gui().str("pass.level-colors." + level, plugin.gui().str("pass.level-color", "&e"));
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        int max = plugin.math().maxLevel();
        int pages = pages(viewer);
        boolean premium = plugin.premium(viewer);
        long have = totalFor(d.level) + d.exp;
        var lay = layout();
        int perPage = Math.max(1, lay.count('F'));
        for (int i = 0; i < perPage; i++) {
            int level = page * perPage + i + 1;
            if (level > max) break;
            boolean reached = d.level >= level;
            reward(pane, com.dex.gencore.gui.Layout.virtual(lay.slot('F', i)), viewer, level, false, reached, d.freeClaimed.contains(level), true, have);
            reward(pane, com.dex.gencore.gui.Layout.virtual(lay.slot('P', i)), viewer, level, true, reached, d.premiumClaimed.contains(level), premium, have);
        }
        if (page > 0) pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('<')), Icons.of(plugin.gui(), "pass.prev", Material.ARROW), click -> pane.page(page - 1));
        if (page + 1 < pages) pane.slot(com.dex.gencore.gui.Layout.virtual(lay.slot('>')), Icons.of(plugin.gui(), "pass.next", Material.ARROW), click -> pane.page(page + 1));
        pane.slot(49, Icons.of(plugin.gui(), "pass.info", Material.BOOK, "gap", plugin.math().noExpGap()), null);
        pane.slot(50, Icons.of(plugin.gui(), "pass.premium-pass", Material.PAPER), click -> viewPass(viewer));
    }

    /** "Click to view / purchase the premium pass": pass.click-commands (console, %player%), else a message. */
    private void viewPass(Player p) {
        List<String> cmds = plugin.gui().list("pass.click-commands");
        if (cmds.isEmpty()) {
            plugin.messages().send(p, "pass-info");
            return;
        }
        p.closeInventory();
        for (String c : cmds) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
    }

    private void reward(Pane pane, int slot, Player viewer, int level, boolean premiumTrack, boolean reached,
                        boolean claimed, boolean hasPass, long have) {
        GenLevelPlugin.Reward r = (premiumTrack ? plugin.premiumRewards() : plugin.freeRewards()).get(level);
        List<String> lines = r == null ? List.of() : r.lore();
        String c = color(level);
        Object[] ph = {"level", level, "color", c,
                "tier", plugin.gui().str(premiumTrack ? "pass.premium-tier" : "pass.standard-tier",
                premiumTrack ? "Premium Tier" : "Standard Tier"),
                "have", Numbers.grouped(have), "need", Numbers.grouped(totalFor(level))};
        List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("pass.reward-top"), ph));
        if (!premiumTrack) lore.add(plugin.gui().str("pass.rewards-header", "&e&lRewards"));
        if (lines.isEmpty()) lore.add(Text.fill(plugin.gui().str("pass.reward-line", " &6⬩ &f%line%"), "line",
                plugin.gui().str("pass.none", "None")));
        for (String l : lines) lore.add(Text.fill(plugin.gui().str("pass.reward-line", " &6⬩ &f%line%"), "line", l));
        // nothing to claim on this level: reached = done
        boolean done = claimed || (r == null && reached);
        String state = premiumTrack && !hasPass ? "no-premium" : done ? "claimed" : reached ? "ready" : "locked";
        lore.addAll(Text.fill(plugin.gui().list("pass.state-" + state), ph));
        String matKey = (premiumTrack ? "pass.material-premium-" : "pass.material-standard-")
                + (state.equals("no-premium") ? (reached ? "ready" : "locked") : state);
        Material fallback = switch (state) {
            case "claimed" -> premiumTrack ? Material.MINECART : Material.LIME_STAINED_GLASS_PANE;
            case "ready" -> Material.CHEST_MINECART;
            case "no-premium" -> reached ? Material.CHEST_MINECART : Material.FURNACE_MINECART;
            default -> premiumTrack ? Material.FURNACE_MINECART : Material.RED_STAINED_GLASS_PANE;
        };
        ItemStack icon = Icons.of(Icons.material(plugin.gui().str(matKey, fallback.name()), fallback),
                Text.fill(plugin.gui().str("pass.reward-name", "%color%&lLevel %level%"), ph), lore);
        if (state.equals("ready")) Ui.glint(icon);
        pane.slot(slot, icon, click -> {
            if (click != ClickType.LEFT) return;
            if (premiumTrack && !hasPass) {
                viewPass(viewer);
                return;
            }
            GenLevelPlugin.ClaimResult res = plugin.claim(viewer, level, premiumTrack);
            if (res == GenLevelPlugin.ClaimResult.OK) pane.redraw();
            else if (res != GenLevelPlugin.ClaimResult.NONE) {
                plugin.messages().send(viewer, "pass-error-" + res.name().toLowerCase().replace('_', '-'), "level", level);
            }
        });
    }
}

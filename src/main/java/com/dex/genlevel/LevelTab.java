package com.dex.genlevel;

import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * {@code level} (Pika "GenPvP Levels"): seven levels per page. Row 0: level info, how to level, premium pass,
 * rebirth; row 1: the levels (lime = reached, red = locked); row 2: Standard Tier rewards; row 3: Premium Tier
 * rewards ({@code genlevel.premium}). Click a reward to claim it.
 */
public final class LevelTab implements MenuTab {

    private final GenLevelPlugin plugin;

    public LevelTab(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private List<Integer> levels() {
        TreeSet<Integer> all = new TreeSet<>(plugin.freeRewards().keySet());
        all.addAll(plugin.premiumRewards().keySet());
        return new ArrayList<>(all);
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
        return Ui.pages(levels().size(), 7);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        int max = plugin.math().maxLevel();
        boolean premium = plugin.premium(viewer);
        pane.content(1, Icons.of(plugin.gui(), "level.info", Material.EXPERIENCE_BOTTLE, "level", d.level,
                "max", max, "exp", plugin.expText(viewer), "bar", plugin.progressBar(viewer),
                "rebirths", d.rebirths), null);
        pane.content(2, Icons.of(plugin.gui(), "level.how", Material.IRON_SWORD,
                "gap", plugin.math().noExpGap()), null);
        pane.content(4, Icons.of(plugin.gui(), premium ? "pass.premium-on" : "pass.premium-off", Material.NETHER_STAR,
                "count", plugin.claimable(viewer)), null);
        boolean ready = d.level >= max;
        pane.content(5, Icons.of(plugin.gui(), ready ? "level.rebirth" : "level.rebirth-locked",
                ready ? Material.NETHER_STAR : Material.GRAY_DYE, "max", max, "rebirths", d.rebirths), click -> {
            if (click != ClickType.SHIFT_LEFT || !ready) return;
            if (plugin.rebirth(viewer) == GenLevelPlugin.RebirthResult.MAX_REBIRTHS) {
                plugin.messages().send(viewer, "rebirth-max");
            }
            pane.redraw();
        });
        List<Integer> levels = levels();
        for (int i = 0; i < 7; i++) {
            int index = page * 7 + i;
            if (index >= levels.size()) break;
            int level = levels.get(index);
            boolean reached = d.level >= level;
            pane.content(7 + i, Icons.of(plugin.gui(), reached ? "pass.level-reached" : "pass.level-locked",
                    reached ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE, "level", level,
                    "exp", plugin.expText(viewer)), null);
            reward(pane, 14 + i, viewer, level, false, plugin.freeRewards().get(level), reached,
                    d.freeClaimed.contains(level), true);
            reward(pane, 21 + i, viewer, level, true, plugin.premiumRewards().get(level), reached,
                    d.premiumClaimed.contains(level), premium);
        }
    }

    private void reward(Pane pane, int slot, Player viewer, int level, boolean premiumTrack, GenLevelPlugin.Reward r,
                        boolean reached, boolean claimed, boolean unlocked) {
        if (r == null) return;
        String state = claimed ? "claimed" : !unlocked ? "no-premium" : reached ? "ready" : "locked";
        Object[] ph = {"level", level, "tier", plugin.gui().str(premiumTrack ? "pass.premium-tier" : "pass.standard-tier",
                premiumTrack ? "Premium Tier" : "Standard Tier"), "reward", r.name(), "exp", plugin.expText(viewer)};
        List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("pass.reward-top"), ph));
        for (String l : r.lore().isEmpty() ? List.of(r.name()) : r.lore()) {
            lore.add(Text.fill(plugin.gui().str("pass.reward-line", "&7- %line%"), "line", l));
        }
        lore.add("");
        lore.addAll(Text.fill(plugin.gui().list("pass.state-" + state), ph));
        ItemStack icon = Icons.of(claimed ? Material.MINECART : r.material(),
                Text.fill(plugin.gui().str("pass.reward-name", "&eLevel %level%"), ph), lore);
        if (state.equals("ready")) Ui.glint(icon);
        pane.content(slot, icon, click -> {
            if (click != ClickType.LEFT) return;
            GenLevelPlugin.ClaimResult res = plugin.claim(viewer, level, premiumTrack);
            if (res == GenLevelPlugin.ClaimResult.OK) pane.redraw();
            else plugin.messages().send(viewer, "pass-error-" + res.name().toLowerCase().replace('_', '-'), "level", level);
        });
    }
}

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
 * {@code battlepass}: seven levels per page. Row 1: levels, row 2: free rewards, row 3: premium rewards
 * ({@code genlevel.premium}). Click a reward to claim it.
 */
public final class PassTab implements MenuTab {

    private final GenLevelPlugin plugin;

    public PassTab(GenLevelPlugin plugin) {
        this.plugin = plugin;
    }

    private List<Integer> levels() {
        TreeSet<Integer> all = new TreeSet<>(plugin.freeRewards().keySet());
        all.addAll(plugin.premiumRewards().keySet());
        return new ArrayList<>(all);
    }

    @Override
    public String id() {
        return "battlepass";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(plugin.gui(), "tabs.battlepass", Material.CHEST_MINECART, "count", plugin.claimable(viewer));
    }

    @Override
    public String title(Player viewer) {
        return plugin.gui().str("tabs.battlepass.title", "BattlePass");
    }

    @Override
    public int pages(Player viewer) {
        return Math.max(1, (levels().size() + 6) / 7);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        List<Integer> levels = levels();
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        boolean premium = plugin.premium(viewer);
        pane.content(0, Icons.of(plugin.gui(), premium ? "pass.premium-on" : "pass.premium-off", Material.NETHER_STAR),
                null);
        for (int i = 0; i < 7; i++) {
            int index = page * 7 + i;
            if (index >= levels.size()) break;
            int level = levels.get(index);
            boolean reached = d.level >= level;
            pane.content(7 + i, Icons.of(plugin.gui(), reached ? "pass.level-reached" : "pass.level-locked",
                    reached ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE, "level", level), null);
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
        List<String> lore = new ArrayList<>(r.lore());
        lore.add("");
        lore.add(Text.fill(plugin.gui().str("pass.state-" + state, state), "level", level));
        ItemStack icon = Icons.of(claimed ? Material.MINECART : r.material(), r.name(), lore);
        pane.content(slot, icon, click -> {
            if (click != ClickType.LEFT) return;
            GenLevelPlugin.ClaimResult res = plugin.claim(viewer, level, premiumTrack);
            if (res == GenLevelPlugin.ClaimResult.OK) pane.redraw();
            else plugin.messages().send(viewer, "pass-error-" + res.name().toLowerCase().replace('_', '-'), "level", level);
        });
    }
}

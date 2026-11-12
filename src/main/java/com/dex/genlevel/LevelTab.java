package com.dex.genlevel;

import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/** {@code level} (Tiến trình group): level, EXP bar, rebirths and the rebirth button. */
public final class LevelTab implements MenuTab {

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
                "exp", plugin.expText(viewer));
    }

    @Override
    public String title(Player viewer) {
        return plugin.gui().str("tabs.level.title", "Level");
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        Store.Data d = plugin.store().get(viewer.getUniqueId());
        int max = plugin.math().maxLevel();
        pane.content(10, Icons.of(plugin.gui(), "level.info", Material.EXPERIENCE_BOTTLE, "level", d.level,
                "max", max, "exp", plugin.expText(viewer), "bar", plugin.progressBar(viewer),
                "rebirths", d.rebirths), null);
        pane.content(12, Icons.of(plugin.gui(), "level.how", Material.IRON_SWORD,
                "gap", plugin.math().noExpGap()), null);
        boolean ready = d.level >= max;
        pane.content(16, Icons.of(plugin.gui(), ready ? "level.rebirth" : "level.rebirth-locked",
                ready ? Material.NETHER_STAR : Material.GRAY_DYE, "max", max, "rebirths", d.rebirths), click -> {
            if (click != ClickType.SHIFT_LEFT || !ready) return;
            if (plugin.rebirth(viewer) == GenLevelPlugin.RebirthResult.MAX_REBIRTHS) {
                plugin.messages().send(viewer, "rebirth-max");
            }
            pane.redraw();
        });
        pane.content(14, Icons.of(plugin.gui(), "level.pass", Material.CHEST_MINECART,
                "count", plugin.claimable(viewer)), click -> pane.openTab("battlepass"));
    }
}

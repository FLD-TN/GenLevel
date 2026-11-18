package com.dex.genlevel;

import com.dex.gencore.api.GenMenuApi;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * The kill streak as a number only: kills without dying, back to 0 on death. Shown on the scoreboard, Profile and the
 * Daily Kill tab ({@code %ks%}); highest streak in the stats ({@code highest-killstreak}).
 * The streak rewards and their tab were removed (19/11/2026: kill rewards get farmed with alts on a cracked server);
 * the old reward tiers are kept in {@code luu-tru/killstreak.yml} of this repo.
 */
public final class Killstreaks {

    public static final String CURRENT = "ks.current";
    public static final String HIGHEST = "highest-killstreak";

    public Killstreaks(GenLevelPlugin plugin) {
    }

    public int current(UUID p) {
        String s = GenMenuApi.profile(p, CURRENT);
        if (s == null) return 0;
        try {
            return (int) Long.parseLong(s.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** A kill: +1 streak. */
    public void kill(Player killer) {
        set(killer, current(killer.getUniqueId()) + 1);
    }

    public void died(Player victim) {
        GenMenuApi.profile(victim.getUniqueId(), CURRENT, null);
    }

    /** Sets the streak (also {@code /genlevel killstreak}); nothing is given. */
    public void set(Player p, int streak) {
        UUID u = p.getUniqueId();
        int to = Math.max(0, streak);
        GenMenuApi.profile(u, CURRENT, to == 0 ? null : to);
        GenMenuApi.maxStat(u, HIGHEST, to);
    }
}

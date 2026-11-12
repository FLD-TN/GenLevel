package com.dex.genlevel;

/**
 * The numbers of levels: EXP to the next level grows with the level, kills give EXP scaled by the level gap
 * (ELO style: weaker victims give less, none from 7 levels down).
 */
public record LevelMath(double baseExp, double exponent, int maxLevel, double killExp, int noExpGap,
                        double stepPerLevel, double minFactor, double maxFactor) {

    /** EXP needed to go from {@code level} to {@code level + 1}. */
    public long expToNext(int level) {
        return Math.max(1, Math.round(baseExp * Math.pow(Math.max(1, level), exponent)));
    }

    /** EXP of a kill; 0 when the killer is {@code noExpGap} or more levels above the victim. */
    public long killExp(int killerLevel, int victimLevel) {
        int gap = victimLevel - killerLevel;
        if (-gap >= noExpGap) return 0;
        double factor = Math.max(minFactor, Math.min(maxFactor, 1 + gap * stepPerLevel));
        return Math.max(0, Math.round(killExp * factor));
    }

    /** Result of adding EXP: new level and EXP, and how many levels were gained. */
    public record Progress(int level, long exp, int gained) {
    }

    public Progress add(int level, long exp, long amount) {
        int lv = Math.max(1, level);
        long e = Math.max(0, exp) + Math.max(0, amount);
        int gained = 0;
        while (lv < maxLevel && e >= expToNext(lv)) {
            e -= expToNext(lv);
            lv++;
            gained++;
        }
        if (lv >= maxLevel) e = 0;
        return new Progress(lv, e, gained);
    }
}

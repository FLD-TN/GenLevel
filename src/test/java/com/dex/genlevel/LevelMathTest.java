package com.dex.genlevel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LevelMathTest {

    private final LevelMath m = new LevelMath(100, 1.4, 50, 25, 7, 0.1, 0.3, 2);

    @Test
    void eloKillExp() {
        assertEquals(25, m.killExp(10, 10));
        assertEquals(30, m.killExp(10, 12), "stronger victim: +10% per level");
        assertEquals(20, m.killExp(10, 8));
        assertEquals(0, m.killExp(17, 10), "7 levels above: nothing");
        assertTrue(m.killExp(16, 10) > 0);
        assertEquals(50, m.killExp(1, 40), "capped at max-factor");
    }

    @Test
    void levelsUpAndStopAtMax() {
        assertEquals(100, m.expToNext(1));
        LevelMath.Progress p = m.add(1, 0, 250);
        assertEquals(2, p.level());
        assertEquals(150, p.exp());
        LevelMath.Progress top = m.add(49, 0, Long.MAX_VALUE / 4);
        assertEquals(50, top.level());
        assertEquals(0, top.exp());
    }
}

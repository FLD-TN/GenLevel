package com.dex.genlevel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KillstreakAnnounceTest {

    @Test
    void milestonesThenEvery25() {
        List<String> m = List.of("5", "10", "15", "25", "50", "75", "100");
        List<Integer> hit = new ArrayList<>();
        for (int s = 1; s <= 200; s++) if (Killstreaks.announced(s, m, 25)) hit.add(s);
        assertEquals(List.of(5, 10, 15, 25, 50, 75, 100, 125, 150, 175, 200), hit);
    }

    @Test
    void noRepeatWhenOff() {
        assertEquals(false, Killstreaks.announced(125, List.of("5", "100"), 0));
        assertEquals(true, Killstreaks.announced(100, List.of("5", "100"), 0));
    }
}

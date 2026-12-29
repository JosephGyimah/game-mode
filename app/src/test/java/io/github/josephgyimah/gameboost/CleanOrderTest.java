package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class CleanOrderTest {
    @Test
    public void biggestFirstAndNearlyEmptyLeftOut() {
        Cleaner.Plan p = CleanOrder.plan(Arrays.asList("small", "empty", "big", "unknown", "mid"),
                new long[]{70_000, 0, 9_000_000, -1, 2_000_000}, 64 * 1024);
        assertEquals(Arrays.asList("big", "mid", "small", "unknown"), p.visit);
        assertEquals(1, p.nothing);
        assertEquals(9_000_000 + 2_000_000 + 70_000, p.bytes);
    }

    @Test
    public void allEmpty() {
        Cleaner.Plan p = CleanOrder.plan(Arrays.asList("a", "b"), new long[]{0, 10}, 64 * 1024);
        assertEquals(0, p.visit.size());
        assertEquals(2, p.nothing);
        assertEquals(0, p.bytes);
    }
}

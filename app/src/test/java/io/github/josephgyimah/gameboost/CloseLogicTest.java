package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class CloseLogicTest {

    @Test
    public void protectedAppsAreNeverClosed() {
        Set<String> skip = new HashSet<>(Arrays.asList("com.game", "com.whatsapp"));
        assertTrue(CloseLogic.protectedApp("com.game", false, false, false, skip));      // your game
        assertTrue(CloseLogic.protectedApp("com.whatsapp", false, false, false, skip));  // Keep
        assertTrue(CloseLogic.protectedApp("com.vivo.x", true, false, false, skip));     // system
        assertTrue(CloseLogic.protectedApp("com.y", false, true, false, skip));          // already stopped
        assertTrue(CloseLogic.protectedApp("com.z", false, false, true, skip));          // persistent
        assertFalse(CloseLogic.protectedApp("com.tiktok", false, false, false, skip));
    }

    @Test
    public void unionKeepsBothListsAndDoesNotChangeThem() {
        Set<String> a = Collections.singleton("a.a");
        Set<String> b = Collections.singleton("b.b");
        Set<String> u = CloseLogic.union(a, b);
        assertEquals(new HashSet<>(Arrays.asList("a.a", "b.b")), u);
        u.add("c.c"); // must be a fresh, editable set
        assertEquals(1, a.size());
    }

    @Test
    public void progressText() {
        assertEquals("Closing apps 1 of 12", CloseLogic.progress(0, 12));
        assertEquals("Closing apps 12 of 12", CloseLogic.progress(11, 12));
        assertEquals("Closing apps 3 of 3", CloseLogic.progress(5, 3));
    }
}

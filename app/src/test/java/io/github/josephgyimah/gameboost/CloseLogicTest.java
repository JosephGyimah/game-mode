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
    private static final Set<String> NONE = Collections.emptySet();

    @Test
    public void protectedAppsAreNeverClosed() {
        Set<String> skip = new HashSet<>(Arrays.asList("com.game", "com.whatsapp"));
        assertTrue(CloseLogic.protectedApp("com.game", false, false, false, skip, NONE));      // your game
        assertTrue(CloseLogic.protectedApp("com.whatsapp", false, false, false, skip, NONE));  // Keep
        assertTrue(CloseLogic.protectedApp("com.vivo.x", true, false, false, skip, NONE));     // system
        assertTrue(CloseLogic.protectedApp("com.y", false, true, false, skip, NONE));          // already stopped
        assertTrue(CloseLogic.protectedApp("com.z", false, false, true, skip, NONE));          // persistent
        assertFalse(CloseLogic.protectedApp("com.tiktok", false, false, false, skip, NONE));
    }

    @Test
    public void preinstalledAppsCloseOnlyWhenChosen() {
        Set<String> chosen = Collections.singleton("com.android.camera");
        assertFalse(CloseLogic.protectedApp("com.android.camera", true, false, false, NONE, chosen));
        assertTrue(CloseLogic.protectedApp("com.android.phone", true, false, false, NONE, chosen));
        // Even a chosen one stays if it's persistent or already stopped.
        assertTrue(CloseLogic.protectedApp("com.android.camera", true, false, true, NONE, chosen));
        assertTrue(CloseLogic.protectedApp("com.android.camera", true, true, false, NONE, chosen));
    }

    @Test
    public void safeListMatchesVivoNamesOnly() {
        assertTrue(CloseLogic.safeSystemApp("com.android.camera", "Camera"));
        assertTrue(CloseLogic.safeSystemApp("com.x.y", "Global search"));
        assertTrue(CloseLogic.safeSystemApp("com.x.y", "vivoshare"));
        assertTrue(CloseLogic.safeSystemApp("com.x.y", " ImageAlgoService "));
        assertTrue(CloseLogic.safeSystemApp("com.x.y", "GPT Agent"));
        for (String label : new String[]{"Phone and Contacts", "Messages", "Security Center", "Settings",
                "Device management", "System update", "Google Play services", "Phone Manager",
                "Super Battery Saver", "Multitasking", "Android Core Apps", "Android Services Library"}) {
            assertFalse(label, CloseLogic.safeSystemApp("com.x.y", label));
        }
    }

    @Test
    public void unionKeepsBothListsAndDoesNotChangeThem() {
        Set<String> a = Collections.singleton("a.a");
        Set<String> b = Collections.singleton("b.b");
        Set<String> u = CloseLogic.union(a, b);
        assertEquals(new HashSet<>(Arrays.asList("a.a", "b.b")), u);
        u.add("c.c");
        assertEquals(1, a.size());
    }

    @Test
    public void progressText() {
        assertEquals("Closing apps 1 of 12", CloseLogic.progress(0, 12));
        assertEquals("Closing apps 12 of 12", CloseLogic.progress(11, 12));
        assertEquals("Closing apps 3 of 3", CloseLogic.progress(5, 3));
    }
}

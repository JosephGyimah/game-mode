package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

public class CloseLogicTest {

    @Test
    public void processNamesBecomePackages() {
        Set<String> s = CloseLogic.packagesFromProcesses(new String[]{
                "com.whatsapp", "com.whatsapp:pushservice", " com.instagram.android ",
                "init", "[kworker/0:1]", "zygote64", "/system/bin/surfaceflinger", null, ""});
        assertEquals(new HashSet<>(Arrays.asList("com.whatsapp", "com.instagram.android")), s);
    }

    @Test
    public void onlyRunningCandidatesAreClosed() {
        List<String> c = Arrays.asList("a.one", "b.two", "c.three");
        Set<String> running = new HashSet<>(Arrays.asList("b.two", "x.other"));
        assertEquals(Collections.singletonList("b.two"), CloseLogic.pickTargets(c, running));
    }

    @Test
    public void emptyRunningListFallsBackToAllCandidates() {
        List<String> c = Arrays.asList("a.one", "b.two");
        assertEquals(c, CloseLogic.pickTargets(c, Collections.emptySet()));
        assertEquals(c, CloseLogic.pickTargets(c, null));
    }

    @Test
    public void packageNamesAreCheckedBeforeTheShell() {
        assertTrue(CloseLogic.isValidPackage("com.activision.callofduty.shooter"));
        assertTrue(CloseLogic.isValidPackage("com.dts.freefireth"));
        assertFalse(CloseLogic.isValidPackage("com.x; reboot"));
        assertFalse(CloseLogic.isValidPackage("com.x && rm -rf /"));
        assertFalse(CloseLogic.isValidPackage("noDot"));
        assertFalse(CloseLogic.isValidPackage("1com.bad"));
        assertFalse(CloseLogic.isValidPackage("--user"));
        assertFalse(CloseLogic.isValidPackage(null));
    }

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
    public void unionKeepsBothLists() {
        Set<String> u = CloseLogic.union(Collections.singleton("a.a"), Collections.singleton("b.b"));
        assertEquals(new HashSet<>(Arrays.asList("a.a", "b.b")), u);
    }
}

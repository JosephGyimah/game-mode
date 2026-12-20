package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;

public class AppSortTest {
    private static AppEntry app(String label) {
        return new AppEntry("com." + label.toLowerCase(), label, false, true);
    }

    private static List<String> labels(List<AppEntry> apps) {
        List<String> out = new ArrayList<>();
        for (AppEntry a : apps) out.add(a.label);
        return out;
    }

    @Test
    public void tickedAppsComeFirstThenAToZ() {
        List<AppEntry> apps = new ArrayList<>(Arrays.asList(
                app("Zoom"), app("Chrome"), app("Whatsapp"), app("Banking"), app("Freefire")));
        AppEntry.sortForDisplay(apps,
                new HashSet<>(Collections.singletonList("com.freefire")),   // Net
                new HashSet<>(Collections.singletonList("com.whatsapp")));  // Keep
        assertEquals(Arrays.asList("Freefire", "Whatsapp", "Banking", "Chrome", "Zoom"), labels(apps));
    }

    @Test
    public void preinstalledAppsChosenToCloseAlsoGoOnTop() {
        List<AppEntry> apps = new ArrayList<>(Arrays.asList(app("Zoom"), app("Camera"), app("Chrome")));
        AppEntry.sortForDisplay(apps, new HashSet<>(), new HashSet<>(),
                new HashSet<>(Collections.singletonList("com.camera")));
        assertEquals(Arrays.asList("Camera", "Chrome", "Zoom"), labels(apps));
    }

    @Test
    public void nothingTickedIsPlainAToZ() {
        List<AppEntry> apps = new ArrayList<>(Arrays.asList(app("b"), app("C"), app("a")));
        AppEntry.sortForDisplay(apps, new HashSet<>(), new HashSet<>());
        assertEquals(Arrays.asList("a", "b", "C"), labels(apps));
    }
}

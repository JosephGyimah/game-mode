package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;

public class AppSortTest {
    private static AppEntry app(String label) {
        return new AppEntry("com." + label.toLowerCase(), label, false, true, false);
    }

    private static List<String> labels(List<AppEntry> apps) {
        List<String> out = new ArrayList<>();
        for (AppEntry a : apps) out.add(a.label);
        return out;
    }

    private static AppEntry byDefault(String label) {
        return new AppEntry("com." + label.toLowerCase(), label, true, true, true);
    }

    private static AppEntry system(String label) {
        return new AppEntry("com." + label.toLowerCase(), label, true, true, false);
    }

    private static HashSet<String> set(String... pkgs) {
        return new HashSet<>(Arrays.asList(pkgs));
    }

    @Test
    public void yourChangesComeBeforeDefaultTicksThenAToZ() {
        // The same kind of list as on the phone: games with Net, a system app you chose, default ticks.
        List<AppEntry> apps = Arrays.asList(app("Banking"), app("Blood"), byDefault("Camera"), system("Clock"),
                system("Digital"), app("Fortnite"), byDefault("Global"), app("Notes"), app("Whatsapp"));
        AppEntry.Choices c = new AppEntry.Choices(set("com.blood", "com.fortnite"), set("com.whatsapp"),
                set("com.camera", "com.digital", "com.global"), true);
        assertEquals(Arrays.asList("Blood", "Digital", "Fortnite", "Whatsapp", "Camera", "Global",
                "Banking", "Clock", "Notes"), labels(AppEntry.modifiedFirst(apps, c)));
    }

    @Test
    public void removingADefaultTickCountsAsAChange() {
        List<AppEntry> apps = Arrays.asList(app("Alarm"), byDefault("Camera"), byDefault("Global"));
        AppEntry.Choices c = new AppEntry.Choices(set(), set(), set("com.camera"), true);
        assertEquals(Arrays.asList("Global", "Camera", "Alarm"), labels(AppEntry.modifiedFirst(apps, c)));
    }

    @Test
    public void nothingChangedAndFirstStartKeepAToZ() {
        List<AppEntry> apps = Arrays.asList(app("a"), byDefault("b"), app("C"));
        assertEquals(Arrays.asList("a", "b", "C"),
                labels(AppEntry.modifiedFirst(apps, new AppEntry.Choices(set(), set(), set(), false))));
        assertEquals(Arrays.asList("b", "a", "C"),
                labels(AppEntry.modifiedFirst(apps, new AppEntry.Choices(set(), set(), set("com.b"), true))));
    }
}

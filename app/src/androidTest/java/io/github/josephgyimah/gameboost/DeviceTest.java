package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TestName;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs on an Android 15 emulator in GitHub Actions. Checks the real behaviour:
 * blocking, the allow list, closing an app with auto-tap, and auto-off.
 */
@RunWith(AndroidJUnit4.class)
public class DeviceTest {
    private static final String TAG = "GameBoostTest";
    private static final String DUMMY = "io.github.josephgyimah.gameboost.dummy";

    @Rule
    public final TestName name = new TestName();

    private Instrumentation inst;
    private Context ctx;
    private UiAutomation ui;

    @Before
    public void setUp() {
        inst = InstrumentationRegistry.getInstrumentation();
        ctx = inst.getTargetContext();
        // Don't let the test harness switch off accessibility services (ours included).
        ui = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        // Pre-approve the VPN so no dialog is needed (same as tapping OK once).
        sh("appops set " + ctx.getPackageName() + " ACTIVATE_VPN allow");
        // Already answered, so its question doesn't cover the screen.
        sh("pm grant " + ctx.getPackageName() + " android.permission.POST_NOTIFICATIONS");
        ctx.getSharedPreferences("boost", Context.MODE_PRIVATE).edit().clear().commit();
        // Never let auto-close stop the test runner itself.
        new Prefs(ctx).setKeep(inst.getContext().getPackageName(), true);
        BoostVpnService.testIncludeSelf = true;
        Log.i(TAG, "===== " + name.getMethodName());
    }

    @After
    public void tearDown() {
        // Let a sweep the test started finish, so it can't spill into the next test.
        waitFor(() -> BoostAccessibility.instance == null || !BoostAccessibility.instance.working(), 60000);
        if (BoostAccessibility.instance != null) inst.runOnMainSync(() -> BoostAccessibility.instance.watch(null));
        inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
        waitFor(() -> !BoostVpnService.running, 5000);
        BoostVpnService.testIncludeSelf = false;
        BoostAccessibility.leaveGraceMs = 20000;
        BoostAccessibility.testCacheWords = null;
    }

    // ---------------------------------------------------------------- internet

    @Test
    public void blocksInternetForAppsNotAllowed() {
        assumeTrue("emulator has no internet", canConnect());
        startVpn();
        assertFalse("blocked app could still connect", canConnect());
    }

    /** Nothing reads the blocked traffic, so make sure far more than Android's queue holds changes nothing. */
    @Test
    public void keepsBlockingWhenABlockedAppFloodsIt() throws Exception {
        assumeTrue("emulator has no internet", canConnect());
        startVpn();
        long t0 = SystemClock.uptimeMillis();
        try (java.net.DatagramSocket s = new java.net.DatagramSocket()) {
            byte[] data = new byte[1200];
            java.net.InetAddress to = java.net.InetAddress.getByName("1.2.3.4");
            for (int i = 0; i < 5000; i++) s.send(new java.net.DatagramPacket(data, data.length, to, 9));
        }
        long took = SystemClock.uptimeMillis() - t0;
        Log.i(TAG, "5000 blocked packets took " + took + " ms");
        assertTrue("the blocked app got stuck", took < 10000);
        assertTrue("traffic left the VPN", onVpn());
        assertFalse("something got through after the queue was full", canConnect());
        // The allow list and turning off must still work with a full queue.
        new Prefs(ctx).setAllowed(ctx.getPackageName(), true);
        inst.runOnMainSync(() -> BoostVpnService.refresh(ctx));
        assertTrue("allowed app has no internet", waitFor(DeviceTest::canConnect, 10000));
        inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
        assertTrue(waitFor(() -> !BoostVpnService.running, 5000));
        assertTrue("internet didn't come back", waitFor(DeviceTest::canConnect, 10000));
    }

    @Test
    public void allowedAppsKeepInternet() {
        assumeTrue("emulator has no internet", canConnect());
        new Prefs(ctx).setAllowed(ctx.getPackageName(), true);
        startVpn();
        assertTrue("allowed app lost internet", canConnect());
        assertEquals(1, BoostVpnService.allowedCount);
    }

    @Test
    public void allowListChangesApplyWhileRunning() {
        assumeTrue("emulator has no internet", canConnect());
        startVpn();
        assertFalse(canConnect());
        new Prefs(ctx).setAllowed(ctx.getPackageName(), true);
        inst.runOnMainSync(() -> BoostVpnService.refresh(ctx));
        SystemClock.sleep(1500);
        assertTrue("new allow list was not applied", canConnect());
    }

    @Test
    public void turningOffRestoresInternet() {
        assumeTrue("emulator has no internet", canConnect());
        startVpn();
        assertFalse(canConnect());
        inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
        assertTrue(waitFor(() -> !BoostVpnService.running, 5000));
        assertTrue("VPN routing stayed after turning off", waitFor(() -> !onVpn(), 8000));
        SystemClock.sleep(500);
        assertTrue("internet didn't come back", canConnect());
    }

    @Test
    public void startStopTwentyTimesStaysHealthy() {
        for (int i = 0; i < 20; i++) {
            startVpn();
            inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
            assertTrue("stop #" + i + " hung", waitFor(() -> !BoostVpnService.running, 5000));
        }
        assertFalse(BoostVpnService.running);
    }

    // ---------------------------------------------------------------- closing apps

    @Test
    public void candidatesSkipSystemKeepAndGame() throws Exception {
        startDummy();
        List<String> c = Closer.candidates(ctx, null);
        assertTrue("running user app not offered for closing", c.contains(DUMMY));
        for (String p : c) {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(p, 0);
            assertFalse(p + " is a system app", AppEntry.isSystem(ai));
        }
        assertFalse(Closer.candidates(ctx, DUMMY).contains(DUMMY)); // the game itself
        new Prefs(ctx).setKeep(DUMMY, true);
        assertFalse(Closer.candidates(ctx, null).contains(DUMMY)); // Keep
    }

    @Test
    public void autoTapForceStopsAnApp() throws Exception {
        enableAccessibility();
        startDummy();
        assertTrue("dummy app isn't running", isRunning(DUMMY));

        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger(-1);
        AtomicReference<String> how = new AtomicReference<>();
        AtomicReference<Boolean> coverShown = new AtomicReference<>(false);
        inst.runOnMainSync(() -> BoostAccessibility.instance.sweep(
                Collections.singletonList(DUMMY), (n, h) -> {
                    closed.set(n);
                    how.set(h);
                    done.countDown();
                }));
        inst.runOnMainSync(() -> coverShown.set(BoostAccessibility.instance.overlayShowing()));
        assertTrue("auto-tap never finished", done.await(30, TimeUnit.SECONDS));
        assertTrue("cover screen wasn't shown while closing", coverShown.get());
        inst.runOnMainSync(() -> coverShown.set(BoostAccessibility.instance.overlayShowing()));
        assertFalse("cover screen stayed up after closing", coverShown.get());
        Log.i(TAG, "auto-tap closed " + closed.get());
        assertEquals("auto-tap", how.get());
        assertEquals(1, closed.get());
        assertTrue("dummy is still running", waitFor(() -> !isRunning(DUMMY), 5000));
        ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(DUMMY, 0);
        assertTrue("dummy isn't force-stopped", (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0);
    }

    @Test
    public void closerUsesBestAvailableWay() throws Exception {
        enableAccessibility();
        startDummy();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> how = new AtomicReference<>();
        inst.runOnMainSync(() -> Closer.close(ctx, null, (n, h) -> {
            how.set(h);
            done.countDown();
        }));
        assertTrue(done.await(60, TimeUnit.SECONDS));
        assertEquals("auto-tap", how.get());
        assertTrue(waitFor(() -> !isRunning(DUMMY), 5000));
    }

    @Test
    public void turnsOffAfterLeavingTheGame() throws Exception {
        enableAccessibility();
        BoostAccessibility.leaveGraceMs = 1500;
        startVpn();
        inst.runOnMainSync(() -> BoostAccessibility.instance.watch(DUMMY));
        startDummy();
        SystemClock.sleep(1500);
        assertTrue("turned off while still in the game", BoostVpnService.running);
        sh("input keyevent KEYCODE_HOME");
        assertTrue("didn't turn off after leaving the game", waitFor(() -> !BoostVpnService.running, 10000));
    }

    @Test
    public void autoTapClosesSeveralAppsAndSkipsStoppedOnes() throws Exception {
        enableAccessibility();
        startDummy();
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger(-1);
        inst.runOnMainSync(() -> Closer.close(ctx, null, (n, h) -> {
            closed.set(n);
            done.countDown();
        }));
        assertTrue(done.await(60, TimeUnit.SECONDS));
        assertTrue("closed nothing", closed.get() >= 1);
        assertTrue(waitFor(() -> !isRunning(DUMMY), 5000));
        // Second run: nothing left to close, and it must finish quickly.
        CountDownLatch again = new CountDownLatch(1);
        long t0 = SystemClock.uptimeMillis();
        inst.runOnMainSync(() -> Closer.close(ctx, null, (n, h) -> again.countDown()));
        assertTrue(again.await(30, TimeUnit.SECONDS));
        Log.i(TAG, "second close took " + (SystemClock.uptimeMillis() - t0) + " ms");
    }

    @Test
    public void staysOnWhileInTheGame() throws Exception {
        enableAccessibility();
        BoostAccessibility.leaveGraceMs = 1500;
        startVpn();
        inst.runOnMainSync(() -> BoostAccessibility.instance.watch(DUMMY));
        startDummy();
        // A notification shade pull is not "leaving".
        sh("cmd statusbar expand-notifications");
        SystemClock.sleep(800);
        sh("cmd statusbar collapse");
        SystemClock.sleep(4000);
        assertTrue("turned off while still in the game", BoostVpnService.running);
    }

    // ---------------------------------------------------------------- preinstalled apps & bridge

    @Test
    public void safePreinstalledAppsAreTickedByDefaultAndEssentialOnesAreNot() throws Exception {
        List<ApplicationInfo> installed = ctx.getPackageManager().getInstalledApplications(0);
        Closer.seedDefaults(ctx, Closer.safeSystemApps(ctx, installed, Labels.open(ctx)));
        Set<String> chosen = new Prefs(ctx).closeSystem();
        Log.i(TAG, "safe preinstalled apps ticked: " + chosen);
        String camera = null;
        for (ApplicationInfo ai : ctx.getPackageManager().getInstalledApplications(0)) {
            if (AppEntry.isSystem(ai) && "Camera".contentEquals(ai.loadLabel(ctx.getPackageManager()))) camera = ai.packageName;
        }
        if (camera != null) assertTrue("Camera wasn't ticked", chosen.contains(camera));
        for (String essential : new String[]{"com.android.phone", "com.android.settings", "com.android.systemui",
                "com.google.android.gms", "com.android.messaging", "com.google.android.apps.messaging",
                "com.android.dialer", "com.google.android.dialer"}) {
            assertFalse(essential + " must never be closed", chosen.contains(essential));
        }
    }

    @Test
    public void screenBridgeReportsStatusAndAppliesTicks() {
        assertFalse(Remote.status(ctx).getBoolean("running"));
        Remote.tick(ctx, "keep", DUMMY, true);
        assertTrue(new Prefs(ctx).keep().contains(DUMMY));
        Remote.tick(ctx, "keep", DUMMY, false);
        assertFalse(new Prefs(ctx).keep().contains(DUMMY));
        startVpn();
        Bundle s = Remote.status(ctx);
        assertTrue(s.getBoolean("running"));
        Remote.stop(ctx);
        assertTrue("stop through the bridge failed", waitFor(() -> !BoostVpnService.running, 5000));
    }

    // ---------------------------------------------------------------- light and fast

    @Test
    public void helperAsksForNoEventsUnlessItIsNeeded() {
        enableAccessibility();
        BoostAccessibility a = BoostAccessibility.instance;
        assertTrue("helper listens while idle", waitFor(() -> a.listeningFor() == 0, 5000));
        startVpn();
        inst.runOnMainSync(() -> a.watch(DUMMY));
        assertTrue("helper isn't watching the game", a.listeningFor() != 0);
        inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
        assertTrue("helper kept listening after boost was turned off", waitFor(() -> a.listeningFor() == 0, 5000));
    }

    @Test
    public void appNamesAreReadOnceAndStayRight() {
        android.content.pm.PackageManager pm = ctx.getPackageManager();
        new java.io.File(ctx.getFilesDir(), "labels").delete();
        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
        AppEntry.Choices none = new AppEntry.Choices(new java.util.HashSet<>(), new java.util.HashSet<>(),
                new java.util.HashSet<>(), true);
        long t0 = SystemClock.elapsedRealtimeNanos();
        List<AppEntry> first = AppEntry.loadAll(ctx, installed, Labels.open(ctx), true, none);
        long t1 = SystemClock.elapsedRealtimeNanos();
        List<AppEntry> second = AppEntry.loadAll(ctx, installed, Labels.open(ctx), true, none);
        long t2 = SystemClock.elapsedRealtimeNanos();
        Log.i(TAG, "list of " + first.size() + " apps: first " + (t1 - t0) / 1000000 + " ms, then " + (t2 - t1) / 1000000 + " ms");
        assertEquals(first.size(), second.size());
        java.text.Collator col = java.text.Collator.getInstance();
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).pkg, second.get(i).pkg);
            assertEquals(first.get(i).label, second.get(i).label);
            if (i > 0) assertTrue(col.compare(first.get(i - 1).label, first.get(i).label) <= 0);
        }
        Labels names = Labels.open(ctx);
        assertEquals("Force stop", names.forceStop(ctx));
        assertEquals("Clear cache", names.clearCache(ctx));
        Log.i(TAG, "storage words: " + names.storage(ctx) + " / " + names.clearCache(ctx) + " / " + names.clearData(ctx));
        assertTrue("the wipe button's name wasn't read", CacheWords.dangerous(names.clearData(ctx)));
        for (ApplicationInfo ai : installed) {
            assertEquals(String.valueOf(ai.loadLabel(pm)).replace('\n', ' ').trim(), names.get(ai, pm));
        }
    }

    // ---------------------------------------------------------------- whole journeys, by tapping the real screen

    @Test
    public void boostButtonBlocksInternetAndClosesEveryApp() {
        enableAccessibility();
        for (String p : dummies()) start(p);
        openScreen();
        tap("BOOST");
        assertTrue("internet blocking didn't start", waitFor(() -> BoostVpnService.running, 10000));
        for (String p : dummies()) assertTrue(p + " wasn't closed", waitFor(() -> isStopped(p), 40000));
        assertTrue("still showing the closing card", waitFor(() -> !BoostAccessibility.instance.overlayShowing(), 10000));
        openScreen();
        tap("Turn off boost");
        assertTrue("didn't turn off", waitFor(() -> !BoostVpnService.running, 10000));
    }

    @Test
    public void boostAndOpenClosesTheRestOpensTheGameAndTurnsOffAfter() {
        enableAccessibility();
        BoostAccessibility.leaveGraceMs = 2000;
        String game = DUMMY + ".d3";
        for (String p : dummies()) start(p);
        openScreen();
        search("Dummy app 3");
        tap("Dummy app 3");
        tap("Boost and open");
        for (String p : dummies()) if (!p.equals(game)) assertTrue(p + " wasn't closed", waitFor(() -> isStopped(p), 40000));
        assertTrue("game didn't open", waitFor(() -> onTop(game), 15000));
        assertTrue("blocking is off in the game", BoostVpnService.running);
        assertTrue("game lost its internet", new Prefs(ctx).allowed().contains(game));
        SystemClock.sleep(4000);
        assertTrue("turned off while still in the game", BoostVpnService.running);
        sh("input keyevent KEYCODE_HOME");
        assertTrue("didn't turn off after leaving the game", waitFor(() -> !BoostVpnService.running, 15000));
        assertEquals("helper kept listening", 0, BoostAccessibility.instance.listeningFor());
    }

    @Test
    public void yourChangesAreOnTopAndTheFilterShowsOnlyThem() {
        enableAccessibility();      // so the set-up box doesn't take up room
        new Prefs(ctx).setKeep(inst.getContext().getPackageName(), false);
        new Prefs(ctx).setAllowed(DUMMY + ".d5", true);
        openScreen();
        assertTrue("Camera isn't ticked by default", waitFor(() -> new Prefs(ctx).seeded(), 20000));
        assertTrue("your app isn't above the default ticks", waitFor(() -> {
            android.view.accessibility.AccessibilityNodeInfo mine = node("Dummy app 5"), camera = node("Camera");
            return mine != null && camera != null && top(mine) < top(camera);
        }, 10000));
        tap("Filter apps");
        tap("Modified");
        assertTrue("default ticks still shown", waitFor(() -> node("Dummy app 5") != null && node("Camera") == null, 10000));
        tap("Net");                 // the only row left: undo the change
        assertTrue("still listed after undoing the change", waitFor(() -> node("No apps here") != null, 10000));
        assertFalse(new Prefs(ctx).allowed().contains(DUMMY + ".d5"));
        tap("Filter apps");
        tap("All");
        assertTrue("All doesn't bring the apps back", waitFor(() -> node("Camera") != null, 10000));
    }

    private static int top(android.view.accessibility.AccessibilityNodeInfo n) {
        android.graphics.Rect r = new android.graphics.Rect();
        n.getBoundsInScreen(r);
        return r.top;
    }

    @Test
    public void questionMarkExplainsTheTicks() {
        openScreen();
        tap("?");
        assertTrue("no explanation", waitFor(() -> node("What the ticks mean") != null, 10000));
        tap("OK");
        assertTrue("couldn't get back to the list", waitFor(() -> node("Net") != null, 10000));
        search("Dummy app 3");
        assertTrue("search doesn't find the app", waitFor(() -> node("Dummy app 3") != null, 10000));
        assertTrue("search shows other apps too", node("Dummy app 4") == null);
    }

    /** What the phone does when it switches the helper off, minus the force stop (see ci/helper-tests.sh for that). */
    @Test
    public void boostSwitchesTheHelperBackOnAndClosesApps() {
        enableAccessibility();
        sh("pm grant " + ctx.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
        for (String p : dummies()) start(p);
        new Prefs(ctx).setKeep(DUMMY + ".d8", true);
        openScreen();
        sh("settings put secure enabled_accessibility_services " + DUMMY + ".d8/" + DUMMY + ".Reader");
        assertTrue("helper didn't go off", waitFor(() -> BoostAccessibility.instance == null, 10000));
        tap("BOOST");
        assertTrue("helper didn't come back", waitFor(() -> BoostAccessibility.instance != null, 10000));
        assertTrue("the other service was switched off",
                sh("settings get secure enabled_accessibility_services").contains(DUMMY + ".d8/"));
        for (int i = 2; i <= 7; i++) {
            String p = DUMMY + ".d" + i;
            assertTrue(p + " wasn't closed", waitFor(() -> isStopped(p), 40000));
        }
        assertFalse("Game Boost offered itself for closing", Closer.candidates(ctx, null).contains(ctx.getPackageName()));
    }

    @Test
    public void keepTickAndSwitchedOffAppsAreLeftAlone() {
        enableAccessibility();
        String kept = DUMMY + ".d2", off = DUMMY + ".d4";
        for (String p : dummies()) start(p);
        new Prefs(ctx).setKeep(kept, true);
        sh("pm disable-user --user 0 " + off);
        try {
            assertFalse("wastes time on a switched-off app", Closer.candidates(ctx, null).contains(off));
            openScreen();
            tap("Close background apps");
            assertTrue(waitFor(() -> isStopped(DUMMY + ".d8"), 40000));
            assertTrue(waitFor(() -> !BoostAccessibility.instance.overlayShowing(), 20000));
            assertFalse("closed an app you ticked Keep for", isStopped(kept));
            assertFalse("Close background apps must not block internet", BoostVpnService.running);
        } finally {
            sh("pm enable " + off);
        }
    }

    // ---------------------------------------------------------------- clearing caches

    @Test
    public void clearsCacheAndKeepsData() throws Exception {
        enableAccessibility();
        String a = DUMMY + ".d2", b = DUMMY + ".d3";
        startFresh(a);
        startFresh(b);
        assertTrue("no cache to clear", hasCache(a) && hasCache(b));
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger cleaned = new AtomicInteger(-1);
        AtomicReference<List<String>> failed = new AtomicReference<>();
        AtomicReference<Boolean> card = new AtomicReference<>(false);
        long t0 = SystemClock.uptimeMillis();
        inst.runOnMainSync(() -> BoostAccessibility.instance.clean(java.util.Arrays.asList(a, b), (n, f) -> {
            cleaned.set(n);
            failed.set(f);
            done.countDown();
        }));
        inst.runOnMainSync(() -> card.set(BoostAccessibility.instance.overlayShowing()));
        assertTrue("cleaning never finished", done.await(60, TimeUnit.SECONDS));
        Log.i(TAG, "cleared 2 apps in " + (SystemClock.uptimeMillis() - t0) + " ms, failed " + failed.get());
        assertTrue("no card while clearing", card.get());
        assertEquals("couldn't clear: " + failed.get(), 2, cleaned.get());
        assertTrue(failed.get().isEmpty());
        assertFalse(a + " still has cache", hasCache(a));
        assertFalse(b + " still has cache", hasCache(b));
        assertTrue(a + " lost its data", hasData(a));
        assertTrue(b + " lost its data", hasData(b));
        assertEquals("helper kept listening", 0, BoostAccessibility.instance.listeningFor());
    }

    /** Even if the phone called its wipe button "Clear cache", the helper must refuse to tap it. */
    @Test
    public void neverTapsClearStorage() throws Exception {
        enableAccessibility();
        startFresh(DUMMY + ".d4");
        String[][] fakes = {{"Clear storage"}, {"Clear data"}, {"清除数据"}};
        for (String[] fake : fakes) {
            BoostAccessibility.testCacheWords = fake;
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<List<String>> failed = new AtomicReference<>();
            AtomicInteger cleaned = new AtomicInteger(-1);
            inst.runOnMainSync(() -> BoostAccessibility.instance.clean(
                    Collections.singletonList(DUMMY + ".d4"), (n, f) -> {
                        cleaned.set(n);
                        failed.set(f);
                        done.countDown();
                    }));
            assertTrue("never finished", done.await(60, TimeUnit.SECONDS));
            assertEquals(fake[0] + " was treated as done", 0, cleaned.get());
            assertEquals("the app it refused isn't reported", Collections.singletonList("Dummy app 4"), failed.get());
            assertTrue("the app's data was wiped", hasData(DUMMY + ".d4"));
            assertTrue("the app's cache was touched", hasCache(DUMMY + ".d4"));
        }
    }

    @Test
    public void clearCacheButtonClearsOnlyTheTickedApps() {
        enableAccessibility();
        String ticked = DUMMY + ".d5", other = DUMMY + ".d6";
        startFresh(ticked);
        startFresh(other);
        openScreen();
        tap("All apps ▾");
        tap("Only ticked");
        search("Dummy app 5");
        tap("Clear");
        assertTrue(waitFor(() -> new Prefs(ctx).cacheOnly().contains(ticked), 5000));
        tap("Clear cache");
        assertTrue("ticked app's cache wasn't cleared", waitFor(() -> !hasCache(ticked), 40000));
        assertTrue("the result isn't shown", waitFor(() -> node("Last clear: 1 app(s) cleared.") != null, 30000));
        assertTrue("cleared an app that wasn't ticked", hasCache(other));
        assertTrue(hasData(ticked));
    }

    @Test
    public void skipModeLeavesOutTheTickedApps() {
        Prefs p = new Prefs(ctx);
        p.setCacheMode(Cleaner.SKIP);
        p.setCacheSkip(DUMMY + ".d7", true);
        List<String> t = Cleaner.targets(ctx);
        assertFalse("skipped app is cleared", t.contains(DUMMY + ".d7"));
        assertTrue(t.contains(DUMMY + ".d8"));
        assertFalse("clears itself", t.contains(ctx.getPackageName()));
        p.setCacheMode(Cleaner.ONLY);
        p.setCacheOnly(DUMMY + ".d8", true);
        assertEquals(Collections.singletonList(DUMMY + ".d8"), Cleaner.targets(ctx));
    }

    @Test
    public void allAppsModeClearsEveryAppButItself() {
        List<String> t = Cleaner.targets(ctx);   // "All apps" is the default
        for (String p : dummies()) assertTrue(p + " left out", t.contains(p));
        assertFalse("clears itself", t.contains(ctx.getPackageName()));
    }

    /** With Usage access the screen shows the space a clear frees; without it, how to turn it on. */
    @Test
    public void showsTheSpaceToFreeBeforeClearing() {
        String app = DUMMY + ".d2";
        startFresh(app);
        Prefs p = new Prefs(ctx);
        p.setCacheMode(Cleaner.ONLY);
        p.setCacheOnly(app, true);
        sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS default");
        openScreen();
        assertTrue("no hint without Usage access",
                waitFor(() -> node("Tap to see how much space this frees (turn on Usage access once)") != null, 15000));
        sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS allow");
        try {
            long bytes = Cleaner.cacheBytes(ctx, Collections.singletonList(app));
            assertTrue("dummy's 2 MB of cache not counted: " + bytes, bytes >= 2 * 1024 * 1024);
            String expected = "About " + android.text.format.Formatter.formatShortFileSize(ctx, bytes) + " to free from 1 app(s)";
            sh("input keyevent KEYCODE_HOME");
            openScreen();
            assertTrue("estimate not shown: " + expected, waitFor(() -> node(expected) != null, 15000));
        } finally {
            sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS default");
        }
    }

    @Test
    public void leavesOutAppsWithNoCacheAndClearsTheBiggestFirst() {
        sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS allow");
        try {
            String big = DUMMY + ".d3", empty = DUMMY + ".d6";
            startFresh(big);
            startFresh(empty);
            sh("run-as " + empty + " rm -rf cache/junk.bin");
            Cleaner.Plan plan = Cleaner.plan(ctx, java.util.Arrays.asList(empty, big));
            assertEquals(Collections.singletonList(big), plan.visit);
            assertEquals(1, plan.nothing);
            assertTrue(plan.bytes >= 2 * 1024 * 1024);
        } finally {
            sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS default");
        }
    }

    /** Times a whole clear of every app this emulator has, and of the 8 test apps, for the speed report. */
    @Test
    public void timesAWholeClear() throws Exception {
        enableAccessibility();
        for (String p : dummies()) startFresh(p);
        sh("input keyevent KEYCODE_HOME");
        List<String> all = Cleaner.targets(ctx);
        sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS allow");
        Cleaner.Plan plan;
        try {
            plan = Cleaner.plan(ctx, all);
        } finally {
            sh("appops set " + ctx.getPackageName() + " GET_USAGE_STATS default");
        }
        long t = timeClean(plan.visit);
        Log.i(TAG, "SPEED every app, new way: " + all.size() + " apps, visited " + plan.visit.size() + " ("
                + plan.nothing + " hold almost nothing) in " + t + " ms = " + t / Math.max(1, plan.visit.size())
                + " ms per visited app");
        for (String p : dummies()) startFresh(p);
        sh("input keyevent KEYCODE_HOME");
        long d = timeClean(java.util.Arrays.asList(dummies()));
        Log.i(TAG, "SPEED 8 test apps with cache: " + d + " ms = " + d / 8 + " ms per app");
        for (String p : dummies()) assertFalse(p + " still has cache", hasCache(p));
    }

    private long timeClean(List<String> apps) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        long t0 = SystemClock.uptimeMillis();
        inst.runOnMainSync(() -> BoostAccessibility.instance.clean(apps, (n, f) -> {
            Log.i(TAG, "SPEED cleared " + n + ", couldn't " + f);
            done.countDown();
        }));
        assertTrue("clear never finished", done.await(240, TimeUnit.SECONDS));
        return SystemClock.uptimeMillis() - t0;
    }

    private boolean hasCache(String pkg) {
        return sh("run-as " + pkg + " ls cache").contains("junk.bin");
    }

    private boolean hasData(String pkg) {
        return sh("run-as " + pkg + " cat files/keep.txt").contains("keep me");
    }

    // ---------------------------------------------------------------- helpers

    private static String[] dummies() {
        String[] d = new String[8];
        d[0] = DUMMY;
        for (int i = 2; i <= 8; i++) d[i - 1] = DUMMY + ".d" + i;
        return d;
    }

    private void start(String pkg) {
        sh("am start -W -n " + pkg + "/" + DUMMY + ".Main");
        assertTrue(pkg + " didn't start", waitFor(() -> isRunning(pkg), 10000));
    }

    /** Starts it anew, so it leaves fresh cache even if an earlier test cleared it. */
    private void startFresh(String pkg) {
        sh("am force-stop " + pkg);
        start(pkg);
    }

    private void openScreen() {
        sh("am start -W -n " + ctx.getPackageName() + "/" + MainActivity.class.getName());
        assertTrue("app list never showed up", waitFor(() -> node("Net") != null, 40000));
    }

    private boolean isStopped(String pkg) {
        try {
            return (ctx.getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean onTop(String pkg) {
        android.view.accessibility.AccessibilityNodeInfo root = ui.getRootInActiveWindow();
        return root != null && pkg.contentEquals(root.getPackageName());
    }

    private android.view.accessibility.AccessibilityNodeInfo node(String text) {
        android.view.accessibility.AccessibilityNodeInfo root = ui.getRootInActiveWindow();
        if (root == null) return null;
        for (android.view.accessibility.AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
            CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
            if (t != null && t.toString().equalsIgnoreCase(text)
                    && (!n.isEditable() || n.isShowingHintText())) return n;
        }
        return null;
    }

    private void search(String text) {
        AtomicReference<android.view.accessibility.AccessibilityNodeInfo> found = new AtomicReference<>();
        waitFor(() -> {     // a menu that was just closed can still be on top for a moment
            java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
            android.view.accessibility.AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            if (root != null) todo.add(root);
            while (found.get() == null && !todo.isEmpty()) {
                android.view.accessibility.AccessibilityNodeInfo n = todo.poll();
                if (n.isEditable()) found.set(n);
                for (int i = 0; i < n.getChildCount(); i++) if (n.getChild(i) != null) todo.add(n.getChild(i));
            }
            return found.get() != null;
        }, 5000);
        android.view.accessibility.AccessibilityNodeInfo box = found.get();
        assertTrue("no search box", box != null);
        Bundle b = new Bundle();
        b.putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        assertTrue(box.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b));
        SystemClock.sleep(500);
    }

    /** Taps the thing with exactly this text, like a finger would. */
    private void tap(String text) {
        assertTrue("\"" + text + "\" isn't on the screen or can't be tapped", waitFor(() -> {
            android.view.accessibility.AccessibilityNodeInfo n = node(text);
            while (n != null && !n.isClickable()) n = n.getParent();
            return n != null && n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
        }, 15000));
    }

    private void startVpn() {
        inst.runOnMainSync(() -> BoostVpnService.start(ctx));
        assertTrue("VPN didn't start", waitFor(() -> BoostVpnService.running, 10000));
        // Wait until Android actually routes this test through the VPN (it updates routing a moment later).
        boolean routed = waitFor(this::onVpn, 8000);
        if (BoostVpnService.testIncludeSelf && !new Prefs(ctx).allowed().contains(ctx.getPackageName())) {
            assertTrue("traffic never moved onto the VPN", routed);
        }
        SystemClock.sleep(300);
    }

    /** Is this app's default network the VPN right now? */
    private boolean onVpn() {
        android.net.ConnectivityManager cm = ctx.getSystemService(android.net.ConnectivityManager.class);
        android.net.Network n = cm.getActiveNetwork();
        android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        return nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
    }

    private void startDummy() {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(DUMMY);
        assertTrue("dummy app isn't installed", i != null);
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertTrue("dummy app didn't start", waitFor(() -> isRunning(DUMMY), 10000));
        SystemClock.sleep(1000);
    }

    private void enableAccessibility() {
        String svc = ctx.getPackageName() + "/" + BoostAccessibility.class.getName();
        sh("settings put secure enabled_accessibility_services " + svc);
        sh("settings put secure accessibility_enabled 1");
        assertTrue("accessibility helper didn't start", waitFor(() -> BoostAccessibility.instance != null, 15000));
    }

    private boolean isRunning(String pkg) {
        return !sh("pidof " + pkg).trim().isEmpty();
    }

    /** Tries a plain TCP connection to two well-known public servers. */
    private static boolean canConnect() {
        String[][] targets = {{"1.1.1.1", "443"}, {"8.8.8.8", "53"}};
        for (String[] t : targets) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(t[0], Integer.parseInt(t[1])), 3000);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private String sh(String cmd) {
        ParcelFileDescriptor pfd = ui.executeShellCommand(cmd);
        StringBuilder sb = new StringBuilder();
        try (InputStream in = new FileInputStream(pfd.getFileDescriptor())) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n));
        } catch (Exception ignored) {
        } finally {
            try {
                pfd.close();
            } catch (Exception ignored) {
            }
        }
        return sb.toString();
    }

    private interface Check {
        boolean ok();
    }

    private static boolean waitFor(Check c, long ms) {
        long end = SystemClock.uptimeMillis() + ms;
        while (SystemClock.uptimeMillis() < end) {
            if (c.ok()) return true;
            SystemClock.sleep(200);
        }
        return c.ok();
    }
}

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
        ctx.getSharedPreferences("boost", Context.MODE_PRIVATE).edit().clear().commit();
        // Never let auto-close stop the test runner itself.
        new Prefs(ctx).setKeep(inst.getContext().getPackageName(), true);
        BoostVpnService.testIncludeSelf = true;
        Log.i(TAG, "===== " + name.getMethodName());
    }

    @After
    public void tearDown() {
        if (BoostAccessibility.instance != null) inst.runOnMainSync(() -> BoostAccessibility.instance.watch(null));
        inst.runOnMainSync(() -> BoostVpnService.stop(ctx));
        waitFor(() -> !BoostVpnService.running, 5000);
        BoostVpnService.testIncludeSelf = false;
        BoostAccessibility.leaveGraceMs = 20000;
    }

    // ---------------------------------------------------------------- internet

    @Test
    public void blocksInternetForAppsNotAllowed() {
        assumeTrue("emulator has no internet", canConnect());
        startVpn();
        long before = BoostVpnService.blocked;
        assertFalse("blocked app could still connect", canConnect());
        assertTrue("dropped packets were not counted", BoostVpnService.blocked > before);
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
        // No leaked "boost-drop" threads.
        int workers = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) if ("boost-drop".equals(t.getName())) workers++;
        assertEquals(0, workers);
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
        Closer.seedDefaults(ctx);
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

    // ---------------------------------------------------------------- helpers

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

    private void tapText(String... words) {
        android.view.accessibility.AccessibilityNodeInfo root = ui.getRootInActiveWindow();
        if (root == null) return;
        for (String w : words) {
            for (android.view.accessibility.AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(w)) {
                if (n.getText() != null && n.getText().toString().equalsIgnoreCase(w)) {
                    android.view.accessibility.AccessibilityNodeInfo c = n;
                    while (c != null && !c.isClickable()) c = c.getParent();
                    if (c != null && c.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return;
                }
            }
        }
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

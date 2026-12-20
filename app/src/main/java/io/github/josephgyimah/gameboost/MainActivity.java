package io.github.josephgyimah.gameboost;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity implements AppAdapter.Listener {
    private static final int REQ_VPN = 1;
    private static final int REQ_SHIZUKU = 2;
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private AppAdapter adapter;
    private TextView status, closer;
    private Button toggle, closeApps;

    /** Game to launch once the VPN permission comes back. */
    private String pendingGame;
    private boolean waitingForVpn;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 2000);
        }
    };

    private final Shizuku.OnRequestPermissionResultListener shizukuResult =
            (code, result) -> runOnUiThread(this::refresh);
    private final Shizuku.OnBinderReceivedListener shizukuUp = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnBinderDeadListener shizukuDown = () -> runOnUiThread(this::refresh);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        prefs = new Prefs(this);

        status = findViewById(R.id.status);
        closer = findViewById(R.id.closer);
        toggle = findViewById(R.id.toggle);
        closeApps = findViewById(R.id.closeApps);
        CheckBox autoOff = findViewById(R.id.autoOff);
        CheckBox showSystem = findViewById(R.id.showSystem);
        EditText search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);

        adapter = new AppAdapter(this, prefs, this);
        list.setAdapter(adapter);

        toggle.setOnClickListener(v -> {
            if (BoostVpnService.running) BoostVpnService.stop(this);
            else startBlocking(null);
            refresh();
        });
        closeApps.setOnClickListener(v -> closeApps(null));
        closer.setOnClickListener(v -> setUpCloser());

        autoOff.setChecked(prefs.autoOff());
        autoOff.setOnCheckedChangeListener((b, on) -> prefs.setAutoOff(on));
        showSystem.setChecked(prefs.showSystem());
        showSystem.setOnCheckedChangeListener((b, on) -> {
            prefs.setShowSystem(on);
            loadApps();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { adapter.filter(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });

        try {
            Shizuku.addRequestPermissionResultListener(shizukuResult);
            Shizuku.addBinderReceivedListenerSticky(shizukuUp);
            Shizuku.addBinderDeadListener(shizukuDown);
        } catch (Throwable ignored) {
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuResult);
            Shizuku.removeBinderReceivedListener(shizukuUp);
            Shizuku.removeBinderDeadListener(shizukuDown);
        } catch (Throwable ignored) {
        }
        adapter.shutdown();
        super.onDestroy();
    }

    private void loadApps() {
        boolean showSystem = prefs.showSystem();
        new Thread(() -> {
            List<AppEntry> apps = AppEntry.loadAll(getApplicationContext(), showSystem);
            runOnUiThread(() -> adapter.setApps(apps));
        }, "boost-load").start();
    }

    // ------------------------------------------------------------------ status

    private void refresh() {
        if (BoostVpnService.running) {
            status.setText("Boost is ON. " + BoostVpnService.allowedCount + " app(s) online, "
                    + BoostVpnService.blocked + " packets blocked.");
            toggle.setText("Turn off blocking");
        } else {
            status.setText("Boost is off. Tap ▶ next to a game to block other apps' internet and play.");
            toggle.setText("Block internet");
        }
        String how = Closer.method();
        if ("Shizuku".equals(how)) {
            closer.setText("Closing apps: Shizuku is ready (full force stop, about a second).");
        } else if (ShizukuShell.running()) {
            closer.setText("Shizuku is running. Tap here and allow Game Boost to use it.");
        } else if ("auto-tap".equals(how)) {
            closer.setText("Closing apps: auto-tap is on (taps Force stop for you, slower). "
                    + "Tap here to set up Shizuku for the fast way.");
        } else {
            closer.setText("Closing apps isn't set up yet. Tap here: Android 15 only lets apps close "
                    + "other apps through Shizuku or the accessibility helper.");
        }
    }

    private void setUpCloser() {
        if (ShizukuShell.running()) {
            if (!ShizukuShell.granted()) ShizukuShell.requestPermission(REQ_SHIZUKU);
            else Toast.makeText(this, "Shizuku is ready", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent shizuku = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
        if (shizuku != null) {
            Toast.makeText(this, "In Shizuku, tap Start (Wireless debugging), then come back",
                    Toast.LENGTH_LONG).show();
            startActivity(shizuku);
        } else {
            Toast.makeText(this, "Install Shizuku for the fast way, or turn on "
                    + "\"Game Boost auto-close\" here", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    // ------------------------------------------------------------------ actions

    @Override
    public void onAllowedChanged() {
        BoostVpnService.refresh(this); // apply the new list right away if boost is on
        refresh();
    }

    @Override
    public void onPlay(AppEntry app) {
        prefs.setAllowed(app.pkg, true);   // the game always keeps its internet
        adapter.reloadChoices();
        startBlocking(app.pkg);
    }

    private void startBlocking(String game) {
        Intent consent = VpnService.prepare(this);
        if (consent != null) {
            pendingGame = game;
            waitingForVpn = true;
            try {
                startActivityForResult(consent, REQ_VPN);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "This phone won't let Game Boost create a VPN", Toast.LENGTH_LONG).show();
            }
            return;
        }
        afterVpnReady(game);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VPN || !waitingForVpn) return;
        waitingForVpn = false;
        if (resultCode == RESULT_OK) {
            afterVpnReady(pendingGame);
        } else {
            Toast.makeText(this, "Game Boost needs the VPN permission to block internet", Toast.LENGTH_LONG).show();
        }
        pendingGame = null;
    }

    private void afterVpnReady(String game) {
        BoostVpnService.start(this);
        if (game != null) closeApps(game);
        refresh();
    }

    /** Closes background apps, then opens the game if there is one. */
    private void closeApps(String game) {
        if (game != null && prefs.autoOff() && BoostAccessibility.instance != null) {
            BoostAccessibility.instance.watch(game);
        }
        closeApps.setEnabled(false);
        Closer.close(this, game, (closed, how) -> {
            closeApps.setEnabled(true);
            if (how == null) {
                Toast.makeText(this, "Set up Shizuku or auto-tap to close apps", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Closed " + closed + " app(s)", Toast.LENGTH_SHORT).show();
            }
            if (game != null) launch(game);
            refresh();
        });
    }

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getApplicationContext().startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "Couldn't open the game", Toast.LENGTH_SHORT).show();
        }
    }
}

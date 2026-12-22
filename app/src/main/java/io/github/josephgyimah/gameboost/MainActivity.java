package io.github.josephgyimah.gameboost;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The screen. It runs in its own ":ui" process so that, once you leave it, Android
 * can throw the whole screen away and only the small background part stays running.
 * It talks to that part through Remote / BoostProvider.
 */
public class MainActivity extends Activity implements AppAdapter.Listener {
    private static final int REQ_VPN = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Runnable KILL = () -> android.os.Process.killProcess(android.os.Process.myPid());
    /** True after we sent you to Settings, so coming back returns to this screen. */
    private boolean openedSettings;
    private AppAdapter adapter;
    private TextView status, closer;
    private Button boost, toggle, closeApps;
    private boolean running, autoClose;

    /** What to do once the VPN permission comes back. */
    private boolean waitingForVpn;
    private boolean pendingClose;
    private String pendingGame;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UI.removeCallbacks(KILL);   // you came back before the old screen was ended
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.status);
        closer = findViewById(R.id.closer);
        boost = findViewById(R.id.boost);
        toggle = findViewById(R.id.toggle);
        closeApps = findViewById(R.id.closeApps);
        CheckBox autoOff = findViewById(R.id.autoOff);
        CheckBox showSystem = findViewById(R.id.showSystem);
        EditText search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);

        adapter = new AppAdapter(this, this);
        list.setAdapter(adapter);

        Bundle prefs = Remote.prefs(this);
        adapter.setChoices(set(prefs, "allowed"), set(prefs, "keep"), set(prefs, "closeSystem"));

        boost.setOnClickListener(v -> {
            if (running) Remote.stop(this);
            else startBlocking(null, true);      // block internet + close apps, no game
            handler.postDelayed(this::refresh, 500);
        });
        toggle.setOnClickListener(v -> {
            if (running) Remote.stop(this);
            else startBlocking(null, false);     // block internet only
            handler.postDelayed(this::refresh, 500);
        });
        closeApps.setOnClickListener(v -> closeApps(null));
        closer.setOnClickListener(v -> setUpCloser());

        autoOff.setChecked(prefs.getBoolean("autoOff", true));
        autoOff.setOnCheckedChangeListener((b, on) -> Remote.flag(this, "autoOff", on));
        boolean sys = prefs.getBoolean("showSystem", false);
        showSystem.setChecked(sys);
        showSystem.setOnCheckedChangeListener((b, on) -> {
            Remote.flag(this, "showSystem", on);
            loadApps(on);
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { adapter.filter(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
        loadApps(sys);
    }

    private static Set<String> set(Bundle b, String key) {
        ArrayList<String> l = b.getStringArrayList(key);
        return l == null ? new HashSet<>() : new HashSet<>(l);
    }

    @Override
    protected void onResume() {
        super.onResume();
        openedSettings = false;
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    @Override
    protected void onStop() {
        super.onStop();
        adapter.trim(); // drop icons while the screen isn't visible
        if (!waitingForVpn && !openedSettings && !isChangingConfigurations()) {
            // The screen has its own process: end it so it uses no memory while you play.
            // The background part (blocking, auto-close) keeps running.
            finish();
            UI.postDelayed(KILL, 500);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) adapter.trim();
    }

    @Override
    protected void onDestroy() {
        adapter.trim();
        super.onDestroy();
    }

    private void loadApps(boolean showSystem) {
        new Thread(() -> {
            if (!Remote.prefs(this).getBoolean("seeded")) {
                // First run: tick the safe-to-close preinstalled apps (Camera, Global search...).
                Remote.seed(this, Closer.safeSystemApps(getApplicationContext()));
            }
            Bundle prefs = Remote.prefs(this);
            List<AppEntry> apps = AppEntry.loadAll(getApplicationContext(), showSystem);
            runOnUiThread(() -> {
                adapter.setChoices(set(prefs, "allowed"), set(prefs, "keep"), set(prefs, "closeSystem"));
                adapter.setApps(apps);
                handler.post(this::reportFullyDrawn);
            });
        }, "boost-load").start();
    }

    // ------------------------------------------------------------------ status

    private void refresh() {
        Bundle s = Remote.status(this);
        running = s.getBoolean("running");
        autoClose = s.getBoolean("autoClose");
        if (running) {
            status.setText(getString(R.string.status_on, s.getInt("allowed"), s.getLong("blocked")));
            boost.setText(R.string.boost_off);
            toggle.setText(R.string.toggle_off);
        } else {
            status.setText(R.string.status_off);
            boost.setText(R.string.boost);
            toggle.setText(R.string.toggle_on);
        }
        closer.setVisibility(autoClose ? View.GONE : View.VISIBLE);
    }

    /** Two steps to turn on auto-close; Android 13+ blocks step 1 for apps installed from a file until step 2. */
    private void setUpCloser() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.setup_title)
                .setMessage(R.string.setup_message)
                .setPositiveButton(R.string.setup_accessibility, (d, w) -> {
                    openedSettings = true;
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                })
                .setNeutralButton(R.string.setup_restricted, (d, w) -> {
                    openedSettings = true;
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null)));
                })
                .show();
    }

    // ------------------------------------------------------------------ actions

    @Override
    public void onTick(String list, String pkg, boolean on) {
        Remote.tick(this, list, pkg, on); // applies to the running VPN right away
        handler.postDelayed(this::refresh, 500);
    }

    @Override
    public void onPlay(AppEntry app) {
        Remote.tick(this, "allowed", app.pkg, true);   // the game always keeps its internet
        Bundle prefs = Remote.prefs(this);
        adapter.setChoices(set(prefs, "allowed"), set(prefs, "keep"), set(prefs, "closeSystem"));
        startBlocking(app.pkg, true);
    }

    private void startBlocking(String game, boolean close) {
        Intent consent = VpnService.prepare(this);
        if (consent != null) {
            pendingGame = game;
            pendingClose = close;
            waitingForVpn = true;
            try {
                startActivityForResult(consent, REQ_VPN);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.no_vpn, Toast.LENGTH_LONG).show();
            }
            return;
        }
        afterVpnReady(game, close);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VPN || !waitingForVpn) return;
        waitingForVpn = false;
        if (resultCode == RESULT_OK) {
            afterVpnReady(pendingGame, pendingClose);
        } else {
            Toast.makeText(this, R.string.need_vpn, Toast.LENGTH_LONG).show();
        }
        pendingGame = null;
    }

    private void afterVpnReady(String game, boolean close) {
        BoostVpnService.start(this);
        if (close) closeApps(game);
        handler.postDelayed(this::refresh, 500);
    }

    /** Closes background apps (in the background process), then opens the game if there is one. */
    private void closeApps(String game) {
        refresh();
        if (!autoClose && game == null) {
            Toast.makeText(this, R.string.closer_none_short, Toast.LENGTH_LONG).show();
            setUpCloser();
            return;
        }
        Remote.close(this, game);
    }
}

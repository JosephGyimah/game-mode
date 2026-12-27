package io.github.josephgyimah.gameboost;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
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
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
    /** Talks to the background part and loads apps, so the screen never waits for either. */
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private AppAdapter adapter;
    private CheckBox autoOff, showSystem;
    private ListView list;
    private ImageButton filter;
    private boolean onlyModified;
    private TextView status, closer;
    private Button boost, toggle, closeApps;
    private boolean connected, running, autoClose;
    /** Auto-close was on before, so the phone switched it off. */
    private boolean turnedOff;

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
        autoOff = findViewById(R.id.autoOff);
        showSystem = findViewById(R.id.showSystem);
        EditText search = findViewById(R.id.search);

        list = findViewById(R.id.list);
        adapter = new AppAdapter(this, this);
        list.setAdapter(adapter);
        filter = findViewById(R.id.filter);
        filter.setOnClickListener(v -> chooseFilter());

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
        findViewById(R.id.help).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setMessage(R.string.help_message)
                .setPositiveButton(android.R.string.ok, null)
                .show());

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { adapter.filter(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
        io.execute(this::firstLoad);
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
            // It also leaves no card in Recents: "Clear all" there can force-stop an app that has
            // one, and that switches auto-close off.
            finishAndRemoveTask();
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
        io.shutdown();
        super.onDestroy();
    }

    /** Fills the screen in: status and settings first, then the app list. */
    private void firstLoad() {
        Remote.restore(this);
        Bundle s = Remote.status(this);
        Bundle prefs = Remote.prefs(this);
        boolean system = prefs.getBoolean("showSystem", false);
        runOnUiThread(() -> {
            show(s);
            autoOff.setChecked(prefs.getBoolean("autoOff", true));
            autoOff.setOnCheckedChangeListener((b, on) -> Remote.flag(this, "autoOff", on));
            showSystem.setChecked(system);
            showSystem.setOnCheckedChangeListener((b, on) -> {
                Remote.flag(this, "showSystem", on);
                io.execute(() -> loadApps(on));
            });
        });
        loadApps(system);
    }

    /** Runs on the io thread. */
    private void loadApps(boolean system) {
        List<ApplicationInfo> installed = getPackageManager().getInstalledApplications(0);
        Labels labels = Labels.open(this);
        Bundle prefs = Remote.prefs(this);
        List<AppEntry> apps = AppEntry.loadAll(this, installed, labels, system, choices(prefs));
        showApps(apps);
        if (!prefs.getBoolean("seeded")) {
            // First run: tick the safe-to-close preinstalled apps (Camera, Global search...).
            // This reads every app's name, so the list is shown first.
            Remote.seed(this, Closer.safeSystemApps(this, installed, labels));
            showApps(apps);
        } else {
            // Remember the names of ticked apps that aren't in the list, so auto-close has them ready.
            Set<String> close = set(prefs, "closeSystem");
            for (ApplicationInfo ai : installed) if (close.contains(ai.packageName)) labels.get(ai, getPackageManager());
        }
        labels.finish(this, installed);
    }

    private void showApps(List<AppEntry> apps) {
        runOnUiThread(() -> {
            // Read the ticks here, on the screen's own thread, so a tick you just made is never lost.
            adapter.setApps(apps, choices(Remote.prefs(this)));
            list.setEmptyView(findViewById(R.id.empty));
            handler.post(this::reportFullyDrawn);
        });
    }

    private static AppEntry.Choices choices(Bundle prefs) {
        return new AppEntry.Choices(set(prefs, "allowed"), set(prefs, "keep"), set(prefs, "closeSystem"),
                prefs.getBoolean("seeded"));
    }

    /** The button beside the search: all apps, or only the ones you changed. */
    private void chooseFilter() {
        PopupMenu m = new PopupMenu(this, filter, Gravity.END);
        m.getMenu().add(0, 0, 0, R.string.filter_all);
        m.getMenu().add(0, 1, 1, R.string.filter_modified);
        m.getMenu().setGroupCheckable(0, true, true);
        m.getMenu().getItem(onlyModified ? 1 : 0).setChecked(true);
        m.setOnMenuItemClickListener(i -> {
            onlyModified = i.getItemId() == 1;
            filter.setActivated(onlyModified);   // turns bright blue while it hides apps
            adapter.showOnlyModified(onlyModified);
            list.setSelection(0);
            return true;
        });
        m.show();
    }

    // ------------------------------------------------------------------ status

    private void refresh() {
        // Until the first answer is in, the background part may still be starting: don't wait for it here.
        if (connected) show(Remote.status(this));
    }

    private void show(Bundle s) {
        connected = true;
        running = s.getBoolean("running");
        autoClose = s.getBoolean("autoClose");
        if (running) {
            status.setText(getString(R.string.status_on, s.getInt("allowed")));
            boost.setText(R.string.boost_off);
            toggle.setText(R.string.toggle_off);
        } else {
            status.setText(R.string.status_off);
            boost.setText(R.string.boost);
            toggle.setText(R.string.toggle_on);
        }
        turnedOff = !autoClose && s.getBoolean("helperSeen");
        closer.setText(turnedOff ? R.string.closer_lost : R.string.closer_none);
        closer.setVisibility(autoClose ? View.GONE : View.VISIBLE);
    }

    /** Two steps to turn on auto-close; Android 13+ blocks step 1 for apps installed from a file until step 2. */
    private void setUpCloser() {
        if (turnedOff) {
            turnBackOn();
            return;
        }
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

    private void turnBackOn() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.lost_title)
                .setMessage(getString(R.string.lost_message) + lastStop())
                .setPositiveButton(R.string.lost_turn_on, (d, w) -> {
                    openedSettings = true;
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                })
                .setNeutralButton(R.string.lost_fix, (d, w) -> fixForGood())
                .show();
    }

    /** One command from a computer lets Game Boost switch auto-close back on by itself (see Helper). */
    private void fixForGood() {
        String command = "adb shell pm grant " + getPackageName() + " " + Manifest.permission.WRITE_SECURE_SETTINGS;
        new AlertDialog.Builder(this)
                .setTitle(R.string.lost_fix)
                .setMessage(getString(R.string.fix_message, command))
                .setPositiveButton(R.string.fix_copy, (d, w) -> getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText("adb", command)))
                .show();
    }

    /** When and why Android last ended the background part, from Android's own record. */
    private String lastStop() {
        if (Build.VERSION.SDK_INT < 30) return "";
        for (ApplicationExitInfo i : getSystemService(ActivityManager.class)
                .getHistoricalProcessExitReasons(null, 0, 0)) {
            if (!getPackageName().equals(i.getProcessName())) continue;
            String why = i.getReason() == ApplicationExitInfo.REASON_USER_REQUESTED
                    ? getString(R.string.stop_forced) : getString(R.string.stop_other, i.getReason());
            return "\n\n" + getString(R.string.lost_last, DateUtils.formatDateTime(this, i.getTimestamp(),
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_ALL), why);
        }
        return "";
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
        adapter.allow(app.pkg);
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
        Remote.restore(this);
        show(Remote.status(this));
        if (!autoClose && game == null) {
            Toast.makeText(this, R.string.closer_none_short, Toast.LENGTH_LONG).show();
            setUpCloser();
            return;
        }
        Remote.close(this, game);
    }
}

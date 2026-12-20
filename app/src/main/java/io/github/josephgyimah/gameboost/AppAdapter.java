package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The app list. Icons load on one background thread and are cached. */
final class AppAdapter extends BaseAdapter {
    interface Listener {
        void onAllowedChanged();
        void onPlay(AppEntry app);
    }

    private final Prefs prefs;
    private final Listener listener;
    private final LayoutInflater inflater;
    private final PackageManager pm;
    private final ExecutorService iconLoader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Drawable> icons = new LruCache<>(120);

    private List<AppEntry> all = new ArrayList<>();
    private List<AppEntry> shown = new ArrayList<>();
    private String query = "";
    private Set<String> allowed;
    private Set<String> keep;

    AppAdapter(Context ctx, Prefs prefs, Listener listener) {
        this.prefs = prefs;
        this.listener = listener;
        this.inflater = LayoutInflater.from(ctx);
        this.pm = ctx.getPackageManager();
        reloadChoices();
    }

    void setApps(List<AppEntry> apps) {
        all = apps;
        applyFilter();
    }

    void filter(String q) {
        query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        applyFilter();
    }

    void reloadChoices() {
        allowed = prefs.allowed();
        keep = prefs.keep();
        notifyDataSetChanged();
    }

    void shutdown() {
        iconLoader.shutdownNow();
    }

    private void applyFilter() {
        if (query.isEmpty()) {
            shown = all;
        } else {
            List<AppEntry> out = new ArrayList<>();
            for (AppEntry a : all) {
                if (a.label.toLowerCase(Locale.ROOT).contains(query) || a.pkg.contains(query)) out.add(a);
            }
            shown = out;
        }
        notifyDataSetChanged();
    }

    @Override public int getCount() { return shown.size(); }
    @Override public AppEntry getItem(int i) { return shown.get(i); }
    @Override public long getItemId(int i) { return i; }

    private static final class Holder {
        ImageView icon;
        TextView name, pkg;
        CheckBox net, keep;
        ImageButton play;
    }

    @Override
    public View getView(int position, View view, ViewGroup parent) {
        Holder h;
        if (view == null) {
            view = inflater.inflate(R.layout.row_app, parent, false);
            h = new Holder();
            h.icon = view.findViewById(R.id.icon);
            h.name = view.findViewById(R.id.name);
            h.pkg = view.findViewById(R.id.pkg);
            h.net = view.findViewById(R.id.net);
            h.keep = view.findViewById(R.id.keep);
            h.play = view.findViewById(R.id.play);
            view.setTag(h);
        } else {
            h = (Holder) view.getTag();
        }
        AppEntry app = getItem(position);
        h.name.setText(app.label);
        h.pkg.setText(app.pkg);

        h.net.setOnCheckedChangeListener(null);
        h.net.setChecked(allowed.contains(app.pkg));
        h.net.setOnCheckedChangeListener((b, on) -> {
            prefs.setAllowed(app.pkg, on);
            if (on) allowed.add(app.pkg); else allowed.remove(app.pkg);
            listener.onAllowedChanged();
        });

        // System apps are never closed, so "Keep" only matters for your own apps.
        h.keep.setVisibility(app.system ? View.INVISIBLE : View.VISIBLE);
        h.keep.setOnCheckedChangeListener(null);
        h.keep.setChecked(keep.contains(app.pkg));
        h.keep.setOnCheckedChangeListener((b, on) -> {
            prefs.setKeep(app.pkg, on);
            if (on) keep.add(app.pkg); else keep.remove(app.pkg);
        });

        h.play.setVisibility(app.launchable ? View.VISIBLE : View.INVISIBLE);
        h.play.setOnClickListener(v -> listener.onPlay(app));

        bindIcon(h.icon, app.pkg);
        return view;
    }

    private void bindIcon(ImageView v, String pkg) {
        v.setTag(pkg);
        Drawable cached = icons.get(pkg);
        if (cached != null) {
            v.setImageDrawable(cached);
            return;
        }
        v.setImageDrawable(null);
        if (iconLoader.isShutdown()) return;
        iconLoader.execute(() -> {
            Drawable d;
            try {
                d = pm.getApplicationIcon(pkg);
            } catch (PackageManager.NameNotFoundException e) {
                return;
            }
            main.post(() -> {
                icons.put(pkg, d);
                if (pkg.equals(v.getTag())) v.setImageDrawable(d);
            });
        });
    }
}

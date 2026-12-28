package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app list. Apps you changed sort to the top. Icons are drawn once at their small
 * on-screen size (not kept at full size), cached up to about 2 MB, and dropped
 * when you leave the screen.
 */
final class AppAdapter extends BaseAdapter {
    interface Listener {
        /** list is "allowed", "keep", "closeSystem", "cacheSkip" or "cacheOnly". */
        void onTick(String list, String pkg, boolean on);
        void onPlay(AppEntry app);
    }

    private static final int ICON_CACHE_KB = 2 * 1024;

    private final Listener listener;
    private final LayoutInflater inflater;
    private final PackageManager pm;
    private final int iconPx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> icons = new LruCache<String, Bitmap>(ICON_CACHE_KB) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getAllocationByteCount() / 1024;
        }
    };
    private ExecutorService iconLoader;

    private List<AppEntry> aToZ = new ArrayList<>();
    private List<AppEntry> all = new ArrayList<>();
    private List<AppEntry> shown = new ArrayList<>();
    private String query = "";
    /** The one card whose Boost button is showing, or null. */
    private String expanded;
    private AppEntry.Choices choices =
            new AppEntry.Choices(new HashSet<>(), new HashSet<>(), new HashSet<>(), true);
    private boolean onlyModified;
    private final String keepLabel, closeLabel, skipLabel, clearLabel;

    AppAdapter(Context ctx, Listener listener) {
        this.listener = listener;
        this.inflater = LayoutInflater.from(ctx);
        this.pm = ctx.getPackageManager();
        this.iconPx = Math.round(40 * ctx.getResources().getDisplayMetrics().density);
        keepLabel = ctx.getString(R.string.keep);
        closeLabel = ctx.getString(R.string.close);
        skipLabel = ctx.getString(R.string.skip);
        clearLabel = ctx.getString(R.string.clear);
    }

    /** apps must already be A to Z. */
    void setApps(List<AppEntry> apps, AppEntry.Choices choices) {
        aToZ = apps;
        this.choices = choices;
        resort();
    }

    /** New ticks, for example after you picked another cache cleaner mode. */
    void setChoices(AppEntry.Choices choices) {
        this.choices = choices;
        resort();
    }

    /** The game you boost always keeps its internet. */
    void allow(String pkg) {
        if (choices.allowed.add(pkg)) resort();
    }

    /** true = only apps you changed, false = all apps. */
    void showOnlyModified(boolean on) {
        onlyModified = on;
        applyFilter();
    }

    void filter(String q) {
        query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        applyFilter();
    }

    /** Frees icon memory; called when the screen is hidden. */
    void trim() {
        icons.evictAll();
        if (iconLoader != null) {
            iconLoader.shutdownNow();
            iconLoader = null;
        }
    }

    private void resort() {
        all = AppEntry.modifiedFirst(aToZ, choices);
        applyFilter();
    }

    private void applyFilter() {
        if (query.isEmpty() && !onlyModified) {
            shown = all;
        } else {
            List<AppEntry> out = new ArrayList<>();
            for (AppEntry a : all) {
                if (onlyModified && !a.modified(choices)) continue;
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
        CheckBox net, keep, clean;
        Button play;
        View card;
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
            h.clean = view.findViewById(R.id.clean);
            h.play = view.findViewById(R.id.play);
            h.card = view.findViewById(R.id.card);
            view.setTag(h);
        } else {
            h = (Holder) view.getTag();
        }
        AppEntry app = getItem(position);
        Set<String> allowed = choices.allowed;
        h.name.setText(app.label);
        h.pkg.setText(app.pkg);

        h.net.setOnCheckedChangeListener(null);
        h.net.setChecked(allowed.contains(app.pkg));
        h.net.setOnCheckedChangeListener((b, on) -> {
            if (on) allowed.add(app.pkg); else allowed.remove(app.pkg);
            listener.onTick("allowed", app.pkg, on);
            resort();
        });

        // Your apps: "Keep" = never close. Preinstalled apps are never closed unless you tick "Close".
        Set<String> second = app.system ? choices.closeSystem : choices.keep;
        String list = app.system ? "closeSystem" : "keep";
        h.keep.setText(app.system ? closeLabel : keepLabel);
        h.keep.setOnCheckedChangeListener(null);
        h.keep.setChecked(second.contains(app.pkg));
        h.keep.setOnCheckedChangeListener((b, on) -> {
            if (on) second.add(app.pkg); else second.remove(app.pkg);
            listener.onTick(list, app.pkg, on);
            resort();
        });

        // Cache cleaner: "Skip" (all except ticked) or "Clear" (only ticked). Hidden when it clears all apps.
        boolean skipMode = Cleaner.SKIP.equals(choices.cacheMode);
        boolean cacheTicks = skipMode || Cleaner.ONLY.equals(choices.cacheMode);
        h.clean.setOnCheckedChangeListener(null);
        h.clean.setVisibility(cacheTicks ? View.VISIBLE : View.GONE);
        if (cacheTicks) {
            Set<String> cache = choices.cache;
            String cacheList = skipMode ? "cacheSkip" : "cacheOnly";
            h.clean.setText(skipMode ? skipLabel : clearLabel);
            h.clean.setChecked(cache.contains(app.pkg));
            h.clean.setOnCheckedChangeListener((b, on) -> {
                if (on) cache.add(app.pkg); else cache.remove(app.pkg);
                listener.onTick(cacheList, app.pkg, on);
                resort();
            });
        }

        // Tap a card to show its Boost button (only one at a time); tap again to hide it.
        boolean open = app.launchable && app.pkg.equals(expanded);
        h.play.setVisibility(open ? View.VISIBLE : View.GONE);
        h.play.setOnClickListener(v -> {
            expanded = null;
            notifyDataSetChanged();
            listener.onPlay(app);
        });
        h.card.setOnClickListener(v -> {
            if (!app.launchable) return;
            expanded = app.pkg.equals(expanded) ? null : app.pkg;
            notifyDataSetChanged();
        });

        bindIcon(h.icon, app.pkg);
        return view;
    }

    private void bindIcon(ImageView v, String pkg) {
        v.setTag(pkg);
        Bitmap cached = icons.get(pkg);
        if (cached != null) {
            v.setImageBitmap(cached);
            return;
        }
        v.setImageDrawable(null);
        if (iconLoader == null) iconLoader = Executors.newSingleThreadExecutor();
        iconLoader.execute(() -> {
            if (!pkg.equals(v.getTag())) return;   // already scrolled away
            Bitmap b = smallIcon(pkg);
            if (b == null) return;
            main.post(() -> {
                icons.put(pkg, b);
                if (pkg.equals(v.getTag())) v.setImageBitmap(b);
            });
        });
    }

    /** Draws the app icon once at list size, so the big original can be freed right away. */
    private Bitmap smallIcon(String pkg) {
        try {
            Drawable d = pm.getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, iconPx, iconPx);
            d.draw(new Canvas(b));
            return b;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }
}

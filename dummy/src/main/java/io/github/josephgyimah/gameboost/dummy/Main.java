package io.github.josephgyimah.gameboost.dummy;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;

public class Main extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Dummy app for Game Boost tests");
        setContentView(t);
        // Leaves 2 MB of cache, so the cache cleaner tests have something to clear.
        try (FileOutputStream out = new FileOutputStream(new File(getCacheDir(), "junk.bin"))) {
            out.write(new byte[2 * 1024 * 1024]);
        } catch (Exception ignored) {
        }
    }
}

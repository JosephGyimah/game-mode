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
        // Leaves 2 MB of cache for the cache cleaner tests to clear, and a file of "data"
        // that must survive (clearing the cache must never wipe an app's data).
        try (FileOutputStream out = new FileOutputStream(new File(getCacheDir(), "junk.bin"))) {
            out.write(new byte[2 * 1024 * 1024]);
        } catch (Exception ignored) {
        }
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "keep.txt"))) {
            out.write("keep me".getBytes());
        } catch (Exception ignored) {
        }
    }
}

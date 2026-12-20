package io.github.josephgyimah.gameboost.dummy;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class Main extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Dummy app for Game Boost tests");
        setContentView(t);
    }
}

package io.github.josephgyimah.gameboost;
import android.content.Context; import android.graphics.*; import android.os.Debug; import android.util.Log; import android.view.*; import android.widget.TextView; import android.app.*; import android.accessibilityservice.*;
import androidx.test.ext.junit.runners.AndroidJUnit4; import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test; import org.junit.runner.RunWith;
@RunWith(AndroidJUnit4.class)
public class MemTest {
    long last; void m(String s) { long n = Debug.getNativeHeapAllocatedSize(); Log.i("GameBoostTest", "STAGE native +" + (n - last) / 1024 + " KB  after " + s); last = Debug.getNativeHeapAllocatedSize(); }
    void sleep() { android.os.SystemClock.sleep(700); }
    void show(Instrumentation in, Context c, View v, int flags, String name) {
        in.runOnMainSync(() -> { WindowManager.LayoutParams lp = new WindowManager.LayoutParams(300, 130, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | flags, PixelFormat.OPAQUE); lp.dimAmount = 1f; c.getSystemService(WindowManager.class).addView(v, lp); });
        sleep(); m(name + " shown"); in.runOnMainSync(() -> c.getSystemService(WindowManager.class).removeView(v)); sleep(); m(name + " removed"); }
    @Test public void where() {
        Instrumentation in = InstrumentationRegistry.getInstrumentation(); Context t = in.getTargetContext();
        UiAutomation ui = in.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        for (String s : new String[]{"settings put secure enabled_accessibility_services " + t.getPackageName() + "/" + BoostAccessibility.class.getName(), "settings put secure accessibility_enabled 1"}) { try { ui.executeShellCommand(s).close(); } catch (Exception e) { } sleep(); }
        android.os.SystemClock.sleep(3000); Context c = BoostAccessibility.instance; m("start"); sleep(); m("nothing");
        Bitmap b = Bitmap.createBitmap(300, 130, Bitmap.Config.ARGB_8888); Canvas cv = new Canvas(b); m("bitmap");
        cv.drawColor(Color.RED); m("drawColor"); cv.drawRoundRect(5, 5, 90, 90, 9, 9, new Paint(Paint.ANTI_ALIAS_FLAG)); m("round rect");
        Paint p = new Paint(); p.setTextSize(20); p.setTypeface(Typeface.MONOSPACE); p.measureText("Closing"); m("measure mono"); cv.drawText("Closing", 5, 50, p); m("draw mono");
        View v = new View(c); v.setBackgroundColor(Color.BLUE); show(in, c, v, 0, "plain window"); View v2 = new View(c); v2.setBackgroundColor(Color.BLUE); show(in, c, v2, WindowManager.LayoutParams.FLAG_DIM_BEHIND, "dim window");
        TextView tv = new TextView(c); tv.setTypeface(Typeface.MONOSPACE); tv.setText("Closing"); m("textview"); show(in, c, tv, 0, "mono textview");
        Paint q = new Paint(); q.setTextSize(20); q.measureText("Closing"); m("measure default"); cv.drawText("Closing", 5, 50, q); m("draw default"); cv.drawText("\u2026", 5, 50, p); m("draw ellipsis mono");
    }
}

package io.github.josephgyimah.gameboost.dummy;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/** Does nothing. Stands in for another app's accessibility service that must stay on. */
public class Reader extends AccessibilityService {
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}

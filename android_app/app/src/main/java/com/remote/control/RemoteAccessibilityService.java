package com.remote.control;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;

public class RemoteAccessibilityService extends AccessibilityService {
    public static RemoteAccessibilityService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (instance == this) {
            instance = null;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    public void performTap(float normX, float normY) {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float x = Math.max(1f, Math.min(metrics.widthPixels - 1f, normX * metrics.widthPixels));
        float y = Math.max(1f, Math.min(metrics.heightPixels - 1f, normY * metrics.heightPixels));

        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0L, 50L);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(stroke);
        dispatchGesture(builder.build(), null, null);
    }

    public void performSwipe(float normX1, float normY1, float normX2, float normY2) {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float x1 = Math.max(1f, Math.min(metrics.widthPixels - 1f, normX1 * metrics.widthPixels));
        float y1 = Math.max(1f, Math.min(metrics.heightPixels - 1f, normY1 * metrics.heightPixels));
        float x2 = Math.max(1f, Math.min(metrics.widthPixels - 1f, normX2 * metrics.widthPixels));
        float y2 = Math.max(1f, Math.min(metrics.heightPixels - 1f, normY2 * metrics.heightPixels));

        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0L, 280L);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(stroke);
        dispatchGesture(builder.build(), null, null);
    }

    public void triggerGlobalAction(String action) {
        if ("BACK".equals(action)) {
            performGlobalAction(GLOBAL_ACTION_BACK);
        } else if ("HOME".equals(action)) {
            performGlobalAction(GLOBAL_ACTION_HOME);
        } else if ("RECENTS".equals(action)) {
            performGlobalAction(GLOBAL_ACTION_RECENTS);
        }
    }
}

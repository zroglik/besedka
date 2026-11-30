package com.radolyn.ayugram.utils;

import android.app.Activity;
import android.os.Build;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

/**
 * Asks the system to run the app window at the highest supported refresh rate
 * (up to {@link #TARGET_FPS}) while keeping the current screen resolution.
 */
public class AyuRefreshRate {
    public static final float TARGET_FPS = 120f;

    private AyuRefreshRate() {
    }

    public static void apply(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            Display display;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display = activity.getDisplay();
            } else {
                display = window.getWindowManager().getDefaultDisplay();
            }
            if (display == null) {
                return;
            }

            Display.Mode current = display.getMode();
            Display.Mode best = current;
            for (Display.Mode mode : display.getSupportedModes()) {
                // do not change the resolution, only the refresh rate
                if (mode.getPhysicalWidth() != current.getPhysicalWidth()
                        || mode.getPhysicalHeight() != current.getPhysicalHeight()) {
                    continue;
                }
                float rate = mode.getRefreshRate();
                if (rate <= TARGET_FPS + 0.5f && rate > best.getRefreshRate()) {
                    best = mode;
                }
            }

            WindowManager.LayoutParams params = window.getAttributes();
            if (params.preferredDisplayModeId != best.getModeId()
                    || params.preferredRefreshRate != best.getRefreshRate()) {
                params.preferredDisplayModeId = best.getModeId();
                params.preferredRefreshRate = best.getRefreshRate();
                window.setAttributes(params);
            }

            // keep Telegram's own animation timing in sync with the real refresh rate
            AndroidUtilities.screenRefreshRate = best.getRefreshRate();
            AndroidUtilities.screenRefreshTime = 1000f / best.getRefreshRate();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}

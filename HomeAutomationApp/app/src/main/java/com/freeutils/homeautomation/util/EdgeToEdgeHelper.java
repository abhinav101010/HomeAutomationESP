package com.freeutils.homeautomation.util;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Applies edge-to-edge window insets consistently across screens.
 * System bar icon appearance is controlled by theme attributes (windowLightStatusBar/navigationBar)
 * so it follows the system light/dark theme automatically.
 */
public final class EdgeToEdgeHelper {

    private EdgeToEdgeHelper() {
    }

    /**
     * Applies system bar insets as padding to the given view.
     * Use for screens where the root view should be inset away from system bars.
     */
    public static void apply(Activity activity, View rootView) {
        apply(activity, rootView, rootView);
    }

    /**
     * Applies system bar insets. Top inset goes to topInsetView, bottom inset goes to bottomInsetView.
     * This keeps the app bar/status area background on topInsetView while preventing overlap.
     */
    public static void apply(Activity activity, View rootView, View topInsetView) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        applyControllerAppearance(activity);

        final int initialLeft = topInsetView.getPaddingLeft();
        final int initialTop = topInsetView.getPaddingTop();
        final int initialRight = topInsetView.getPaddingRight();
        final int initialBottom = topInsetView.getPaddingBottom();

        final View bottomTarget = rootView;
        final int initialBottomLeft = bottomTarget.getPaddingLeft();
        final int initialBottomBottom = bottomTarget.getPaddingBottom();
        final int initialBottomRight = bottomTarget.getPaddingRight();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            topInsetView.setPadding(initialLeft, initialTop + bars.top, initialRight, initialBottom);

            // Apply bottom inset to root so content isn't hidden behind nav bar.
            if (bottomTarget == topInsetView) {
                topInsetView.setPadding(initialLeft, initialTop + bars.top, initialRight, initialBottom + bars.bottom);
            } else {
                bottomTarget.setPadding(initialBottomLeft, bottomTarget.getPaddingTop(), initialBottomRight, initialBottomBottom + bars.bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    /**
     * For Home screen: status bar area should show the purple toolbar. We pad the toolbar top
     * so its content is below the status bar, and pad the root bottom for nav bar.
     */
    public static void applyWithToolbar(Activity activity, View rootView, View toolbar) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        applyControllerAppearance(activity);

        final int toolbarPaddingLeft = toolbar.getPaddingLeft();
        final int toolbarPaddingTop = toolbar.getPaddingTop();
        final int toolbarPaddingRight = toolbar.getPaddingRight();
        final int toolbarPaddingBottom = toolbar.getPaddingBottom();

        final int rootPaddingLeft = rootView.getPaddingLeft();
        final int rootPaddingBottom = rootView.getPaddingBottom();
        final int rootPaddingRight = rootView.getPaddingRight();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            toolbar.setPadding(toolbarPaddingLeft, toolbarPaddingTop + bars.top, toolbarPaddingRight, toolbarPaddingBottom);
            rootView.setPadding(rootPaddingLeft, rootView.getPaddingTop(), rootPaddingRight, rootPaddingBottom + bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    private static void applyControllerAppearance(Activity activity) {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        if (controller == null) {
            return;
        }
        boolean nightMode = (activity.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        // Light mode -> dark icons (light appearance = dark icons). Dark mode -> light icons.
        controller.setAppearanceLightStatusBars(!nightMode);
        controller.setAppearanceLightNavigationBars(!nightMode);
    }
}

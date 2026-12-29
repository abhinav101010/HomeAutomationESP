package com.freeutils.homeautomation.util;

import android.widget.ImageView;

import com.freeutils.homeautomation.R;

/**
 * Renders the user-supplied red pushpin image for pin/unpin states.
 * <p>
 * Pinned: {@code ic_pin_custom} — the exact uploaded full-colour WebP.
 * Unpinned: {@code ic_pin_custom_gray} — a grayscale copy of that exact same
 * image (BT.709 luminance, identical shape, proportions and alpha channel).
 * <p>
 * Uses two distinct pre-generated drawables rather than a runtime colour filter
 * so shared drawable state, cached filters, or OEM ImageView tinting can never
 * leave a stale icon after RecyclerView recycling.
 */
public final class PinIcon {

    private PinIcon() {
    }

    public static void apply(ImageView view, boolean pinned) {
        // Explicitly reset previous image, tint and colour filter on every bind.
        view.setImageTintList(null);
        view.clearColorFilter();
        view.setImageDrawable(null);
        view.setImageResource(pinned ? R.drawable.ic_pin_custom : R.drawable.ic_pin_custom_gray);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }
}

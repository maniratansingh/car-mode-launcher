package com.carmode.pad;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reusable Car Mode style kit (Metro Tiles look).
 * Every visual in the app is built from these few adaptable primitives so any
 * size (full screen, split pane, any tile span, any dp button) stays coherent.
 */
public final class Ui {

    private Ui() { }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Glossy Metro tile background of any corner radius (adapts to any size). */
    public static Drawable tile(int base, float cornerPx) {
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(base, 1.18f), base, darken(base, 0.78f)});
        body.setCornerRadius(cornerPx);

        GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33FFFFFF, 0x0AFFFFFF, 0x00000000});
        gloss.setCornerRadius(cornerPx);

        GradientDrawable edge = new GradientDrawable();
        edge.setColor(0x00000000);
        edge.setStroke(Math.max(1, Math.round(cornerPx / 3f)), 0x22FFFFFF);
        edge.setCornerRadius(cornerPx);

        return new LayerDrawable(new Drawable[]{body, gloss, edge});
    }

    /** Flat rounded pill (used for pills, badges, shells). */
    public static GradientDrawable pill(int color, float radiusPx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokeColor != 0) g.setStroke(Math.max(1, Math.round(radiusPx / 12f)), strokeColor);
        return g;
    }

    /** Press-scale feedback for any tappable tile / button. */
    public static View.OnTouchListener press() {
        return new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Throwable t) { /* ignore */ }
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).start();
                } else if (ev.getAction() == MotionEvent.ACTION_UP
                        || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
                }
                return false;
            }
        };
    }

    /**
     * Reusable Metro button/tile: size, corner radius and text size are all
     * relative (dp/sp), so the same factory produces bar buttons, chooser rows,
     * nav-pill buttons and big split tiles.
     */
    public static TextView button(Context c, String text, int color,
                                  float widthDp, float heightDp, float radiusDp,
                                  float textSp, float marginDp, View.OnClickListener click) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setLetterSpacing(0.08f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(tile(color, dp(c, radiusDp)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setShadowLayer(2f, 0f, 1f, 0x33000000);
        b.setOnClickListener(click);
        b.setOnTouchListener(press());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, widthDp), dp(c, heightDp)));
        return b;
    }

    static int lighten(int c, float f) {
        return android.graphics.Color.rgb(
                (int) Math.min(255, (int) (android.graphics.Color.red(c) * f)),
                (int) Math.min(255, (int) (android.graphics.Color.green(c) * f)),
                (int) Math.min(255, (int) (android.graphics.Color.blue(c) * f)));
    }

    static int darken(int c, float f) {
        return android.graphics.Color.rgb((int) (android.graphics.Color.red(c) * f),
                (int) (android.graphics.Color.green(c) * f),
                (int) (android.graphics.Color.blue(c) * f));
    }
}

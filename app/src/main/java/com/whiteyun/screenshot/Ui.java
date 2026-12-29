package com.whiteyun.screenshot;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    private Ui() {}

    static int dp(Context c, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, c.getResources().getDisplayMetrics()));
    }

    static LinearLayout page(Activity a) {
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xffffffff);
        if (Build.VERSION.SDK_INT >= 30) {
            a.getWindow().setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        a.setContentView(page);
        return page;
    }

    static TextView text(Context c, int label, int sp) {
        TextView text = new TextView(c);
        text.setText(label);
        text.setTextSize(sp);
        text.setTextColor(c.getColor(R.color.ink));
        text.setGravity(Gravity.CENTER_VERTICAL);
        return text;
    }

    static Button button(Context c, int label, int icon, View.OnClickListener click) {
        Button button = new Button(c);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(16);
        button.setTextColor(c.getColor(R.color.on_tonal));
        button.setLetterSpacing(0f);
        button.setStateListAnimator(null);
        int h = dp(c, 18);
        button.setPadding(h, 0, h, 0);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(c.getColor(R.color.tonal));
        surface.setCornerRadius(dp(c, 22));
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22606659), surface, null));
        if (icon != 0) {
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
            button.setCompoundDrawableTintList(ColorStateList.valueOf(c.getColor(R.color.on_tonal)));
            button.setCompoundDrawablePadding(dp(c, 18));
        }
        button.setOnClickListener(click);
        return button;
    }
}

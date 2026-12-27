package com.ibop.quickpanel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/** Material-style rendering of a settings page: grouped rounded cards under a large title. */
final class SettingsView extends FrameLayout {
    interface Owner {
        void open(SettingsMirror.Item item);
        void toggle(SettingsMirror.Item item);
        void slide(SettingsMirror.Item item, float value);
        void back();
        void useOriginal();
    }

    private final Owner owner;
    private final float d;
    private final int accent, ink, dim, card, back;
    private final boolean dark;
    private final LinearLayout column, rows;
    private final TextView heading;
    private final ScrollView scroll;
    private String drawn = "";

    SettingsView(Context context, Owner owner) {
        super(context);
        this.owner = owner;
        d = getResources().getDisplayMetrics().density;
        dark = Looks.dark(context);
        int chosen = context.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("accent", 0);
        if (chosen == 0) {
            chosen = Build.VERSION.SDK_INT >= 31
                ? context.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600)
                : dark ? 0xffcfbdfe : 0xff5e4b96;
        }
        chosen |= 0xff000000;
        ink = dark ? 0xfff3eefa : 0xff1f1a26;
        // a very pale accent would vanish on the light screen
        accent = !dark && Color.red(chosen) + Color.green(chosen) + Color.blue(chosen) > 660 ? ink : chosen;
        dim = dark ? 0xaaf3eefa : 0xaa1f1a26;
        card = dark ? 0xff221d2b : 0xffffffff;
        back = dark ? 0xff121016 : 0xfff1eaf5;
        setBackgroundColor(back);
        setClickable(true);

        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(12), px(10), px(12), 0);
        bar.addView(pill("\u2190", 20, owner::back), px(48), px(44));
        bar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(pill("Original", 13, owner::useOriginal), px(92), px(40));
        column.addView(bar, -1, -2);

        heading = label("Settings", 34, ink, false);
        heading.setPadding(px(24), px(18), px(24), px(14));
        column.addView(heading, -1, -2);

        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(px(16), 0, px(16), px(32));
        scroll = new ScrollView(context);
        scroll.addView(rows);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        addView(column, -1, -1);
        setContentDescription("Themed settings");
    }

    private int px(float v) { return Math.round(v * d); }

    private TextView label(String value, float size, int colour, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable shape(int colour, float top, float bottom) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadii(new float[]{px(top), px(top), px(top), px(top), px(bottom), px(bottom), px(bottom), px(bottom)});
        return g;
    }

    private TextView pill(String value, float size, Runnable action) {
        TextView t = label(value, size, ink, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888), shape(card, 22, 22), null));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    /** Draws the page. `arrived` means it is a different page from the one before. */
    void page(String title, List<SettingsMirror.Item> items, boolean arrived) {
        StringBuilder all = new StringBuilder(title);
        for (SettingsMirror.Item i : items) all.append(i.shown());
        if (all.toString().equals(drawn)) return;
        drawn = all.toString();
        heading.setText(title.isEmpty() ? "Settings" : title);
        int keep = arrived ? 0 : scroll.getScrollY();
        rows.removeAllViews();
        for (int i = 0; i < items.size(); i++) {
            SettingsMirror.Item item = items.get(i);
            if (item.type == SettingsMirror.Item.HEADER) {
                TextView h = label(item.title, 14, accent, true);
                h.setPadding(px(8), px(18), px(8), px(8));
                rows.addView(h, -1, -2);
                continue;
            }
            // neighbours share one card: round only its outer corners
            boolean first = i == 0 || items.get(i - 1).type == SettingsMirror.Item.HEADER || (i % 5 == 0);
            boolean last = i == items.size() - 1 || items.get(i + 1).type == SettingsMirror.Item.HEADER || ((i + 1) % 5 == 0);
            View row = row(item, first ? 24 : 6, last ? 24 : 6);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.bottomMargin = px(last ? 12 : 3);
            rows.addView(row, p);
        }
        if (arrived) {
            for (int i = 0; i < Math.min(12, rows.getChildCount()); i++) {
                View v = rows.getChildAt(i);
                v.setAlpha(0);
                v.setTranslationY(px(30));
                v.animate().alpha(1).translationY(0).setStartDelay(25L * i).setDuration(320)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
            }
            heading.setAlpha(0);
            heading.animate().alpha(1).setDuration(250).start();
        }
        scroll.post(() -> scroll.scrollTo(0, keep));
    }

    private View row(SettingsMirror.Item item, float top, float bottom) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(16), px(14), px(16), px(14));
        row.setMinimumHeight(px(72));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888), shape(card, top, bottom), null));
        row.setAlpha(item.enabled ? 1 : 0.5f);
        row.addView(new Badge(getContext(), item.title), px(40), px(40));

        LinearLayout words = new LinearLayout(getContext());
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(label(item.title, 17, ink, false));
        if (!item.summary.isEmpty()) words.addView(label(item.summary, 14, dim, false));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = px(16);
        row.addView(words, p);

        if (item.type == SettingsMirror.Item.SWITCH) {
            Switch s = new Switch(getContext());
            s.setChecked(item.on);
            s.setEnabled(item.enabled);
            s.setThumbTintList(ColorStateList.valueOf(item.on ? accent : 0xff938f99));
            s.setTrackTintList(ColorStateList.valueOf(item.on ? accent & 0x80ffffff : 0x55938f99));
            s.setOnClickListener(v -> owner.toggle(item));
            row.addView(s);
        } else if (item.type == SettingsMirror.Item.SLIDER) {
            SeekBar bar = new SeekBar(getContext());
            bar.setMax(1000);
            bar.setProgress(Math.round(item.value * 1000));
            bar.setProgressTintList(ColorStateList.valueOf(accent));
            bar.setThumbTintList(ColorStateList.valueOf(accent));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int value, boolean user) { }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { owner.slide(item, s.getProgress() / 1000f); }
            });
            words.addView(bar, -1, px(40));
        }
        if (item.type != SettingsMirror.Item.SLIDER) row.setOnClickListener(v -> { if (item.enabled) owner.open(item); });
        return row;
    }

    /** A coloured circle with an icon that suits the row, or its first letter. */
    private final class Badge extends View {
        private final String title;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final Painter painter = new Painter();

        Badge(Context context, String title) {
            super(context);
            this.title = title;
        }

        @Override protected void onDraw(Canvas canvas) {
            String t = title.toLowerCase(Locale.ROOT);
            String[][] words = {{"wi-fi", "wlan", "network", "internet"}, {"bluetooth", "connected device", "device connection"},
                {"disturb"}, {"airplane", "flight"}, {"hotspot", "tether"}, {"location"}, {"sim", "mobile", "data usage"},
                {"battery", "power"}, {"dark", "wallpaper", "theme"}, {"sound", "volume", "ringtone", "vibrat"}, {"display", "brightness"},
                {"security", "password", "lock", "fingerprint", "face", "privacy"}, {"notification"}, {"clock", "date", "time", "alarm"},
                {"camera"}, {"nfc"}, {"cast", "screen mirroring"}, {"rotat"}};
            int[] icons = {0, 1, 2, 7, 10, 11, 12, 13, 14, 15, 20, 18, 33, 6, 17, 16, 5, 8};
            int[] colours = {0xff1a73e8, 0xff188038, 0xffd93025, 0xffe8710a, 0xff9334e6, 0xff007b83, 0xffc5221f, 0xff5f6368};
            int icon = -1;
            for (int i = 0; i < words.length && icon < 0; i++) {
                for (String word : words[i]) if (t.contains(word)) { icon = icons[i]; break; }
            }
            float r = getWidth() / 2f;
            paint.setColor(colours[(icon >= 0 ? icon : title.hashCode() & 0x7fffffff) % colours.length]);
            canvas.drawCircle(r, r, r, paint);
            if (icon >= 0) {
                painter.icon(canvas, icon, r * 0.45f, r * 0.45f, r * 1.1f, Color.WHITE);
            } else {
                paint.setColor(Color.WHITE);
                paint.setTextSize(r * 0.9f);
                paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                canvas.drawText(title.isEmpty() ? "" : title.substring(0, 1).toUpperCase(Locale.getDefault()), r, r * 1.32f, paint);
            }
        }
    }
}

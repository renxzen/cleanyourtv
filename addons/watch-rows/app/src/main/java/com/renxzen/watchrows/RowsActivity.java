package com.renxzen.watchrows;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public class RowsActivity extends Activity {
    private static final String PERMISSION = "android.permission.READ_TV_LISTINGS";
    private static final int TILE_H_DP = 140;
    private Images images;
    private ScrollView root;
    private boolean loading;
    private final List<View> pendingRows = new ArrayList<>();
    private final List<List<Runnable>> pendingLoads = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        images = new Images(getContentResolver(), getCacheDir(), "posters");
        root = new ScrollView(this);
        root.setBackgroundColor(Color.rgb(12, 10, 20));
        root.setFillViewport(true);
        setContentView(root);
        root.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override public void onScrollChanged() { loadNearRows(); }
        });
    }

    /** Posters load only for rows within three screens of the viewport; slow apps can have hundreds. */
    private void loadNearRows() {
        int limit = root.getScrollY() + root.getHeight() * 3;
        for (int i = 0; i < pendingRows.size(); ) {
            if (pendingRows.get(i).getTop() > limit) { i++; continue; }
            for (Runnable r : pendingLoads.get(i)) r.run();
            pendingRows.remove(i);
            pendingLoads.remove(i);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {PERMISSION}, 1);
            show(message(getString(R.string.need_permission)));
            return;
        }
        reload();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) reload();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        images.shutdown();
    }

    private void reload() {
        if (loading) return;
        loading = true;
        new Thread(new Runnable() {
            @Override public void run() {
                List<Rows.Row> rows = null;
                try { rows = Rows.load(getContentResolver()); } catch (Exception ignored) { }
                final List<Rows.Row> result = rows;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        if (isDestroyed()) return;
                        show(result == null || result.isEmpty() ? message(getString(R.string.empty)) : build(result));
                    }
                });
            }
        }).start();
    }

    private void show(View content) {
        root.removeAllViews();
        root.addView(content);
        root.scrollTo(0, 0);
        root.post(new Runnable() {
            @Override public void run() { loadNearRows(); }
        });
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private View message(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(48), dp(48), dp(48), dp(48));
        return t;
    }

    private View build(List<Rows.Row> rows) {
        pendingRows.clear();
        pendingLoads.clear();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(48), dp(32), dp(24), dp(48));
        boolean first = true;
        for (Rows.Row r : rows) {
            TextView head = new TextView(this);
            head.setText(r.title);
            head.setTextColor(Color.WHITE);
            head.setTextSize(20);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            head.setPadding(dp(8), dp(20), 0, dp(8));
            col.addView(head);
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipChildren(false);
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            List<Runnable> loads = new ArrayList<>();
            for (Rows.Item it : r.items) {
                View tile = tile(it, loads);
                line.addView(tile);
                if (first) { tile.requestFocus(); first = false; }
            }
            hs.addView(line);
            col.addView(hs);
            pendingRows.add(hs);
            pendingLoads.add(loads);
        }
        return col;
    }

    private View tile(final Rows.Item it, List<Runnable> loads) {
        int h = dp(TILE_H_DP), w = (int) Math.round(h * it.ratio);
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setFocusable(true);
        tile.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w + dp(8), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(8), dp(4), dp(8));
        tile.setLayoutParams(lp);
        tile.setPadding(dp(4), dp(4), dp(4), dp(4));
        tile.setBackground(frame(Color.TRANSPARENT));

        FrameLayout art = new FrameLayout(this);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackgroundColor(Color.rgb(40, 34, 64));
        art.addView(img, new FrameLayout.LayoutParams(w, h));
        if (it.progress > 0) {
            ProgressBar p = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            p.setMax(100);
            p.setProgress(it.progress);
            art.addView(p, new FrameLayout.LayoutParams(w, dp(4), Gravity.BOTTOM));
        }
        tile.addView(art, new LinearLayout.LayoutParams(w, h));
        TextView title = new TextView(this);
        title.setText(it.title);
        title.setTextColor(Color.LTGRAY);
        title.setTextSize(14);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, dp(4), 0, 0);
        tile.addView(title, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (it.poster != null) {
            final ImageView target = img;
            final int height = h;
            loads.add(new Runnable() {
                @Override public void run() { images.load(it.poster, height, target); }
            });
        }
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean focused) {
                v.setBackground(frame(focused ? Color.WHITE : Color.TRANSPARENT));
                v.animate().scaleX(focused ? 1.06f : 1f).scaleY(focused ? 1.06f : 1f).setDuration(120).start();
            }
        });
        tile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { open(it); }
        });
        return tile;
    }

    private GradientDrawable frame(int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        d.setStroke(dp(2), stroke);
        d.setCornerRadius(dp(4));
        return d;
    }

    private void open(Rows.Item it) {
        try {
            Intent i = Intent.parseUri(it.intentUri, Intent.URI_INTENT_SCHEME);
            i.setSelector(null);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show();
        }
    }
}

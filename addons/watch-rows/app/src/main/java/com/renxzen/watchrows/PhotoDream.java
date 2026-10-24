package com.renxzen.watchrows;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import java.util.Collections;
import java.util.List;

/** Screensaver: Jellyfin's artwork as a slow slideshow, from a local cache; a clock while there is none. */
public class PhotoDream extends DreamService {
    private static final String JELLYFIN = "org.jellyfin.androidtv";
    private static final int HEIGHT = 1080;
    private static final long SHOW_MS = 20000, FADE_MS = 1500;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private Thread worker;
    private ImageView front, back;
    private View clock;

    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        front = new ImageView(this);
        back = new ImageView(this);
        for (ImageView v : new ImageView[] {front, back}) {
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setAlpha(0f);
            stage.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        clock = clock();
        stage.addView(clock, new FrameLayout.LayoutParams(-1, -1));
        setContentView(stage);
    }

    private View clock() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("h:mm");
        time.setTextColor(Color.WHITE);
        time.setTextSize(120);
        time.setGravity(Gravity.CENTER);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE d MMMM");
        date.setFormat12Hour("EEEE d MMMM");
        date.setTextColor(Color.LTGRAY);
        date.setTextSize(28);
        date.setGravity(Gravity.CENTER);
        box.addView(time);
        box.addView(date);
        return box;
    }

    @Override public void onDreamingStarted() {
        super.onDreamingStarted();
        running = true;
        worker = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        });
        worker.start();
    }

    @Override public void onDreamingStopped() {
        running = false;
        if (worker != null) worker.interrupt();
        super.onDreamingStopped();
    }

    private void loop() {
        final Images images = new Images(getContentResolver(), getCacheDir(), "dream");
        try {
            List<String> uris;
            try { uris = Rows.posters(getContentResolver(), JELLYFIN); } catch (Exception e) { uris = Collections.emptyList(); }
            Collections.shuffle(uris);
            final List<String> all = uris;
            // Fills the cache while the slideshow runs; shown images come from the cache only.
            Thread fill = new Thread(new Runnable() {
                @Override public void run() {
                    for (String uri : all) {
                        if (!running) return;
                        if (!images.cached(uri)) images.fetch(uri, HEIGHT);
                    }
                }
            });
            fill.start();
            int next = 0;
            while (running) {
                String pick = null;
                for (int i = 0; i < all.size() && pick == null; i++) {
                    String uri = all.get((next + i) % all.size());
                    if (images.cached(uri)) { pick = uri; next = (next + i + 1) % all.size(); }
                }
                Bitmap b = pick == null ? null : images.fetch(pick, HEIGHT);
                if (b == null) {
                    ui.post(new Runnable() {
                        @Override public void run() { clock.setVisibility(View.VISIBLE); }
                    });
                    Thread.sleep(2000);
                    continue;
                }
                show(b);
                Thread.sleep(SHOW_MS);
            }
        } catch (InterruptedException ignored) {
        } finally {
            images.shutdown();
        }
    }

    private void show(final Bitmap b) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (!running) return;
                clock.setVisibility(View.GONE);
                final ImageView old = front;
                front = back;
                back = old;
                front.setImageBitmap(b);
                front.bringToFront();
                front.animate().alpha(1f).setDuration(FADE_MS).withEndAction(new Runnable() {
                    @Override public void run() { back.setAlpha(0f); }
                }).start();
            }
        });
    }
}

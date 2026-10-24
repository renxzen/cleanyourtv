package com.renxzen.watchrows;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Loads a poster from https or a content provider into an ImageView, scaled to the tile height. */
final class Images {
    private static final int MAX_BYTES = 4 << 20;
    private static final long KEEP_MS = 14L * 24 * 3600 * 1000;
    private final ExecutorService web = Executors.newFixedThreadPool(3);
    private final ExecutorService provider = Executors.newFixedThreadPool(3); // slow: apps may fetch full-size art
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache =
        new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 6)) {
            @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
        };
    private final ContentResolver resolver;
    private final File dir;

    Images(ContentResolver resolver, File cacheDir, String sub) {
        this.resolver = resolver;
        this.dir = new File(cacheDir, sub);
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (System.currentTimeMillis() - f.lastModified() > KEEP_MS) f.delete();
    }

    void shutdown() { web.shutdownNow(); provider.shutdownNow(); }

    void load(final String uri, final int targetHeight, final ImageView view) {
        view.setTag(uri);
        Bitmap hit = cache.get(uri);
        if (hit != null) { view.setImageBitmap(hit); return; }
        (uri.startsWith("https") ? web : provider).execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = fetch(uri, targetHeight);
                if (b == null) return;
                cache.put(uri, b);
                ui.post(new Runnable() {
                    @Override public void run() { if (uri.equals(view.getTag())) view.setImageBitmap(b); }
                });
            }
        });
    }

    boolean cached(String uri) { return file(uri).exists(); }

    private File file(String uri) {
        return new File(dir, Integer.toHexString(uri.hashCode()) + Integer.toHexString(uri.length()) + ".jpg");
    }

    /** Blocking: the cached copy when there is one, else a download that is then cached. Null on failure. */
    Bitmap fetch(String uri, int targetHeight) {
        File f = file(uri);
        if (f.exists()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) { f.setLastModified(System.currentTimeMillis()); return b; }
        }
        Bitmap b = download(uri, targetHeight);
        if (b != null) {
            try (FileOutputStream out = new FileOutputStream(f)) {
                b.compress(Bitmap.CompressFormat.JPEG, 85, out);
            } catch (Exception e) {
                f.delete();
            }
        }
        return b;
    }

    private Bitmap download(String uri, int targetHeight) {
        try (InputStream in = open(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > MAX_BYTES) return null;
            }
            byte[] data = buf.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outHeight / (sample * 2) >= targetHeight) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            return null;
        }
    }

    private InputStream open(String uri) throws Exception {
        Uri u = Uri.parse(uri);
        String scheme = u.getScheme();
        if ("https".equals(scheme)) {
            HttpURLConnection c = (HttpURLConnection) new URL(uri).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            return c.getInputStream();
        }
        if ("content".equals(scheme) || "android.resource".equals(scheme)) return resolver.openInputStream(u);
        return null;
    }
}

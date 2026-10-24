package com.renxzen.watchrows;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads Continue watching and preview-channel rows from the TV provider for a fixed set of apps. */
final class Rows {
    static final String[] PACKAGES = {
        "com.crunchyroll.crunchyroid", "org.jellyfin.androidtv", "com.google.android.youtube.tv", "com.spotify.tv.android"};
    static final String[] NAMES = {"Crunchyroll", "Jellyfin", "YouTube", "Spotify"};
    private static final int MAX_ITEMS = 15;
    // TvContract poster_art_aspect_ratio: 16:9, 3:2, 4:3, 1:1, 2:3, movie poster.
    private static final double[] RATIOS = {16 / 9.0, 3 / 2.0, 4 / 3.0, 1, 2 / 3.0, 1 / 1.441};

    static final class Item {
        String title, poster, intentUri;
        double ratio = RATIOS[0];
        int progress; // percent, 0 when unknown
        long weight, id, engaged;
    }

    static final class Row {
        final String title;
        final List<Item> items = new ArrayList<>();
        Row(String title) { this.title = title; }
    }

    private static String s(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    private static long l(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? 0 : c.getLong(i);
    }

    private static int appIndex(String pkg) {
        for (int i = 0; i < PACKAGES.length; i++) if (PACKAGES[i].equals(pkg)) return i;
        return -1;
    }

    private static Item item(Cursor c) {
        Item it = new Item();
        it.title = s(c, "title");
        it.poster = s(c, "poster_art_uri");
        it.intentUri = s(c, "intent_uri");
        it.weight = l(c, "weight");
        it.id = l(c, "_id");
        it.engaged = l(c, "last_engagement_time_utc_millis");
        int ar = (int) l(c, "poster_art_aspect_ratio");
        if (ar >= 0 && ar < RATIOS.length) it.ratio = RATIOS[ar];
        long dur = l(c, "duration_millis"), pos = l(c, "last_playback_position_millis");
        if (dur > 0 && pos > 0) it.progress = (int) Math.min(100, pos * 100 / dur);
        return it;
    }

    private static void trim(Row r) {
        if (r.items.size() > MAX_ITEMS) r.items.subList(MAX_ITEMS, r.items.size()).clear();
    }

    /** Distinct content:// poster URIs one app publishes, from its Watch Next and preview rows. */
    static List<String> posters(ContentResolver cr, String pkg) {
        List<String> out = new ArrayList<>();
        for (String path : new String[] {"preview_program", "watch_next_program"}) {
            try (Cursor c = cr.query(Uri.parse("content://android.media.tv/" + path), null, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String p = s(c, "poster_art_uri");
                    if (pkg.equals(s(c, "package_name")) && p != null && p.startsWith("content:") && !out.contains(p)) out.add(p);
                }
            }
        }
        return out;
    }

    /** Watch Next rows first (one per app), then one row per preview channel, apps in PACKAGES order. */
    static List<Row> load(ContentResolver cr) {
        List<Row> out = new ArrayList<>();
        Row[] next = new Row[PACKAGES.length];
        try (Cursor c = cr.query(Uri.parse("content://android.media.tv/watch_next_program"), null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                int a = appIndex(s(c, "package_name"));
                if (a < 0) continue;
                if (next[a] == null) next[a] = new Row("Continue on " + NAMES[a]);
                next[a].items.add(item(c));
            }
        }
        for (Row r : next) {
            if (r == null) continue;
            Collections.sort(r.items, new Comparator<Item>() {
                @Override public int compare(Item x, Item y) { return Long.compare(y.engaged, x.engaged); }
            });
            trim(r);
            out.add(r);
        }

        Map<Long, String[]> channels = new HashMap<>(); // id -> {app index, name}
        try (Cursor c = cr.query(Uri.parse("content://android.media.tv/channel"), null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                int a = appIndex(s(c, "package_name"));
                String name = s(c, "display_name");
                if (a >= 0 && name != null) channels.put(l(c, "_id"), new String[] {String.valueOf(a), name});
            }
        }
        Map<Long, Row> byChannel = new HashMap<>();
        try (Cursor c = cr.query(Uri.parse("content://android.media.tv/preview_program"), null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                long ch = l(c, "channel_id");
                String[] info = channels.get(ch);
                if (info == null) continue;
                Row r = byChannel.get(ch);
                if (r == null) {
                    r = new Row(NAMES[Integer.parseInt(info[0])] + ": " + info[1]);
                    byChannel.put(ch, r);
                }
                r.items.add(item(c));
            }
        }
        List<Long> ids = new ArrayList<>(byChannel.keySet());
        Collections.sort(ids, new Comparator<Long>() {
            @Override public int compare(Long x, Long y) {
                int d = Integer.parseInt(channels.get(x)[0]) - Integer.parseInt(channels.get(y)[0]);
                return d != 0 ? d : Long.compare(x, y);
            }
        });
        for (Long id : ids) {
            Row r = byChannel.get(id);
            Collections.sort(r.items, new Comparator<Item>() {
                @Override public int compare(Item x, Item y) {
                    return x.weight != y.weight ? Long.compare(y.weight, x.weight) : Long.compare(x.id, y.id);
                }
            });
            trim(r);
            out.add(r);
        }
        return out;
    }
}

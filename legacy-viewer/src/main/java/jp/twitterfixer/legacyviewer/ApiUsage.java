package jp.twitterfixer.legacyviewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class ApiUsage {
    private static final String TAG = "RetroFeed";
    private static final String PREFS = "retrofeed_api_usage";
    private static final long PERSIST_INTERVAL_MS = 1000;
    private static String day;
    private static int total;
    private static int timelines;
    private static int follows;
    private static int details;
    private static int searches;
    private static int profiles;
    private static long lastPersist;

    static final class Snapshot {
        final int total;
        final int timelines;
        final int follows;
        final int details;
        final int searches;
        final int profiles;

        Snapshot(int total, int timelines, int follows, int details,
                int searches, int profiles) {
            this.total = total;
            this.timelines = timelines;
            this.follows = follows;
            this.details = details;
            this.searches = searches;
            this.profiles = profiles;
        }
    }

    private ApiUsage() {
    }

    static synchronized void record(Context context, String path) {
        initialize(context);
        total++;
        if (path.contains("/following")) {
            follows++;
        } else if (path.contains("/statuses")) {
            timelines++;
        } else if (path.contains("/conversation/") || path.contains("/status/")) {
            details++;
        } else if (path.contains("/search")) {
            searches++;
        } else {
            profiles++;
        }
        if (System.currentTimeMillis() - lastPersist >= PERSIST_INTERVAL_MS) {
            persist(context);
        }
    }

    static synchronized Snapshot getSnapshot(Context context) {
        initialize(context);
        return new Snapshot(total, timelines, follows, details, searches, profiles);
    }

    static synchronized void flush(Context context) {
        initialize(context);
        persist(context);
    }

    private static void initialize(Context context) {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US)
                .format(new Date());
        if (today.equals(day)) return;
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (today.equals(preferences.getString("day", ""))) {
            day = today;
            total = preferences.getInt("total", 0);
            timelines = preferences.getInt("timelines", 0);
            follows = preferences.getInt("follows", 0);
            details = preferences.getInt("details", 0);
            searches = preferences.getInt("searches", 0);
            profiles = preferences.getInt("profiles", 0);
        } else {
            day = today;
            total = 0;
            timelines = 0;
            follows = 0;
            details = 0;
            searches = 0;
            profiles = 0;
            persist(context);
        }
    }

    private static void persist(Context context) {
        SharedPreferences.Editor editor =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        editor.putString("day", day);
        editor.putInt("total", total);
        editor.putInt("timelines", timelines);
        editor.putInt("follows", follows);
        editor.putInt("details", details);
        editor.putInt("searches", searches);
        editor.putInt("profiles", profiles);
        if (!editor.commit()) {
            Log.w(TAG, "Could not persist API usage counters.");
        }
        lastPersist = System.currentTimeMillis();
    }
}

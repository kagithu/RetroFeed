package jp.twitterfixer.legacyviewer;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PostMonitorService extends Service {
    private static final String TAG = "RetroFeedMonitor";
    private static final String PREFS = "retrofeed";
    private static final String MONITORS_KEY = "monitored_accounts";
    private static final String INTERVAL_KEY = "monitor_interval_minutes";
    private int latestStartId;
    private boolean running;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        synchronized (this) {
            latestStartId = startId;
            if (running) return START_NOT_STICKY;
            running = true;
        }
        final PowerManager.WakeLock wakeLock = ((PowerManager) getSystemService(
                Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        try {
            wakeLock.acquire();
        } catch (RuntimeException exception) {
            synchronized (this) {
                running = false;
            }
            Log.e(TAG, "Could not acquire wake lock.", exception);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    checkMonitoredAccounts();
                } catch (Exception exception) {
                    Log.e(TAG, "Monitor check failed.", exception);
                } finally {
                    if (wakeLock.isHeld()) wakeLock.release();
                    int stopId;
                    synchronized (PostMonitorService.this) {
                        running = false;
                        stopId = latestStartId;
                    }
                    stopSelfResult(stopId);
                }
            }
        }, "RetroFeedMonitor").start();
        return START_NOT_STICKY;
    }

    private void checkMonitoredAccounts() {
        SharedPreferences preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (preferences.getInt(INTERVAL_KEY, 0) <= 0) return;
        List<String> handles = parseHandles(preferences.getString(MONITORS_KEY, ""));
        FxTwitterApi api = new FxTwitterApi(this);
        for (int i = 0; i < handles.size(); i++) {
            String handle = handles.get(i);
            try {
                List<FxTwitterApi.Post> posts = api.getPosts(handle, 3, true);
                String newestId = newestId(posts);
                if (newestId.length() == 0) continue;
                String key = "monitor_last_" + handle.toLowerCase(Locale.US);
                String previousId = preferences.getString(key, "");
                if (previousId.length() == 0) {
                    if (!preferences.edit().putString(key, newestId).commit()) {
                        Log.w(TAG, "Could not save initial post ID for @" + handle);
                    }
                } else if (compareIds(newestId, previousId) > 0) {
                    int newCount = countNewPosts(posts, previousId);
                    if (notifyNewPosts(handle, newCount)
                            && !preferences.edit().putString(key, newestId).commit()) {
                        Log.w(TAG, "Could not save latest post ID for @" + handle);
                    }
                }
            } catch (Exception exception) {
                Log.w(TAG, "Could not check @" + handle, exception);
            }
        }
        ApiUsage.flush(this);
    }

    private boolean notifyNewPosts(String handle, int newCount) {
        String message = newCount > 1
                ? newCount + LegacyText.localize("件の新しい投稿があります。")
                : LegacyText.localize("新しい投稿があります。");
        Intent launch = new Intent(this, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this,
                handle.toLowerCase(Locale.US).hashCode(), launch,
                PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            Notification notification = new Notification(
                    android.R.drawable.stat_notify_more,
                    LegacyText.localize("@" + handle + " の新しい投稿"),
                    System.currentTimeMillis());
            try {
                notification.getClass().getMethod("setLatestEventInfo",
                        Context.class, CharSequence.class, CharSequence.class,
                        PendingIntent.class).invoke(notification, this,
                        "@" + handle, LegacyText.localize(message), pending);
            } catch (NoSuchMethodException exception) {
                notification = buildModernNotification(handle, message, pending);
            }
            notification.flags |= Notification.FLAG_AUTO_CANCEL;
            int notificationId = handle.toLowerCase(Locale.US).hashCode() & 0x7fffffff;
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .notify(notificationId, notification);
            return true;
        } catch (Exception exception) {
            Log.e(TAG, "Could not show a notification for @" + handle, exception);
            return false;
        }
    }

    private Notification buildModernNotification(String handle, String message,
            PendingIntent pending) throws Exception {
        Class<?> builderType = Class.forName("android.app.Notification$Builder");
        Object builder = builderType.getConstructor(Context.class).newInstance(this);
        builderType.getMethod("setSmallIcon", Integer.TYPE)
                .invoke(builder, android.R.drawable.stat_notify_more);
        builderType.getMethod("setContentTitle", CharSequence.class)
                .invoke(builder, LegacyText.localize("@" + handle));
        builderType.getMethod("setContentText", CharSequence.class)
                .invoke(builder, LegacyText.localize(message));
        builderType.getMethod("setContentIntent", PendingIntent.class)
                .invoke(builder, pending);
        builderType.getMethod("setAutoCancel", Boolean.TYPE).invoke(builder, true);
        if (Build.VERSION.SDK_INT >= 26) {
            Class<?> channelType = Class.forName("android.app.NotificationChannel");
            Object channel = channelType.getConstructor(
                    String.class, CharSequence.class, Integer.TYPE)
                    .newInstance("retrofeed_posts",
                            LegacyText.localize("RetroFeed 投稿通知"), 3);
            NotificationManager manager =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            manager.getClass().getMethod("createNotificationChannel", channelType)
                    .invoke(manager, channel);
            builderType.getMethod("setChannelId", String.class)
                    .invoke(builder, "retrofeed_posts");
        }
        try {
            return (Notification) builderType.getMethod("build").invoke(builder);
        } catch (NoSuchMethodException exception) {
            return (Notification) builderType.getMethod("getNotification").invoke(builder);
        }
    }

    private static List<String> parseHandles(String saved) {
        List<String> handles = new ArrayList<String>();
        String[] parts = saved.split(",");
        for (int i = 0; i < parts.length; i++) {
            String value = parts[i].trim();
            if (value.startsWith("@")) value = value.substring(1);
            if (value.matches("[A-Za-z0-9_]{1,15}")
                    && !containsIgnoreCase(handles, value)) {
                handles.add(value);
            }
        }
        return handles;
    }

    private static boolean containsIgnoreCase(List<String> handles, String value) {
        for (int i = 0; i < handles.size(); i++) {
            if (handles.get(i).equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    private static String newestId(List<FxTwitterApi.Post> posts) {
        String newest = "";
        for (int i = 0; i < posts.size(); i++) {
            String id = posts.get(i).id;
            if (id.matches("[0-9]{2,20}") && compareIds(id, newest) > 0) {
                newest = id;
            }
        }
        return newest;
    }

    private static int countNewPosts(List<FxTwitterApi.Post> posts, String previousId) {
        int count = 0;
        for (int i = 0; i < posts.size(); i++) {
            String id = posts.get(i).id;
            if (id.matches("[0-9]{2,20}") && compareIds(id, previousId) > 0) {
                count++;
            }
        }
        return count;
    }

    private static int compareIds(String first, String second) {
        if (first.length() != second.length()) {
            return first.length() < second.length() ? -1 : 1;
        }
        return first.compareTo(second);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

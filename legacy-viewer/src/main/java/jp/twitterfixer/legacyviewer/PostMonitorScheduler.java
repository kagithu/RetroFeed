package jp.twitterfixer.legacyviewer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.List;

final class PostMonitorScheduler {
    private static final String PREFS = "retrofeed";
    private static final String MONITORS_KEY = "monitored_accounts";
    private static final String INTERVAL_KEY = "monitor_interval_minutes";

    private PostMonitorScheduler() {
    }

    static void schedule(Context context) {
        Context appContext = context.getApplicationContext();
        SharedPreferences preferences =
                appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int minutes = preferences.getInt(INTERVAL_KEY, 0);
        String monitors = preferences.getString(MONITORS_KEY, "");
        Intent intent = new Intent(appContext, MonitorAlarmReceiver.class);
        PendingIntent pending = PendingIntent.getBroadcast(appContext, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        alarms.cancel(pending);
        if (minutes <= 0 || monitors.trim().length() == 0) return;

        long interval = minutes * 60L * 1000L;
        alarms.setRepeating(AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + interval, interval, pending);
    }
}

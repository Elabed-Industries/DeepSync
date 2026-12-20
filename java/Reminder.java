package app.stark.alfred;

import android.app.*;
import android.content.*;
import org.json.*;

public class Reminder extends BroadcastReceiver {
  static final String CHANNEL = "agenda";

  static void sync(Context c, boolean fire) throws Exception {
    AlarmManager a = c.getSystemService(AlarmManager.class);
    NotificationManager n = c.getSystemService(NotificationManager.class);
    n.createNotificationChannel(
        new NotificationChannel(CHANNEL, "DeepSync", NotificationManager.IMPORTANCE_HIGH));
    PendingIntent pi =
        PendingIntent.getBroadcast(
            c, 0, new Intent(c, Reminder.class), PendingIntent.FLAG_IMMUTABLE);
    a.cancel(pi);
    JSONArray list = new JSONObject(Vault.get(c, "data", "{}")).optJSONArray("tasks");
    if (list == null) return;
    long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
    SharedPreferences prefs = c.getSharedPreferences("fired", 0);
    for (int i = 0; i < list.length(); i++) {
      JSONObject t = list.getJSONObject(i);
      long when = t.optLong("at");
      String id = t.getString("id");
      if (t.optBoolean("done") || when <= 0 || prefs.getLong(id, 0) == when) continue;
      if (when > now) {
        next = Math.min(next, when);
        continue;
      }
      if (when < now - 86400000L) continue;
      if (!fire) {
        next = Math.min(next, now + 1500);
        continue;
      }
      if (n.areNotificationsEnabled()) {
        n.notify(
            id.hashCode(),
            new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("DeepSync")
                .setContentText(t.getString("text"))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        c,
                        0,
                        new Intent(c, Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE))
                .build());
        prefs.edit().putLong(id, when).apply();
      }
    }
    if (next < Long.MAX_VALUE) a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
  }

  public void onReceive(Context c, Intent i) {
    try {
      sync(c, true);
    } catch (Exception ex) {
      android.util.Log.w("DeepSync", "Reminder unavailable");
    }
  }
}

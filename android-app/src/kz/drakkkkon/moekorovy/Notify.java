package kz.drakkkkon.moekorovy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Системные уведомления: напоминания о ферме и новая версия приложения. */
final class Notify {
    static final int JOB_UPDATE = 1, JOB_SOON = 2, JOB_DAY = 3;
    private static final String FARM = "farm", UPDATES = "updates";
    private static final long HOUR = 3600_000L;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("notify", Context.MODE_PRIVATE);
    }

    static boolean allowed(Context c) {
        return c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static boolean remindersOn(Context c) {
        return prefs(c).getBoolean("farm", true);
    }

    static void setReminders(Context c, boolean on) {
        prefs(c).edit().putBoolean("farm", on).apply();
        if (!on) cancelReminders(c);
    }

    static void channels(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(FARM, "Напоминания о ферме", NotificationManager.IMPORTANCE_DEFAULT));
        m.createNotificationChannel(new NotificationChannel(UPDATES, "Новые версии", NotificationManager.IMPORTANCE_DEFAULT));
    }

    static void scheduleUpdateCheck(Context c) {
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        // повторное планирование сбивало бы отсчёт времени
        if (jobs.getPendingJob(JOB_UPDATE) != null) return;
        jobs.schedule(new JobInfo.Builder(JOB_UPDATE, new ComponentName(c, CheckJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(3 * HOUR)
                .setPersisted(true)
                .build());
    }

    /** Игру свернули: напомнить через 3 часа и через сутки. */
    static void scheduleReminders(Context c) {
        if (!remindersOn(c)) return;
        later(c, JOB_SOON, 3 * HOUR);
        later(c, JOB_DAY, 24 * HOUR);
    }

    private static void later(Context c, int id, long delay) {
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(id, new ComponentName(c, CheckJob.class))
                .setMinimumLatency(delay)
                .setPersisted(true)
                .build());
    }

    static void cancelReminders(Context c) {
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        jobs.cancel(JOB_SOON);
        jobs.cancel(JOB_DAY);
        c.getSystemService(NotificationManager.class).cancel(JOB_SOON);
    }

    static void remind(Context c, int job) {
        if (!remindersOn(c)) return;
        if (job == JOB_DAY) show(c, FARM, JOB_SOON, "Стадо соскучилось 🐄", "Вы не заходили целый день. Проведайте ферму!");
        else show(c, FARM, JOB_SOON, "Коровы ждут 🥛", "Пока вас не было, ферма поработала. Загляните за молоком.");
    }

    static void test(Context c) {
        show(c, FARM, 99, "Мое_коровы", "Му! Уведомления работают ✅");
    }

    /** Не из главного потока. Об одной версии сообщаем один раз. */
    static void checkUpdate(Context c) {
        try {
            Updater.Release r = Updater.check(c);
            if (r == null || prefs(c).getInt("told", 0) == r.code || !allowed(c)) return;
            show(c, UPDATES, 10, "Доступна версия " + r.version, "Нажмите, чтобы обновить Мое_коровы.");
            prefs(c).edit().putInt("told", r.code).apply();
        } catch (Exception e) {
            // нет связи: проверим в следующий раз
        }
    }

    private static void show(Context c, String channel, int id, String title, String body) {
        channels(c);
        Intent open = new Intent(c, MainActivity.class);
        c.getSystemService(NotificationManager.class).notify(id, new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(0xFF4C8C3B)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }
}

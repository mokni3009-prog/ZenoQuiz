package com.zeno.quiz

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/** Daily reminder for the daily challenge. Inexact alarm (no exact-alarm
 *  permission), rescheduled after each firing and after reboot. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("zeno_quiz", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("reminder_on", false)) return
        val lang = prefs.getString("lang", "ar") ?: "ar"
        val title = when (lang) {
            "fr" -> "Défi du jour Zeno Quiz"
            "en" -> "Zeno Quiz Daily Challenge"
            else -> "التحدي اليومي في Zeno Quiz"
        }
        val text = when (lang) {
            "fr" -> "Vos 10 questions du jour vous attendent !"
            "en" -> "Your 10 questions for today are waiting!"
            else -> "أسئلتك العشرة لليوم في انتظارك!"
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(
                CHANNEL, title, NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        val notification = builder
            .setSmallIcon(R.drawable.ic_calendar)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(1001, notification) } catch (_: SecurityException) {}
        schedule(context)
    }

    companion object {
        private const val CHANNEL = "daily_challenge"

        private fun pendingIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context, 1001,
                Intent(context, ReminderReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun schedule(context: Context) {
            val prefs = context.getSharedPreferences("zeno_quiz", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("reminder_on", false)) return
            val hour = prefs.getInt("reminder_hour", 19)
            val minute = prefs.getInt("reminder_minute", 0)
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pendingIntent(context))
            } catch (_: Exception) {
                try { am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pendingIntent(context)) }
                catch (_: Exception) {}
            }
        }

        fun cancel(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            try { am.cancel(pendingIntent(context)) } catch (_: Exception) {}
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ReminderReceiver.schedule(context)
    }
}

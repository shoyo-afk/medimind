package com.example.medimind

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build

class AlarmReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        val name = intent.getStringExtra("name") ?: return
        val dose = intent.getStringExtra("dose") ?: ""
        val time = intent.getStringExtra("time") ?: return
        val notifId = (id % 1000000000L).toInt()

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val buzz = longArrayOf(0, 700, 400, 700, 400, 700)

        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel("alarm", "Medicine alarms", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(sound, attrs)
            ch.enableVibration(true)
            ch.vibrationPattern = buzz
            nm.createNotificationChannel(ch)
        }

        fun extras(i: Intent, path: String): Intent = i
            .putExtra("id", id).putExtra("name", name).putExtra("dose", dose).putExtra("time", time)
            .setData(Uri.parse("medimind://$id/$path"))   // makes each medicine's buttons unique
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val screen = PendingIntent.getActivity(ctx, 0, extras(Intent(ctx, AlarmActivity::class.java), "open"), flags)
        val taken = PendingIntent.getBroadcast(ctx, 0,
            extras(Intent(ctx, ActionReceiver::class.java).putExtra("act", "taken"), "taken"), flags)
        val snooze = PendingIntent.getBroadcast(ctx, 0,
            extras(Intent(ctx, ActionReceiver::class.java).putExtra("act", "snooze"), "snooze"), flags)

        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, "alarm") else Notification.Builder(ctx)
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Time for $name")
            .setContentText(dose)
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX)
            .setSound(sound, attrs)
            .setVibrate(buzz)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(android.R.drawable.checkbox_on_background, "Taken", taken)
            .addAction(android.R.drawable.ic_menu_recent_history, "Snooze 10 min", snooze)
        val n = b.build()
        n.flags = n.flags or Notification.FLAG_INSISTENT   // keeps ringing until you tap a button
        nm.notify(notifId, n)

        // Set the same alarm again for tomorrow (a test ring must not move it)
        if (!intent.getBooleanExtra("test", false)) {
            Scheduler.scheduleOne(ctx, id, name, dose, time, tomorrow = true)
        }
    }
}

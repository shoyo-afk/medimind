package com.example.medimind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import java.util.Calendar

object Scheduler {
    private fun pending(ctx: Context, id: Long, name: String, dose: String, time: String, snooze: Boolean = false): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java)
            .putExtra("id", id).putExtra("name", name)
            .putExtra("dose", dose).putExtra("time", time)
        val code = ((id % 1000000000L) * 2 + (if (snooze) 1 else 0)).toInt()
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun fireAt(ctx: Context, millis: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
    }

    // Next time the clock shows "HH:MM": today if still ahead, otherwise tomorrow
    fun scheduleOne(ctx: Context, id: Long, name: String, dose: String, time: String, tomorrow: Boolean = false) {
        val (h, m) = time.split(":").map { it.toInt() }
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (tomorrow || timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        fireAt(ctx, c.timeInMillis, pending(ctx, id, name, dose, time))
    }

    fun snooze(ctx: Context, id: Long, name: String, dose: String, time: String) {
        fireAt(ctx, System.currentTimeMillis() + 10 * 60 * 1000L, pending(ctx, id, name, dose, time, snooze = true))
    }

    fun scheduleAll(ctx: Context, json: String) {
        val prefs = ctx.getSharedPreferences("medimind", Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (old in prefs.getStringSet("ids", emptySet())!!) {
            am.cancel(pending(ctx, old.toLong(), "", "", ""))
            am.cancel(pending(ctx, old.toLong(), "", "", "", snooze = true))
        }
        val arr = JSONArray(json)
        val ids = mutableSetOf<String>()
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val id = o.getLong("id")
            ids.add(id.toString())
            scheduleOne(ctx, id, o.getString("name"), o.getString("dose"), o.getString("time"))
        }
        prefs.edit().putStringSet("ids", ids).putString("json", json).apply()
    }
}

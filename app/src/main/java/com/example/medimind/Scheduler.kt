package com.example.medimind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import java.util.Calendar

object Scheduler {
    private fun requestCode(scheduleId: Long, snooze: Boolean): Int {
        val base = ((scheduleId % 1_000_000_000L) * 2L) % Int.MAX_VALUE
        return (base + if (snooze) 1L else 0L).toInt()
    }

    private fun pending(
        ctx: Context,
        scheduleId: Long,
        medicineId: Long,
        name: String,
        dose: String,
        time: String,
        snooze: Boolean = false
    ): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java)
            .putExtra("id", medicineId)
            .putExtra("scheduleId", scheduleId)
            .putExtra("name", name)
            .putExtra("dose", dose)
            .putExtra("time", time)
        return PendingIntent.getBroadcast(
            ctx,
            requestCode(scheduleId, snooze),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun fireAt(ctx: Context, millis: Long, pendingIntent: PendingIntent) {
        val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAllowed = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        if (exactAllowed) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pendingIntent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pendingIntent)
    }

    fun scheduleOne(
        ctx: Context,
        scheduleId: Long,
        medicineId: Long,
        name: String,
        dose: String,
        time: String,
        tomorrow: Boolean = false
    ) {
        val parts = time.split(":")
        if (parts.size != 2) return
        val hour = parts[0].toIntOrNull() ?: return
        val minute = parts[1].toIntOrNull() ?: return
        if (hour !in 0..23 || minute !in 0..59) return
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (tomorrow || timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        fireAt(
            ctx,
            calendar.timeInMillis,
            pending(ctx, scheduleId, medicineId, name, dose, time)
        )
    }

    fun snooze(
        ctx: Context,
        scheduleId: Long,
        medicineId: Long,
        name: String,
        dose: String,
        time: String
    ) {
        fireAt(
            ctx,
            System.currentTimeMillis() + 10 * 60 * 1000L,
            pending(ctx, scheduleId, medicineId, name, dose, time, snooze = true)
        )
    }

    fun cancelSchedule(ctx: Context, scheduleId: Long, medicineId: Long = 0L) {
        val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.cancel(pending(ctx, scheduleId, medicineId, "", "", ""))
        alarms.cancel(pending(ctx, scheduleId, medicineId, "", "", "", snooze = true))
    }

    fun scheduleAll(ctx: Context, json: String) {
        val prefs = ctx.getSharedPreferences("medimind", Context.MODE_PRIVATE)
        val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Cancel alarms created by previous schedules, including legacy one-time-per-medicine IDs.
        prefs.getStringSet("scheduleIds", emptySet()).orEmpty().forEach { raw ->
            raw.toLongOrNull()?.let { cancelSchedule(ctx, it) }
        }
        prefs.getStringSet("ids", emptySet()).orEmpty().forEach { raw ->
            raw.toLongOrNull()?.let { oldId ->
                alarms.cancel(pending(ctx, oldId, oldId, "", "", ""))
                alarms.cancel(pending(ctx, oldId, oldId, "", "", "", snooze = true))
            }
        }

        val array = try { JSONArray(json) } catch (_: Exception) { JSONArray() }
        val scheduleIds = mutableSetOf<String>()
        val medicineIds = mutableSetOf<String>()

        for (index in 0 until array.length()) {
            val medicine = array.optJSONObject(index) ?: continue
            val medicineId = medicine.optLong("id", 0L)
            if (medicineId <= 0L) continue
            medicineIds.add(medicineId.toString())
            val name = medicine.optString("name", "Medicine")
            val dose = medicine.optString("dose", "")
            val schedules = medicine.optJSONArray("schedules")
            if (schedules != null) {
                for (scheduleIndex in 0 until schedules.length()) {
                    val schedule = schedules.optJSONObject(scheduleIndex) ?: continue
                    val scheduleId = schedule.optLong("id", 0L)
                    val time = schedule.optString("time", "")
                    if (scheduleId <= 0L || time.isBlank() || !schedule.optBoolean("enabled", true)) continue
                    scheduleIds.add(scheduleId.toString())
                    scheduleOne(ctx, scheduleId, medicineId, name, dose, time)
                }
            } else {
                // Compatibility fallback for a legacy schedule payload.
                val time = medicine.optString("time", "")
                if (time.isNotBlank()) {
                    scheduleIds.add(medicineId.toString())
                    scheduleOne(ctx, medicineId, medicineId, name, dose, time)
                }
            }
        }

        prefs.edit()
            .putStringSet("scheduleIds", scheduleIds)
            .putStringSet("ids", medicineIds)
            .putString("json", json)
            .apply()
    }
}

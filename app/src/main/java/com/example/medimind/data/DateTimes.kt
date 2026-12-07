package com.example.medimind.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateTimes {
    private fun formatter(pattern: String) = SimpleDateFormat(pattern, Locale.US)

    fun today(): String = formatter("yyyy-MM-dd").format(Date())

    fun nowTime(): String = formatter("HH:mm").format(Date())

    fun dateAt(millis: Long): String = formatter("yyyy-MM-dd").format(Date(millis))

    fun parseDateMillis(date: String, endOfDay: Boolean = false): Long {
        val parsed = formatter("yyyy-MM-dd").parse(date)?.time ?: System.currentTimeMillis()
        val calendar = Calendar.getInstance().apply { timeInMillis = parsed }
        if (endOfDay) {
            calendar.set(Calendar.HOUR_OF_DAY, 23)
            calendar.set(Calendar.MINUTE, 59)
            calendar.set(Calendar.SECOND, 59)
            calendar.set(Calendar.MILLISECOND, 999)
        }
        return calendar.timeInMillis
    }

    fun todayAt(time: String): Long? = try {
        val parts = time.split(":")
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, parts[0].toInt())
            set(Calendar.MINUTE, parts[1].toInt())
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    } catch (_: Exception) {
        null
    }
}

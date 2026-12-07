package com.example.medimind

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.medimind.data.DateTimes
import com.example.medimind.data.DoseHistoryEntity
import com.example.medimind.data.MediMindDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        val action = intent.getStringExtra("act") ?: return
        val name = intent.getStringExtra("name") ?: ""
        val dose = intent.getStringExtra("dose") ?: ""
        val time = intent.getStringExtra("time") ?: "00:00"

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel((id % 1000000000L).toInt())

        if (action == "taken") {
            runBlocking(Dispatchers.IO) {
                val medicine = MediMindDatabase.get(ctx).medicines().all().firstOrNull { it.id == id }
                val scheduledTime = medicine?.time ?: time
                MediMindDatabase.get(ctx).doses().upsert(
                    DoseHistoryEntity(
                        medicineId = id,
                        scheduledDate = DateTimes.today(),
                        scheduledTime = scheduledTime,
                        status = "TAKEN",
                        actualTakenAt = System.currentTimeMillis()
                    )
                )
            }
        } else if (action == "snooze") {
            Scheduler.snooze(ctx, id, name, dose, time)
        }
    }
}

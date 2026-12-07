package com.example.medimind

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel((id % 1000000000L).toInt())          // stops the ringing
        if (intent.getStringExtra("act") == "snooze") {
            Scheduler.snooze(
                ctx, id,
                intent.getStringExtra("name") ?: "", intent.getStringExtra("dose") ?: "",
                intent.getStringExtra("time") ?: "00:00"
            )
        }
    }
}

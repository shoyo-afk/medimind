package com.example.medimind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

// After the phone restarts, set all alarms again
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val json = ctx.getSharedPreferences("medimind", Context.MODE_PRIVATE).getString("json", null) ?: return
        Scheduler.scheduleAll(ctx, json)
    }
}

package com.example.medimind

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

// Full-screen alarm shown over the lock screen
class AlarmActivity : Activity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        val name = intent.getStringExtra("name") ?: ""
        val dose = intent.getStringExtra("dose") ?: ""

        fun label(text: String, size: Float, bold: Boolean = false) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 12, 0, 12)
        }
        fun btn(text: String, act: String) = Button(this).apply {
            this.text = text; textSize = 18f
            setOnClickListener {
                sendBroadcast(Intent(this@AlarmActivity, ActionReceiver::class.java)
                    .putExtras(intent).putExtra("act", act))
                finish()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0f4f43"))
            setPadding(48, 48, 48, 48)
            addView(label("Time for your medicine", 20f))
            addView(label(name, 34f, true))
            addView(label(dose, 22f))
            addView(btn("Taken", "taken"))
            addView(btn("Snooze 10 min", "snooze"))
        })
    }
}

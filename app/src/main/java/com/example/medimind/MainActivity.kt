package com.example.medimind

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView

class MainActivity : Activity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(this), "Android")
        web.loadUrl("file:///android_asset/index.html")
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}

class Bridge(private val ctx: Context) {
    // Web page gives us the medicine list; we set the alarms
    @JavascriptInterface
    fun sync(json: String) = Scheduler.scheduleAll(ctx, json)

    // "Preview a reminder" button: ring the real alarm right now
    @JavascriptInterface
    fun test(id: String, name: String, dose: String, time: String) {
        ctx.sendBroadcast(
            Intent(ctx, AlarmReceiver::class.java)
                .putExtra("id", id.toLong()).putExtra("name", name)
                .putExtra("dose", dose).putExtra("time", time)
                .putExtra("test", true)
        )
    }
}

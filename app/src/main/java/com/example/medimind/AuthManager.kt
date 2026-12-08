package com.example.medimind

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class AuthManager(context: Context) {
    companion object {
        private const val BASE = "https://zygmujcnxzgvknamakye.supabase.co"
        private const val API_KEY = "sb_publishable_1ItXn8UrGx8BrAFJpdF8kA_cBJvZU1V"
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val prefs = EncryptedSharedPreferences.create(
        context, "medimind_auth",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun execute(action: String, email: String, password: String, name: String, done: (String) -> Unit) {
        worker.execute {
            val result = try {
                when (action) {
                    "signup" -> signup(email, password, name)
                    "login" -> login(email, password)
                    "logout" -> logout()
                    "session" -> session()
                    else -> JSONObject().put("ok", false).put("message", "Unknown action")
                }
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("message", e.message ?: "Network error")
            }
            main.post { done(result.toString()) }
        }
    }

    private fun call(path: String, method: String, body: JSONObject? = null, token: String? = null): Pair<Int, JSONObject> {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", API_KEY)
        c.setRequestProperty("Accept", "application/json")
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val raw = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        c.disconnect()
        return code to (try { JSONObject(raw) } catch (_: Exception) { JSONObject().put("message", raw) })
    }

    private fun save(j: JSONObject) {
        prefs.edit().putString("access", j.optString("access_token"))
            .putString("refresh", j.optString("refresh_token")).apply()
    }
    private fun failure(j: JSONObject) = JSONObject().put("ok", false).put(
        "message", j.optString("msg", j.optString("message", j.optString("error_description", "Authentication failed")))
    )

    private fun signup(email: String, password: String, name: String): JSONObject {
        val (code, j) = call("/auth/v1/signup", "POST",
            JSONObject().put("email", email).put("password", password)
                .put("data", JSONObject().put("display_name", name)))
        if (code !in 200..299) return failure(j)
        if (j.has("access_token")) {
            save(j)
            return JSONObject().put("ok", true).put("authenticated", true)
                .put("user", j.optJSONObject("user") ?: JSONObject()).put("message", "Account created.")
        }
        return JSONObject().put("ok", true).put("authenticated", false)
            .put("message", "Account created. Check your email to confirm it, then log in.")
    }
    private fun login(email: String, password: String): JSONObject {
        val (code, j) = call("/auth/v1/token?grant_type=password", "POST",
            JSONObject().put("email", email).put("password", password))
        if (code !in 200..299) return failure(j)
        save(j)
        return JSONObject().put("ok", true).put("authenticated", true)
            .put("user", j.optJSONObject("user") ?: JSONObject()).put("message", "Signed in.")
    }
    private fun logout(): JSONObject {
        val token = prefs.getString("access", null)
        if (!token.isNullOrBlank()) call("/auth/v1/logout", "POST", JSONObject(), token)
        prefs.edit().clear().apply()
        return JSONObject().put("ok", true).put("authenticated", false).put("message", "Signed out.")
    }
    private fun session(): JSONObject {
        val token = prefs.getString("access", null)
        if (token.isNullOrBlank()) return JSONObject().put("ok", true).put("authenticated", false)
        val (code, user) = call("/auth/v1/user", "GET", token = token)
        if (code in 200..299) return JSONObject().put("ok", true).put("authenticated", true).put("user", user)
        val refresh = prefs.getString("refresh", null)
        if (!refresh.isNullOrBlank()) {
            val (rc, r) = call("/auth/v1/token?grant_type=refresh_token", "POST", JSONObject().put("refresh_token", refresh))
            if (rc in 200..299 && r.has("access_token")) {
                save(r)
                return JSONObject().put("ok", true).put("authenticated", true).put("user", r.optJSONObject("user") ?: JSONObject())
            }
        }
        prefs.edit().clear().apply()
        return JSONObject().put("ok", true).put("authenticated", false)
    }
}

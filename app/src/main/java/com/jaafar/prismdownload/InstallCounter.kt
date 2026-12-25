package com.jaafar.prismdownload

import android.content.Context
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Anonymous install counter (Jaafar's request, 2026-12-21): tells
 * Jaafar how many devices have TRISM+ installed, nothing more.
 *
 * Privacy rules, by design:
 *  - the only identifier is a random UUID generated on first launch
 *    and kept in this app's private preferences; it is not derived
 *    from the device, account, phone number, or any hardware id;
 *  - the request body carries only that UUID and the app version
 *    name — no device model, Android version, language, location,
 *    downloads, or usage data;
 *  - sent at most once every 7 days, to Jaafar's own domain only
 *    (https://jaafarai.cv/trism/count);
 *  - fully silent: any failure is swallowed, nothing is shown to
 *    the user, and no feature waits on it or changes because of it.
 *    If the endpoint does not exist yet, the app behaves exactly
 *    as before.
 */
object InstallCounter {
    private const val PREFS = "install_counter"
    private const val KEY_ID = "install_id"
    private const val KEY_LAST_SENT = "last_sent"
    private const val INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    private const val ENDPOINT = "https://jaafarai.cv/trism/count"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget from app start; never throws, never blocks. */
    fun ping(context: Context) {
        runCatching {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (now - prefs.getLong(KEY_LAST_SENT, 0L) < INTERVAL_MS) return
            val id = prefs.getString(KEY_ID, null)?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString().also {
                    prefs.edit().putString(KEY_ID, it).apply()
                }
            val version = runCatching {
                appContext.packageManager
                    .getPackageInfo(appContext.packageName, 0).versionName ?: ""
            }.getOrDefault("")
            scope.launch {
                runCatching {
                    val body = org.json.JSONObject()
                        .put("id", id)
                        .put("v", version)
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    val request = Request.Builder().url(ENDPOINT).post(body).build()
                    val client = OkHttpClient.Builder()
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(10, TimeUnit.SECONDS)
                        .followRedirects(false)
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            prefs.edit().putLong(KEY_LAST_SENT, now).apply()
                        }
                    }
                }
                // Silent by design: offline, endpoint missing, or any
                // other failure simply retries on a later launch.
            }
        }
    }
}

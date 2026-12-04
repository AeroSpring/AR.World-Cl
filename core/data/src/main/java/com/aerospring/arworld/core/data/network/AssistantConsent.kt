package com.aerospring.arworld.core.data.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object AssistantConsent {
    private fun file(context: Context) = File(context.noBackupFilesDir, "assistant-receipt")

    private fun token(context: Context): String? =
        file(context).takeIf { it.exists() }?.readText()?.takeIf {
            runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false)
        }

    fun authorize(context: Context, connection: HttpURLConnection) {
        connection.setRequestProperty("X-Ar-Consent", token(context) ?: throw IOException("Требуется согласие"))
        connection.instanceFollowRedirects = false
    }

    private fun request(method: String, key: String): Int {
        val conn = URL("${ArWorldServerConfig.BASE_URL}/android/assistant/consent").openConnection() as HttpURLConnection
        return try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = method
            conn.setRequestProperty("X-Ar-Consent", key)
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun active(context: Context): Boolean = withContext(Dispatchers.IO) {
        val key = token(context) ?: return@withContext false
        when (val code = request("GET", key)) {
            204 -> true
            403 -> { file(context).delete(); false }
            else -> throw IOException("Не удалось проверить согласие (HTTP $code)")
        }
    }

    suspend fun accept(context: Context) = withContext(Dispatchers.IO) {
        val key = token(context) ?: UUID.randomUUID().toString().also { file(context).writeText(it) }
        val code = request("POST", key)
        if (code == 409) file(context).delete()
        if (code != 204) throw IOException("Не удалось сохранить согласие (HTTP $code)")
    }

    suspend fun revoke(context: Context) = withContext(Dispatchers.IO) {
        val key = token(context) ?: return@withContext
        val code = request("DELETE", key)
        if (code != 204) throw IOException("Не удалось отозвать согласие (HTTP $code)")
        file(context).delete()
        Unit
    }
}

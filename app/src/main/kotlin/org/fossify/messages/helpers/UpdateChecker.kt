package org.fossify.messages.helpers

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdate(val version: String, val downloadUrl: String, val notes: String)

object UpdateChecker {
    private const val API = "https://api.github.com/repos/xtcercn/xensms/releases/latest"

    fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val r = parts(remote); val c = parts(current)
        for (i in 0 until maxOf(r.size, c.size)) {
            val rv = r.getOrElse(i) { 0 }; val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    suspend fun check(currentVersion: String): AppUpdate? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "xensms")
            }
            if (conn.responseCode != 200) return@runCatching null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name")
            if (!isNewer(tag, currentVersion)) return@runCatching null
            val assets = json.optJSONArray("assets")
            var apkUrl = json.optString("html_url")
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").endsWith(".apk")) { apkUrl = a.optString("browser_download_url"); break }
            }
            AppUpdate(tag.removePrefix("v"), apkUrl, json.optString("body").take(500))
        }.getOrNull()
    }
}

@Composable
fun UpdateCheckHost(currentVersion: String) {
    val context = LocalContext.current
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { update = UpdateChecker.check(currentVersion) }
    val u = update
    if (u != null && !dismissed) {
        AlertDialog(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            onDismissRequest = { dismissed = true },
            title = { Text("发现新版本 ${u.version}") },
            text = { Text(u.notes.ifBlank { "点击下载新版 APK，下载后点击安装即可覆盖升级。" }) },
            confirmButton = {
                TextButton(onClick = {
                    dismissed = true
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.downloadUrl))) }
                }) { Text("下载升级") }
            },
            dismissButton = { TextButton(onClick = { dismissed = true }) { Text("稍后") } }
        )
    }
}

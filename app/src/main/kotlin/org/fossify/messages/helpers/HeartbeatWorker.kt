package org.fossify.messages.helpers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.telephony.SubscriptionInfo
import org.fossify.messages.extensions.subscriptionManagerCompat
import org.fossify.messages.forwarding.HeartbeatConfig
import org.fossify.messages.forwarding.MultiChannelForwardWorker
import org.fossify.messages.forwarding.MultiForwardConfig
import org.fossify.messages.forwarding.TemplateDataRetriever
import org.fossify.messages.forwarding.repository.ChannelRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class HeartbeatWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val config = HeartbeatConfig(applicationContext)
        if (!config.enabled) return@withContext Result.success()

        val multiConfig = MultiForwardConfig(applicationContext)
        val allEnabledInstances = ChannelRepository.getInstance(applicationContext).getEnabledInstances()
        val instances = if (config.hasChannelSelection) {
            allEnabledInstances.filter { it.id in config.channelInstanceIds }
        } else {
            allEnabledInstances.filter {
                it.channelType != org.fossify.messages.forwarding.ForwardingChannels.SMS_DIRECT
            }
        }
        val instanceTypes = allEnabledInstances.mapTo(mutableSetOf()) { it.channelType }
        val legacyChannels = if (config.hasChannelSelection) {
            emptySet()
        } else {
            multiConfig.enabledChannelIds()
                .filterNotTo(mutableSetOf()) {
                    it in instanceTypes || it == org.fossify.messages.forwarding.ForwardingChannels.SMS_DIRECT
                }
        }
        if (instances.isEmpty() && legacyChannels.isEmpty()) return@withContext Result.success()

        val now = System.currentTimeMillis()

        val reportBody = buildReport(applicationContext, multiConfig, now)
        val uniqueId = "heartbeat-${now / 60_000L}"

        instances.forEach { instance ->
            MultiChannelForwardWorker.enqueueSingle(
                context = applicationContext,
                sender = "设备心跳",
                body = reportBody,
                receivedAt = now,
                subscriptionId = -1,
                uniqueId = "$uniqueId-${instance.id}",
                targetChannel = instance.channelType,
                targetInstanceId = instance.id,
                allowedChannels = setOf(instance.id),
                isTest = false,
                bodyAlreadyRendered = true
            )
        }
        legacyChannels.forEach { target ->
            MultiChannelForwardWorker.enqueueSingle(
                context = applicationContext,
                sender = "设备心跳",
                body = reportBody,
                receivedAt = now,
                subscriptionId = -1,
                uniqueId = "$uniqueId-$target",
                targetChannel = target,
                allowedChannels = setOf(target),
                isTest = false,
                bodyAlreadyRendered = true
            )
        }
        config.lastReportTime = now // Last enqueue attempt, not a delivery acknowledgement.
        Log.i(TAG, "Heartbeat report enqueued to ${instances.size + legacyChannels.size} channel targets")
        Result.success()
    }

    companion object {
    fun buildReport(context: Context, multiConfig: MultiForwardConfig, now: Long): String {
        val timeFormatted = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(now))
        val batteryInfo = TemplateDataRetriever.getBatteryInfo(context)
        val networkInfo = getNetworkStatus(context)
        val signalInfo = getSignalStatus(context)
        val trafficInfo = getTrafficStatus()
        val storageInfo = getStorageStatus()
        val todayForwardInfo = getTodayForwardStatus(context, now)
        val uptimeInfo = getUptimeString()
        val deviceName = TemplateDataRetriever.getDeviceName()

        val simCards: List<SubscriptionInfo> = runCatching {
            try {
                context.subscriptionManagerCompat().activeSubscriptionInfoList.orEmpty()
            } catch (_: SecurityException) {
                emptyList()
            }
        }.getOrDefault(emptyList())

        fun formatSimSlot(slotIndex: Int, customName: String): String {
            val card = simCards.firstOrNull { it.simSlotIndex == slotIndex }
            return if (card != null) {
                val carrier = card.carrierName?.toString()?.takeIf { it.isNotBlank() }
                    ?: card.displayName?.toString().orEmpty()
                val custom = customName.trim()
                val label = if (custom.isNotBlank() && !custom.equals("SIM ${slotIndex + 1}", ignoreCase = true)) {
                    "$custom ($carrier)"
                } else {
                    carrier.ifBlank { "已激活" }
                }
                "SIM ${slotIndex + 1} · $label"
            } else if (customName.isNotBlank() && !customName.equals("SIM ${slotIndex + 1}", ignoreCase = true)) {
                "$customName (未检测到卡)"
            } else {
                "未插卡 / 离线"
            }
        }

        val sim1Desc = formatSimSlot(0, multiConfig.simOneLabel)
        val sim2Desc = formatSimSlot(1, multiConfig.simTwoLabel)

        val template = HeartbeatConfig(context).customTemplate
        if (template.isNotBlank()) {
            val values = mapOf("DEVICE_NAME" to deviceName, "BATTERY" to batteryInfo,
                "NETWORK" to networkInfo, "SIGNAL" to signalInfo, "TRAFFIC" to trafficInfo,
                "STORAGE" to storageInfo, "TODAY_FORWARD" to todayForwardInfo,
                "SIM1" to sim1Desc, "SIM2" to sim2Desc, "UPTIME" to uptimeInfo, "TIME" to timeFormatted)
            return Regex("\\{\\{([a-zA-Z0-9_]+)\\}\\}").replace(template) { match ->
                values[match.groupValues[1].uppercase(Locale.ROOT)] ?: match.value
            }
        }
        return buildString {
            appendLine("🟢 【设备定时报活】")
            appendLine("📱 设备机型：$deviceName")
            appendLine("🔋 电池状态：$batteryInfo")
            appendLine("📶 网络环境：$networkInfo")
            appendLine("📡 信号强度：$signalInfo")
            appendLine("💾 存储空间：$storageInfo")
            appendLine("📨 今日转发：$todayForwardInfo")
            appendLine("📊 整机累计流量：$trafficInfo")
            appendLine("💳 卡槽一：$sim1Desc")
            appendLine("💳 卡槽二：$sim2Desc")
            appendLine("⏱️ 开机时间：$uptimeInfo")
            appendLine("🕒 报活时间：$timeFormatted")
        }.trim()
    }

    private fun getNetworkStatus(context: Context): String = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "未知网络"
        val activeNetwork = cm.activeNetwork ?: return "无网络连接"
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return "无网络连接"
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi (已连接)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据 (已连接)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网 (已连接)"
            else -> "已连接"
        }
    }.getOrDefault("未知网络")

    /** 内部存储可用空间；读取失败写「未知」，绝不让心跳因统计失败而中断。 */
    private fun getStorageStatus(): String = runCatching {
        val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val available = stat.availableBytes
        val total = stat.totalBytes
        if (total <= 0L) return "未知"
        "可用 ${formatBytes(available)} / 共 ${formatBytes(total)}"
    }.getOrDefault("未知")

    /** 今日（本地自然日）转发成功/失败数，来自转发历史统计（不含测试消息）。 */
    private fun getTodayForwardStatus(context: Context, now: Long): String = runCatching {
        val calendar = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val start = calendar.timeInMillis
        calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val counts = org.fossify.messages.forwarding.ForwardingHistoryStore(context)
            .countsBetween(start, calendar.timeInMillis)
        "成功 ${counts["success"] ?: 0} 条 · 失败 ${counts["failed"] ?: 0} 条"
    }.getOrDefault("未知")

    /** 蜂窝信号强度：无权限/无信号/API 不支持时写「未知」。 */
    private fun getSignalStatus(context: Context): String = runCatching {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return "未知"
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return "未知（未授予电话权限）"
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE)
            as? android.telephony.TelephonyManager ?: return "未知"
        val strength = tm.signalStrength ?: return "未知"
        val level = strength.level
        // cellSignalStrengths 需 API 29+；更低版本只报格数。
        val dbm = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            strength.cellSignalStrengths.firstOrNull()?.dbm
                ?.takeIf { it != Int.MAX_VALUE && it < 0 }
        } else {
            null
        }
        when {
            level in 0..4 && dbm != null -> "$level/4 格（$dbm dBm）"
            level in 0..4 -> "$level/4 格"
            dbm != null -> "$dbm dBm"
            else -> "未知"
        }
    }.getOrDefault("未知")

    private fun getUptimeString(): String {
        val uptimeMillis = SystemClock.elapsedRealtime()
        val days = TimeUnit.MILLISECONDS.toDays(uptimeMillis)
        val hours = TimeUnit.MILLISECONDS.toHours(uptimeMillis) % 24
        val minutes = TimeUnit.MILLISECONDS.toMinutes(uptimeMillis) % 60
        return if (days > 0) "${days}天 ${hours}小时 ${minutes}分" else "${hours}小时 ${minutes}分"
    }

    private fun getTrafficStatus(): String {
        val received = TrafficStats.getTotalRxBytes()
        val sent = TrafficStats.getTotalTxBytes()
        if (received == TrafficStats.UNSUPPORTED.toLong() || sent == TrafficStats.UNSUPPORTED.toLong()) {
            return "设备不支持统计"
        }
        return "接收 ${formatBytes(received)} · 发送 ${formatBytes(sent)}"
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var unitIndex = 0
        while (value >= 1024.0 && unitIndex < units.lastIndex) {
            value /= 1024.0
            unitIndex++
        }
        return String.format(Locale.getDefault(), "%.1f %s", value, units[unitIndex])
    }

        private const val TAG = "HeartbeatWorker"
        private const val WORK_NAME = "heartbeat_periodic_work"
        private const val SCHEDULE_PREFS = "heartbeat_worker_schedule"
        private const val KEY_LAST_INTERVAL_HOURS = "last_interval_hours"
        private const val KEY_SCHEDULE_SIGNATURE = "schedule_signature"

        /** 距下一次每日固定时刻（本地时间）的毫秒数；今日已过则顺延到明日。 */
        internal fun millisUntilNextDailyTime(hour: Int, minute: Int, nowMs: Long = System.currentTimeMillis()): Long {
            val calendar = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(java.util.Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            if (calendar.timeInMillis <= nowMs) {
                calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            return (calendar.timeInMillis - nowMs).coerceAtLeast(1_000L)
        }

        fun sync(context: Context, forceUpdate: Boolean = false) {
            val appContext = context.applicationContext
            val config = HeartbeatConfig(appContext)
            val workManager = WorkManager.getInstance(appContext)
            val prefs = appContext.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE)

            if (!config.enabled) {
                prefs.edit().remove(KEY_LAST_INTERVAL_HOURS).remove(KEY_SCHEDULE_SIGNATURE).apply()
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }

            val interval = config.intervalHours.coerceIn(1, 48).toLong()
            // 调度签名区分「按间隔」与「每日固定时间」两种模式及具体参数，
            // 模式/时刻/间隔任一变化都 UPDATE 重排，未变化则 KEEP 不打扰现有周期。
            val signature = if (config.isDailyFixedTime) {
                "daily-${config.dailyTimeHour}:${config.dailyTimeMinute}"
            } else {
                "interval-$interval"
            }
            val prevSignature = prefs.getString(KEY_SCHEDULE_SIGNATURE, null)
            val prevInterval = prefs.getLong(KEY_LAST_INTERVAL_HOURS, -1L)
            val scheduleChanged = when {
                prevSignature != null -> prevSignature != signature
                // 旧版仅记录了间隔：间隔变化才算变化；切到固定时间模式也算变化。
                config.isDailyFixedTime -> true
                else -> prevInterval != -1L && prevInterval != interval
            }
            prefs.edit()
                .putLong(KEY_LAST_INTERVAL_HOURS, interval)
                .putString(KEY_SCHEDULE_SIGNATURE, signature)
                .apply()

            val request = if (config.isDailyFixedTime) {
                // 每日固定时间：initialDelay 对齐到下个该时刻，之后每 24 小时一次。
                PeriodicWorkRequestBuilder<HeartbeatWorker>(24, TimeUnit.HOURS)
                    .setInitialDelay(
                        millisUntilNextDailyTime(config.dailyTimeHour, config.dailyTimeMinute),
                        TimeUnit.MILLISECONDS
                    )
                    .build()
            } else {
                PeriodicWorkRequestBuilder<HeartbeatWorker>(interval, TimeUnit.HOURS)
                    .setInitialDelay(interval, TimeUnit.HOURS)
                    .build()
            }

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                if (scheduleChanged) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

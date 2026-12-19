package org.fossify.messages.messaging

import android.content.Context
import android.content.SharedPreferences
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.fossify.messages.extensions.config
import org.fossify.messages.forwarding.ForwardingChannels
import org.fossify.messages.forwarding.MultiChannelForwardWorker
import org.fossify.messages.forwarding.MultiForwardConfig
import org.fossify.messages.forwarding.SmsDirectBillingPolicy
import org.fossify.messages.forwarding.repository.ChannelRepository
import org.fossify.messages.models.SmsSendTriggerType
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

data class KeepNumberRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val targetNumber: String,
    val content: String,
    val simSlotIndex: Int = 0, // 0 = SIM1, 1 = SIM2
    val intervalDays: Int = 30, // Hard minimum >= 1 day
    val enabled: Boolean = true,
    val lastSentAtMs: Long = 0L,
    val nextDueAtMs: Long = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30),
    /** true = 到期只推送提醒、不发保号短信（保守默认 false，保持原行为）。 */
    val remindOnly: Boolean = false,
    /** 到期前提前提醒天数：0 = 不提前提醒；默认 3 天。 */
    val advanceRemindDays: Int = 3,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("targetNumber", targetNumber)
        .put("content", content)
        .put("simSlotIndex", simSlotIndex.coerceIn(0, 1))
        .put("intervalDays", intervalDays.coerceIn(1, 365))
        .put("enabled", enabled)
        .put("lastSentAtMs", lastSentAtMs)
        .put("nextDueAtMs", nextDueAtMs)
        .put("remindOnly", remindOnly)
        .put("advanceRemindDays", advanceRemindDays.coerceIn(0, 30))

    companion object {
        fun fromJson(obj: JSONObject, nowMs: Long = System.currentTimeMillis()): KeepNumberRule {
            val intervalDays = obj.optInt("intervalDays", 30).coerceIn(1, 365)
            val safeIntervalMs = TimeUnit.DAYS.toMillis(intervalDays.toLong())
            val rawNextDue = obj.optLong("nextDueAtMs", 0L)
            return KeepNumberRule(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name", "保号定时任务"),
                targetNumber = obj.optString("targetNumber").trim(),
                content = obj.optString("content").trim(),
                simSlotIndex = obj.optInt("simSlotIndex", 0).coerceIn(0, 1),
                intervalDays = intervalDays,
                enabled = obj.optBoolean("enabled", true),
                lastSentAtMs = obj.optLong("lastSentAtMs", 0L),
                nextDueAtMs = if (rawNextDue <= 0L) nowMs + safeIntervalMs else rawNextDue,
                // 旧版 JSON 无此二字段时走默认值，向后兼容。
                remindOnly = obj.optBoolean("remindOnly", false),
                advanceRemindDays = obj.optInt("advanceRemindDays", 3).coerceIn(0, 30),
            )
        }
    }
}

/**
 * Recurring scheduled SMS manager for overseas / secondary SIM number retention (e.g. ClubSIM / Ultra Mobile / 8元保号卡).
 *
 * Strict Carrier Billing Safety Invariants:
 * 1. Minimum interval is strictly clamped to >= 1 day (`1..365` days) — sub-day loops are impossible.
 * 2. Self-number loop check via [SmsDirectBillingPolicy.isSelfNumber] blocks sending to the phone's own SIM numbers.
 * 3. `nextDueAtMs` is durably advanced via `.commit()` BEFORE `sendSmsMessage` is invoked, so an OS kill or retry
 *    can NEVER double-send a recurring keep-alive SMS!
 */
object KeepNumberScheduler {
    private const val PREFS_NAME = "keep_number_scheduler"
    private const val KEY_RULES = "rules"
    private const val UNIQUE_WORK = "keep-number-periodic-check"

    fun getRules(context: Context): List<KeepNumberRule> =
        decodeRules(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    internal fun decodeRules(prefs: SharedPreferences): List<KeepNumberRule> = runCatching {
        val raw = prefs.getString(KEY_RULES, "[]").orEmpty()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(KeepNumberRule.fromJson(it)) }
            }
        }
    }.getOrDefault(emptyList())

    fun saveRules(context: Context, rules: List<KeepNumberRule>) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        saveRulesInternal(prefs, rules)
        sync(appContext)
    }

    internal fun saveRulesInternal(prefs: SharedPreferences, rules: List<KeepNumberRule>): Boolean {
        val arr = JSONArray()
        rules.forEach { arr.put(it.toJson()) }
        return prefs.edit().putString(KEY_RULES, arr.toString()).commit()
    }

    /**
     * Used during backup restore BEFORE [ConfigRestoreGuard.commit]:
     * 1. Does NOT schedule WorkManager prematurely (that happens in `refreshAfterRestore` after commit).
     * 2. Clamps any past `nextDueAtMs <= nowMs` forward to `nowMs + intervalDays` so restoring an old
     *    backup never triggers an immediate unprompted carrier-billed SMS!
     */
    internal fun restoreRulesFromBackup(
        context: Context,
        rules: List<KeepNumberRule>,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val normalized = rules.map { rule ->
            val safeIntervalMs = TimeUnit.DAYS.toMillis(rule.intervalDays.coerceIn(1, 365).toLong())
            val clampedLastSent = if (rule.lastSentAtMs > nowMs) nowMs else rule.lastSentAtMs
            val clampedNextDue = if (rule.nextDueAtMs <= nowMs) nowMs + safeIntervalMs else rule.nextDueAtMs
            rule.copy(lastSentAtMs = clampedLastSent, nextDueAtMs = clampedNextDue)
        }
        return saveRulesInternal(prefs, normalized)
    }

    fun sync(context: Context) {
        val appContext = context.applicationContext
        val hasEnabled = getRules(appContext).any {
            it.enabled && it.targetNumber.isNotBlank() && (it.remindOnly || it.content.isNotBlank())
        }
        if (hasEnabled) {
            val req = PeriodicWorkRequestBuilder<KeepNumberCheckWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(appContext)
                .enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK)
        }
    }

    /**
     * Atomically claims due rules by advancing their `nextDueAtMs` to `nowMs + intervalDays` BEFORE any SMS is sent,
     * gated by [canClaim] so unready SIMs do not prematurely skip an entire billing cycle.
     */
    internal fun claimDueRules(
        prefs: SharedPreferences,
        nowMs: Long,
        canClaim: (KeepNumberRule) -> Boolean = { true },
    ): List<KeepNumberRule> = synchronized(this) {
        val all = decodeRules(prefs)
        if (all.isEmpty()) return emptyList()
        var dirty = false
        val claimed = mutableListOf<KeepNumberRule>()
        val updated = all.map { rawRule ->
            val safeIntervalMs = TimeUnit.DAYS.toMillis(rawRule.intervalDays.coerceIn(1, 365).toLong())
            // Heal future clock-jump anomalies (> nowMs + 2x interval or lastSentAtMs in future)
            val rule = if (rawRule.lastSentAtMs > nowMs + TimeUnit.MINUTES.toMillis(5) ||
                rawRule.nextDueAtMs > nowMs + safeIntervalMs + TimeUnit.DAYS.toMillis(365)
            ) {
                dirty = true
                rawRule.copy(
                    lastSentAtMs = rawRule.lastSentAtMs.coerceAtMost(nowMs),
                    nextDueAtMs = nowMs + safeIntervalMs,
                )
            } else {
                rawRule
            }
            if (rule.enabled && rule.targetNumber.isNotBlank() && (rule.remindOnly || rule.content.isNotBlank()) &&
                rule.nextDueAtMs in 1..nowMs &&
                (rule.lastSentAtMs <= 0L || nowMs - rule.lastSentAtMs >= TimeUnit.HOURS.toMillis(20)) &&
                canClaim(rule)
            ) {
                val advanced = rule.copy(
                    lastSentAtMs = nowMs,
                    nextDueAtMs = nowMs + safeIntervalMs,
                )
                claimed += advanced
                dirty = true
                advanced
            } else {
                rule
            }
        }
        if (!dirty) return emptyList()
        if (!saveRulesInternal(prefs, updated)) return emptyList()
        claimed
    }

    fun executeDueRules(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val multiCfg = MultiForwardConfig(appContext)
        val ownNumbers = runCatching {
            buildSet {
                add(multiCfg.simOneNumber)
                add(multiCfg.simTwoNumber)
                SubscriptionResolver.getActiveSubscriptionSnapshots(appContext).forEach { add(it.number) }
            }
        }.getOrDefault(emptySet())

        val resolvedSubIds = LinkedHashMap<String, Int>()
        val pendingNotices = mutableListOf<String>()

        // 到期前提前提醒：进入 advanceRemindDays 窗口后每周期只发一次
        // （节流键含本周期 nextDueAtMs，推进到下一周期后才会再次提醒）。
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        getRules(appContext).forEach { rule ->
            val advanceDays = rule.advanceRemindDays.coerceIn(0, 30)
            if (!rule.enabled || advanceDays <= 0 || rule.targetNumber.isBlank()) return@forEach
            if (!rule.remindOnly && rule.content.isBlank()) return@forEach
            val remainingMs = rule.nextDueAtMs - nowMs
            if (remainingMs <= 0L || remainingMs > TimeUnit.DAYS.toMillis(advanceDays.toLong())) return@forEach
            if (shouldEmitThrottleNotice(prefs, "advance_${rule.id}_${rule.nextDueAtMs}", nowMs)) {
                val remainingDays = ((remainingMs + TimeUnit.DAYS.toMillis(1) - 1) / TimeUnit.DAYS.toMillis(1))
                    .coerceAtLeast(1L)
                val actionText = if (rule.remindOnly) {
                    "到期后仅提醒、不自动发短信，请手动保号"
                } else {
                    "将自动使用 SIM${rule.simSlotIndex + 1} 向 ${rule.targetNumber} 发送保号短信"
                }
                pendingNotices += "⏰ 【保号任务提前提醒】\n任务：${rule.name}\n距离到期还剩 $remainingDays 天" +
                    "（到期日：${dateFmt.format(Date(rule.nextDueAtMs))}）\n$actionText"
            }
        }

        val due = claimDueRules(prefs, nowMs) { rule ->
            // 仅提醒规则不发短信：无需本机号码拦截与 SIM 就绪检查，到期直接推进周期。
            if (rule.remindOnly) return@claimDueRules true
            if (SmsDirectBillingPolicy.isSelfNumber(rule.targetNumber, ownNumbers)) {
                if (shouldEmitThrottleNotice(prefs, "self_${rule.id}", nowMs)) {
                    pendingNotices += "⚠️ 保号任务已拦截（目标为本机号码）：${rule.name} -> ${rule.targetNumber}"
                }
                return@claimDueRules false
            }
            val simRes = SubscriptionResolver.resolve(
                appContext,
                SimResolutionRequest(
                    explicitSlotIndex = rule.simSlotIndex.coerceIn(0, 1),
                    allowFallback = false,
                )
            )
            if (!simRes.isSuccessful || simRes.resolvedSubscriptionId < 0) {
                if (shouldEmitThrottleNotice(prefs, "sim_${rule.id}", nowMs)) {
                    pendingNotices += "⚠️ 保号任务暂缓执行（SIM${rule.simSlotIndex + 1} 未就绪，将在卡就绪后自动补发）：${rule.name}"
                }
                return@claimDueRules false
            }
            resolvedSubIds[rule.id] = simRes.resolvedSubscriptionId
            true
        }

        pendingNotices.forEach { pushReceiptNotice(appContext, it) }
        if (due.isEmpty()) return

        for (rule in due) {
            if (rule.remindOnly) {
                // claimDueRules 已原子推进 nextDueAtMs；这里只发提醒，绝不发短信。
                val nextStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(rule.nextDueAtMs))
                pushReceiptNotice(
                    appContext,
                    "⏰ 【保号任务到期提醒】\n任务：${rule.name}\n目标号码：${rule.targetNumber}\n" +
                        "本任务为仅提醒模式，未发送保号短信，请手动保号。\n下次提醒：$nextStr（每 ${rule.intervalDays} 天）"
                )
                continue
            }
            val subId = resolvedSubIds[rule.id] ?: continue
            runCatching {
                org.fossify.messages.forwarding.SmsDirectSendGuard.recordOutboundContent(
                    renderedContent = rule.content,
                    source = "keep-number",
                    nowMs = nowMs,
                    context = appContext,
                )
                MessagingUtils(appContext).sendSmsMessage(
                    text = rule.content,
                    addresses = setOf(rule.targetNumber),
                    subId = subId,
                    requireDeliveryReport = appContext.config.enableDeliveryReports,
                )
                val nextStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(rule.nextDueAtMs))
                pushReceiptNotice(
                    appContext,
                    "✅ 【自动保号短信已提交】\n任务：${rule.name}\n发送卡：SIM${rule.simSlotIndex + 1}\n目标号码：${rule.targetNumber}\n下次执行：$nextStr（每 ${rule.intervalDays} 天）"
                )
            }.onFailure { err ->
                pushReceiptNotice(appContext, "❌ 保号任务发送异常（${rule.name}）：${err.javaClass.simpleName}")
            }
        }
    }

    private fun shouldEmitThrottleNotice(prefs: SharedPreferences, keySuffix: String, nowMs: Long): Boolean {
        val prefKey = "notice_ts_$keySuffix"
        val last = prefs.getLong(prefKey, 0L)
        if (last > 0L && nowMs - last in 0 until TimeUnit.HOURS.toMillis(20)) {
            return false
        }
        prefs.edit().putLong(prefKey, nowMs).apply()
        return true
    }

    private fun pushReceiptNotice(context: Context, message: String) {
        val instances = ChannelRepository.getInstance(context).getEnabledInstances()
            .filter {
                it.channelType != ForwardingChannels.SMS_DIRECT &&
                    it.channelType != ForwardingChannels.CHANNEL_GROUP &&
                    !it.id.startsWith("catalog:")
            }
        val now = System.currentTimeMillis()
        val uid = "keep-num-${UUID.randomUUID()}"
        if (instances.isNotEmpty()) {
            instances.forEach { inst ->
                MultiChannelForwardWorker.enqueueSingle(
                    context = context,
                    sender = "保号定时任务",
                    body = message,
                    receivedAt = now,
                    subscriptionId = -1,
                    uniqueId = "$uid-${inst.id}",
                    targetChannel = inst.channelType,
                    allowedChannels = setOf(inst.id),
                    isTest = false,
                    targetInstanceId = inst.id,
                    bodyAlreadyRendered = true,
                )
            }
            return
        }
        val multiCfg = MultiForwardConfig(context)
        val legacyChannels = multiCfg.enabledChannelIds()
            .filter { it != ForwardingChannels.SMS_DIRECT && it != ForwardingChannels.CHANNEL_GROUP }
            .toSet()
        if (legacyChannels.isNotEmpty()) {
            MultiChannelForwardWorker.enqueue(
                context = context,
                sender = "保号定时任务",
                body = message,
                receivedAt = now,
                subscriptionId = -1,
                uniqueId = uid,
                allowedChannels = legacyChannels,
                bodyAlreadyRendered = true,
            )
        }
    }
}

class KeepNumberCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        KeepNumberScheduler.executeDueRules(applicationContext)
        return Result.success()
    }
}

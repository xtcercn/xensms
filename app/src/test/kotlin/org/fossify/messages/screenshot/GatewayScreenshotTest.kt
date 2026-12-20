package org.fossify.messages.screenshot

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.fossify.messages.forwarding.ForwardingChannelInstance
import org.fossify.messages.forwarding.ForwardingChannels
import org.fossify.messages.forwarding.ForwardingHistoryRecord
import org.fossify.messages.forwarding.ForwardingRule
import org.fossify.messages.forwarding.ForwardingRuleAction
import org.fossify.messages.forwarding.ForwardingRuleCondition
import org.fossify.messages.forwarding.RuleOperator
import org.fossify.messages.forwarding.RuleTargetField
import org.fossify.messages.forwarding.repository.ChannelRepository
import org.fossify.messages.forwarding.repository.RuleRepository
import org.fossify.messages.ui.common.UiState
import org.fossify.messages.ui.compose.conversations.ConversationsViewModel
import org.fossify.messages.ui.compose.navigation.GatewayApp
import org.fossify.messages.ui.compose.theme.GatewayTheme
import org.fossify.messages.ui.dashboard.DashboardViewModel
import org.fossify.messages.ui.dashboard.model.DashboardStats
import org.fossify.messages.ui.diagnostics.DiagnosticsViewModel
import org.fossify.messages.ui.messages.MessageCenterViewModel
import org.fossify.messages.ui.repository.DashboardDataRepository
import org.fossify.messages.ui.messages.repository.MessageCenterRepository
import org.fossify.messages.ui.usecase.GetDashboardStatsUseCase
import org.fossify.messages.ui.messages.usecase.GetMessageHistoryUseCase
import org.fossify.messages.ui.usecase.GetRecoveryRecordsUseCase
import org.fossify.messages.ui.usecase.RunManualRecoveryUseCase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
* Renders the real Gateway UI on the JVM (Robolectric native graphics)
* and writes PNG screenshots. Run:
*./gradlew:app:testCoreDebugUnitTest --tests "*GatewayScreenshotTest*"
*/
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class GatewayScreenshotTest {

@get:Rule
val composeRule = createAndroidComposeRule<ComponentActivity>()

private val outDir: File =
File(System.getProperty("screenshot.out")?: "../../out/screenshots").apply { mkdirs()}

private fun fakeStats(): DashboardStats {
val now = System.currentTimeMillis()
fun record(
id: String, channel: String, sender: String, body: String,
status: String, minutesAgo: Long, rule: String, attempts: Int = 1
) = ForwardingHistoryRecord(
recordId = id, workId = "w$id", channel = channel, sender = sender,
body = body, receivedAt = now - minutesAgo * 60_000, subscriptionId = 1,
status = status, attempts = attempts, detail = "",
updatedAt = now - minutesAgo * 60_000, isTest = false,
matchedRuleName = rule
)
val records = listOf(
record(
"1", ForwardingChannels.TELEGRAM, "106980095533",
"您的验证码是 839201，5分钟内有效，请勿泄露。",
"success", 3, "验证码短信"
),
record(
"2", ForwardingChannels.EMAIL, "95588",
"您尾号4821的卡消费支出人民币128.50元，余额3,204.17元。",
"success", 26, "银行通知"
),
record(
"3", ForwardingChannels.TELEGRAM, "106901234567",
"您的包裹已到站，取件码 6-2-1083，请凭码取件。",
"success", 64, "快递取件"
),
record(
"4", ForwardingChannels.GOTIFY, "10086",
"本月已使用流量18.2GB，剩余11.8GB。",
"failed", 130, "全部短信", attempts = 3
)
)
return DashboardStats(
todayReceivedCount = 142,
todaySentCount = 128,
todaySuccessCount = 126,
todayFailedSendCount = 2,
todayForwardSuccessCount = 128,
todayForwardFailedCount = 2,
isDefaultSmsApp = true,
isBatteryOptimized = false,
isNotificationEnabled = true,
recentHistoryRecords = records
)
}

private fun seed(context: Context) {
val tg = ForwardingChannelInstance(
id = "inst-tg", channelType = ForwardingChannels.TELEGRAM,
name = "Telegram 机器人", enabled = true,
configJson = "{}"
)
val mail = ForwardingChannelInstance(
id = "inst-mail", channelType = ForwardingChannels.EMAIL,
name = "邮箱通知", enabled = true,
configJson = "{}"
)
val bark = ForwardingChannelInstance(
id = "inst-bark", channelType = ForwardingChannels.GOTIFY,
name = "Gotify 推送", enabled = false, configJson = "{}"
)
val channelRepo = ChannelRepository.getInstance(context)
listOf(tg, mail, bark).forEach { runCatching { channelRepo.saveInstance(it)}}

fun rule(name: String, keyword: String, target: ForwardingChannelInstance, prio: Int) =
ForwardingRule(
name = name, enabled = true, priority = prio,
conditions = listOf(
ForwardingRuleCondition(
field = RuleTargetField.BODY,
operator = RuleOperator.CONTAINS, value = keyword
)
),
actions = listOf(
ForwardingRuleAction(
channelType = target.channelType, targetInstanceId = target.id
)
)
)
runCatching {
RuleRepository.getInstance(context).also { it.setRulesEnabled(true) }.saveRules(
listOf(
rule("验证码短信", "验证码", tg, 10),
rule("银行通知", "银行", mail, 5),
rule("快递取件", "取件码", tg, 3)
)
)
}
}

private fun capture(name: String) {
composeRule.waitForIdle()
Thread.sleep(400)
composeRule.waitForIdle()
val bitmap: Bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
FileOutputStream(File(outDir, name)).use {
bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
}
println("SCREENSHOT $name ${bitmap.width}x${bitmap.height} -> ${outDir.absolutePath}")
}

private fun shootAll(suffix: String) {
val context = ApplicationProvider.getApplicationContext<Context>()
// mode: 1 = light, 2 = dark (see GatewayTheme)
context.getSharedPreferences("gateway_appearance", 0).edit()
.putInt("mode", if (suffix == "dark") 2 else 1)
.putBoolean("aesthetic_v2_migrated", true)
.commit()
seed(context)

val dashboardRepo = DashboardDataRepository(context)
val dashboardVm = DashboardViewModel(GetDashboardStatsUseCase(dashboardRepo))
val messageVm = MessageCenterViewModel(
GetMessageHistoryUseCase(MessageCenterRepository(context))
)
val diagVm = DiagnosticsViewModel(
context = context,
getRecoveryRecordsUseCase = GetRecoveryRecordsUseCase(dashboardRepo),
runManualRecoveryUseCase = RunManualRecoveryUseCase(context)
)
val conversationsVm = ConversationsViewModel(context as Application)

composeRule.setContent {
GatewayTheme {
GatewayApp(
dashboardViewModel = dashboardVm,
messageCenterViewModel = messageVm,
diagnosticsViewModel = diagVm,
conversationsViewModel = conversationsVm
)
}
}
composeRule.waitForIdle()
// Let the initial real load finish, then inject fake stats for the shot.
Thread.sleep(1500)
@Suppress("UNCHECKED_CAST")
val stateField = DashboardViewModel::class.java.getDeclaredField("_uiState")
.apply { isAccessible = true}
(stateField.get(dashboardVm) as MutableStateFlow<UiState<DashboardStats>>).value =
UiState.Success(fakeStats())
capture("fork2756-log-$suffix.png")
composeRule.onRoot().performTouchInput {
swipeUp(startY = height * 0.72f, endY = height * 0.22f)
}
capture("fork2756-log-records-$suffix.png")
composeRule.onRoot().performTouchInput {
swipeDown(startY = height * 0.3f, endY = height * 0.85f)
}

composeRule.onNodeWithText("规则").performClick()
capture("fork2756-rules-$suffix.png")

composeRule.onNodeWithContentDescription("新建规则").performClick()
capture("xensms-rule-editor-top-$suffix.png")
composeRule.onRoot().performTouchInput {
swipeUp(startY = height * 0.75f, endY = height * 0.2f)
}
capture("xensms-rule-editor-mid-$suffix.png")
composeRule.onRoot().performTouchInput {
swipeUp(startY = height * 0.75f, endY = height * 0.2f)
}
capture("xensms-rule-editor-bottom-$suffix.png")
composeRule.onNodeWithContentDescription("返回").performClick()
composeRule.onNodeWithText("放弃退出").performClick()

composeRule.onNodeWithText("通道").performClick()
capture("fork2756-channels-$suffix.png")

composeRule.onNodeWithText("设置").performClick()
capture("fork2756-settings-$suffix.png")
}

@Test
fun channelEditor() {
val context = ApplicationProvider.getApplicationContext<Context>()
seed(context)
val inst = ForwardingChannelInstance(id="inst-feishu", channelType=ForwardingChannels.FEISHU_BOT, name="飞书群机器人", enabled=true, configJson="{\"webhook\":\"https://open.feishu.cn/open-apis/bot/v2/hook/test\"}")
composeRule.setContent { GatewayTheme { org.fossify.messages.ui.compose.forwarding.InstanceEditorDialog(existingInstance=inst, onDismiss={}, onSaved={}) } }
composeRule.waitForIdle(); Thread.sleep(800)
capture("xensms-channel-editor.png")
}

@Test
fun light() = shootAll("light")

@Test
fun dark() = shootAll("dark")
}

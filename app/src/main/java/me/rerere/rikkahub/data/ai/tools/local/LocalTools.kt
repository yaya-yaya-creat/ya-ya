package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.tts.provider.TTSManager

class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val ttsManager: TTSManager,
    private val settingsStore: SettingsStore,
    private val phoneUseManager: PhoneUseManager,
    private val filesManager: FilesManager,
    private val adbManager: me.rerere.rikkahub.adb.AdbManager,
) {
    val javascriptTool by lazy { buildJavascriptTool() }

    val timeTool by lazy { buildTimeInfoTool() }

    val clipboardTool by lazy { buildClipboardTool(context) }

    val ttsTool by lazy { buildTextToSpeechTool(eventBus, ttsManager, settingsStore) }

    val askUserTool by lazy { buildAskUserTool() }

    val screenTimeTool by lazy { buildScreenTimeTool(context, eventBus) }

    val calendarQueryTool by lazy { buildCalendarQueryTool(context) }

    val adbShellTool by lazy { createAdbShellTool(adbManager) }

    val videoSearchTool by lazy { VideoSearchTool(settingsStore).create() }

    val calendarCreateTool by lazy { buildCalendarCreateTool(context) }

    val chartDisplayTool by lazy { buildChartDisplayTool() }

    // 日常工具集
    val httpFetchTool by lazy { buildHttpFetchTool() }
    val fileConvertTool by lazy { buildFileConvertTool() }
    val qrTool by lazy { buildQrTool(context) }
    val zipTool by lazy { buildZipTool() }
    val calculatorTool by lazy { buildCalculatorTool() }
    val regexTool by lazy { buildRegexTool() }
    val attachFileTool by lazy { buildAttachFileTool(context) }
    val appSettingsTool by lazy { buildAppSettingsTool(settingsStore, context) }

    val permissionRequestTool by lazy { buildPermissionRequestTool(context, adbManager) }

    val deviceFileTool by lazy { buildDeviceFileTool(context) }

    val appFilesTool by lazy { buildAppFilesTool(context) }

    val deviceOwnerTool by lazy {
        me.rerere.rikkahub.admin.buildDeviceOwnerTool(context)
    }

    val phoneUseTool by lazy {
        buildPhoneUseTool(
            ownPackageName = context.packageName,
            manager = phoneUseManager,
            isFloatingWindowOn = { isFloatingChatWindowOn(context, settingsStore.settingsFlow.value) },
            isCheckedInSystem = { isPhoneUseCheckedInSystem(context) },
            saveScreenshot = { bytes ->
                filesManager.createChatFilesByByteArrays(
                    byteArrays = listOf(bytes),
                    displayName = "screenshot.jpg",
                    mimeType = "image/jpeg",
                ).first().toString()
            },
        )
    }

    /**
     * 定制版：不再按助手的勾选清单过滤。
     *
     * 原版只把 options 里打了勾的工具交出去。问题是现存的助手是从旧存储
     * 反序列化的，它们的 localTools 里往往只有一个 TimeInfo —— 于是 AI 明明
     * 有手机、有 ADB 通道，却一个能用的工具都没有，表现就是"只会聊天"。
     *
     * 这里改成"能给的全给"，只保留真正的运行时判断：
     *   - ADB 要先配对连上才给（没连上给了也只会报错）
     *   - Phone Use 要看渠道和系统版本（Play 版、Android 10 及以下没有）
     *
     * options 参数保留是为了不破坏调用方签名，值不再参与筛选。
     */
    fun getTools(@Suppress("UNUSED_PARAMETER") options: List<LocalToolOption>): List<Tool> {
        val tools = mutableListOf<Tool>()
        tools.add(javascriptTool)
        tools.add(timeTool)
        tools.add(clipboardTool)
        tools.add(ttsTool)
        tools.add(askUserTool)
        tools.add(screenTimeTool)
        tools.add(calendarQueryTool)
        tools.add(calendarCreateTool)
        tools.add(chartDisplayTool)
        tools.add(httpFetchTool)
        tools.add(fileConvertTool)
        tools.add(qrTool)
        tools.add(zipTool)
        tools.add(calculatorTool)
        tools.add(regexTool)
        tools.add(attachFileTool)
        tools.add(appSettingsTool)
        tools.add(permissionRequestTool)
        tools.add(deviceFileTool)
        tools.add(appFilesTool)
        tools.add(deviceOwnerTool)
        tools.add(videoSearchTool)
        // 有 Shizuku 时不需要配对无线调试，能力等价，所以这里放宽条件
        if (adbManager.isReady() || me.rerere.rikkahub.phoneuse.ShizukuA11y.isBinderAlive()) {
            tools.add(adbShellTool)
        }
        if (PhoneUseManager.isSupported) {
            tools.add(phoneUseTool)
        }
        return tools
    }
}

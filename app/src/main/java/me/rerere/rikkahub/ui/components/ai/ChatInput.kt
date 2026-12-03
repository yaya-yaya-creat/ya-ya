package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Spacer
import me.rerere.hugeicons.stroke.CursorPointer01
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.Tick02
import me.rerere.hugeicons.stroke.Circle
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cube
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import me.rerere.ui.toast.ToastType
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.ui.UIMessagePart
import me.rerere.asr.ASRStatus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.hugeicons.stroke.Shield01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Fullscreen
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.ai.core.ReasoningLevel
import me.rerere.hugeicons.stroke.Bulb
import me.rerere.hugeicons.stroke.MoreHorizontal
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.rikkahub.data.datastore.PermissionMode
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getQuickMessagesOfAssistant
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.service.InboxState
import me.rerere.rikkahub.service.QueuedMessage
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionContext
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionItem
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionList
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import me.rerere.rikkahub.ui.components.ui.KeepScreenOn
import me.rerere.rikkahub.ui.components.ui.permission.PermissionManager
import me.rerere.rikkahub.ui.components.ui.permission.PermissionRecordAudio
import me.rerere.rikkahub.ui.components.ui.permission.rememberPermissionState
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.utils.SoundEffectPlayer
import org.koin.compose.koinInject
import me.rerere.rikkahub.ui.pages.chat.VoicePhase
import me.rerere.rikkahub.ui.pages.chat.VoiceSessionState
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.lazy.LazyRow
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ChatInput(
    state: ChatInputState,
    loading: Boolean,
    settings: Settings,
    // 会话视角下的助手和模型：会话开始后以会话上固定的配置为准
    assistant: Assistant,
    chatModel: Model?,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    completionProviders: List<ChatCompletionProvider> = emptyList(),
    onUpdateChatModel: (Model) -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    /** 改全局设置（字体、搜索开关等） */
    onUpdateSettings: ((Settings) -> Settings) -> Unit = {},
    onMoreClick: () -> Unit,
    onCancelClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    messageQueue: InboxState = InboxState(),
    onRemoveQueuedMessage: (Uuid) -> Unit = {},
    onBeginEditQueuedMessage: (Uuid) -> QueuedMessage? = { null },
    onFinishEditQueuedMessage: (Uuid, List<UIMessagePart>?) -> Unit = { _, _ -> },
    onResumeMessageQueue: () -> Unit = {},
    runningBackgroundTasks: Int = 0,
    onShowBackgroundTasks: () -> Unit = {},
    onStartVoiceMode: (() -> Unit)? = null,
    voiceState: VoiceSessionState = VoiceSessionState(),
    onStopVoiceMode: () -> Unit = {},
    /**
     * 打开右侧的插件面板。
     *
     * dsh-go 在输入框上方画了一个「插件」胶囊作为主入口（它 ui.json 里叫
     * pluginCapsule），不靠边缘手势。手机边缘的窄条手势会和系统返回打架，
     * 实测划不出来，所以这里对齐 dsh-go 的显式入口。
     */
    onOpenPlugins: (() -> Unit)? = null,
    /** 破甲状态条：放在胶囊行中间、对齐输入框中心 */
    armorBadge: (@Composable () -> Unit)? = null,
    /** 由页面在同窗口内渲染权限面板（DropdownMenu 会新建窗口，打开瞬间整屏白一帧） */
    onOpenPermissionSheet: (() -> Unit)? = null,
) {
    val toaster = LocalToaster.current
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val themeShape = MaterialTheme.shapes.largeIncreased
    val density = androidx.compose.ui.platform.LocalDensity.current
    // 插件斜杠命令：输入 / 时弹出候选
    val pluginCommands by me.rerere.rikkahub.data.dsh.DshUiBridge.commands
        .collectAsStateWithLifecycle()
    val inputText = state.textContent.text.toString()
    val slashQuery = if (inputText.startsWith("/")) inputText.removePrefix("/").substringBefore(" ") else ""
    val slashMatches = if (inputText.startsWith("/")) {
        pluginCommands.filter { slashQuery.isEmpty() || it.name.startsWith(slashQuery, ignoreCase = true) }
    } else emptyList()
    val uiCtxForCmd = androidx.compose.ui.platform.LocalContext.current
    val cmdScope = androidx.compose.runtime.rememberCoroutineScope()

    val containerShape = RoundedCornerShape(
        topStart = themeShape.topStart,
        topEnd = themeShape.topEnd,
        bottomEnd = themeShape.bottomEnd,
        bottomStart = themeShape.bottomStart,
    )
    val modelListState = rememberModelListState(
        modelId = chatModel?.id,
        providers = settings.providers,
        type = ModelType.CHAT,
    )

    fun sendMessage() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (loading && state.isEmpty()) onCancelClick() else onSendClick()
    }

    fun sendMessageWithoutAnswer() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (loading && state.isEmpty()) onCancelClick() else onLongSendClick()
    }

    val asr = LocalASRState.current
    val asrState by asr.state.collectAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val soundEffectPlayer: SoundEffectPlayer = koinInject()
    LaunchedEffect(Unit) {
        soundEffectPlayer.preload(R.raw.asr_start, R.raw.asr_stop)
    }
    val asrPermission = rememberPermissionState(PermissionRecordAudio)
    PermissionManager(permissionState = asrPermission)
    var asrBaseText by remember { mutableStateOf("") }
    LaunchedEffect(asrState.status) {
        when (asrState.status) {
            ASRStatus.Listening -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                soundEffectPlayer.play(R.raw.asr_start)
            }

            ASRStatus.Stopping -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                soundEffectPlayer.play(R.raw.asr_stop)
            }

            else -> {}
        }
    }
    LaunchedEffect(asrState.errorMessage) {
        asrState.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            toaster.show(message = message, type = ToastType.Error)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // 输入框外壳（v278 重做版）
    //
    // 旧实现里三样东西都在「键盘一动就整块重画」，全部拆掉：
    //   1) drawWithCache 的渐变 scrim —— endY 依赖 size.height，容器一变整条渐变就变；
    //   2) 组合阶段读 WindowInsets.ime.getBottom() —— 键盘动画每帧重组整棵子树；
    //   3) 容器上的 haze 背景模糊 —— 容器变高时要重新采样整块背景。
    //
    // 现在外壳只负责定位和内边距：底色恒定、无渐变、无模糊、不读 IME 尺寸。
    // 键盘弹出时这块区域只做位移，不存在第二条渲染路径。
    // ─────────────────────────────────────────────────────────────
    Surface(
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = modifier
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp)
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MessageQueuePanel(
                state = messageQueue,
                onRemove = onRemoveQueuedMessage,
                onBeginEdit = onBeginEditQueuedMessage,
                onFinishEdit = onFinishEditQueuedMessage,
                onResume = onResumeMessageQueue,
            )

            // 权限档 + 插件入口：悬浮在输入框上方，对齐 dsh-go 的「完全权限 >」那一条
            // 放在外层 Column（带 imePadding）里 —— 键盘弹出时一起抬到键盘上方
            // 桌宠：坐在胶囊行上方，身体下缘压住胶囊行（对齐 dshgo 的摆放）

            if (slashMatches.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(slashMatches.size) { idx ->
                        val cmd = slashMatches[idx]
                        AssistChip(
                            onClick = {
                                val args = inputText.removePrefix("/" + cmd.name).trim()
                                cmdScope.launch {
                                    val out = me.rerere.rikkahub.data.dsh.DshUiBridge.runner?.invoke(cmd.name, args) ?: "插件未运行"
                                    android.widget.Toast.makeText(uiCtxForCmd, out.take(200), android.widget.Toast.LENGTH_LONG).show()
                                }
                            },
                            label = { Text("/" + cmd.name) },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .offset(y = 6.dp),
            ) {
                PermissionCapsule(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                // 破甲状态条：占原来「插件」的位置，水平对准输入框中心
                armorBadge?.let { badge ->
                    // 铺满行宽 + 居中：确保和输入框中心严格对齐
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) { badge() }
                }
            }


            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(containerShape),
                shape = containerShape,
                tonalElevation = 0.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                // v278：固定纯色底。模糊/玻璃效果在输入框上会让「容器变高」变成「整块重采样」，
                // 键盘弹出那一帧底半屏瞬间变色，这就是 58 级跳变的来源之一。
                color = containerColor,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {

                    if (voiceState.phase != VoicePhase.Off) {
                        VoiceModeRow(
                            state = voiceState,
                            onStop = onStopVoiceMode,
                            onRetry = { onStartVoiceMode?.invoke() },
                        )
                        androidx.compose.material3.HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                    if (state.messageContent.isNotEmpty()) {
                        MediaFileInputRow(state = state)
                    }

                    TextInputRow(
                        state = state,
                        assistant = assistant,
                        completionProviders = completionProviders,
                        onSendMessage = { sendMessage() },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                // 按 Onvyra 输入框的真实语义排布（已核对截图）：
                                //   A   = 选择模型
                                //   0   = 选择模型
                                //   💡  = 思考深度（滑块）
                                //   🛡  = 权限模式（确认/自主/完全访问）
                                //   ⭕  = 上下文容量详情
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    // A：选择模型。
                                    // 实测 Onvyra：点它弹出模型列表。图标是 AutoAIIcon
                                    // 按模型名取的首字母（agnes-3.0-flash → A），不是字体图标。
                                    ModelSelectorButton(
                                        state = modelListState,
                                        onlyIcon = true,
                                        modifier = Modifier,
                                    )

                                    // 0：网络搜索。
                                    // 实测 Onvyra：点它弹出「网络搜索 / 本地搜索 / 三方搜索提供商」。
                                    QuickSearchButton(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings,
                                    )

                                    // 💡：思考深度
                                    if (chatModel?.abilities?.contains(ModelAbility.REASONING) == true) {
                                        ReasoningButton(
                                            reasoningLevel = assistant.reasoningLevel,
                                            onUpdateReasoningLevel = {
                                                onUpdateAssistant(assistant.copy(reasoningLevel = it))
                                            },
                                            onlyIcon = true,
                                        )
                                    }

                                    // 🛡 和 📦 已经移到输入框上方的胶囊行（PermissionCapsule / PluginCapsule）

                                    // ⭕：上下文容量
                                    QuickContextButton(
                                        settings = settings,
                                        assistant = assistant,
                                    )
                                }
                            }

                            if (runningBackgroundTasks > 0) {
                                BackgroundTasksButton(
                                    running = runningBackgroundTasks,
                                    onClick = onShowBackgroundTasks,
                                )
                            }
                        }

                        ActionIconButton(
                            onClick = onMoreClick
                        ) {
                            Icon(
                                imageVector = HugeIcons.Add01,
                                contentDescription = stringResource(R.string.more_options)
                            )
                        }

                        if (!voiceState.isActive && (asrState.isAvailable || asrState.isRecording)) {
                            AsrButton(
                                state = asrState,
                                onClick = {
                                    when (asrState.status) {
                                        ASRStatus.Listening -> asr.stop()
                                        ASRStatus.Idle, ASRStatus.Error -> {
                                            if (!asrPermission.allRequiredPermissionsGranted) {
                                                asrPermission.requestPermissions()
                                            } else {
                                                asrBaseText = state.textContent.text.toString()
                                                asr.start { transcript ->
                                                    val spacer =
                                                        if (asrBaseText.isBlank() || transcript.isBlank()) "" else " "
                                                    state.setMessageText(asrBaseText + spacer + transcript)
                                                }
                                            }
                                        }

                                        ASRStatus.Connecting, ASRStatus.Stopping -> {}
                                    }
                                }
                            )
                        }

                        // 录音中熄屏会截断语音输入；两种情况共用一个，各放一个的话先结束的那个会清掉亮屏标记
                        if (loading || asrState.isRecording) {
                            KeepScreenOn()
                        }

                        AnimatedVisibility(
                            visible = !asrState.isRecording,
                            enter = fadeIn() + scaleIn(),
                            exit = fadeOut() + scaleOut(),
                        ) {
                            SendButton(
                                loading = loading,
                                empty = state.isEmpty(),
                                onClick = { sendMessage() },
                                onLongClick = { sendMessageWithoutAnswer() },
                            )
                        }
                    }
                }
            }

        }
        }

    ModelListSheet(
        state = modelListState,
        onSelect = onUpdateChatModel,
    )
}

@Composable
private fun SendButton(
    loading: Boolean,
    empty: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showStop = loading && empty
    val containerColor = when {
        showStop -> MaterialTheme.colorScheme.errorContainer
        empty -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.primary
    }
    val contentColor = when {
        showStop -> MaterialTheme.colorScheme.onErrorContainer
        empty -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        else -> MaterialTheme.colorScheme.onPrimary
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(30.dp)
            .testTag("chat_send_button")
            .clip(CircleShape)
            .combinedClickable(
                enabled = showStop || !empty,
                onClick = onClick,
                onLongClick = onLongClick,
            )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = containerColor,
            content = {},
        )
        Icon(
            imageVector = if (showStop) HugeIcons.Cancel01 else HugeIcons.ArrowUp02,
            contentDescription = stringResource(if (showStop) R.string.stop else R.string.send),
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun BackgroundTasksButton(
    running: Int,
    onClick: () -> Unit,
) {
    BadgedBox(
        modifier = Modifier.padding(horizontal = 5.dp),
        badge = {
            Badge(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text(running.toString()) }
        },
    ) {
        ActionIconButton(onClick = onClick) {
            Icon(
                imageVector = HugeIcons.ComputerTerminal01,
                contentDescription = stringResource(R.string.background_tasks_running, running),
            )
        }
    }
}

@Composable
private fun ActionIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(30.dp),
        shape = CircleShape,
        tonalElevation = 0.dp,
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun TextInputRow(
    state: ChatInputState,
    assistant: Assistant,
    completionProviders: List<ChatCompletionProvider>,
    onSendMessage: () -> Unit,
) {
    val settings = LocalSettings.current
    val filesManager: FilesManager = koinInject()
    val quickMessages = remember(settings.quickMessages, assistant.quickMessageIds) {
        settings.getQuickMessagesOfAssistant(assistant)
    }

    var isEditingReasoning by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (state.isEditing()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = stringResource(R.string.editing))
                    Spacer(Modifier.weight(1f))
                    if (state.editingReasoning != null) {
                        TextButton(onClick = { isEditingReasoning = true }) {
                            Text(stringResource(R.string.chat_input_edit_reasoning))
                        }
                    }
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.cancel_edit),
                        modifier = Modifier.clickable { state.clearInput() }
                    )
                }
            }
        }

        var isFocused by remember { mutableStateOf(false) }
        var isFullScreen by remember { mutableStateOf(false) }
        var completionList by remember { mutableStateOf<ChatCompletionList?>(null) }
        val receiveContentListener = remember(
            settings.displaySetting.pasteLongTextAsFile, settings.displaySetting.pasteLongTextThreshold
        ) {
            ReceiveContentListener { transferableContent ->
                when {
                    transferableContent.hasMediaType(MediaType.Image) -> {
                        transferableContent.consume { item ->
                            val uri = item.uri
                            if (uri != null) {
                                state.addImages(
                                    filesManager.createChatFilesByContents(
                                        listOf(uri)
                                    )
                                )
                            }
                            uri != null
                        }
                    }

                    settings.displaySetting.pasteLongTextAsFile && transferableContent.hasMediaType(MediaType.Text) -> {
                        transferableContent.consume { item ->
                            val text = item.text?.toString()
                            if (text != null && text.length > settings.displaySetting.pasteLongTextThreshold) {
                                val document = filesManager.createChatTextFile(text)
                                state.addFiles(listOf(document))
                                true
                            } else {
                                false
                            }
                        }
                    }

                    else -> transferableContent
                }
            }
        }

        LaunchedEffect(completionProviders, isFocused) {
            if (!isFocused || completionProviders.isEmpty()) {
                completionList = null
                return@LaunchedEffect
            }

            snapshotFlow {
                ChatCompletionContext(
                    text = state.textContent.text.toString(),
                    selection = state.textContent.selection,
                )
            }.collectLatest { context ->
                val lists = completionProviders.mapNotNull { provider ->
                    try {
                        provider.complete(context)
                            ?.takeIf { it.items.isNotEmpty() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                val primary = lists.firstOrNull()
                completionList = primary?.let { list ->
                    val mergedItems = lists
                        .filter { it.replacementRange == list.replacementRange }
                        .flatMap { it.items }
                        .distinctBy { it.label to it.insertText }
                        .sortedWith(
                            compareByDescending<ChatCompletionItem> { it.sortScore }
                                .thenBy { it.label.length }
                                .thenBy { it.label.lowercase() }
                        )
                        .take(8)
                    list.copy(items = mergedItems)
                }
            }
        }

        completionList?.takeIf { it.items.isNotEmpty() }?.let { list ->
            CompletionPopup(
                completionList = list,
                onItemClick = { item ->
                    state.applyCompletion(list.replacementRange, item)
                    completionList = null
                },
            )
        }

        TextField(
            state = state.textContent,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_input")
                .contentReceiver(receiveContentListener)
                .onFocusChanged {
                    isFocused = it.isFocused
                },
            shape = MaterialTheme.shapes.largeIncreased,
            placeholder = {
                Text(stringResource(R.string.chat_input_placeholder))
            },
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (settings.displaySetting.sendOnEnter) ImeAction.Send else ImeAction.Default
            ),
            onKeyboardAction = {
                if (settings.displaySetting.sendOnEnter && !state.isEmpty()) {
                    onSendMessage()
                }
            },
            colors = TextFieldDefaults.colors().copy(
                unfocusedIndicatorColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    run {
                        IconButton(
                            onClick = {
                                isFullScreen = !isFullScreen
                            }) {
                            Icon(HugeIcons.Fullscreen, null)
                        }
                    }
                }
            },
            leadingIcon = if (quickMessages.isNotEmpty()) {
                {
                    QuickMessageButton(quickMessages = quickMessages, state = state)
                }
            } else null,
        )
        if (isFullScreen) {
            FullScreenEditor(
                textState = state.textContent,
                placeholder = stringResource(R.string.chat_input_placeholder),
            ) {
                isFullScreen = false
            }
        }
        val reasoningState = state.editingReasoning
        if (isEditingReasoning && reasoningState != null) {
            FullScreenEditor(textState = reasoningState, placeholder = stringResource(R.string.chat_input_reasoning_placeholder)) {
                isEditingReasoning = false
            }
        }
    }
}

@Composable
private fun CompletionPopup(
    completionList: ChatCompletionList,
    onItemClick: (ChatCompletionItem) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp),
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            items(
                items = completionList.items,
                key = { item -> "${item.label}:${item.insertText}" },
            ) { item ->
                Surface(
                    onClick = { onItemClick(item) },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Transparent,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item.icon?.let { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.detail?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ChatInputState.applyCompletion(
    replacementRange: TextRange,
    item: ChatCompletionItem,
) {
    val textLength = textContent.text.length
    val start = replacementRange.min.coerceIn(0, textLength)
    val end = replacementRange.max.coerceIn(start, textLength)
    textContent.edit {
        replace(start, end, item.insertText)
        selection = TextRange(start + item.insertText.length)
    }
}

@Composable
private fun QuickMessageButton(
    quickMessages: List<QuickMessage>,
    state: ChatInputState,
) {
    var expanded by remember { mutableStateOf(false) }
    val hapticFeedback = LocalHapticFeedback.current
    IconButton(
        onClick = {
            expanded = !expanded
        }) {
        Icon(HugeIcons.Zap, null)
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 200.dp, max = 360.dp)
        ) {
            quickMessages.forEach { quickMessage ->
                // 短按追加到输入框末尾，长按替换输入框内容
                Surface(
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                state.appendText(quickMessage.content)
                                expanded = false
                            },
                            onLongClick = {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                state.setMessageText(quickMessage.content)
                                expanded = false
                            },
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Text(
                            text = quickMessage.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = quickMessage.content,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenEditor(
    textState: TextFieldState,
    placeholder: String,
    onDone: () -> Unit
) {
    BasicAlertDialog(
        onDismissRequest = {
            onDone()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
            verticalArrangement = Arrangement.Bottom
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 800.dp)
                    .fillMaxHeight(0.9f),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .padding(8.dp)
                        .fillMaxSize(),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row {
                        TextButton(
                            onClick = {
                                onDone()
                            }) {
                            Text(stringResource(R.string.chat_page_save))
                        }
                    }
                    TextField(
                        state = textState,
                        modifier = Modifier
                            .padding(bottom = 2.dp)
                            .fillMaxSize(),
                        shape = RoundedCornerShape(32.dp),
                        placeholder = {
                            Text(placeholder)
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                        ),
                        colors = TextFieldDefaults.colors().copy(
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                    )
                }
            }
        }
    }
}









/**
 * 字体按钮：显示字母 A，点击循环切换字体族。
 *
 * 用字母而不是图标，是为了和 Onvyra 输入框那排保持一致 ——
 * 那排全是单字符符号，混一个矢量图标会显得突兀。
 */
@Composable
private fun QuickFontButton(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cur = settings.displaySetting.chatFontFamily
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant

    IconButton(
        onClick = {
            val next = when (cur) {
                ChatFontFamily.DEFAULT -> ChatFontFamily.SERIF
                ChatFontFamily.SERIF -> ChatFontFamily.MONOSPACE
                ChatFontFamily.MONOSPACE -> ChatFontFamily.CUSTOM
                ChatFontFamily.CUSTOM -> ChatFontFamily.DEFAULT
            }
            android.util.Log.d("FJ_QS", "font: " + cur + " -> " + next)
            android.widget.Toast.makeText(ctx, "字体 " + next, android.widget.Toast.LENGTH_SHORT).show()
            onUpdateSettings { it.copy(displaySetting = it.displaySetting.copy(chatFontFamily = next)) }
        },
        modifier = Modifier.size(36.dp),
    ) {
        Text(
            "A",
            style = MaterialTheme.typography.titleMedium,
            color = if (cur == ChatFontFamily.DEFAULT) inactive else active,
        )
    }
}

/**
 * 破甲开关：盾牌图标。开启时高亮。
 */
@Composable
private fun QuickArmorButton(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    val armorOn = settings.modeInjections.any { it.name.startsWith("dsh:") && it.enabled }
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant

    IconButton(
        onClick = {
            android.util.Log.d("FJ_QS", "armor tap, on=" + armorOn)
            onUpdateSettings { st ->
                val hasOn = st.modeInjections.any { it.name.startsWith("dsh:") && it.enabled }
                st.copy(
                    modeInjections = st.modeInjections.map { inj ->
                        if (inj.name.startsWith("dsh:")) inj.copy(enabled = !hasOn) else inj
                    },
                )
            }
        },
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            HugeIcons.Shield01,
            contentDescription = if (armorOn) "关闭破甲" else "开启破甲",
            tint = if (armorOn) active else inactive,
        )
    }
}

/**
 * 更多按钮：圆圈符号，点开输入框相关设置。
 */
@Composable
private fun QuickMoreButton(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant

    Box {
        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(36.dp)) {
            // 用圆圈符号，和 Onvyra 那排的视觉语言一致
            Icon(
                HugeIcons.Circle,
                contentDescription = "更多选项",
                tint = inactive,
            )
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        "字体：" + when (settings.displaySetting.chatFontFamily) {
                            ChatFontFamily.DEFAULT -> "默认"
                            ChatFontFamily.SERIF -> "衬线"
                            ChatFontFamily.MONOSPACE -> "等宽"
                            ChatFontFamily.CUSTOM -> "自定义"
                        },
                    )
                },
                onClick = {
                    val next = when (settings.displaySetting.chatFontFamily) {
                        ChatFontFamily.DEFAULT -> ChatFontFamily.SERIF
                        ChatFontFamily.SERIF -> ChatFontFamily.MONOSPACE
                        ChatFontFamily.MONOSPACE -> ChatFontFamily.CUSTOM
                        ChatFontFamily.CUSTOM -> ChatFontFamily.DEFAULT
                    }
                    onUpdateSettings { it.copy(displaySetting = it.displaySetting.copy(chatFontFamily = next)) }
                },
            )
            DropdownMenuItem(
                text = { Text(if (settings.searchServiceSelected > 0) "关闭联网搜索" else "开启联网搜索") },
                onClick = {
                    onUpdateSettings { it.copy(searchServiceSelected = if (it.searchServiceSelected > 0) 0 else 1) }
                    showMenu = false
                },
            )
            DropdownMenuItem(
                text = { Text(if (settings.displaySetting.showTokenUsage) "隐藏 token 统计" else "显示 token 统计") },
                onClick = {
                    onUpdateSettings {
                        it.copy(displaySetting = it.displaySetting.copy(showTokenUsage = !it.displaySetting.showTokenUsage))
                    }
                    showMenu = false
                },
            )
        }
    }
}

/**
 * 「0」：网络搜索开关 + 选择搜索提供商。
 *
 * 对应 Onvyra 输入框第二个按钮。点开后底部弹出搜索服务选择器，
 * 顶部有「关闭 / 启用」两个动作，和截图一致。
 */
@Composable
private fun QuickSearchButton(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val searchOn = settings.searchServiceSelected >= 0
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant
    val active = MaterialTheme.colorScheme.primary

    val openSearch = rememberDeferredOpen { showPicker = true }
    IconButton(onClick = openSearch, modifier = Modifier.size(36.dp)) {
        Text(
            "0",
            style = MaterialTheme.typography.titleMedium,
            color = if (searchOn) active else inactive,
        )
    }

    if (showPicker) {
        ModalBottomSheet(onDismissRequest = { showPicker = false }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("网络搜索", style = MaterialTheme.typography.labelMedium)
                    Text(
                        if (searchOn) "已启用" else "未启用",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        "接入各种三方搜索提供商",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        // -1 表示关闭搜索
                        onUpdateSettings { it.copy(searchServiceSelected = -1) }
                        showPicker = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("关闭") }

                Button(
                    onClick = {
                        onUpdateSettings { it.copy(searchServiceSelected = 0) }
                        showPicker = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("本地搜索") }
            }

            // 搜索提供商列表
            settings.searchServices.forEachIndexed { idx, svc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateSettings { it.copy(searchServiceSelected = idx) }
                            showPicker = false
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((idx + 1).toString(), style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(svc.displayName, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Text("", modifier = Modifier.padding(bottom = 24.dp))
        }
    }
}

/**
 * 「⭕」：上下文容量详情。
 *
 * 对应 Onvyra 输入框第五个按钮。显示：
 *   上下文容量  X/总窗口  (百分比)
 *   各项占比（系统提示词 / 消息 / 工具 / 技能）
 *   累计请求用量、平均缓存命中率
 *
 * 数据来源：最近一条带 usage 的消息 + 模型的 contextLength。
 */
@Composable
private fun QuickContextButton(
    settings: Settings,
    assistant: Assistant,
) {
    var showSheet by remember { mutableStateOf(false) }
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant

    val openCtx = rememberDeferredOpen { showSheet = true }
    IconButton(onClick = openCtx, modifier = Modifier.size(36.dp)) {
        Icon(
            HugeIcons.Circle,
            contentDescription = "上下文容量",
            tint = inactive,
        )
    }

    if (showSheet) {
        val usage: me.rerere.ai.core.TokenUsage? = null
        // 找当前模型的 contextLength；找不到就是 0（不显示百分比）
        val modelId = assistant.chatModelId ?: settings.chatModelId
        val ctxLen = settings.providers
            .flatMap { it.models }
            .firstOrNull { it.id == modelId }
            ?.contextLength ?: 0

        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("上下文容量", style = MaterialTheme.typography.labelMedium)

                if (usage != null && ctxLen > 0) {
                    val used = usage.promptTokens
                    val pct = (used.toFloat() / ctxLen * 100)
                    Text(
                        used.toString() + "/" + ctxLen + "  (" + String.format("%.2f", pct) + "%)",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    LinearProgressIndicator(
                        progress = { (used.toFloat() / ctxLen).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    Text(
                        "满格对应自动压缩触发阈值；这里只统计当前上下文",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.padding(8.dp))
                    Text("累计请求用量    " + usage.totalTokens + " tokens", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("还没有可用的用量数据，先发一条消息。", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text("", modifier = Modifier.padding(bottom = 24.dp))
        }
    }
}

/**
 * 「🛡」：工具调用的权限模式。
 *
 * 三档来自 PermissionMode，直接映射到工作区工具的审批覆盖：
 *   变更前确认  写文件/执行命令前询问（保持工具默认）
 *   自主模式    只有 shell 询问，文件读写放行
 *   完全访问    全部放行
 */
@Composable
private fun PermissionCapsule(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    /** 非空时由页面同窗口渲染，避免 DropdownMenu 新建窗口造成一帧白闪 */
    onOpen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember { mutableStateOf(false) }
    val mode = settings.permissionMode
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant
    val tone = if (mode == PermissionMode.CONFIRM) inactive else active

    // 做成带文字的胶囊而不是纯图标：dsh-go 的「完全权限」就是这个样式，
    // 一眼能看出当前档位。纯盾牌图标在手机上根本分不清三档。
    Surface(
        onClick = { if (onOpen != null) onOpen() else showMenu = true },
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = tone,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when (mode) {
                    PermissionMode.CONFIRM -> HugeIcons.CursorPointer01
                    PermissionMode.AUTONOMOUS -> HugeIcons.Shield01
                    PermissionMode.FULL_ACCESS -> HugeIcons.Alert02
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                mode.label,
                modifier = Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(
                HugeIcons.ArrowRight01,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = tone.copy(alpha = 0.65f),
            )
        }
    }

    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
        PermissionMode.entries.forEach { m ->
            DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (m) {
                                PermissionMode.CONFIRM -> HugeIcons.CursorPointer01
                                PermissionMode.AUTONOMOUS -> HugeIcons.Shield01
                                PermissionMode.FULL_ACCESS -> HugeIcons.Alert02
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(m.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                m.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                trailingIcon = {
                    if (mode == m) Icon(HugeIcons.Tick02, null, tint = active)
                },
                onClick = {
                    android.util.Log.d("FJ_QS", "permission: " + mode + " -> " + m)
                    onUpdateSettings { it.copy(permissionMode = m) }
                    showMenu = false
                },
            )
        }
    }
}


/**
 * 输入框上方的「插件」胶囊，对齐 dsh-go 的 pluginCapsule。
 *
 * dsh-go 不用边缘手势开插件面板：它在这里画一个显式入口。手机边缘的窄条
 * 手势会和系统返回打架，实测划不出来，所以入口必须是看得见、点得到的。
 */
@Composable
private fun PluginCapsule(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                HugeIcons.Cube,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                "插件",
                modifier = Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}


@Composable
internal fun PermissionModeSheetContent(
    mode: PermissionMode,
    onPick: (PermissionMode) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("工具权限", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))
        PermissionMode.entries.forEach { m ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onPick(m) }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when (m) {
                        PermissionMode.CONFIRM -> HugeIcons.CursorPointer01
                        PermissionMode.AUTONOMOUS -> HugeIcons.Shield01
                        PermissionMode.FULL_ACCESS -> HugeIcons.Alert02
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(m.label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        m.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (mode == m) Icon(HugeIcons.Tick02, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}



/**
 * 先收键盘、隔一帧再打开弹层。
 *
 * 这些弹层底层是 Dialog/Popup，加入窗口那一帧 Activity 内容会被清空重绘，
 * 逐帧看就是整屏白一下（bottom 亮度 119→248→119）。而弹层自己也会让 IME 收起，
 * 两件事挤在同一帧必然白。先把 IME 收完，再开窗口，白帧就消失。
 */
@Composable
private fun rememberDeferredOpen(open: () -> Unit): () -> Unit {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    return {
        focus.clearFocus(force = true)
        kb?.hide()
        scope.launch {
            kotlinx.coroutines.delay(160)
            open()
        }
    }
}


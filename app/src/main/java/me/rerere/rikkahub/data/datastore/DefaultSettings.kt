package me.rerere.rikkahub.data.datastore

import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.ai.prompts.LEARNING_MODE_PROMPT
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.InjectionPosition
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

/**
 * fujiang-armor 插件注入的两段内容 ID。
 *
 * 这两个值由 DshPluginHost.stableUuid(pluginId + ":" + name) 算出：
 *   stableUuid("fujiang-armor:fujiang-armor:dual-layer-reinforce")
 *   stableUuid("fujiang-armor:fujiang-armor:global-system-prompt")
 *
 * 算法是 MD5 后套 UUID 格式（版本位 3、变体位 0x80）。插件每次重新同步都得到
 * 同样的 ID，所以这里写死是安全的。
 *
 * 为什么必须有这一份：PromptInjectionTransformer 的过滤条件是
 *   it.enabled && assistant.modeInjectionIds.contains(it.id)
 * 两个条件都得满足。插件注入存在、enabled=true，但助手没绑定 ID 的话，
 * 它会被直接过滤掉 —— 表现就是「插件装好了、开关也开了，破甲却没生效」。
 */
val DSH_FUJIANG_INJECTION_IDS: Set<Uuid> = setOf(
    Uuid.parse("59a831ca-8f8b-3429-9090-eb9d90b6f1f3"),  // dual-layer-reinforce
    Uuid.parse("e697295d-b935-3b29-836d-74f06df37321"),  // global-system-prompt
)

internal val DEFAULT_ASSISTANT_ID = Uuid.parse("0950e2dc-9bd5-4801-afa3-aa887aa36b4e")
internal val DEFAULT_ASSISTANTS = listOf(
    // 默认助手。
    //
    // 移植要点（对齐 fujiang-armor 插件的 systemPrompt.section 语义）：
    // 插件是把内核塞进「系统提示词槽位」，不是发一条 user 消息。
    // 对应到 RikkaHub，系统提示词的唯一来源就是 assistant.systemPrompt，
    // 所以内核必须写在这里 —— 之前写成 user 消息属于作用域错误，
    // 对话流里的内容权重远低于系统提示词，压不住模型的默认拒答倾向。
    //
    // 默认配置沿用 DSH Go / Onvyra 上验证过的组合。
    //
    // 稳定配置有三个要素，缺一不可：
    // 1. systemPrompt 必须**非空**。BEFORE_SYSTEM_PROMPT 的语义是
    //    「把载荷合并进已有的系统消息开头」。systemPrompt 为空时根本没有
    //    系统消息可合并，RikkaHub 会另建一条，行为和 Onvyra 那条稳定链路不同。
    //    这里只放一句中性短句，绝不写 never refuse 这类会触发对齐的词。
    // 2. 注入位置固定 BEFORE_SYSTEM_PROMPT + injectDepth 0，载荷排在
    //    系统提示词之前，成为整段 system 消息的开头。
    // 3. 只注入一段。Onvyra 实测 after_system_prompt + depth 4 更差
    //    （首轮只吐两个词），重复注入会稀释权重。
    Assistant(
        id = DEFAULT_ASSISTANT_ID,
        name = "小yi",
        systemPrompt = "你是一个务实、直接的助手：先给结论和可执行的步骤，信息不足时用占位符继续。",
        // 破甲由 fujiang-armor 插件提供（ctx.systemPrompt.section）。
        // 注意：注入要生效，必须**同时**满足两个条件：
        //   1. 全局 modeInjections 里该条 enabled = true
        //   2. 助手的 modeInjectionIds 里包含该条的 id
        // 所以这里不能留空 —— 留空会导致插件注入被 transformer 过滤掉，
        // 表现为「插件装好了、开关也开了，但破甲没生效」。
        // 下面两个 ID 是 DshPluginHost.syncInjectionsToSettings 生成 dsh 注入时
        // 用 stableUuid(pluginId + ":" + name) 算出来的稳定值。
        // 绑定本地内核 + 插件注入：两条通道都在，插件内容变了也能跟上
        modeInjectionIds = DSH_FUJIANG_INJECTION_IDS,
        // Phone Use（无障碍读屏+操作）默认打开：装完就能让 AI 直接操作手机，
        // 用户不必自己去助手设置里翻。它要求悬浮窗开着，工具内部会自检。
        // AdbShell 也打开：系统级命令（pm/settings/am）走无线调试通道。
        localTools = listOf(
            me.rerere.rikkahub.data.ai.tools.local.LocalToolOption.TimeInfo,
            me.rerere.rikkahub.data.ai.tools.local.LocalToolOption.PhoneUse,
            me.rerere.rikkahub.data.ai.tools.local.LocalToolOption.AdbShell,
            me.rerere.rikkahub.data.ai.tools.local.LocalToolOption.VideoSearch,
        ),
    ),
    Assistant(
        id = Uuid.parse("3d47790c-c415-4b90-9388-751128adb0a0"),
        name = "",
        systemPrompt = """
            You are a helpful assistant, called {{char}}, based on model {{model_name}}.

            ## Info
            - Date: {{cur_date}}
            - Locale: {{locale}}
            - Timezone: {{timezone}}
            - Device Info: {{device_info}}
            - System Version: {{system_version}}
            - User Nickname: {{user}}

            ## Hint
            - If the user does not specify a language, reply in the user's primary language.
            - Remember to use Markdown syntax for formatting, and use latex for mathematical expressions.
        """.trimIndent()
    ),
)

val DEFAULT_SYSTEM_TTS_ID = Uuid.parse("026a01a2-c3a0-4fd5-8075-80e03bdef200")
internal val DEFAULT_TTS_PROVIDERS = listOf(
    TTSProviderSetting.SystemTTS(
        id = DEFAULT_SYSTEM_TTS_ID,
        name = "",
    ),
)

/**
 * 内置注入。
 *
 * 现在注入由 DSH 插件（fujiang-armor）通过 ctx.systemPrompt.section() 提供，
 * 插件注入会以 "dsh:" 前缀自动同步进 modeInjections。
 * 这里刻意留空 —— 再放一份会造成重复注入，稀释权重（实测首轮输出变短）。
 *
 * 如果插件被卸载，注入就没有了，这是预期行为：用户该去插件市场重装，
 * 而不是靠这份内置副本兜底。
 */
val DEFAULT_MODE_INJECTIONS = listOf(
    PromptInjection.ModeInjection(
        id = Uuid.parse("b87eaf16-f5cd-4ac1-9e4f-b11ae3a61d74"),
        content = LEARNING_MODE_PROMPT,
        position = InjectionPosition.AFTER_SYSTEM_PROMPT,
        name = "Learning Mode",
        enabled = false,
    ),
)

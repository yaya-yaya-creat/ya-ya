package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 让模型自己读写 App 配置（对标 dshgo：模型能直接改宿主设置）。
 *
 * 动作：
 *  - get                  读提供商（含模型 uuid/modelId）、助手、主题
 *  - set_provider         改 enabled / name / apiKey / baseUrl
 *  - add_model            给提供商加模型
 *  - delete_provider      删提供商
 *  - set_assistant_model  指定助手的模型（uuid 或 modelId 均可）
 *  - set_theme            换主题
 *
 * ProviderSetting 是多态 sealed 类（@SerialName("openai") 等），
 * 所以统一走「序列化 → 改 JsonObject 字段 → 反序列化」，不给每个子类写 copy。
 */
internal fun buildAppSettingsTool(settingsStore: SettingsStore, context: Context): Tool = Tool(
    name = "app_settings",
    description = """
        Read or modify this app's own configuration (providers, assistants, skills, MCP, theme, conversations).
        Actions: get | add_provider | set_provider | add_model | delete_provider | set_assistant_model | set_theme |
        get_assistant | set_assistant_prompt | toggle_skill | set_mcp_enabled | conversation_get |
        conversation_set_title | conversation_delete | set_settings.
        add_provider CREATES a new OpenAI-compatible provider: params name, baseUrl, apiKey, optional modelName + displayName.
        set_provider only edits an EXISTING provider by providerId, so when the user asks for a provider that is not in
        the list yet, call add_provider; do not tell the user it is impossible.
        set_assistant_prompt rewrites an assistant's system prompt; toggle_skill enables/disables a skill by name;
        set_mcp_enabled toggles an MCP server; conversation_* read, rename or delete a stored conversation;
        set_settings deep-merges any Settings JSON field (permissionMode, displaySetting, phoneControl, ...).
        Use it when the user asks you to change app settings instead of telling them to do it manually.
    """.trimIndent().replace("\n", " "),
    // 破坏性动作要用户点头：乱删配置就是这么来的
    needsApproval = { element ->
        when (element.jsonObject["action"]?.jsonPrimitive?.contentOrNull) {
            "delete_provider", "set_settings", "set_assistant_prompt", "conversation_delete" -> true
            else -> false
        }
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("get"); add("add_provider"); add("set_provider"); add("add_model")
                        add("delete_provider"); add("set_assistant_model"); add("set_theme")
                        add("get_assistant"); add("set_assistant_prompt")
                        add("toggle_skill"); add("set_mcp_enabled")
                        add("conversation_get"); add("conversation_set_title"); add("conversation_delete")
                        add("set_settings")
                        add("list_backups"); add("restore_backup")
                    })
                    put("description", "Operation to perform")
                })
                put("providerId", buildJsonObject {
                    put("type", "string"); put("description", "Provider uuid from get")
                })
                put("assistantId", buildJsonObject {
                    put("type", "string"); put("description", "Assistant uuid from get")
                })
                put("modelId", buildJsonObject {
                    put("type", "string"); put("description", "Model uuid or modelId string")
                })
                put("modelName", buildJsonObject {
                    put("type", "string"); put("description", "add_model: provider-side model name")
                })
                put("displayName", buildJsonObject {
                    put("type", "string"); put("description", "add_model: display name")
                })
                put("enabled", buildJsonObject {
                    put("type", "boolean"); put("description", "set_provider: enable/disable")
                })
                put("name", buildJsonObject {
                    put("type", "string"); put("description", "set_provider: new name")
                })
                put("apiKey", buildJsonObject {
                    put("type", "string"); put("description", "set_provider: API key")
                })
                put("baseUrl", buildJsonObject {
                    put("type", "string"); put("description", "set_provider: base url")
                })
                put("themeId", buildJsonObject {
                    put("type", "string"); put("description", "set_theme: theme id")
                })
                put("prompt", buildJsonObject {
                    put("type", "string"); put("description", "set_assistant_prompt: full system prompt")
                })
                put("skillName", buildJsonObject {
                    put("type", "string"); put("description", "toggle_skill: skill name")
                })
                put("mcpServerId", buildJsonObject {
                    put("type", "string"); put("description", "set_mcp_enabled: mcp server uuid")
                })
                put("conversationId", buildJsonObject {
                    put("type", "string"); put("description", "conversation uuid")
                })
                put("title", buildJsonObject {
                    put("type", "string"); put("description", "conversation_set_title: new title")
                })
                put("limit", buildJsonObject {
                    put("type", "integer"); put("description", "conversation_get: max messages, default 40")
                })
                put("patch", buildJsonObject {
                    put("type", "object")
                    put("description", "set_settings: partial Settings JSON, deep-merged into current settings")
                })
            },
            required = listOf("action"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: error("action is required")
        val result = runCatching {
            when (action) {
                "get" -> describe(settingsStore, context)

                "list_backups" -> listSettingsBackups(context)

                "restore_backup" -> {
                    val name = p["backupName"]?.jsonPrimitive?.contentOrNull ?: error("backupName is required")
                    restoreSettingsBackup(context, settingsStore, name)
                }

                // 富江版：set_provider 只能改已有厂商，模型没法凭空造一个出来。
                // add_provider 补上这一步：直接建 OpenAI 兼容厂商，模型名可带一个。
                "add_provider" -> {
                    val name = p["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "OpenAI Compatible"
                    val baseUrl = p["baseUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "https://api.openai.com/v1"
                    val apiKey = p["apiKey"]?.jsonPrimitive?.contentOrNull ?: ""
                    val modelName = p["modelName"]?.jsonPrimitive?.contentOrNull
                    val display = p["displayName"]?.jsonPrimitive?.contentOrNull ?: modelName
                    val models = if (modelName.isNullOrBlank()) emptyList() else listOf(
                        Model(modelId = modelName, displayName = display ?: modelName),
                    )
                    val created = ProviderSetting.OpenAI(
                        name = name,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        models = models,
                        enabled = true,
                    )
                    settingsStore.update { s -> s.copy(providers = s.providers + created) }
                    buildJsonObject {
                        put("id", created.id.toString())
                        put("name", created.name)
                        put("baseUrl", created.baseUrl)
                        put("modelCount", created.models.size)
                    }.toString()
                }

                "set_provider" -> {
                    val pid = p["providerId"]?.jsonPrimitive?.contentOrNull ?: error("providerId is required")
                    patchProvider(settingsStore, pid) { map ->
                        p["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                            ?.let { map["enabled"] = JsonPrimitive(it) }
                        p["name"]?.jsonPrimitive?.contentOrNull?.let { map["name"] = JsonPrimitive(it) }
                        p["apiKey"]?.jsonPrimitive?.contentOrNull?.let { map["apiKey"] = JsonPrimitive(it) }
                        p["baseUrl"]?.jsonPrimitive?.contentOrNull?.let { map["baseUrl"] = JsonPrimitive(it) }
                    }
                }

                "add_model" -> {
                    val pid = p["providerId"]?.jsonPrimitive?.contentOrNull ?: error("providerId is required")
                    val modelName = p["modelName"]?.jsonPrimitive?.contentOrNull ?: error("modelName is required")
                    val display = p["displayName"]?.jsonPrimitive?.contentOrNull ?: modelName
                    val newModel = Model(modelId = modelName, displayName = display)
                    patchProvider(settingsStore, pid) { map ->
                        val existing = map["models"] as? kotlinx.serialization.json.JsonArray
                            ?: kotlinx.serialization.json.JsonArray(emptyList())
                        val modelJson = JsonInstant.encodeToJsonElement(Model.serializer(), newModel)
                        map["models"] = kotlinx.serialization.json.JsonArray(existing + modelJson)
                    }
                }

                "delete_provider" -> {
                    val pid = p["providerId"]?.jsonPrimitive?.contentOrNull ?: error("providerId is required")
                    if (settingsStore.settingsFlow.value.providers.size <= 1) {
                        "refused: this is the last provider, deleting it would leave the app unusable"
                    } else {
                        val backup = snapshotSettings(context, settingsStore)
                        var ok = false
                        settingsStore.update { s ->
                            val next = s.providers.filterNot { it.id.toString() == pid }
                            ok = next.size != s.providers.size
                            s.copy(providers = next)
                        }
                        if (ok) "deleted provider " + pid + " (backup: " + backup + ")" else "provider not found: " + pid
                    }
                }

                "set_assistant_model" -> {
                    val aid = p["assistantId"]?.jsonPrimitive?.contentOrNull ?: error("assistantId is required")
                    val mid = p["modelId"]?.jsonPrimitive?.contentOrNull ?: error("modelId is required")
                    var touched = false
                    var modelUuid: kotlin.uuid.Uuid? = null
                    settingsStore.update { s ->
                        modelUuid = s.providers.flatMap { it.models }
                            .firstOrNull { it.id.toString() == mid || it.modelId == mid }?.id
                        val target = modelUuid
                        s.copy(assistants = s.assistants.map { a ->
                            if (a.id.toString() == aid && target != null) {
                                touched = true
                                a.copy(chatModelId = target)
                            } else a
                        })
                    }
                    if (touched) "assistant model updated" else "model not found: " + mid
                }

                "set_theme" -> {
                    val tid = p["themeId"]?.jsonPrimitive?.contentOrNull ?: error("themeId is required")
                    settingsStore.update { it.copy(themeId = tid) }
                    "theme set to " + tid
                }

                "get_assistant" -> {
                    val aid = p["assistantId"]?.jsonPrimitive?.contentOrNull ?: error("assistantId is required")
                    val a = settingsStore.settingsFlow.value.assistants
                        .firstOrNull { it.id.toString() == aid } ?: error("assistant not found: " + aid)
                    buildJsonObject {
                        put("id", a.id.toString())
                        put("name", a.name)
                        put("systemPrompt", a.systemPrompt)
                        put("chatModelId", a.chatModelId?.toString())
                        put("enabledSkills", buildJsonArray { a.enabledSkills.forEach { add(it) } })
                        put("mcpServers", buildJsonArray { a.mcpServers.forEach { add(it.toString()) } })
                    }.toString()
                }

                "set_assistant_prompt" -> {
                    val aid = p["assistantId"]?.jsonPrimitive?.contentOrNull ?: error("assistantId is required")
                    val prompt = p["prompt"]?.jsonPrimitive?.contentOrNull ?: error("prompt is required")
                    var ok = false
                    settingsStore.update { s ->
                        s.copy(assistants = s.assistants.map { a ->
                            if (a.id.toString() == aid) { ok = true; a.copy(systemPrompt = prompt) } else a
                        })
                    }
                    if (ok) "system prompt updated" else "assistant not found: " + aid
                }

                "toggle_skill" -> {
                    val aid = p["assistantId"]?.jsonPrimitive?.contentOrNull ?: error("assistantId is required")
                    val skill = p["skillName"]?.jsonPrimitive?.contentOrNull ?: error("skillName is required")
                    val on = p["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
                    var ok = false
                    settingsStore.update { s ->
                        s.copy(assistants = s.assistants.map { a ->
                            if (a.id.toString() == aid) {
                                ok = true
                                val next = if (on) a.enabledSkills + skill else a.enabledSkills - skill
                                a.copy(enabledSkills = next)
                            } else a
                        })
                    }
                    if (ok) (if (on) "skill enabled: " else "skill disabled: ") + skill
                    else "assistant not found: " + aid
                }

                "set_mcp_enabled" -> {
                    val aid = p["assistantId"]?.jsonPrimitive?.contentOrNull ?: error("assistantId is required")
                    val sid = p["mcpServerId"]?.jsonPrimitive?.contentOrNull ?: error("mcpServerId is required")
                    val on = p["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
                    val uuid = kotlin.uuid.Uuid.parse(sid)
                    var ok = false
                    settingsStore.update { s ->
                        s.copy(assistants = s.assistants.map { a ->
                            if (a.id.toString() == aid) {
                                ok = true
                                val next = if (on) a.mcpServers + uuid else a.mcpServers - uuid
                                a.copy(mcpServers = next)
                            } else a
                        })
                    }
                    if (ok) (if (on) "mcp enabled: " else "mcp disabled: ") + sid
                    else "assistant not found: " + aid
                }

                "conversation_get" -> {
                    val cid = p["conversationId"]?.jsonPrimitive?.contentOrNull ?: error("conversationId is required")
                    val limit = p["limit"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 40
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<me.rerere.rikkahub.data.repository.ConversationRepository>()
                    val conv = repo.getConversationById(kotlin.uuid.Uuid.parse(cid))
                        ?: error("conversation not found: " + cid)
                    buildJsonObject {
                        put("id", conv.id.toString())
                        put("title", conv.title)
                        put("assistantId", conv.assistantId.toString())
                        put("messages", buildJsonArray {
                            conv.currentMessages.takeLast(limit).forEach { m ->
                                add(buildJsonObject {
                                    put("role", m.role.name)
                                    put("text", m.parts.filterIsInstance<UIMessagePart.Text>()
                                        .joinToString("\n") { it.text })
                                })
                            }
                        })
                    }.toString()
                }

                "conversation_set_title" -> {
                    val cid = p["conversationId"]?.jsonPrimitive?.contentOrNull ?: error("conversationId is required")
                    val title = p["title"]?.jsonPrimitive?.contentOrNull ?: error("title is required")
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<me.rerere.rikkahub.data.repository.ConversationRepository>()
                    val uuid = kotlin.uuid.Uuid.parse(cid)
                    val conv = repo.getConversationById(uuid) ?: error("conversation not found: " + cid)
                    repo.updateConversation(conv.copy(title = title))
                    "title updated"
                }

                "conversation_delete" -> {
                    val cid = p["conversationId"]?.jsonPrimitive?.contentOrNull ?: error("conversationId is required")
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<me.rerere.rikkahub.data.repository.ConversationRepository>()
                    val uuid = kotlin.uuid.Uuid.parse(cid)
                    val conv = repo.getConversationById(uuid) ?: error("conversation not found: " + cid)
                    repo.deleteConversation(conv)
                    "conversation deleted"
                }

                "set_settings" -> {
                    val patch = p["patch"]?.jsonObject ?: error("patch object is required")
                    val backup = snapshotSettings(context, settingsStore)
                    val current = JsonInstant.encodeToJsonElement(
                        me.rerere.rikkahub.data.datastore.Settings.serializer(),
                        settingsStore.settingsFlow.value,
                    ).jsonObject
                    val merged = deepMerge(current, patch)
                    val updated = JsonInstant.decodeFromJsonElement(
                        me.rerere.rikkahub.data.datastore.Settings.serializer(), merged,
                    )
                    settingsStore.update { updated }
                    "settings updated (" + patch.keys.size + " top-level keys, backup: " + backup + ")"
                }

                else -> "unknown action: " + action
            }
        }.getOrElse { e -> "error: " + (e.message ?: "failed") }
        listOf(UIMessagePart.Text(result))
    },
)

private suspend fun describe(settingsStore: SettingsStore, context: Context): String {
    val s = settingsStore.settingsFlow.value
    val json = buildJsonObject {
        put("themeId", s.themeId)
        put("permissionMode", s.permissionMode.name)
        put("capabilities", buildJsonObject {
            put("deviceOwner", me.rerere.rikkahub.admin.DeviceOwnerOps.isDeviceOwner(context))
            put("shizukuShell", me.rerere.rikkahub.phoneuse.ShizukuA11y.isBinderAlive())
            put("videoSources", s.videoSources.size)
            put("phoneControlAllowAi", s.phoneControl.allowAi)
            put("highRisk", buildJsonArray {
                HighRiskPermission.entries.forEach { p ->
                    add(buildJsonObject {
                        put("key", p.key)
                        put("granted", isHighRiskGranted(context, p))
                    })
                }
            })
        })
        put("providers", buildJsonArray {
            s.providers.forEach { provider ->
                add(buildJsonObject {
                    put("id", provider.id.toString())
                    put("name", provider.name)
                    put("enabled", provider.enabled)
                    put("builtIn", provider.builtIn)
                    put("modelCount", provider.models.size)
                    // 以前 baseUrl / apiKey 只写不读，模型压根没法确认自己配的对不对
                    val raw = JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), provider).jsonObject
                    put("type", raw["type"] ?: JsonPrimitive(""))
                    put("baseUrl", raw["baseUrl"] ?: JsonPrimitive(""))
                    put("apiKey", raw["apiKey"] ?: JsonPrimitive(""))
                    put("models", buildJsonArray {
                        provider.models.forEach { m ->
                            add(buildJsonObject {
                                put("id", m.id.toString())
                                put("modelId", m.modelId)
                                put("displayName", m.displayName)
                            })
                        }
                    })
                })
            }
        })
        put("assistants", buildJsonArray {
            s.assistants.forEach { a ->
                add(buildJsonObject {
                    put("id", a.id.toString())
                    put("name", a.name)
                    put("chatModelId", a.chatModelId?.toString())
                })
            }
        })
    }
    return json.toString()
}

/**
 * 通用改法：把 ProviderSetting 序列化成 JsonObject，改字段后反序列化写回。
 * 这样任何 provider 子类（openai/google/claude/…）都能改，不用逐个写 copy。
 */
private suspend fun patchProvider(
    settingsStore: SettingsStore,
    providerId: String,
    patch: (MutableMap<String, JsonElement>) -> Unit,
): String {
    var ok = false
    settingsStore.update { s ->
        val idx = s.providers.indexOfFirst { it.id.toString() == providerId }
        if (idx < 0) return@update s
        val encoded = JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), s.providers[idx])
        val map = encoded.jsonObject.toMutableMap()
        patch(map)
        val updated = runCatching {
            JsonInstant.decodeFromJsonElement(ProviderSetting.serializer(), JsonObject(map))
        }.getOrNull() ?: return@update s
        ok = true
        val list = s.providers.toMutableList()
        list[idx] = updated
        s.copy(providers = list)
    }
    return if (ok) "provider updated" else "provider not found or patch rejected: " + providerId
}

/** 把 patch 深合并进 base：对象递归合并，其他类型直接覆盖 */
private fun deepMerge(base: JsonObject, patch: JsonObject): JsonObject {
    val out = base.toMutableMap()
    patch.forEach { (k, v) ->
        val old = out[k]
        out[k] = if (old is JsonObject && v is JsonObject) deepMerge(old, v) else v
    }
    return JsonObject(out)
}

private fun backupDir(context: Context): java.io.File =
    java.io.File(context.filesDir, "settings_backups").apply { mkdirs() }

/** 每次破坏性操作前快照一份 Settings，最多留 20 份 */
private fun snapshotSettings(context: Context, settingsStore: SettingsStore): String = runCatching {
    val dir = backupDir(context)
    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
    val file = java.io.File(dir, "settings-" + stamp + ".json")
    file.writeText(
        JsonInstant.encodeToString(
            me.rerere.rikkahub.data.datastore.Settings.serializer(),
            settingsStore.settingsFlow.value,
        ),
    )
    dir.listFiles()?.sortedBy { it.name }?.dropLast(20)?.forEach { it.delete() }
    file.name
}.getOrDefault("(backup failed)")

private fun listSettingsBackups(context: Context): String {
    val files = backupDir(context).listFiles()?.sortedByDescending { it.name } ?: emptyList()
    if (files.isEmpty()) return "no backups yet"
    return files.joinToString("\n") { it.name + "  " + it.length() + "B" }
}

private suspend fun restoreSettingsBackup(
    context: Context,
    settingsStore: SettingsStore,
    name: String,
): String {
    val file = java.io.File(backupDir(context), name)
    if (!file.exists()) return "backup not found: " + name
    return runCatching {
        val text = file.readText()
        val restored = JsonInstant.decodeFromString(
            me.rerere.rikkahub.data.datastore.Settings.serializer(),
            text,
        )
        settingsStore.update { restored }
        "restored from " + name
    }.getOrElse { "error: " + (it.message ?: "restore failed") }
}

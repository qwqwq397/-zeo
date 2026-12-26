package com.example.iloveyou.viewmodel

import com.example.iloveyou.data.repository.words
import org.json.JSONArray
import org.json.JSONObject

internal enum class ChatTool(val wire: String) {
    Auto("auto"), Recall("recall"), Practice("practice"), Repair("repair")
}

internal data class ChatInput(
    val text: String = "",
    val tool: ChatTool = ChatTool.Auto,
    val momentId: Long? = null
) {
    val searchTooLong get() = tool == ChatTool.Recall && text.trim().let { it.codePointCount(0, it.length) > 128 }

    // A stale explicit choice must never fall through to a different kind of request.
    fun canSend(rid: Long?, available: Set<ChatTool>, conflicts: Set<Long>): Boolean {
        if (text.isBlank() || text.length > 3000 || searchTooLong) return false
        if (tool != ChatTool.Auto && (rid == null || tool !in available)) return false
        return if (tool == ChatTool.Repair) momentId != null && momentId in conflicts else momentId == null
    }

    fun body(rid: Long?, toolsEnabled: Boolean) = JSONObject().put("text", text.trim()).apply {
        if (toolsEnabled) {
            put("tool", tool.wire)
            rid?.let { put("relationship_id", it) }
            momentId?.let { put("moment_id", it) }
        }
    }
}

internal data class AgentDraft(
    val id: String,
    val rid: Long,
    val tool: ChatTool,
    val momentId: Long? = null,
    val text: String = "",
    val title: String = "",
    val steps: List<String> = emptyList()
) {
    fun matches(rowRid: Long): Boolean = rid > 0 && rid == rowRid && id.isNotBlank() && id.length <= 100 &&
        when (tool) {
            ChatTool.Practice -> momentId == null && steps.size == 3
            ChatTool.Repair -> momentId != null && momentId > 0
            else -> false
        }

    fun canSave(current: Long?, conflicts: Set<Long>, happened: Boolean): Boolean {
        if (current == null || !matches(current)) return false
        return when (tool) {
            ChatTool.Practice -> title.trim().length in 1..500 && steps.all { it.trim().length in 1..200 }
            ChatTool.Repair -> happened && momentId in conflicts && text.trim().length in 1..2000
            else -> false
        }
    }

    fun write(): Pair<String, JSONObject> = when (tool) {
        ChatTool.Practice -> "practices/$rid" to JSONObject()
            .put("title", title.trim()).put("steps", JSONArray(steps.map { it.trim() }))
            .put("start", 0).put("target", 3).put("client_id", "agent-$id")
        ChatTool.Repair -> "moments/$momentId/repair" to JSONObject()
            .put("repair", text.trim()).put("relationship_id", rid).put("only_if_unrepaired", true)
        else -> error("This conversation has no editable suggestion")
    }
}

internal fun JSONObject.agentDraft(): AgentDraft? {
    if (optString("role") != "assistant") return null
    val action = optJSONObject("action") ?: return null
    val tool = ChatTool.entries.find { it.wire == action.optString("type") } ?: return null
    if (action.isNull("id")) return null
    return AgentDraft(
        action.optString("id"), action.optLong("relationship_id"), tool,
        if (action.isNull("moment_id")) null else action.optLong("moment_id"),
        action.optString("text"), action.optString("title"), action.words("steps")
    ).takeIf { it.matches(optLong("relationship_id")) }
}

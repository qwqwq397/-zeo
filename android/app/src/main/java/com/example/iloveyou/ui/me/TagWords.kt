package com.example.iloveyou.ui.me

internal const val TAG_LIMIT = 32
internal const val TAG_PIN_LIMIT = 2

internal val tagCategories = linkedMapOf(
    "custom" to "自称", "interest" to "爱好", "trait" to "特点",
    "slang" to "热词", "skill" to "本领"
)

internal val tagTopics = linkedMapOf(
    "photography" to "摄影", "modeling" to "镜头表现", "travel" to "旅行", "outdoor" to "户外",
    "music" to "音乐", "food" to "美食", "coffee" to "咖啡", "fashion" to "穿搭",
    "movie" to "影视", "reading" to "读书", "diary" to "手帐", "sports" to "运动",
    "pets" to "宠物", "gaming" to "游戏", "craft" to "手作"
)

internal fun tagTopicLabel(topic: String) = tagTopics[topic].orEmpty()

internal val tagPerspectives = linkedMapOf(
    "observed" to "我观察到的", "told" to "对方亲口说的", "unsure" to "还不确定"
)

internal data class TagWord(
    val label: String,
    val category: String = "slang",
    val topic: String = "",
    val axis: String = "",
    val side: String = ""
)

/** Only explicit library entries have associations. Never guess by matching user text. */
internal val tagLibrary = linkedMapOf(
    "社交电量" to listOf(
        TagWord("淡人"), TagWord("浓人"), TagWord("松弛感"), TagWord("i人充电中"), TagWord("已读乱回"),
        TagWord("熟人面前话痨"), TagWord("气氛组"), TagWord("人来疯"), TagWord("慢热", "trait"),
        TagWord("独处回血", "trait", axis = "energy", side = "a"),
        TagWord("见面充电", "trait", axis = "energy", side = "b")
    ),
    "周末去哪" to listOf(
        TagWord("公园二十分钟", "interest", "outdoor"), TagWord("特种兵旅游", "interest", "travel"),
        TagWord("扫街", "interest", "photography"), TagWord("咖啡搭子", "interest", "coffee"),
        TagWord("攻略党", "trait", axis = "plan", side = "a"),
        TagWord("说走就走", "trait", axis = "plan", side = "b"),
        TagWord("山系青年", "interest", "outdoor"), TagWord("干饭搭子", "interest", "food"),
        TagWord("运动搭子", "interest", "sports"), TagWord("宅家派")
    ),
    "隐藏技能" to listOf(
        TagWord("出片担当", "skill", "photography"), TagWord("摆姿势高手", "skill", "modeling"),
        TagWord("手帐控", "interest", "diary"), TagWord("手工大神", "skill", "craft"),
        TagWord("表达高手", "skill"), TagWord("穿搭灵感库", "skill", "fashion"),
        TagWord("行动派", "skill", axis = "care", side = "b"), TagWord("倾听高手", "skill"),
        TagWord("细节控", "trait"), TagWord("直球选手", "trait")
    ),
    "我的快乐" to listOf(
        TagWord("单曲循环党", "interest", "music", "music", "a"), TagWord("耳机星人", "interest", "music"),
        TagWord("电影发烧友", "interest", "movie"), TagWord("追剧搭子", "interest", "movie"),
        TagWord("猫派", "interest", "pets"), TagWord("狗派", "interest", "pets"),
        TagWord("游戏搭子", "interest", "gaming"), TagWord("书店常客", "interest", "reading"),
        TagWord("奶茶续命"), TagWord("快乐小狗")
    )
)

internal fun cleanTagLabel(text: String) =
    text.trim().trimStart { it == '#' || it == '＃' || it.isWhitespace() }

internal fun FrameTag.renamed(text: String): FrameTag =
    if (cleanTagLabel(label) == cleanTagLabel(text)) copy(label = text)
    else copy(label = text, topic = "", axis = "", side = "")

/** These changes are previews; the original list stays untouched until explicit confirmation. */
internal data class TagPreview(
    val tags: List<FrameTag>,
    val error: String? = null,
    val replacedPreferences: List<FrameTag> = emptyList()
)

internal fun previewTag(
    tags: List<FrameTag>,
    raw: FrameTag,
    unpinId: String = ""
): TagPreview {
    val tag = raw.copy(label = cleanTagLabel(raw.label), note = raw.note.trim())
    val others = tags.filterNot { it.id == tag.id }
    val full = others.size >= TAG_LIMIT
    val error = when {
        tag.label.isBlank() -> "先写一个词吧"
        tag.label.length > 80 -> "标签最多 80 字"
        tag.note.length > 500 -> "注解最多 500 字"
        others.any { it.label == tag.label } -> "已有这个词，请回到标签页编辑原词"
        full -> "已存满 $TAG_LIMIT 个标签，请先移除一个"
        tag.pinned && others.count { it.pinned && it.id != unpinId } >= TAG_PIN_LIMIT ->
            "人物身边只能放两个词，请选一个替换"
        else -> null
    }
    if (error != null) return TagPreview(tags, error)

    val replaced = others.filter {
        tag.axis.isNotBlank() && tag.axis == it.axis && it.perspective != "unsure" && tag.perspective != "unsure"
    }
    val updated = tags.map {
        if (it.id == tag.id) tag
        else {
            val old = if (it in replaced) it.copy(axis = "", side = "") else it
            if (tag.pinned && it.id == unpinId) old.copy(pinned = false) else old
        }
    }
    return TagPreview(if (tag in updated) updated else updated + tag, replacedPreferences = replaced)
}

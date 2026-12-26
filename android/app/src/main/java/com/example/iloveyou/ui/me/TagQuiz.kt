package com.example.iloveyou.ui.me

internal const val TAG_QUIZ_VERSION = 1

/** A side is attached to the meaning of the choice. Its display order can change. */
internal data class TagAnswer(val side: String, val text: String)

internal data class TagQuestion(
    val scene: String,
    val ask: String,
    val answers: List<TagAnswer>
) {
    fun prompt(person: TagPerson): String {
        val subject = when (person) {
            TagPerson.Self -> "我"
            TagPerson.Other -> "对方"
            TagPerson.Ideal -> "我希望自己"
        }
        return "$scene，$subject$ask？"
    }
}

internal enum class TagPerson(val perspective: String, val accept: String) {
    Self("self", "像我"),
    Other("observed", "像我眼中的你"),
    Ideal("ideal", "想成为这样")
}

internal data class TagQuiz(
    val axis: String,
    val title: String,
    val a: String,
    val b: String,
    val first: TagQuestion,
    val second: TagQuestion,
    val topic: String = ""
) {
    fun label(side: String) = when (side) {
        "a" -> a
        "b" -> b
        else -> null
    }

    fun suggestion(firstAnswer: String, secondAnswer: String): String? =
        if (firstAnswer == secondAnswer) label(firstAnswer) else null

    fun reason(side: String): String {
        val one = first.answers.first { it.side == side }.text
        val two = second.answers.first { it.side == side }.text
        return "选了「$one」，也选了「$two」。"
    }
}

private fun question(scene: String, ask: String, a: String, b: String, reverse: Boolean = false): TagQuestion {
    val choices = listOf(TagAnswer("a", a), TagAnswer("b", b))
    return TagQuestion(scene, ask, if (reverse) choices.reversed() else choices)
}

internal val tagQuizzes = listOf(
    TagQuiz("plan", "出行节奏", "攻略党", "说走就走",
        question("周末去赏梅", "会怎么安排", "提前存好路线", "到了再逛"),
        question("旅途中多出一小时", "会怎么过", "翻翻备选清单", "挑条顺眼的巷子", reverse = true)),
    TagQuiz("energy", "社交电量", "独处回血", "见面充电",
        question("忙完一周", "会怎么放松", "独自散步", "找朋友闲聊"),
        question("演出散场", "会怎么选", "自己静一静", "加入夜宵局", reverse = true)),
    TagQuiz("photo", "相册里藏着什么", "细节捕手", "抓拍担当",
        question("逛夜市", "第一张想拍什么", "热气腾腾的锅", "大家抢着夹菜的瞬间"),
        question("去看花", "想拍什么", "花瓣上的露珠", "朋友看花时的笑脸"), "photography"),
    TagQuiz("share", "分享快乐", "实时播报员", "见面有料",
        question("刷到一个好笑的梗", "会怎么分享", "马上转发", "留到见面再讲"),
        question("路上碰见一只背书包的狗", "会怎么告诉朋友", "当场发语音", "晚饭时当面讲", reverse = true)),
    TagQuiz("care", "想让朋友知道我在意", "暖心嘴替", "行动派",
        question("朋友忙着赶工", "会先做什么", "发一句打气的话", "帮忙带晚饭"),
        question("朋友搬家", "会先做什么", "写张祝福卡", "帮着拆箱")),
    TagQuiz("style", "穿搭灵感", "舒服万岁", "穿搭气氛组",
        question("朋友约拍", "会先选什么", "穿惯的外套", "一件亮眼的配饰"),
        question("旅行只能多带一双鞋", "会选哪一双", "走起来最舒服的", "最搭造型的", reverse = true), "fashion"),
    TagQuiz("music", "播放列表", "单曲循环党", "新歌探险家",
        question("通勤戴上耳机", "会点开什么", "收藏歌单", "新歌单"),
        question("新的一周", "想先听什么", "重播最近最爱的歌", "没听过的歌", reverse = true), "music"),
    TagQuiz("drama", "追剧现场", "一口气追完", "剧情考古队",
        question("一集看完", "会先做什么", "直接点下一集", "先逛评论区"),
        question("剧情突然反转", "会怎么选", "继续追剧情", "找找大家的解读"), "movie"),
    TagQuiz("memory", "留住一天", "票根收藏家", "声音收藏家",
        question("旅行回来", "想留下什么", "车票", "海浪声"),
        question("演出结束", "更想留住什么", "把票根夹进书", "录下一段掌声", reverse = true)),
    TagQuiz("taste", "今天吃什么", "尝鲜选手", "本命菜单党",
        question("新店开在隔壁", "想去哪里吃", "先去尝鲜", "去熟悉的小馆"),
        question("翻到季节菜单", "会怎么点", "试试限时新品", "还点老样子", reverse = true), "food")
)

internal fun tagAxisLabel(axis: String): String = tagQuizzes.find { it.axis == axis }?.title.orEmpty()

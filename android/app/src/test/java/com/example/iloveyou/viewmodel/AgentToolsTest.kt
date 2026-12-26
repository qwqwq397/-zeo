package com.example.iloveyou.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolsTest {
    private val tools = setOf(ChatTool.Practice, ChatTool.Recall, ChatTool.Repair)
    private val conflicts = setOf(12L)

    @Test fun plainMessagesStillWorkWithoutARelationshipOrTools() {
        assertTrue(ChatInput("今天过得不错").canSend(null, emptySet(), emptySet()))
        assertFalse(ChatInput("  ").canSend(null, emptySet(), emptySet()))
        assertFalse(ChatInput("我".repeat(3001)).canSend(null, emptySet(), emptySet()))
    }

    @Test fun recallNeedsAnExplicitToolAndRelationship() {
        val search = ChatInput("海边", ChatTool.Recall)
        assertFalse(search.canSend(4L, emptySet(), conflicts))
        assertFalse(search.canSend(null, tools, conflicts))
        assertFalse(search.copy(momentId = 12L).canSend(4L, tools, conflicts))
        assertFalse(search.copy(text = "梅".repeat(129)).canSend(4L, tools, emptySet()))
        assertTrue(search.copy(text = "🌸".repeat(128)).canSend(4L, tools, emptySet()))
        assertTrue(search.canSend(4L, tools, emptySet()))
    }

    @Test fun repairRequiresTheChosenUnresolvedMoment() {
        val input = ChatInput("想好好谈一次", ChatTool.Repair)
        assertFalse(input.canSend(4L, tools, conflicts))
        assertFalse(input.copy(momentId = 11L).canSend(4L, tools, conflicts))
        assertTrue(input.copy(momentId = 12L).canSend(4L, tools, conflicts))
    }

    @Test fun staleOrUnconfirmedRepairCannotBeSaved() {
        val repair = AgentDraft("a", 4, ChatTool.Repair, 12, "我们坐下来聊了聊")
        assertFalse(repair.matches(7))
        assertFalse(repair.canSave(7, conflicts, true))
        assertFalse(repair.canSave(4, emptySet(), true))
        assertFalse(repair.canSave(4, conflicts, false))
        assertFalse(repair.copy(text = "  ").canSave(4, conflicts, true))
        assertTrue(repair.canSave(4, conflicts, true))
    }

    @Test fun practicesNeedThreeStepsAndTheOriginalRelationship() {
        val plan = AgentDraft("b", 2, ChatTool.Practice, title = "表达感受",
            steps = listOf("停一下", "说感受", "提请求"))
        assertTrue(plan.canSave(2, emptySet(), false))
        assertFalse(plan.canSave(null, emptySet(), false))
        assertFalse(plan.canSave(4, emptySet(), false))
        assertFalse(plan.copy(id = "").matches(2))
        assertFalse(plan.copy(steps = plan.steps.take(2)).matches(2))
        assertFalse(plan.copy(steps = listOf("", "二", "三")).canSave(2, emptySet(), false))
        assertFalse(plan.copy(title = " ").canSave(2, emptySet(), false))
    }
}

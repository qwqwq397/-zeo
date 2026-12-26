package com.example.iloveyou.ui.agent

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private const val heading = "梅间共养邀请码："
private const val directions = "打开梅间，选好要共养的人。在「两人共养」点「输入邀请码」。请勿转发。"

internal fun shareInvitation(code: String) = "$heading$code\n$directions"

// Accept the app's own share text or a single code. Never pick eight digits out of unrelated text.
internal fun invitationDigits(raw: String, partial: Boolean = false): String? {
    if (raw.length > 256) return null
    val input = raw.trim().removePrefix(heading).removeSuffix(directions).trim()
    val digits = buildString {
        for (c in input) when (c) {
            in '0'..'9' -> append(c)
            in '０'..'９' -> append(c - '０')
            ' ', '-', '　', '\u00a0' -> Unit
            else -> return null
        }
    }
    // Keep a ninth digit visible for correction. Only a complete eight-digit code can be used.
    return digits.takeIf { it.length == 8 || (partial && it.length <= 9) }
}

internal fun inviteSeconds(iso: String, now: Long): Int {
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    parser.timeZone = TimeZone.getTimeZone("UTC")
    parser.isLenient = false
    val end = runCatching { parser.parse(iso)?.time }.getOrNull() ?: return 0
    return ((end - now + 999L) / 1000L).coerceIn(0L, 900L).toInt()
}

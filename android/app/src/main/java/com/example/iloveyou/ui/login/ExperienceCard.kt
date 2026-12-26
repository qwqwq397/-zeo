package com.example.iloveyou.ui.login

import java.io.InputStream
import java.nio.ByteBuffer

// Cards stay outside the APK. Only one explicitly selected card may fill the login form.
internal class ExperienceCard private constructor(val username: String, val password: String) {
    companion object {
        private const val limit = 4096
        private val title = Regex("""梅间\s*/\s*[^/]{1,24}的花园""")
        private val userLine = Regex("""用户名[\s：:]+(mj[0-9]{5})""")
        private val secretLine = Regex("""密码[\s：:]+([a-z0-9]{8,32})""")

        fun parse(text: CharSequence?): ExperienceCard? {
            if (text == null || text.length !in 1..limit) return null
            val lines = text.toString().removePrefix("\uFEFF").lines().map(String::trim).filter(String::isNotEmpty)
            if (lines.firstOrNull()?.matches(title) != true || lines.count { it.matches(title) } != 1) return null
            fun field(label: String, pattern: Regex): String? {
                val line = lines.singleOrNull { it.startsWith(label) } ?: return null
                return pattern.matchEntire(line)?.groupValues?.get(1)
            }
            return ExperienceCard(field("用户名", userLine) ?: return null, field("密码", secretLine) ?: return null)
        }

        fun read(input: InputStream): ExperienceCard? {
            // Do not rely on a document provider reporting a size.
            val bytes = ByteArray(limit + 1)
            var used = 0
            while (used <= limit) {
                val n = input.read(bytes, used, bytes.size - used)
                if (n < 0) break
                if (n == 0) return null
                used += n
            }
            if (used > limit) return null
            return try {
                parse(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, used)))
            } catch (_: java.nio.charset.CharacterCodingException) {
                null
            }
        }
    }
}

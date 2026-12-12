package com.droidrig.core.agent

class SecretRedactor {

    private val patterns = listOf(
        Regex("""sk-ant-[A-Za-z0-9_\-]{16,}"""),
        Regex("""sk-(proj-)?[A-Za-z0-9_\-]{20,}"""),
        Regex("""AIza[0-9A-Za-z_\-]{25,}"""),
        Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-]{20,}"""),
        Regex("""(?i)(x-api-key\s*[:=]\s*)\S+"""),
        Regex("""(?i)(api[_-]?key\s*[:=]\s*["']?)[A-Za-z0-9._\-]{12,}"""),
    )

    fun redact(text: String, knownSecrets: Collection<String> = emptyList()): String {
        if (text.isEmpty()) return text
        var result = text
        for (secret in knownSecrets) {
            if (secret.length >= 8) {
                result = result.replace(secret, "[REDACTED]")
            }
        }
        for (pattern in patterns) {
            result = pattern.replace(result) { match ->
                if (match.groupValues.size > 1 && match.groupValues[1].isNotEmpty()) {
                    "${match.groupValues[1]}[REDACTED]"
                } else {
                    "[REDACTED]"
                }
            }
        }
        return result
    }
}

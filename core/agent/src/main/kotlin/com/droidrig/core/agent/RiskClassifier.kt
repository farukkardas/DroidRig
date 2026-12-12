package com.droidrig.core.agent

import com.droidrig.core.model.takeSafe
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier

class RiskClassifier {

    private data class PatternRule(
        val regex: Regex,
        val reason: String,
    )

    private val tier2Rules = listOf(
        PatternRule(Regex("""/dev/block/"""), "Direct block device access (/dev/block)"),
        PatternRule(Regex("""\bdd\b"""), "Raw disk/partition write utility (dd)"),
        PatternRule(Regex("""\b(mkfs|mke2fs|wipefs|fdisk|parted|gdisk|sfdisk|blkdiscard)\b"""), "Disk partitioning or formatting command"),
        PatternRule(Regex("""\b(flash_image|fastboot|bmlwrite|update_engine_client)\b"""), "Partition or firmware flashing command"),
        PatternRule(Regex("""\brm\b.*\s+-[a-zA-Z]*[rR][a-zA-Z]*[fF]|\brm\b.*\s+-[a-zA-Z]*[fF][a-zA-Z]*[rR]|\brm\b.*--recursive"""), "Recursive forced deletion (rm -rf)"),
        PatternRule(Regex("""\brm\b.*\s+/(system|vendor|product|data|boot|apex|odm|efs|persist|metadata|sbin|\*)\b"""), "Deletion targeting a critical system path"),
        PatternRule(Regex("""\bmount\b.*remount.*rw|\bmount\b.*\brw\b.*/(system|vendor|product|odm|/)"""), "Remounting system partition read-write"),
        PatternRule(Regex("""\breboot\b.*\b(bootloader|recovery|fastboot|edl|download)\b"""), "Rebooting into bootloader or recovery mode"),
        PatternRule(Regex("""\b(poweroff|halt|shutdown)\b|\breboot\b"""), "Rebooting or shutting down the device"),
        PatternRule(Regex("""\b(?:pm|cmd\s+package|adb)\s+install(?:-\w+)?\b"""), "Package installation requires explicit approval"),
        PatternRule(Regex("""\bpm\s+uninstall\b"""), "Uninstalling a package (pm uninstall)"),
        PatternRule(Regex("""\biptables\b.*\s(-F|--flush|-X|--delete-chain)\b|\bnft\s+flush\b"""), "Flushing firewall rules"),
        PatternRule(Regex("""\b(base64|xxd|openssl)\b.*\|\s*(sh|bash|ash|zsh|su)\b"""), "Piping encoded payload directly into a shell"),
        PatternRule(Regex("""\b(curl|wget)\b.*\|\s*(sh|bash|ash|zsh|su)\b"""), "Piping remote script directly into a shell"),
        PatternRule(Regex("""\beval\b"""), "Dynamic shell evaluation (eval)"),
        PatternRule(Regex("""\bchmod\b.*\s+777\s+/|\bchown\b.*-R\s+.*/(system|data|vendor)"""), "System-wide permission or ownership change"),
        PatternRule(Regex("""\bmagisk\b.*--(remove-modules|uninstall|sqlite)|\bksud\b.*uninstall"""), "Critical root framework modification"),
        PatternRule(Regex(""">\s*/dev/(block|sda|mmcblk|nvme|dm-)"""), "Redirecting output to a raw block device"),
    )

    private val readOnlyCommands = setOf(
        "ls", "ll", "la", "cat", "head", "tail", "less", "more", "grep", "egrep", "fgrep", "rg",
        "find", "stat", "file", "wc", "sort", "uniq", "cut", "tr", "awk", "sed", "jq",
        "ps", "top", "pgrep", "pidof", "uptime", "uname", "id", "whoami", "pwd", "env", "printenv",
        "df", "du", "free", "lscpu", "lsblk", "lsusb", "lspci", "mount", "blkid",
        "getprop", "dumpsys", "logcat", "dmesg", "getenforce", "which", "whereis", "type", "readlink",
        "realpath", "basename", "dirname", "date", "cal", "echo", "printf", "true", "false", "test", "[",
        "ip", "ifconfig", "ss", "netstat", "ping", "nslookup", "dig", "traceroute", "arp", "route",
        "md5sum", "sha1sum", "sha256sum", "cksum", "strings", "hexdump", "od",
    )

    private val readOnlySubcommands = mapOf(
        "pm" to setOf("list", "path", "dump", "get-max-users", "get-install-location", "features"),
        "am" to setOf("get-current-user", "get-config", "stack", "display-size", "display-density"),
        "settings" to setOf("get", "list"),
        "cmd" to setOf("package", "activity", "battery", "connectivity", "wifi", "notification", "power"),
        "service" to setOf("list", "check"),
        "iptables" to setOf("-L", "--list", "-S", "--list-rules"),
        "ip6tables" to setOf("-L", "--list", "-S", "--list-rules"),
        "git" to setOf("status", "log", "diff", "branch", "show", "rev-parse"),
    )

    private val mutatingFlagsByCommand = mapOf(
        "sed" to listOf("-i", "--in-place"),
        "logcat" to listOf("-c", "--clear"),
        "find" to listOf("-delete", "-exec", "-execdir"),
        "ip" to listOf("add", "del", "delete", "set", "flush", "replace", "change"),
        "mount" to listOf("-o", "-t", "-r", "-w", "remount"),
        "cmd" to listOf("set", "put", "delete", "kill", "force-stop", "install", "uninstall", "disable", "enable"),
    )

    private val shellWrappers = setOf("su", "sh", "bash", "ash", "zsh", "busybox", "toybox", "env", "nohup", "timeout", "nice", "xargs")

    fun classifyCommand(command: String): RiskAssessment {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return RiskAssessment(RiskTier.TIER_0_READ_ONLY, listOf("Empty command"), "")
        }

        val reasons = mutableListOf<String>()
        var highestTier = RiskTier.TIER_0_READ_ONLY

        fun escalate(tier: RiskTier, reason: String) {
            if (tier.level > highestTier.level) {
                highestTier = tier
            }
            if (reason !in reasons) reasons.add(reason)
        }

        // 1. Check full raw command against Tier 2 destructive rules (catches pipelines like curl | sh)
        for (rule in tier2Rules) {
            if (rule.regex.containsMatchIn(trimmed)) {
                escalate(RiskTier.TIER_2_DESTRUCTIVE, rule.reason)
            }
        }

        // 2. Check embedded subshells $(...) and `...` recursively
        val subshells = extractSubshells(trimmed)
        for (sub in subshells) {
            val subAssessment = classifyCommand(sub)
            if (subAssessment.tier.level >= RiskTier.TIER_1_MUTATING.level) {
                escalate(subAssessment.tier, "Subshell command: ${subAssessment.reasons.firstOrNull() ?: sub}")
            }
        }

        // 3. Split chained commands (&&, ||, ;, |, newlines) outside quotes
        val segments = splitCommandSegments(trimmed)
        for (segment in segments) {
            classifySegment(segment, ::escalate)
        }

        if (reasons.isEmpty()) {
            reasons.add("Read-only command")
        }

        return RiskAssessment(
            tier = highestTier,
            reasons = reasons,
            normalizedSummary = trimmed.replace(Regex("\\s+"), " ").takeSafe(240),
        )
    }

    fun classifyFileOperation(operation: String, path: String): RiskAssessment {
        val normalizedPath = path.trim()
        val op = operation.lowercase()
        if (op == "read" || op == "list" || op == "exists") {
            return RiskAssessment(
                tier = RiskTier.TIER_0_READ_ONLY,
                reasons = listOf("Read-only file operation ($op)"),
                normalizedSummary = "$op $normalizedPath",
            )
        }

        val criticalPrefixes = listOf(
            "/dev/block", "/system", "/vendor", "/product", "/odm", "/apex",
            "/boot", "/efs", "/persist", "/data/system", "/data/adb/magisk",
        )
        if (criticalPrefixes.any { normalizedPath.startsWith(it) }) {
            return RiskAssessment(
                tier = RiskTier.TIER_2_DESTRUCTIVE,
                reasons = listOf("Writing to critical system path: $normalizedPath"),
                normalizedSummary = "$op $normalizedPath",
            )
        }

        return RiskAssessment(
            tier = RiskTier.TIER_1_MUTATING,
            reasons = listOf("File write/modify operation ($op)"),
            normalizedSummary = "$op $normalizedPath",
        )
    }

    private fun classifySegment(
        segment: String,
        escalate: (RiskTier, String) -> Unit,
    ) {
        val s = segment.trim()
        if (s.isEmpty() || s.startsWith("#")) return

        // Output redirections (> or >>) outside quotes mean writing to files
        if (hasFileWriteRedirection(s)) {
            escalate(RiskTier.TIER_1_MUTATING, "File output redirection (> / >>)")
        }

        val tokens = tokenizeShell(s)
        if (tokens.isEmpty()) return

        // Skip leading VAR=value env assignments
        var idx = 0
        while (idx < tokens.size && isEnvAssignment(tokens[idx])) {
            idx++
        }
        if (idx >= tokens.size) return

        val rawBin = tokens[idx]
        val bin = rawBin.substringAfterLast('/')
        val args = tokens.drop(idx + 1)

        // Unwrap su -c "...", sh -c "...", busybox <cmd>, timeout 5 <cmd>, etc.
        if (bin in shellWrappers) {
            val unwrapped = unwrapShellWrapper(bin, args)
            if (unwrapped != null) {
                val inner = classifyCommand(unwrapped)
                if (inner.tier.level > RiskTier.TIER_0_READ_ONLY.level) {
                    escalate(inner.tier, "Wrapped command in $bin: ${inner.reasons.firstOrNull() ?: unwrapped}")
                }
                return
            }
            escalate(RiskTier.TIER_1_MUTATING, "Shell wrapper command ($bin)")
            return
        }

        // Check command with subcommands (pm, am, settings, iptables, git, cmd...)
        val safeSubcommands = readOnlySubcommands[bin]
        if (safeSubcommands != null) {
            val sub = args.firstOrNull { !it.startsWith("-") } ?: args.firstOrNull()
            val mutatingFlags = mutatingFlagsByCommand[bin].orEmpty()
            val hasMutatingArg = args.any { arg -> mutatingFlags.any { arg == it } }
            if (sub != null && sub in safeSubcommands && !hasMutatingArg) {
                return
            }
            escalate(RiskTier.TIER_1_MUTATING, "Mutating subcommand ($bin ${sub ?: ""})".trim())
            return
        }

        if (bin in readOnlyCommands) {
            val mutatingFlags = mutatingFlagsByCommand[bin].orEmpty()
            val hitFlag = args.firstOrNull { arg ->
                mutatingFlags.any { flag -> arg == flag || (flag.startsWith("-") && flag.length == 2 && arg.startsWith(flag)) }
            }
            if (hitFlag != null) {
                escalate(RiskTier.TIER_1_MUTATING, "Mutating flag for $bin ($hitFlag)")
            }
            return
        }

        // Unknown or write/control commands default to TIER_1_MUTATING
        escalate(RiskTier.TIER_1_MUTATING, "Mutating or unrecognized command ($bin)")
    }

    private fun unwrapShellWrapper(bin: String, args: List<String>): String? {
        if (bin in setOf("busybox", "toybox", "nohup", "nice")) {
            val rest = args.dropWhile { it.startsWith("-") }
            return rest.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
        if (bin == "timeout") {
            val rest = args.dropWhile { it.startsWith("-") }.drop(1)
            return rest.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
        if (bin == "env") {
            val rest = args.dropWhile { it.startsWith("-") || isEnvAssignment(it) }
            return rest.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
        if (bin == "xargs") {
            val rest = args.dropWhile { it.startsWith("-") }
            return rest.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
        // su -c "cmd", sh -c "cmd", bash -lc "cmd"
        val cIndex = args.indexOfFirst { it == "-c" || it == "-lc" || it == "-ic" }
        if (cIndex >= 0 && cIndex + 1 < args.size) {
            return args.drop(cIndex + 1).joinToString(" ")
        }
        return null
    }

    private fun isEnvAssignment(token: String): Boolean =
        Regex("^[A-Za-z_][A-Za-z0-9_]*=.*$").matches(token)

    private fun hasFileWriteRedirection(segment: String): Boolean {
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < segment.length) {
            val ch = segment[i]
            when {
                ch == '\\' && !inSingle -> i++
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '>' && !inSingle && !inDouble -> {
                    // Allow harmless fd redirection like 2>&1 or >/dev/null
                    val after = segment.substring(i + 1).trimStart()
                    if (!after.startsWith("&") && !after.startsWith("/dev/null")) {
                        return true
                    }
                }
            }
            i++
        }
        return false
    }

    private fun splitCommandSegments(command: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < command.length) {
            val ch = command[i]
            val next = command.getOrNull(i + 1)
            when {
                ch == '\\' && !inSingle -> {
                    current.append(ch)
                    if (next != null) {
                        current.append(next)
                        i++
                    }
                }
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    current.append(ch)
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    current.append(ch)
                }
                !inSingle && !inDouble && (ch == ';' || ch == '\n') -> {
                    result.add(current.toString())
                    current.clear()
                }
                !inSingle && !inDouble && ch == '&' && next == '&' -> {
                    result.add(current.toString())
                    current.clear()
                    i++
                }
                !inSingle && !inDouble && ch == '|' -> {
                    result.add(current.toString())
                    current.clear()
                    if (next == '|') i++
                }
                else -> current.append(ch)
            }
            i++
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }

    private fun extractSubshells(command: String): List<String> {
        val subs = mutableListOf<String>()
        var inSingle = false
        var i = 0
        while (i < command.length) {
            val ch = command[i]
            if (ch == '\'' && (i == 0 || command[i - 1] != '\\')) {
                inSingle = !inSingle
            } else if (!inSingle && ch == '$' && command.getOrNull(i + 1) == '(') {
                var depth = 1
                var j = i + 2
                while (j < command.length && depth > 0) {
                    if (command[j] == '(') depth++
                    else if (command[j] == ')') depth--
                    j++
                }
                if (depth == 0) {
                    subs.add(command.substring(i + 2, j - 1))
                    i = j - 1
                }
            } else if (!inSingle && ch == '`') {
                val end = command.indexOf('`', i + 1)
                if (end > i + 1) {
                    subs.add(command.substring(i + 1, end))
                    i = end
                }
            }
            i++
        }
        return subs
    }

    private fun tokenizeShell(segment: String): List<String> {
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < segment.length) {
            val ch = segment[i]
            when {
                ch == '\\' && !inSingle && i + 1 < segment.length -> {
                    cur.append(segment[++i])
                }
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.clear()
                    }
                }
                else -> cur.append(ch)
            }
            i++
        }
        if (cur.isNotEmpty()) tokens.add(cur.toString())
        return tokens
    }
}

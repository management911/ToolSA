package com.example.data

enum class ScriptValidationSeverity {
    VALID,
    WARNING,
    SYNTAX_ERROR,
    BLOCKED_DANGEROUS
}

data class ScriptCommandStep(
    val id: String,
    val command: String,
    val label: String = "",
    val isEnabled: Boolean = true
)

data class ScriptValidationIssue(
    val stepId: String,
    val lineNumber: Int,
    val severity: ScriptValidationSeverity,
    val message: String
)

data class ScriptValidationResult(
    val isExecutable: Boolean,
    val hasWarnings: Boolean,
    val overallSeverity: ScriptValidationSeverity,
    val issues: List<ScriptValidationIssue>,
    val generatedScript: String,
    val summary: String
)

/**
 * Validates shell script syntax and blocks destructive or dangerous operations
 * targeting the root directory ('/'), top-level system directories, or raw block devices.
 */
object ShellScriptValidator {

    private val PROTECTED_ROOT_TARGETS = setOf(
        "/",
        "/*",
        "/.",
        "/..",
        "/system",
        "/system/*",
        "/vendor",
        "/vendor/*",
        "/data",
        "/data/*",
        "/boot",
        "/etc",
        "/bin",
        "/sbin",
        "/usr",
        "/lib",
        "/lib64",
        "/dev",
        "/proc",
        "/sys"
    )

    private val RM_COMMAND_REGEX = Regex("""(^|[;|&])\s*(?:busybox\s+|toybox\s+)?rm\b([^;|&]*)""")
    private val CHMOD_CHOWN_REGEX = Regex("""(^|[;|&])\s*(?:busybox\s+|toybox\s+)?(chmod|chown|chgrp)\b([^;|&]*)""")
    private val MKFS_REGEX = Regex("""(^|[;|&])\s*(mkfs(?:\.[a-z0-9_]+)?|mke2fs|fdisk|parted|wipefs)\b""", RegexOption.IGNORE_CASE)
    private val DD_BLOCK_REGEX = Regex("""(^|[;|&])\s*dd\b[^;|&]*\bof\s*=\s*/dev/""", RegexOption.IGNORE_CASE)
    private val REDIRECT_DEVICE_REGEX = Regex(""">\s*/dev/(block|sd[a-z]|mmcblk|nvme|loop)""")
    private val FIND_DELETE_ROOT_REGEX = Regex("""\bfind\s+/(?:\s|$)[^;|&]*(-delete|-exec\s+rm\b)""")
    private val FORK_BOMB_REGEX = Regex(""":\s*\(\s*\)\s*\{.*:\s*\|\s*:.*\}""")
    private val SYSRQ_REGEX = Regex("""/proc/sysrq-trigger""")
    private val PIPE_REMOTE_EXEC_REGEX = Regex("""\b(curl|wget)\b[^|]*\|\s*(sh|bash|ash)\b""")

    fun validateSequence(steps: List<ScriptCommandStep>): ScriptValidationResult {
        val enabledSteps = steps.filter { it.isEnabled }
        val issues = mutableListOf<ScriptValidationIssue>()

        if (enabledSteps.isEmpty()) {
            return ScriptValidationResult(
                isExecutable = false,
                hasWarnings = false,
                overallSeverity = ScriptValidationSeverity.SYNTAX_ERROR,
                issues = listOf(
                    ScriptValidationIssue(
                        stepId = "empty",
                        lineNumber = 0,
                        severity = ScriptValidationSeverity.SYNTAX_ERROR,
                        message = "Add or enable at least one shell command block."
                    )
                ),
                generatedScript = "#!/system/bin/sh\nset -e\n",
                summary = "Script is empty."
            )
        }

        enabledSteps.forEachIndexed { index, step ->
            val lineNum = index + 1
            val cmd = step.command.trim()
            if (cmd.isEmpty()) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = step.id,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.SYNTAX_ERROR,
                        message = "Line $lineNum: Command cannot be blank."
                    )
                )
            } else {
                validateSyntax(step.id, lineNum, cmd, issues)
                validateSafety(step.id, lineNum, cmd, issues)
            }
        }

        val hasBlocked = issues.any { it.severity == ScriptValidationSeverity.BLOCKED_DANGEROUS }
        val hasSyntaxError = issues.any { it.severity == ScriptValidationSeverity.SYNTAX_ERROR }
        val hasWarnings = issues.any { it.severity == ScriptValidationSeverity.WARNING }

        val overall = when {
            hasBlocked -> ScriptValidationSeverity.BLOCKED_DANGEROUS
            hasSyntaxError -> ScriptValidationSeverity.SYNTAX_ERROR
            hasWarnings -> ScriptValidationSeverity.WARNING
            else -> ScriptValidationSeverity.VALID
        }

        val scriptText = buildString {
            appendLine("#!/system/bin/sh")
            appendLine("set -e")
            enabledSteps.forEach { appendLine(it.command.trim()) }
        }

        val summary = when (overall) {
            ScriptValidationSeverity.BLOCKED_DANGEROUS ->
                "Blocked: Dangerous operation targeting root '/' or system partition detected."
            ScriptValidationSeverity.SYNTAX_ERROR ->
                "Syntax error detected in script sequence."
            ScriptValidationSeverity.WARNING ->
                "Valid syntax with ${issues.size} warning(s). Review before running."
            ScriptValidationSeverity.VALID ->
                "Syntax & root-safety validation passed (${enabledSteps.size} command(s))."
        }

        return ScriptValidationResult(
            isExecutable = !hasBlocked && !hasSyntaxError,
            hasWarnings = hasWarnings,
            overallSeverity = overall,
            issues = issues,
            generatedScript = scriptText,
            summary = summary
        )
    }

    private fun validateSyntax(
        stepId: String,
        lineNum: Int,
        cmd: String,
        issues: MutableList<ScriptValidationIssue>
    ) {
        var inSingle = false
        var inDouble = false
        var escaped = false
        var parenBalance = 0
        var backtickCount = 0

        for (i in cmd.indices) {
            val ch = cmd[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && !inSingle) {
                escaped = true
                continue
            }
            when (ch) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '`' -> if (!inSingle) backtickCount++
                '(' -> if (!inSingle && !inDouble) parenBalance++
                ')' -> if (!inSingle && !inDouble) parenBalance--
            }
        }

        if (escaped) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.SYNTAX_ERROR,
                    message = "Line $lineNum: Trailing escape backslash '\\'."
                )
            )
        }
        if (inSingle || inDouble) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.SYNTAX_ERROR,
                    message = "Line $lineNum: Unclosed quote literal."
                )
            )
        }
        if (backtickCount % 2 != 0) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.SYNTAX_ERROR,
                    message = "Line $lineNum: Unclosed backtick command substitution."
                )
            )
        }
        if (parenBalance != 0) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.SYNTAX_ERROR,
                    message = "Line $lineNum: Unbalanced parentheses '(' / ')'."
                )
            )
        }
        if (cmd.endsWith("|") || cmd.endsWith("&&") || cmd.endsWith("||")) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.SYNTAX_ERROR,
                    message = "Line $lineNum: Incomplete pipe or logical operator at end of command."
                )
            )
        }
    }

    private fun validateSafety(
        stepId: String,
        lineNum: Int,
        cmd: String,
        issues: MutableList<ScriptValidationIssue>
    ) {
        // 1. Check rm targeting root directory or top-level system roots
        RM_COMMAND_REGEX.findAll(cmd).forEach { match ->
            val argsText = match.groupValues[2]
            val tokens = argsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val hasNoPreserveRoot = tokens.any { it == "--no-preserve-root" }
            val hasRecursive = tokens.any { token ->
                token.startsWith("-") && !token.startsWith("--") && (token.contains('r') || token.contains('R')) ||
                    token == "--recursive"
            }
            val targets = tokens.filterNot { it.startsWith("-") }
                .map { it.trim('"', '\'') }
                .map { if (it == "/") "/" else it.trimEnd('/') }

            val hitsRoot = targets.any { target ->
                target in PROTECTED_ROOT_TARGETS || target == "/*" || target == "/." || target == "/.."
            }

            if (hasNoPreserveRoot || (hitsRoot && (hasRecursive || targets.any { it == "/" || it == "/*" }))) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = stepId,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                        message = "Line $lineNum: Blocked destructive 'rm' operation targeting root or system directory."
                    )
                )
            } else if (hitsRoot) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = stepId,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                        message = "Line $lineNum: Blocked file removal on protected root/system path."
                    )
                )
            }
        }

        // 2. Check recursive chmod/chown/chgrp on root or top-level OS directories
        CHMOD_CHOWN_REGEX.findAll(cmd).forEach { match ->
            val tool = match.groupValues[2]
            val argsText = match.groupValues[3]
            val tokens = argsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val hasRecursive = tokens.any { token ->
                (token.startsWith("-") && !token.startsWith("--") && token.contains('R')) ||
                    token == "--recursive"
            }
            val targets = tokens.filterNot { it.startsWith("-") }
                .map { it.trim('"', '\'') }
                .map { if (it == "/") "/" else it.trimEnd('/') }

            if (hasRecursive && targets.any { it in PROTECTED_ROOT_TARGETS }) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = stepId,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                        message = "Line $lineNum: Blocked recursive '$tool -R' on root or top-level system directory."
                    )
                )
            }
        }

        // 3. Filesystem formatting, raw device writes, find / -delete, fork bomb, sysrq, remote pipe-to-sh
        if (MKFS_REGEX.containsMatchIn(cmd)) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                    message = "Line $lineNum: Blocked filesystem formatting / partitioning command."
                )
            )
        }
        if (DD_BLOCK_REGEX.containsMatchIn(cmd) || REDIRECT_DEVICE_REGEX.containsMatchIn(cmd)) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                    message = "Line $lineNum: Blocked raw block device write (/dev/...)."
                )
            )
        }
        if (FIND_DELETE_ROOT_REGEX.containsMatchIn(cmd)) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                    message = "Line $lineNum: Blocked recursive 'find /' deletion."
                )
            )
        }
        if (FORK_BOMB_REGEX.containsMatchIn(cmd) || SYSRQ_REGEX.containsMatchIn(cmd)) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                    message = "Line $lineNum: Blocked system stability / fork-bomb hazard."
                )
            )
        }
        if (PIPE_REMOTE_EXEC_REGEX.containsMatchIn(cmd)) {
            issues.add(
                ScriptValidationIssue(
                    stepId = stepId,
                    lineNumber = lineNum,
                    severity = ScriptValidationSeverity.BLOCKED_DANGEROUS,
                    message = "Line $lineNum: Blocked remote pipe-to-shell execution."
                )
            )
        }

        // 4. Non-fatal warnings
        val hasDangerous = issues.any { it.stepId == stepId && it.severity == ScriptValidationSeverity.BLOCKED_DANGEROUS }
        if (!hasDangerous) {
            if (Regex("""(^|[;|&])\s*(su|sudo)\b""").containsMatchIn(cmd)) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = stepId,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.WARNING,
                        message = "Line $lineNum: Script contains privilege elevation command; runner executes unprivileged 'sh'."
                    )
                )
            } else if (Regex("""\breboot\b|\bshutdown\b""").containsMatchIn(cmd)) {
                issues.add(
                    ScriptValidationIssue(
                        stepId = stepId,
                        lineNumber = lineNum,
                        severity = ScriptValidationSeverity.WARNING,
                        message = "Line $lineNum: Power/reboot command present."
                    )
                )
            }
        }
    }
}

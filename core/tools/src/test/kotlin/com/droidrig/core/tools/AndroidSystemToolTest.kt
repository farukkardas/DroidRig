package com.droidrig.core.tools

import com.droidrig.core.model.RootProviderKind
import com.droidrig.core.model.RootStatus
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.ShellResult
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidSystemToolTest {

    private val dummyExecutor = object : ShellExecutor {
        override suspend fun checkRootStatus(forceRefresh: Boolean) =
            RootStatus(true, RootProviderKind.MAGISK, uid = 0)
        override suspend fun execute(request: ShellCommandRequest) =
            ShellResult(0, "", "", 1L)
        override suspend fun killActiveCommand() = Unit
    }

    private val tool = AndroidSystemTool(dummyExecutor)

    @Test
    fun `rejects shell injection in package identifiers`() {
        val malicious = buildJsonObject {
            put("action", "pm_disable")
            put("target", "com.foo; rm -rf /")
        }
        assertNull(tool.buildShellCommand(malicious))
    }

    @Test
    fun `safely quotes grep filter targets`() {
        val req = buildJsonObject {
            put("action", "logcat")
            put("target", "foo'bar")
            put("lines", 50)
        }
        assertEquals("logcat -d -t 50 | grep -i 'foo'\"'\"'bar'", tool.buildShellCommand(req))
    }

    @Test
    fun `validates settings namespace`() {
        val invalid = buildJsonObject {
            put("action", "settings_put")
            put("target", "invalid/foo")
            put("value", "1")
        }
        assertNull(tool.buildShellCommand(invalid))

        val valid = buildJsonObject {
            put("action", "settings_get")
            put("target", "global/adb_enabled")
        }
        assertEquals("settings get global 'adb_enabled'", tool.buildShellCommand(valid))
    }
}

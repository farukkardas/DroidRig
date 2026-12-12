package com.droidrig.app.device

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import com.droidrig.core.model.UnprivilegedTool
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DeviceStatusTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
) : UnprivilegedTool {
    override val definition = ToolDefinition(
        "device_status",
        "Read Android version, CPU architectures, memory, storage, uptime and battery level without root.",
        buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {})
        },
    )

    override fun inspectCommandSummary(argumentsJson: String) = "Read device status"
    override fun assessBaseRisk(argumentsJson: String) = RiskAssessment(
        RiskTier.TIER_0_READ_ONLY, listOf("Android system information"), inspectCommandSummary(argumentsJson),
    )

    override suspend fun execute(argumentsJson: String) = withContext(dispatchers.io) {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val disk = StatFs(context.filesDir.path)
        val battery = context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        ToolExecutionOutput(buildJsonObject {
            put("android", Build.VERSION.RELEASE)
            put("api", Build.VERSION.SDK_INT)
            put("abis", Build.SUPPORTED_ABIS.joinToString())
            put("availableRamMiB", memory.availMem / 1048576)
            put("totalRamMiB", memory.totalMem / 1048576)
            put("availableStorageMiB", disk.availableBytes / 1048576)
            put("uptimeSeconds", SystemClock.elapsedRealtime() / 1000)
            if (battery in 0..100) put("batteryPercent", battery)
        }.toString())
    }
}

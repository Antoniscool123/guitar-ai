package com.aiguitarcoach.ai

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

data class DeviceInfo(
    val totalRamGb: Double,
    val availableRamGb: Double,
    val freeStorageGb: Double
)

/**
 * Enhedsoplysninger til UI/debug-linje. (Den tidligere .gguf-håndtering blev
 * fjernet, da AI-motoren nu er cloud-baseret — se CloudLlmEngine.)
 */
class ModelManager(private val context: Context) {

    fun deviceInfo(): DeviceInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mem)
        val totalGb = mem.totalMem / (1024.0 * 1024.0 * 1024.0)
        val availGb = mem.availMem / (1024.0 * 1024.0 * 1024.0)
        val freeGb = try {
            val stat = StatFs(context.filesDir.path)
            stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        } catch (_: Exception) {
            0.0
        }
        return DeviceInfo(totalGb, availGb, freeGb)
    }
}

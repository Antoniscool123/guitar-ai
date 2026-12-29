package com.aiguitarcoach.ai

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import java.io.File

data class DeviceInfo(
    val totalRamGb: Double,
    val availableRamGb: Double,
    val freeStorageGb: Double
)

data class ModelFileInfo(
    val path: String,
    val name: String,
    val sizeMb: Double,
    val isGguf: Boolean
)

/**
 * Håndterer .gguf-filer på enheden: import via SAF (OpenDocument-kopi),
 * validering af GGUF-magic, og enhedsanbefalinger efter RAM.
 */
class ModelManager(private val context: Context) {

    fun modelsDir(): File = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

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

    fun recommendedTier(): String {
        val info = deviceInfo()
        return if (info.totalRamGb >= 7.5) {
            "Balanceret 3B Q4_K_M (8+ GB RAM)"
        } else {
            "Let 1B–1.5B Q4_K_M (4–6 GB RAM)"
        }
    }

    /** Valider GGUF-magic (0x46554747 = "GGUF") før indlæsning forsøges. */
    fun isValidGguf(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                if (input.read(magic) < 4) return false
                magic[0] == 'G'.code.toByte() && magic[1] == 'G'.code.toByte() &&
                    magic[2] == 'U'.code.toByte() && magic[3] == 'F'.code.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Kopiér en SAF-streamet fil ind i appens models-mappe. Returnerer ModelFileInfo. */
    fun importFromStream(displayName: String, input: java.io.InputStream): ModelFileInfo {
        val safeName = displayName.substringAfterLast('/').ifBlank { "model.gguf" }
        val target = File(modelsDir(), safeName)
        input.use { ins ->
            target.outputStream().use { out -> ins.copyTo(out, bufferSize = 64 * 1024) }
        }
        return infoFor(target)
    }

    fun infoFor(file: File): ModelFileInfo = ModelFileInfo(
        path = file.absolutePath,
        name = file.name,
        sizeMb = file.length() / (1024.0 * 1024.0),
        isGguf = isValidGguf(file)
    )

    fun listModels(): List<ModelFileInfo> =
        modelsDir().listFiles()?.filter { it.isFile }?.map { infoFor(it) } ?: emptyList()

    fun deleteModel(path: String) {
        runCatching { File(path).delete() }
    }

    companion object {
        const val GGUF_MAGIC = 0x46554747 // "GGUF"
    }
}

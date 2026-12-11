package com.passport.wubi86

import android.content.Context
import com.passport.quickcore.QuickFormat
import com.passport.quickcore.StaticModel
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * Opens the 速成 data. The asset is compressed in the APK, so it is unpacked once per data build
 * into no-backup storage and memory-mapped from there. Call [load] off the main thread.
 */
class QuickModelLoader(private val context: Context) {
    fun load(): StaticModel {
        val directory = context.noBackupFilesDir
        val target = File(directory, "$PREFIX${assetBuildId()}$SUFFIX")
        if (!target.isFile) {
            val partial = File(directory, target.name + ".tmp")
            context.assets.open(ASSET).use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            check(partial.renameTo(target)) { "cannot store ${target.name}" }
        }
        directory.listFiles().orEmpty()
            .filter { it.name.startsWith(PREFIX) && it.name != target.name }
            .forEach { it.delete() }
        return RandomAccessFile(target, "r").use { file ->
            StaticModel.open(file.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length()))
        }
    }

    /** The build id from the asset's header, as hex digits. */
    private fun assetBuildId(): String {
        val header = ByteArray(QuickFormat.BUILD_ID_OFFSET + QuickFormat.BUILD_ID_SIZE)
        context.assets.open(ASSET).use { input ->
            var read = 0
            while (read < header.size) {
                val count = input.read(header, read, header.size - read)
                check(count > 0) { "$ASSET is too short" }
                read += count
            }
        }
        return header.drop(QuickFormat.BUILD_ID_OFFSET).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private companion object {
        const val ASSET = "quick.bin"
        const val PREFIX = "quick-"
        const val SUFFIX = ".bin"
    }
}

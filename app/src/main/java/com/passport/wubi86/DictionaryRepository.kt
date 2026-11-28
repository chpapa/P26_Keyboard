package com.passport.wubi86

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class DictionaryRepository(
    private val context: Context,
    private val kind: DictionaryKind = DictionaryKind.WUBI,
) {
    private val dictionaryFile = File(context.filesDir, kind.file)
    private val atomicFile = AtomicFile(dictionaryFile)
    private val preferences = context.getSharedPreferences("dictionary_state", Context.MODE_PRIVATE)
    private val versionKey = if (kind == DictionaryKind.WUBI) "version" else "version_${kind.name}"

    @Volatile
    private var snapshot: ParsedDictionary = ParsedDictionary(linkedMapOf(), "")

    @Synchronized
    fun initialize(): ParsedDictionary {
        snapshot = try {
            parseStrict(atomicFile.readFully())
        } catch (missing: java.io.FileNotFoundException) {
            if (dictionaryFile.exists()) throw missing
            val bundled = context.assets.open(kind.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            replaceText(bundled)
        }
        return snapshot
    }

    fun candidates(code: String): List<WubiCandidate> = snapshot.candidates(code)

    fun info(): String = context.getString(R.string.dict_summary, snapshot.entries.size, dictionaryFile.length())

    fun changeVersion(): Long = preferences.getLong(versionKey, 0L)

    fun currentText(): String = atomicFile.readFully().toString(Charsets.UTF_8)

    @Synchronized
    fun reload(): ParsedDictionary {
        val parsed = reloadSilently()
        publishChange()
        return parsed
    }

    @Synchronized
    fun reloadSilently(): ParsedDictionary {
        val parsed = parseStrict(atomicFile.readFully())
        snapshot = parsed
        return parsed
    }

    @Synchronized
    fun importFrom(uri: Uri): ParsedDictionary {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取所选文件")
        val parsed = parseStrict(bytes)
        replaceValidated(parsed.sourceText, parsed)
        return parsed
    }

    fun exportTo(uri: Uri) {
        val bytes = atomicFile.readFully()
        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: error("无法写入所选文件")
    }

    @Synchronized
    fun replaceText(text: String): ParsedDictionary {
        val parsed = kind.parse(text)
        replaceValidated(parsed.sourceText, parsed)
        return parsed
    }

    private fun parseStrict(bytes: ByteArray): ParsedDictionary {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (error: Exception) {
            throw DictionaryFormatException("文件不是有效的 UTF-8：${error.message.orEmpty()}")
        }
        return kind.parse(text)
    }

    private fun replaceValidated(text: String, parsed: ParsedDictionary) {
        val stream = atomicFile.startWrite()
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(stream)
        } catch (error: Exception) {
            atomicFile.failWrite(stream)
            throw error
        }
        snapshot = parsed
        publishChange()
    }

    private fun publishChange() {
        preferences.edit().putLong(versionKey, changeVersion() + 1L).apply()
    }
}

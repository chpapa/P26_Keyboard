package com.passport.dictgen

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/** One pinned upstream file. [url] is `https://...`, or `repo:<path>` for a file of this repository. */
data class SourceEntry(
    val id: String,
    val file: String,
    val url: String,
    val pin: String,
    val sha256: String,
    val licence: String,
)

/**
 * `data/quick/sources.lock`: one tab-separated row per upstream file,
 * `id  file  url  pin  sha256  licence`; `#` starts a comment line.
 */
class SourcesLock(private val lines: List<String>) {
    val entries: List<SourceEntry> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { parseRow(it) }

    init {
        val keys = entries.map { it.id to it.file }
        require(keys.size == keys.toSet().size) { "sources.lock: duplicate id/file rows" }
    }

    fun entry(id: String, file: String): SourceEntry =
        entries.firstOrNull { it.id == id && it.file == file }
            ?: throw IllegalArgumentException("sources.lock: no row for $id/$file")

    /** The same file with the SHA-256 of some rows replaced; comments and order are kept. */
    fun withHashes(updated: Map<Pair<String, String>, String>): SourcesLock = SourcesLock(
        lines.map { line ->
            if (line.isBlank() || line.startsWith("#")) return@map line
            val e = parseRow(line)
            val sha = updated[e.id to e.file] ?: return@map line
            listOf(e.id, e.file, e.url, e.pin, sha, e.licence).joinToString("\t")
        },
    )

    /** File content with LF line ends. Its SHA-256 goes into the header of quick.bin. */
    fun text(): String = lines.joinToString("\n", postfix = "\n")

    fun hash(): ByteArray = MessageDigest.getInstance("SHA-256").digest(text().toByteArray(Charsets.UTF_8))

    companion object {
        const val FILE_NAME = "sources.lock"
        const val NO_HASH = "-"

        fun parse(text: String): SourcesLock =
            SourcesLock(text.removePrefix("﻿").split('\n').map { it.trimEnd('\r') }.dropLastWhile { it.isEmpty() })

        fun read(file: File): SourcesLock = parse(file.readText(Charsets.UTF_8))

        private fun parseRow(line: String): SourceEntry {
            val f = line.split('\t')
            require(f.size == 6 && f.none { it.isBlank() }) { "sources.lock: expected 6 tab-separated fields: $line" }
            require(f[4] == NO_HASH || (f[4].length == 64 && f[4].all { it in '0'..'9' || it in 'a'..'f' })) {
                "sources.lock: bad SHA-256 in: $line"
            }
            require(f[0].all { it.isLetterOrDigit() || it == '-' } && f[1].all { it.isLetterOrDigit() || it in "-_." } &&
                !f[1].startsWith(".")) { "sources.lock: unsafe id or file name in: $line" }
            return SourceEntry(f[0], f[1], f[2], f[3], f[4], f[5])
        }
    }
}

/**
 * Fetches pinned files into `<cache>/<id>/<file>` and checks every one against the lock.
 * Downloads are plain anonymous GETs. Nothing downloaded is executed or unpacked to disk.
 */
class SourceFetcher(
    private val lock: SourcesLock,
    private val cacheDir: File,
    private val repoFiles: Map<String, File>,
    private val updateLock: Boolean,
    private val log: (String) -> Unit,
    private val download: (String) -> ByteArray = ::httpGet,
) {
    /** Hashes recorded while running with `--update-lock`, keyed by (id, file). */
    val newHashes = LinkedHashMap<Pair<String, String>, String>()

    fun bytes(id: String, file: String): ByteArray {
        val entry = lock.entry(id, file)
        val data = if (entry.url.startsWith("repo:")) {
            val local = repoFiles[entry.url] ?: throw IllegalStateException("no local path given for ${entry.url}")
            local.readBytes()
        } else {
            cached(entry).readBytes()
        }
        verify(entry, sha256Hex(data))
        return data
    }

    /**
     * The verified cache copy of a large download, for reading as a stream. The file is hashed
     * without being loaded into memory.
     */
    fun file(id: String, file: String): File {
        val entry = lock.entry(id, file)
        require(!entry.url.startsWith("repo:")) { "sources.lock: ${entry.id}/${entry.file} is a file of the repository" }
        val cached = cached(entry)
        val digest = MessageDigest.getInstance("SHA-256")
        cached.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        verify(entry, digest.digest().joinToString("") { "%02x".format(it) })
        return cached
    }

    private fun cached(entry: SourceEntry): File {
        require(entry.url.startsWith("https://")) { "sources.lock: only https and repo: URLs are allowed: ${entry.url}" }
        val cached = File(File(cacheDir, entry.id), entry.file)
        if (!cached.isFile) {
            log("download ${entry.url}")
            cached.parentFile.mkdirs()
            val tmp = File(cached.parentFile, cached.name + ".part")
            tmp.writeBytes(download(entry.url))
            check(tmp.renameTo(cached)) { "cannot move $tmp into place" }
        }
        return cached
    }

    private fun verify(entry: SourceEntry, actual: String) {
        if (actual == entry.sha256) return
        if (!updateLock) {
            throw IllegalStateException(
                "${entry.id}/${entry.file}: SHA-256 is $actual but sources.lock records ${entry.sha256}.\n" +
                    "If the upstream file changed on purpose, review it (and its licence), then run again " +
                    "with -PquickDataUpdateLock. A stale cache copy can simply be deleted.",
            )
        }
        log("lock: ${entry.id}/${entry.file} sha256 ${entry.sha256} -> $actual")
        newHashes[entry.id to entry.file] = actual
    }

    fun text(id: String, file: String): String = String(bytes(id, file), Charsets.UTF_8)

    companion object {
        fun httpGet(url: String): ByteArray {
            val client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build()
            // A plain anonymous GET; the generic User-Agent is there because some hosts refuse requests without one.
            val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(30))
                .header("User-Agent", "Mozilla/5.0 (compatible; data-fetch)").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            check(response.statusCode() == 200) { "GET $url: HTTP ${response.statusCode()}" }
            return response.body()
        }
    }
}

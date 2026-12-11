package com.passport.dictgen

import java.io.File
import kotlin.system.exitProcess

private fun usage(): Nothing {
    System.err.println(
        """
        usage:
          prepare --cache <dir> --data <dir> --english-words <file> --report <file> [--update-lock]
          compile --data <dir> --out <file> --stats <file> [--bench <dir>]
        """.trimIndent(),
    )
    exitProcess(2)
}

fun main(args: Array<String>) {
    if (args.isEmpty()) usage()
    val options = HashMap<String, String>()
    val switches = HashSet<String>()
    var i = 1
    while (i < args.size) {
        val a = args[i]
        if (!a.startsWith("--")) usage()
        if (a == "--update-lock") { switches.add(a); i++; continue }
        if (i + 1 >= args.size) usage()
        options[a] = args[i + 1]
        i += 2
    }
    fun file(name: String): File = File(options[name] ?: usage())
    val log: (String) -> Unit = { println(it) }
    try {
        when (args[0]) {
            "prepare" -> StageA.run(
                cacheDir = file("--cache"),
                dataDir = file("--data"),
                englishWords = file("--english-words"),
                reportFile = file("--report"),
                updateLock = "--update-lock" in switches,
                log = log,
            )
            "compile" -> StageB.run(file("--data"), options["--bench"]?.let(::File), file("--out"), file("--stats"), log)
            else -> usage()
        }
    } catch (e: IllegalStateException) {
        System.err.println("dictgen: ${e.message}")
        exitProcess(1)
    } catch (e: IllegalArgumentException) {
        System.err.println("dictgen: ${e.message}")
        exitProcess(1)
    }
}

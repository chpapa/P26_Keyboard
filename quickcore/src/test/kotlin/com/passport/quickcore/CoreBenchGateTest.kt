package com.passport.quickcore

import com.passport.quickcore.bench.BenchCases
import com.passport.quickcore.bench.CodeTable
import com.passport.quickcore.bench.QuickBench
import com.passport.quickcore.bench.QuickBenchMain
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The benchmark core set against the real `quick.bin` and the committed baseline. Gradle passes the
 * paths (see `quickcore/build.gradle.kts`); without them, for example in an IDE run, the tests are skipped.
 * Stage B of `:dictgen` runs the same check when it compiles the data.
 */
class CoreBenchGateTest {
    private val modelFile = System.getProperty("quick.bin")?.let(::File)
    private val tableFile = System.getProperty("quick.table")?.let(::File)
    private val benchDir = System.getProperty("quick.bench.dir")?.let(::File)

    private fun assumeData() {
        assumeTrue("quick.bin is not available", modelFile?.isFile == true && tableFile?.isFile == true && benchDir?.isDirectory == true)
    }

    private fun tables() = QuickVariant.values().map { CodeTable.parse(tableFile!!.readText(Charsets.UTF_8), it) }

    @Test
    fun theCoreSetDoesNotRegressAgainstTheBaseline() {
        assumeData()
        val model = QuickBenchMain.openModel(modelFile!!)
        val failures = QuickBench.coreGate(
            model,
            tables(),
            File(benchDir, "core.tsv").readText(Charsets.UTF_8),
            File(benchDir, "baseline.tsv").readText(Charsets.UTF_8),
        )
        assertEquals("the core set regressed; see ./gradlew :quickcore:quickBench", emptyList<String>(), failures)
    }

    @Test
    fun everyCaseFileEncodesInBothVariantsAndIsLargeEnough() {
        assumeData()
        val files = benchDir!!.listFiles { f -> f.name.endsWith(".tsv") && f.name != "baseline.tsv" }!!.sortedBy { it.name }
        assertEquals(listOf("codemix.tsv", "core.tsv", "heldout.tsv"), files.map { it.name })
        for (file in files) {
            val text = file.readText(Charsets.UTF_8)
            assertTrue("${file.name} needs its CC0 header", text.lineSequence().takeWhile { it.startsWith("#") }.any { "CC0-1.0" in it })
            val cases = BenchCases.parse(file.nameWithoutExtension, text)
            assertTrue("${file.name}: ${cases.size} cases", cases.size >= if (file.name == "core.tsv") 60 else 40)
            for (table in tables()) for (c in cases) {
                val encoded = BenchCases.encode(c, table)
                assertEquals(c.expected, encoded.units.joinToString("") { it.text })
                assertTrue(encoded.raw.all { it in 'a'..'z' || it in 'A'..'Z' })
            }
        }
    }

    @Test
    fun theRealModelDecodesTheExampleOfThePlan() {
        assumeData()
        val model = QuickBenchMain.openModel(modelFile!!)
        for (variant in QuickVariant.values()) {
            val engine = QuickEngine(model, variant)
            val list = engine.candidates("ofvdrfhello", null)
            assertEquals("你好嗎hello", list[0].text)
            assertEquals(Candidate.Kind.WHOLE_RUN, list[0].kind)
            val prefix = list.indexOfFirst { it.text == "你好嗎" && it.consumed == 6 }
            assertTrue("你好嗎 is offered as a prefix on the first page", prefix in 1 until QuickBench.PAGE)
            assertTrue("你 is reachable", list.any { it.text == "你" && it.consumed == 2 })
            // Picking the prefix leaves "hello", which is offered as it is.
            assertEquals("hello", engine.candidates("hello", "你好嗎")[0].text)
        }
    }
}

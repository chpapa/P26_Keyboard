package com.passport.quickcore

import com.passport.quickcore.bench.BenchCases
import com.passport.quickcore.bench.CodeTable
import com.passport.quickcore.bench.QuickBench
import com.passport.quickcore.bench.QuickBenchMain
import com.passport.quickcore.bench.SetResult
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Learning on the real data: a simulated user types the held-out sentences, and the same and
 * other text is measured again afterwards. Skipped when Gradle did not pass the data paths.
 */
class LearningGainTest {
    private val modelFile = System.getProperty("quick.bin")?.let(::File)
    private val tableFile = System.getProperty("quick.table")?.let(::File)
    private val benchDir = System.getProperty("quick.bench.dir")?.let(::File)

    private fun SetResult.effort() = cases.sumOf { it.picks + it.pageTurns }.toDouble() / cases.size
    private fun SetResult.top1() = 100.0 * cases.count { it.rank == 1 } / cases.size
    private fun SetResult.firstPage() = 100.0 * cases.count { it.rank in 1..QuickBench.PAGE } / cases.size

    @Test
    fun replayingAUsersPicksReducesTheirEffortWithoutHurtingOtherText() {
        assumeTrue(modelFile?.isFile == true && tableFile?.isFile == true && benchDir?.isDirectory == true)
        val model = QuickBenchMain.openModel(modelFile!!)
        val table = CodeTable.parse(tableFile!!.readText(Charsets.UTF_8), QuickVariant.CJ3)
        fun cases(name: String) = BenchCases.parse(name, File(benchDir, "$name.tsv").readText(Charsets.UTF_8))
            .map { BenchCases.encode(it, table) }
        val heldout = cases("heldout")
        val (seen, unseen) = heldout.withIndex().partition { it.index % 2 == 0 }.let { (a, b) -> a.map { it.value } to b.map { it.value } }
        val core = cases("core")

        var day = 20_000
        val user = UserModel({ day }, { model.englishIndex(it) >= 0 })
        val plain = QuickEngine(model, QuickVariant.CJ3)
        val learner = QuickEngine(model, QuickVariant.CJ3, user.learning(QuickVariant.CJ3))
        fun run(engine: QuickEngine, set: String, list: List<com.passport.quickcore.bench.EncodedCase>, learn: Boolean = false) =
            SetResult(set, QuickVariant.CJ3, list.map { c -> QuickBench.runCase(model, engine, c, learn).also { if (learn) user.flush() } })

        val seenBefore = run(plain, "seen", seen)
        val unseenBefore = run(plain, "unseen", unseen)
        val coreBefore = run(plain, "core", core)

        // The user types the "seen" half three times, on three days.
        repeat(3) { run(learner, "seen", seen, learn = true); day++ }

        val seenAfter = run(learner, "seen", seen)
        val unseenAfter = run(learner, "unseen", unseen)
        val coreAfter = run(learner, "core", core)

        val started = System.nanoTime()
        var calls = 0
        for (c in core) for (n in 1..c.raw.length) { learner.candidates(c.raw.substring(0, n), c.case.leftContext); calls++ }
        val microsPerKey = (System.nanoTime() - started) / 1000.0 / calls

        println(
            "learning gain (cj3): rows ${user.entryCount} entries, ${user.pairCount} pairs\n" +
                "  picks+page turns per sentence: seen ${f(seenBefore.effort())} -> ${f(seenAfter.effort())}, " +
                "unseen ${f(unseenBefore.effort())} -> ${f(unseenAfter.effort())}, core ${f(coreBefore.effort())} -> ${f(coreAfter.effort())}\n" +
                "  whole-run top-1 %: seen ${f(seenBefore.top1())} -> ${f(seenAfter.top1())}, " +
                "unseen ${f(unseenBefore.top1())} -> ${f(unseenAfter.top1())}, core ${f(coreBefore.top1())} -> ${f(coreAfter.top1())}\n" +
                "  first page %: core ${f(coreBefore.firstPage())} -> ${f(coreAfter.firstPage())}\n" +
                "  decode with learning: ${f(microsPerKey)} us per keystroke over the core set",
        )

        val lost = coreBefore.cases.zip(coreAfter.cases).filter { (b, a) -> b.rank == 1 && a.rank != 1 }
        println("  core cases no longer first: " + lost.joinToString { (b, a) -> "${b.case.case.template} -> ${a.shown.first()} (rank ${a.rank})" })

        assertTrue("typing the same text again takes less effort", seenAfter.effort() < seenBefore.effort())
        assertTrue("other text of the same kind is not harder", unseenAfter.effort() <= unseenBefore.effort())
        // Plan section 5.2: no regression on the generic set beyond 0.5 points.
        assertTrue("the generic set keeps its first candidates", coreAfter.top1() >= coreBefore.top1() - 0.5)
        assertTrue("the generic set keeps its first-page hits", coreAfter.firstPage() >= coreBefore.firstPage() - 0.5)
        assertTrue(seenAfter.cases.none { it.failed } && coreAfter.cases.none { it.failed })
    }

    private fun f(v: Double) = String.format(java.util.Locale.ROOT, "%.2f", v)
}

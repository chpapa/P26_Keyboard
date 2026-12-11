plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(project(":quickcore"))
    testImplementation("junit:junit:4.13.2")
}

// The benchmark runner lives in :quickcore (source set "bench"). Stage B runs its core set as a
// self-check, so the same sources are compiled into this tool; :quickcore's main code stays free
// of :dictgen and no project dependency points back from :quickcore.
sourceSets["main"].kotlin.srcDir(rootProject.layout.projectDirectory.dir("quickcore/src/bench/kotlin"))

application {
    mainClass.set("com.passport.dictgen.MainKt")
}

val quickDataDir = rootProject.layout.projectDirectory.dir("data/quick")
val quickBin = layout.buildDirectory.file("generated/quickAssets/quick.bin")
val reportsDir = layout.buildDirectory.dir("reports/dictgen")
val quickBenchDir = quickDataDir.dir("bench")

// Stage A: run by a maintainer when the upstream sources change. Needs the network unless every
// pinned file is already in the cache, and the bzip2 program for the Wikipedia dump. Rewrites the text
// intermediates under data/quick/ (tables, word list, bigram counts) and data/quick/bench/heldout.tsv.
//   ./gradlew :dictgen:prepareQuickData [-PquickDataCache=<dir>] [-PquickDataUpdateLock]
tasks.register<JavaExec>("prepareQuickData") {
    group = "quick data"
    description = "Downloads the pinned sources, verifies them against data/quick/sources.lock and rewrites the intermediates in data/quick/."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.passport.dictgen.MainKt")
    // The bigram step holds the pair counts of the whole Wikipedia dump in memory.
    maxHeapSize = "4g"
    val cache = providers.gradleProperty("quickDataCache")
        .orElse(System.getProperty("user.home") + "/.cache/p26-quickdata")
    val updateLock = providers.gradleProperty("quickDataUpdateLock").isPresent
    val englishWords = rootProject.layout.projectDirectory.file("app/src/main/assets/EnglishWords.txt")
    val dataDir = quickDataDir.asFile
    val report = reportsDir.map { it.file("prepare-report.txt") }
    doFirst {
        args = listOfNotNull(
            "prepare",
            "--cache", cache.get(),
            "--data", dataDir.path,
            "--english-words", englishWords.asFile.path,
            "--report", report.get().asFile.path,
            if (updateLock) "--update-lock" else null,
        )
    }
}

// Stage B: offline and deterministic. Compiles data/quick/* into quick.bin and writes stats.txt.
// It also runs the benchmark core set (data/quick/bench/core.tsv) against baseline.tsv and fails on a
// regression. -PquickBenchUpdateBaseline skips that gate so :quickcore:quickBench can rewrite the baseline.
tasks.register<JavaExec>("compileQuickData") {
    group = "quick data"
    description = "Compiles data/quick/* into build/generated/quickAssets/quick.bin and checks it with the runtime reader."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.passport.dictgen.MainKt")
    maxHeapSize = "1g"
    val stats = reportsDir.map { it.file("stats.txt") }
    inputs.files(
        listOf(
            "quick-table.tsv", "zh-words.tsv", "zh-bigrams.tsv.gz", "en-words.tsv", "en-hk.tsv", "particles.txt", "sources.lock",
        ).map { quickDataDir.file(it) },
    ).withPropertyName("quickData").withPathSensitivity(PathSensitivity.NAME_ONLY)
    val benchGate = !providers.gradleProperty("quickBenchUpdateBaseline").isPresent
    inputs.property("benchGate", benchGate)
    if (benchGate) {
        inputs.files(quickBenchDir.file("core.tsv"), quickBenchDir.file("baseline.tsv"))
            .withPropertyName("benchGateFiles").withPathSensitivity(PathSensitivity.NAME_ONLY)
    }
    outputs.file(quickBin).withPropertyName("quickBin")
    outputs.file(stats).withPropertyName("stats")
    val dataDir = quickDataDir.asFile
    val benchDir = quickBenchDir.asFile
    doFirst {
        args = listOf(
            "compile",
            "--data", dataDir.path,
            "--out", quickBin.get().asFile.path,
            "--stats", stats.get().asFile.path,
        ) + if (benchGate) listOf("--bench", benchDir.path) else emptyList()
    }
}

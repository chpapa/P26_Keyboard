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

application {
    mainClass.set("com.passport.dictgen.MainKt")
}

val quickDataDir = rootProject.layout.projectDirectory.dir("data/quick")
val quickBin = layout.buildDirectory.file("generated/quickAssets/quick.bin")
val reportsDir = layout.buildDirectory.dir("reports/dictgen")

// Stage A: run by a maintainer when the upstream sources change. Needs the network unless every
// pinned file is already in the cache. Rewrites the text intermediates under data/quick/.
//   ./gradlew :dictgen:prepareQuickData [-PquickDataCache=<dir>] [-PquickDataUpdateLock]
tasks.register<JavaExec>("prepareQuickData") {
    group = "quick data"
    description = "Downloads the pinned sources, verifies them against data/quick/sources.lock and rewrites the intermediates in data/quick/."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.passport.dictgen.MainKt")
    maxHeapSize = "2g"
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
// M2 registers the output directory as an assets source of :app; nothing depends on this task yet.
tasks.register<JavaExec>("compileQuickData") {
    group = "quick data"
    description = "Compiles data/quick/* into build/generated/quickAssets/quick.bin and checks it with the runtime reader."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.passport.dictgen.MainKt")
    maxHeapSize = "1g"
    val stats = reportsDir.map { it.file("stats.txt") }
    inputs.files(
        listOf(
            "quick-table.tsv", "zh-words.tsv", "en-words.tsv", "en-hk.tsv", "particles.txt", "sources.lock",
        ).map { quickDataDir.file(it) },
    ).withPropertyName("quickData").withPathSensitivity(PathSensitivity.NAME_ONLY)
    outputs.file(quickBin).withPropertyName("quickBin")
    outputs.file(stats).withPropertyName("stats")
    val dataDir = quickDataDir.asFile
    doFirst {
        args = listOf(
            "compile",
            "--data", dataDir.path,
            "--out", quickBin.get().asFile.path,
            "--stats", stats.get().asFile.path,
        )
    }
}

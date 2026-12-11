plugins {
    id("org.jetbrains.kotlin.jvm")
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
    testImplementation("junit:junit:4.13.2")
}

// ---- benchmark (plan section 5.2) ----
// The runner is its own source set: it is not part of the library the app packages. :dictgen
// compiles the same sources for the Stage B gate.
val bench: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += sourceSets["main"].output
}
configurations["benchImplementation"].extendsFrom(configurations["implementation"])
configurations["benchRuntimeOnly"].extendsFrom(configurations["runtimeOnly"])

dependencies {
    testImplementation(bench.output)
}

// quick.bin comes from the data tool. This is a task dependency only: no code of this module
// depends on :dictgen.
val quickBin = rootProject.layout.projectDirectory.file("dictgen/build/generated/quickAssets/quick.bin")
val quickTable = rootProject.layout.projectDirectory.file("data/quick/quick-table.tsv")
val quickWords = rootProject.layout.projectDirectory.file("data/quick/zh-words.tsv")
val quickBenchDir = rootProject.layout.projectDirectory.dir("data/quick/bench")

//   ./gradlew :quickcore:quickBench                              report, diff and gate against the baseline
//   ./gradlew :quickcore:quickBench -PquickBenchUpdateBaseline   rewrite data/quick/bench/baseline.tsv
//   ./gradlew :quickcore:quickBench -PquickBenchTuning="zhToEn=20;zhToEn=28,enToZh=8"   one summary line per setting
tasks.register<JavaExec>("quickBench") {
    group = "verification"
    description = "Runs the decoder benchmark and writes build/reports/quickbench/report.md."
    dependsOn(":dictgen:compileQuickData")
    classpath = bench.runtimeClasspath
    mainClass.set("com.passport.quickcore.bench.QuickBenchMain")
    val report = layout.buildDirectory.file("reports/quickbench/report.md")
    val update = providers.gradleProperty("quickBenchUpdateBaseline").isPresent
    val tuning = providers.gradleProperty("quickBenchTuning").orNull
    outputs.upToDateWhen { false }
    doFirst {
        args = listOf(
            "--model", quickBin.asFile.path,
            "--table", quickTable.asFile.path,
            "--words", quickWords.asFile.path,
            "--cases", quickBenchDir.asFile.path,
            "--baseline", quickBenchDir.file("baseline.tsv").asFile.path,
            "--report", report.get().asFile.path,
        ) + (if (update) listOf("--update-baseline") else emptyList()) +
            (tuning?.split(';')?.flatMap { listOf("--tuning", it) } ?: emptyList())
    }
}

// CoreBenchGateTest runs the core set against the real quick.bin.
tasks.test {
    dependsOn(":dictgen:compileQuickData")
    inputs.file(quickBin).withPropertyName("quickBin").withPathSensitivity(PathSensitivity.NONE)
    inputs.file(quickTable).withPropertyName("quickTable").withPathSensitivity(PathSensitivity.NONE)
    inputs.dir(quickBenchDir).withPropertyName("quickBenchDir").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("quick.bin", quickBin.asFile.path)
    systemProperty("quick.table", quickTable.asFile.path)
    systemProperty("quick.bench.dir", quickBenchDir.asFile.path)
}

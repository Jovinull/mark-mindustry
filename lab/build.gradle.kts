val mindustryVersion = project.property("mindustryVersion") as String

plugins {
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":mod"))
    // The official server jar carries the full simulation and every built-in map.
    implementation("Anuken:Mindustry:$mindustryVersion:server-release@jar")
}

// The game orders the neighbours of a machine by identity hash, which the JVM draws at random. A constant hash makes
// equal seeds give equal matches.
val reproducible = listOf("-XX:+UnlockExperimentalVMOptions", "-XX:hashCode=2")

application {
    mainClass.set("mark.lab.LabMain")
    applicationDefaultJvmArgs = reproducible + "-Xmx1g"
}

// Every result names the version of the code that produced it.
val commit = providers.exec {
    commandLine("git", "describe", "--always", "--dirty", "--abbrev=40", "--exclude=*")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }

val writeCommit by tasks.registering(WriteProperties::class) {
    destinationFile.set(layout.buildDirectory.file("version/mark/lab/version.properties"))
    property("commit", commit)
}

sourceSets.main {
    resources.srcDir(files(layout.buildDirectory.dir("version")).builtBy(writeCommit))
}

tasks.test {
    // The game keeps its state in static fields: one JVM per test class keeps suites isolated,
    // and separate JVMs can run side by side.
    forkEvery = 1
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4)
    maxHeapSize = "1g"
    jvmArgs(reproducible)
}

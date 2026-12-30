import java.security.MessageDigest

plugins {
    java
}

/** Expected SHA-256 of every game binary, keyed by file name. */
val gameChecksums: Map<String, String> = file("gradle/game.sha256").readLines()
    .filter { it.isNotBlank() }
    .associate { line -> line.split(Regex("\\s+"), 2).let { it[1].trim() to it[0] } }

allprojects {
    group = "io.github.jovinull"
    version = property("markVersion") as String

    repositories {
        mavenCentral()
        // The official release assets are the only published artifacts of the game.
        ivy {
            url = uri("https://github.com/")
            patternLayout { artifact("/[organisation]/[module]/releases/download/[revision]/[classifier].jar") }
            metadataSources { artifact() }
            content { includeModule("Anuken", "Mindustry") }
        }
    }
}

subprojects {
    apply(plugin = "java")

    java {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(17)
        options.compilerArgs.addAll(listOf("-Xlint:cast,deprecation,divzero,empty,fallthrough,finally,overrides,rawtypes,removal,static,try,unchecked,varargs", "-Werror"))
    }

    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter:${property("junitVersion")}")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    // Fails the build when a downloaded game binary is not the pinned one.
    val verifyGame = tasks.register("verifyGameBinaries") {
        val names = listOf("compileClasspath", "runtimeClasspath", "game").filter { it in configurations.names }
        val files = files(names.map { configurations.named(it) })
        val expected = gameChecksums
        inputs.files(files)
        doLast {
            files.filter { it.path.contains("Anuken") }.forEach { jar ->
                val want = expected.entries.firstOrNull { jar.name.endsWith(it.key) || jar.name.contains(it.key.removeSuffix(".jar")) }
                    ?: throw GradleException("No checksum registered for ${jar.name}")
                val digest = MessageDigest.getInstance("SHA-256")
                jar.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; digest.update(b, 0, n) } }
                val got = digest.digest().joinToString("") { "%02x".format(it) }
                if (got != want.value) throw GradleException("Checksum mismatch for ${jar.name}: $got")
            }
        }
    }
    tasks.named("classes") { dependsOn(verifyGame) }
}

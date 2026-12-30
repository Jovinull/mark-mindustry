val mindustryVersion = project.property("mindustryVersion") as String

val game = configurations.create("game")

dependencies {
    implementation(project(":core"))
    game("Anuken:Mindustry:$mindustryVersion:Mindustry@jar")
    compileOnly("Anuken:Mindustry:$mindustryVersion:dependencies@jar")
    // Tests run the full simulation headless, which the server jar carries.
    testImplementation("Anuken:Mindustry:$mindustryVersion:server-release@jar")
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("mod.hjson") { expand(props) }
}

// The mod jar is self-contained: adapter plus core.
tasks.jar {
    archiveFileName.set("mark-mindustry.jar")
    dependsOn(":core:jar")
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        exclude("META-INF/**")
    }
    from(rootProject.file("LICENSE")) { into("META-INF") }
}

// ./gradlew :mod:runGame [-Pplay=sector:groundZero] [-Pmode=EVALUATION] [-Pgoals=1] [-Ppolicy=file] [-Pdata=directory]
// Starts the pinned game with this mod in a data directory of its own, away from your saves.
val installMod = tasks.register<Copy>("installMod") {
    from(tasks.jar)
    into(providers.gradleProperty("data").orElse(rootProject.file(".game").path).map { "$it/mods" })
}
tasks.register<JavaExec>("runGame") {
    group = "application"
    description = "Starts the pinned game with M.A.R.K. installed."
    dependsOn(installMod, "verifyGameBinaries")
    val data = file(providers.gradleProperty("data").orElse(rootProject.file(".game").path).get()).absolutePath
    classpath = game
    mainClass.set("mindustry.desktop.DesktopLauncher")
    systemProperty("mindustry.data.dir", data)
    for (name in listOf("play", "mode", "goals", "timeout", "agent", "uncapped", "policy")) {
        providers.gradleProperty(name).orNull?.let { systemProperty("mark.$name", it) }
    }
    systemProperty("mark.output", "$data/mark/unattended")
}

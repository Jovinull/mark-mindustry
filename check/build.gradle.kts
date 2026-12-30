// A second mod, never released, that tries the controls of M.A.R.K. in the visual game by pressing the real keys.
dependencies {
    compileOnly("Anuken:Mindustry:${property("mindustryVersion")}:dependencies@jar")
}

tasks.jar {
    archiveFileName.set("mark-check.jar")
}

val game = configurations.create("game")
dependencies {
    game("Anuken:Mindustry:${property("mindustryVersion")}:Mindustry@jar")
}

// ./gradlew :check:checkControls   opens the game for a minute, presses the keys and fails if a control does not work.
val checkData = layout.buildDirectory.dir("game")
val prepareCheck = tasks.register<Sync>("prepareCheck") {
    from(tasks.jar, project(":mod").tasks.named("jar"))
    into(checkData.map { it.dir("mods") })
}
tasks.register<JavaExec>("checkControls") {
    group = "verification"
    description = "Presses the real keys in the visual game and checks that the human keeps the last word."
    dependsOn(prepareCheck, "verifyGameBinaries")
    val report = checkData.get().file("controls.txt").asFile
    classpath = game
    mainClass.set("mindustry.desktop.DesktopLauncher")
    systemProperty("mindustry.data.dir", checkData.get().asFile.path)
    systemProperty("mark.output", checkData.get().asFile.path)
    doFirst { report.delete() }
    doLast {
        val text = if (report.exists()) report.readText() else "the check did not finish"
        println(text)
        if (!text.contains("all controls work")) throw GradleException("a control does not work")
    }
}

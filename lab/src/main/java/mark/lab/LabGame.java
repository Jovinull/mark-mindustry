package mark.lab;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.graphics.Camera;
import arc.math.Mathf;
import arc.mock.MockApplication;
import arc.mock.MockAudio;
import arc.mock.MockFiles;
import arc.mock.MockGraphics;
import arc.mock.MockInput;
import arc.util.Log;
import arc.util.TaskQueue;
import arc.util.Time;
import mindustry.Vars;
import mindustry.core.GameState.State;
import mindustry.core.Logic;
import mindustry.core.NetServer;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.game.EventType.ServerLoadEvent;
import mindustry.game.Rules;
import mindustry.gen.Player;
import mindustry.io.MapIO;
import mindustry.io.SaveIO;
import mindustry.logic.GlobalVars;
import mindustry.maps.Map;
import mindustry.mod.Mod;
import mindustry.net.Net;
import mindustry.ui.Fonts;
import mindustry.world.Block;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * The official simulation without graphics, advanced one tick at a time by the caller.
 *
 * <p>It starts the same subsystems as the dedicated server, but every tick lasts exactly 1/60 of a second whatever the
 * real time is. Time therefore runs as fast as the processor allows, and the same seed gives the same match.
 *
 * <p>The game lives in static fields, so there can be only one per process.
 */
public final class LabGame {
    private static LabGame instance;

    public final Player player;
    private final TaskQueue posted = new TaskQueue();

    private LabGame(Path dataDirectory) {
        Log.level = Log.LogLevel.warn;
        Log.useColors = false;
        Core.settings = new Settings();
        Core.app = new MockApplication() {
            @Override
            public void post(Runnable runnable) {
                posted.post(runnable);
            }

            @Override
            public Thread getMainThread() {
                return Thread.currentThread();
            }
        };
        Core.files = new MockFiles();
        Core.audio = new MockAudio();
        Core.graphics = new MockGraphics() {
            @Override
            public float getDeltaTime() {
                return 1 / 60f;
            }
        };
        Core.input = new MockInput();
        // Logic processors of some maps ask where the player is looking.
        Core.camera = new Camera();
        Core.settings.setDataDirectory(new Fi(dataDirectory.toFile()));
        Core.settings.setAutosave(false);

        Vars.platform = new Platform() { };
        Vars.net = new Net(Vars.platform.getNet());
        Vars.loadLocales = false;
        Vars.headless = true;
        Vars.loadSettings();
        Vars.init();
        Vars.logicVars = new SilentLogicVars();
        UI.loadColors();
        Fonts.loadContentIconsHeadless();
        Vars.content.createBaseContent();
        Vars.mods.loadScripts();
        Vars.content.createModContent();
        Vars.content.init();
        // The pitch of these sounds depends on the time of day and draws from the same random numbers as the match, so
        // that no two matches would be the same.
        for (Block block : Vars.content.blocks()) {
            block.placePitchChange = false;
            block.breakPitchChange = false;
        }
        Vars.bases.load();
        Vars.logic = new Logic();
        Vars.netServer = new NetServer();
        Vars.logic.init();
        Vars.netServer.init();
        Vars.mods.eachClass(Mod::init);
        Events.fire(new ServerLoadEvent());
        Time.setDeltaProvider(() -> 1f);

        // A dedicated server has no player of its own, and moves nobody's unit: it waits for the player's computer to
        // do it. Here the player is local, as in the visual game.
        player = Player.create();
        player.name = "MARK";
        Vars.player = player;
    }

    /**
     * Starts the simulation, or returns the one already running in this process.
     *
     * @param dataDirectory where the game keeps its files; never the player's own directory
     */
    public static synchronized LabGame launch(Path dataDirectory) {
        if (instance == null) instance = new LabGame(dataDirectory);
        return instance;
    }

    /** The same with files that are deleted when the process ends. */
    public static LabGame launch() throws IOException {
        Path directory = Files.createTempDirectory("mark-lab");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (Stream<Path> files = Files.walk(directory)) {
                files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            } catch (IOException e) {
                System.err.println("left " + directory + ": " + e);
            }
        }));
        return launch(directory);
    }

    /** Ends the current match and seeds every random decision of the next one. */
    public void reset(long seed) {
        // The game would carry bodies that were just born over to the next match, where they push others around.
        Vars.unitPhysics.begin();
        Vars.logic.reset();
        player.reset();
        posted.clear();
        Time.clear();
        // Machines work at intervals counted from this clock.
        Time.setInternalTime(0);
        Mathf.rand.setSeed(seed);
        Vars.state.set(State.menu);
    }

    /** Starts a match on the world that was just loaded. */
    public void play() {
        Vars.logic.play();
        join();
    }

    private void join() {
        player.team(Vars.state.rules.defaultTeam);
        player.add();
        player.checkSpawn();
        Vars.state.set(State.playing);
    }

    /** Loads one of the game's own maps as a custom match, with the rules stored in the map. */
    public void playMap(String name) {
        Map map = Vars.maps.loadInternalMap(name);
        Rules rules = map.applyRules(mindustry.game.Gamemode.survival);
        Vars.world.loadMap(map, rules);
        if (Vars.world.width() == 0) throw new IllegalStateException("cannot load map " + name);
        Vars.state.rules = rules;
        Vars.state.rules.sector = null;
        play();
    }

    public void save(Path file) {
        SaveIO.save(new Fi(file.toFile()));
    }

    /** Writes the world as a map for the visual game, with what the map says about itself, which a saved match omits. */
    public void saveMap(Path file) throws IOException {
        MapIO.writeMap(new Fi(file.toFile()), Vars.state.map);
    }

    /** Continues a saved match, as after closing and opening the game again. */
    public void load(Path file) {
        SaveIO.load(new Fi(file.toFile()));
        join();
    }

    /** Advances the match by one tick. */
    public void step() {
        posted.run();
        Core.app.defaultUpdate();
        Vars.asyncCore.begin();
        Vars.logic.update();
        Vars.netServer.update();
        Vars.asyncCore.end();
    }



    /** The game takes a local player as proof that there is sound to report to logic processors. There is none here. */
    private static final class SilentLogicVars extends GlobalVars {
        @Override
        public void update() {
            Player local = Vars.player;
            Vars.player = null;
            super.update();
            Vars.player = local;
        }
    }
}

package mark.game;

import arc.Core;
import arc.Settings;
import arc.files.Fi;
import arc.mock.MockApplication;
import arc.mock.MockAudio;
import arc.mock.MockFiles;
import arc.mock.MockGraphics;
import arc.mock.MockInput;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.core.GameState.State;
import mindustry.core.Logic;
import mindustry.core.NetServer;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.net.Net;
import mindustry.ui.Fonts;
import mindustry.world.Tile;

import java.nio.file.Path;

/** The official simulation without graphics, on a flat stone map, advanced by the test one tick at a time. */
final class HeadlessWorld {
    private static boolean started;

    private HeadlessWorld() {
    }

    /** Begins a match on an empty map without waves; the game lives in static fields, so there is one at a time. */
    static void start(Path data, int size) {
        if (!started) init(data);
        Vars.logic.reset();
        Time.clear();
        Vars.world.loadGenerator(size, size, tiles -> {
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
                }
            }
        });
        Vars.state.rules.waves = false;
        Vars.state.rules.canGameOver = false;
        Vars.logic.play();
        Vars.state.set(State.playing);
    }

    static void step() {
        Core.app.defaultUpdate();
        Vars.asyncCore.begin();
        Vars.logic.update();
        Vars.asyncCore.end();
    }

    private static void init(Path data) {
        Log.level = Log.LogLevel.warn;
        Core.settings = new Settings();
        Core.app = new MockApplication();
        Core.files = new MockFiles();
        Core.audio = new MockAudio();
        Core.graphics = new MockGraphics();
        Core.input = new MockInput();
        Core.settings.setDataDirectory(new Fi(data.toFile()));
        Core.settings.setAutosave(false);
        Vars.platform = new Platform() { };
        Vars.net = new Net(Vars.platform.getNet());
        Vars.loadLocales = false;
        Vars.headless = true;
        Vars.loadSettings();
        Vars.init();
        UI.loadColors();
        Fonts.loadContentIconsHeadless();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Vars.logic = new Logic();
        Vars.netServer = new NetServer();
        Vars.logic.init();
        Vars.netServer.init();
        Time.setDeltaProvider(() -> 1f);
        started = true;
    }
}

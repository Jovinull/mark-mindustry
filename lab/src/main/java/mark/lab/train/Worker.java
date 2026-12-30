package mark.lab.train;

import mark.core.util.Json;
import mark.game.RunMode;
import mark.lab.Episode;
import mark.lab.IndustrialMap;
import mark.lab.LabGame;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A process that plays one match after another. It reads one job per line from its input and answers each with one line.
 * The game allows only one match per process, so matches run side by side only in several of these.
 */
public final class Worker {
    /** Marks the answers, in case the game prints something of its own. */
    static final String ANSWER = "@answer ";

    private Worker() {
    }

    public static void run() throws IOException {
        PrintStream answers = System.out;
        System.setOut(System.err);
        // Nothing that refers to the game's content may be loaded before the game is.
        LabGame game = LabGame.launch();
        Episode episode = new Episode(game);
        BufferedReader jobs = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line = jobs.readLine(); line != null; line = jobs.readLine()) {
            Map<?, ?> job = (Map<?, ?>) Json.parse(line);
            Map<String, Object> result = episode.play(IndustrialMap.named((String) job.get("scenario")),
                new Episode.Setup((String) job.get("experiment"), RunMode.valueOf((String) job.get("mode")),
                    Policies.rebuild((String) job.get("policy"), (List<?>) job.get("weights")),
                    ((Double) job.get("minutes")).intValue(), job.get("log") == null ? null : Path.of((String) job.get("log"))));
            answers.println(ANSWER + Json.write(result));
            answers.flush();
        }
    }
}

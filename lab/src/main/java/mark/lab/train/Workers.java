package mark.lab.train;

import mark.core.strategy.Policy;
import mark.core.util.Json;
import mark.game.RunMode;
import mark.lab.Episode;
import mark.lab.IndustrialMap;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** A fixed number of worker processes that share a queue of matches. A process that dies is replaced. */
final class Workers implements AutoCloseable {
    private static final int TRIES = 2;
    private static final long PATIENCE_MINUTES = 15;

    /** @param log file for the event log of the match, or null */
    record Job(IndustrialMap scenario, Policy policy, int minutes, RunMode mode, String experiment, Path log) {
        private String line() {
            return Json.write(Json.map("scenario", scenario.name(), "policy", policy.id(), "weights", Policies.weights(policy),
                "minutes", minutes, "mode", mode.name(), "experiment", experiment, "log", log == null ? null : log.toString()));
        }
    }

    private final BlockingQueue<Connection> free = new LinkedBlockingQueue<>();
    private final ExecutorService threads;
    private final int heapMegabytes;

    Workers(int count, int heapMegabytes) throws IOException {
        this.heapMegabytes = heapMegabytes;
        this.threads = Executors.newFixedThreadPool(count);
        for (int i = 0; i < count; i++) free.add(new Connection());
    }

    /** Plays all matches and returns their results in the order of the jobs. */
    List<Map<String, Object>> play(List<Job> jobs) {
        List<CompletableFuture<Map<String, Object>>> results = new ArrayList<>();
        for (Job job : jobs) results.add(CompletableFuture.supplyAsync(() -> play(job), threads));
        try {
            return results.stream().map(CompletableFuture::join).toList();
        } catch (CompletionException e) {
            throw new IllegalStateException("a match could not be played", e.getCause());
        }
    }

    private Map<String, Object> play(Job job) {
        IOException last = null;
        for (int attempt = 0; attempt < TRIES; attempt++) {
            Connection connection = null;
            try {
                connection = free.take();
                Map<String, Object> result = connection.play(job);
                free.add(connection);
                // What disturbed a match, such as a busy computer, may be over.
                if (Episode.Outcome.INCONCLUSIVE.name().equals(result.get("outcome")) && attempt + 1 < TRIES) continue;
                return result;
            } catch (IOException e) {
                last = e;
                System.err.println("worker lost in " + job.scenario.name() + ": " + e);
                connection.kill();
                try {
                    free.add(new Connection());
                } catch (IOException fatal) {
                    throw new IllegalStateException("cannot start a worker", fatal);
                }
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        return Json.map("scenario", job.scenario.name(), "policy", job.policy.id(), "outcome", "INCONCLUSIVE",
            "why", List.of("worker lost: " + last));
    }

    @Override
    public void close() {
        threads.shutdown();
        for (Connection connection : free) connection.kill();
    }

    private final class Connection {
        private final Process process;
        private final Writer jobs;
        private final BufferedReader answers;

        Connection() throws IOException {
            List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-XX:+UnlockExperimentalVMOptions", "-XX:hashCode=2", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=2",
                "-Xmx" + heapMegabytes + "m", "-cp", System.getProperty("java.class.path"), "mark.lab.LabMain", "worker"));
            if (new File("/usr/bin/nice").exists()) command.addAll(0, List.of("/usr/bin/nice", "-n", "10"));
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            jobs = process.outputWriter(StandardCharsets.UTF_8);
            answers = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> play(Job job) throws IOException {
            CompletableFuture<Void> alarm = CompletableFuture.runAsync(this::kill,
                CompletableFuture.delayedExecutor(PATIENCE_MINUTES, TimeUnit.MINUTES));
            try {
                jobs.write(job.line() + "\n");
                jobs.flush();
                for (String line = answers.readLine(); line != null; line = answers.readLine()) {
                    if (line.startsWith(Worker.ANSWER)) {
                        return (Map<String, Object>) Json.parse(line.substring(Worker.ANSWER.length()));
                    }
                }
                throw new IOException("the worker ended without an answer");
            } finally {
                alarm.cancel(false);
            }
        }

        void kill() {
            process.destroyForcibly();
        }
    }
}

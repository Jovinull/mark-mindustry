package mark.core.telemetry;

import mark.core.util.Json;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes one JSON object per line. Every line is flushed, so a crash loses nothing. If the file cannot be written,
 * the log ends there, {@link #healthy()} says so, and the match goes on.
 */
public final class JsonlTelemetry implements Telemetry {
    private final Writer writer;
    private boolean broken;

    public JsonlTelemetry(Path file) {
        Writer opened = Writer.nullWriter();
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            opened = Files.newBufferedWriter(file);
        } catch (IOException e) {
            broken = true;
        }
        writer = opened;
    }

    @Override
    public synchronized void event(long tick, String type, Map<String, Object> data) {
        if (broken) return;
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("tick", tick);
        line.put("type", type);
        line.putAll(data);
        try {
            writer.write(Json.brief(line));
            writer.write('\n');
            writer.flush();
        } catch (IOException e) {
            broken = true;
        }
    }

    @Override
    public synchronized boolean healthy() {
        return !broken;
    }

    @Override
    public synchronized void close() {
        try {
            writer.close();
        } catch (IOException e) {
            broken = true;
        }
    }
}

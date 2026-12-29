package server;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

public class HistoryStore {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final Path filePath;

    public HistoryStore(Path filePath) {
        this.filePath = filePath;
    }

    public synchronized void append(String sender, String text) {
        String entry = "[" + LocalDateTime.now().format(TIME_FMT) + "] " + sender + ": " + text;
        try (BufferedWriter writer = Files.newBufferedWriter(
                filePath,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND)) {
            writer.write(entry);
            writer.newLine();
        } catch (IOException e) {
            System.err.println("[Server] Failed to write history: " + e.getMessage());
        }
    }

    public synchronized List<String> getRecent(int n) {
        if (n <= 0 || !Files.exists(filePath)) {
            return Collections.emptyList();
        }
        try {
            List<String> all = Files.readAllLines(filePath, StandardCharsets.UTF_8);
            int fromIndex = Math.max(0, all.size() - n);
            return all.subList(fromIndex, all.size());
        } catch (IOException e) {
            System.err.println("[Server] Failed to read history: " + e.getMessage());
            return Collections.emptyList();
        }
    }
}


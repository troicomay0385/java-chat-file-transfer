package server;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class UserStore {
    private final Path filePath;
    private final Map<String, String> users = new ConcurrentHashMap<>();

    public UserStore(Path filePath) {
        this.filePath = filePath;
    }

    public synchronized void load() throws IOException {
        if (!Files.exists(filePath)) {
            try (BufferedWriter writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
                writer.write("alice:123456\n");
                writer.write("bob:123456\n");
                writer.write("charlie:123456\n");
            }
        }
        users.clear();
        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int sep = line.indexOf(':');
                if (sep > 0 && sep < line.length() - 1) {
                    String user = line.substring(0, sep).trim();
                    String pass = line.substring(sep + 1).trim();
                    users.put(user, pass);
                }
            }
        }
    }

    public boolean authenticate(String username, String password) {
        if (username == null || password == null) {
            return false;
        }
        String stored = users.get(username);
        return stored != null && stored.equals(password);
    }
}


package server;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class UserStore {
    public enum RegisterResult {
        OK, USER_EXISTS, BAD_NAME, BAD_PASS, IO_ERROR
    }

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

    public synchronized RegisterResult register(String username, String password) {
        if (username == null || !username.matches("^[A-Za-z0-9_]{3,20}$")) {
            return RegisterResult.BAD_NAME;
        }
        if (password == null || password.length() < 4 || password.contains("\n") || password.contains("\r")) {
            return RegisterResult.BAD_PASS;
        }
        for (String existing : users.keySet()) {
            if (existing.equalsIgnoreCase(username)) {
                return RegisterResult.USER_EXISTS;
            }
        }
        try {
            if (!Files.exists(filePath)) {
                if (filePath.getParent() != null) {
                    Files.createDirectories(filePath.getParent());
                }
                Files.createFile(filePath);
            }
            try (BufferedWriter writer = Files.newBufferedWriter(
                    filePath,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                writer.write(username + ":" + password);
                writer.newLine();
            }
            users.put(username, password);
            return RegisterResult.OK;
        } catch (IOException e) {
            System.err.println("[Server] Failed to write user to file: " + e.getMessage());
            return RegisterResult.IO_ERROR;
        }
    }
}


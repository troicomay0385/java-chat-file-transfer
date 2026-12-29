package server;

import common.Protocol;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public class ChatServer {
    public record FileOffer(String offerId, String from, String to, long size, String filename) {
    }

    private final int port;
    private final UserStore userStore;
    private final HistoryStore historyStore;
    private final ConcurrentHashMap<String, ClientHandler> onlineClients = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, FileOffer> pendingOffers = new ConcurrentHashMap<>();
    private final AtomicLong offerSeq = new AtomicLong(1);
    private volatile boolean running = true;
    private ServerSocket serverSocket;

    public ChatServer(int port, UserStore userStore, HistoryStore historyStore) {
        this.port = port;
        this.userStore = userStore;
        this.historyStore = historyStore;
    }

    public UserStore getUserStore() {
        return userStore;
    }

    public HistoryStore getHistoryStore() {
        return historyStore;
    }

    public boolean registerClient(String username, ClientHandler handler) {
        return onlineClients.putIfAbsent(username, handler) == null;
    }

    public void unregisterClient(String username, ClientHandler handler) {
        if (onlineClients.remove(username, handler)) {
            cleanupOffersForUser(username);
        }
    }

    public String createOffer(String from, String to, long size, String filename) {
        String offerId = "F" + offerSeq.getAndIncrement();
        pendingOffers.put(offerId, new FileOffer(offerId, from, to, size, filename));
        return offerId;
    }

    public FileOffer removeOffer(String offerId) {
        return pendingOffers.remove(offerId);
    }

    private void cleanupOffersForUser(String username) {
        pendingOffers.entrySet().removeIf(entry -> {
            FileOffer offer = entry.getValue();
            if (username.equals(offer.to())) {
                ClientHandler sender = getClient(offer.from());
                if (sender != null) {
                    sender.sendLine(Protocol.RESP_FILE_REJECT + " " + offer.offerId());
                }
                return true;
            }
            return username.equals(offer.from());
        });
    }

    public ClientHandler getClient(String username) {
        return onlineClients.get(username);
    }

    public String getOnlineUsersCsv() {
        List<String> names = new ArrayList<>(onlineClients.keySet());
        Collections.sort(names);
        return String.join(",", names);
    }

    public void broadcastAll(String message) {
        for (ClientHandler handler : onlineClients.values()) {
            handler.sendLine(message);
        }
    }

    public void broadcastExcept(String message, String excludedUser) {
        for (ClientHandler handler : onlineClients.values()) {
            if (!excludedUser.equals(handler.getUsername())) {
                handler.sendLine(message);
            }
        }
    }

    public void start() throws IOException {
        userStore.load();
        serverSocket = new ServerSocket(port);
        System.out.println("[Server] Listening on port " + port);
        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(clientSocket, this);
                Thread t = new Thread(handler, "ClientHandler-" + clientSocket.getPort());
                t.start();
            } catch (IOException e) {
                if (running) {
                    System.err.println("[Server] Accept error: " + e.getMessage());
                }
            }
        }
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        for (ClientHandler handler : onlineClients.values()) {
            handler.close();
        }
    }

    public static void main(String[] args) {
        int port = Protocol.DEFAULT_PORT;
        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }
        UserStore userStore = new UserStore(Path.of("users.txt"));
        HistoryStore historyStore = new HistoryStore(Path.of("history.txt"));
        ChatServer server = new ChatServer(port, userStore, historyStore);
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        try {
            server.start();
        } catch (IOException e) {
            System.err.println("[Server] Fatal error: " + e.getMessage());
        }
    }
}

package client;

import common.FileTransfer;
import common.Protocol;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

public class ConsoleClient {
    private record IncomingOffer(String from, String offerId, long size, String filename) {
    }

    private final String host;
    private final int port;
    private Socket socket;
    private BufferedReader in;
    private BufferedWriter out;
    private volatile boolean running = true;

    private final AtomicReference<Path> pendingSendFile = new AtomicReference<>();
    private final Map<String, Path> outgoingFiles = new ConcurrentHashMap<>();
    private final Map<String, IncomingOffer> incomingOffers = new ConcurrentHashMap<>();

    public ConsoleClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public void start() throws IOException {
        socket = new Socket(host, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

        Thread readerThread = new Thread(this::readLoop, "ServerReader");
        readerThread.setDaemon(true);
        readerThread.start();

        System.out.println("Connected to " + host + ":" + port);
        System.out.println("Commands: LOGIN <u> <p> | USERS | MSG_ALL <text> | MSG_PM <to> <text> | HISTORY <n>");
        System.out.println("File: /sendfile <to> <path> | /accept <offerId> <saveDir> | /reject <offerId> | QUIT");

        try (BufferedReader console = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while (running && (line = console.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (line.startsWith("/sendfile ")) {
                    handleLocalSendFile(line.substring(10).trim());
                } else if (line.startsWith("/accept ")) {
                    handleLocalAccept(line.substring(8).trim());
                } else if (line.startsWith("/reject ")) {
                    String offerId = line.substring(8).trim();
                    incomingOffers.remove(offerId);
                    sendLine(Protocol.CMD_FILE_REJECT + " " + offerId);
                } else {
                    sendLine(line);
                    if (line.equals(Protocol.CMD_QUIT)) {
                        break;
                    }
                }
            }
        } finally {
            close();
        }
    }

    private void handleLocalSendFile(String rest) throws IOException {
        String[] parts = rest.split(" ", 2);
        if (parts.length < 2) {
            System.out.println("Usage: /sendfile <to> <path>");
            return;
        }
        Path file = Path.of(parts[1].trim());
        if (!Files.isRegularFile(file)) {
            System.out.println("File not found: " + file);
            return;
        }
        long size = Files.size(file);
        pendingSendFile.set(file);
        sendLine(Protocol.CMD_FILE_OFFER + " " + parts[0] + " " + size + " " + file.getFileName());
    }

    private void handleLocalAccept(String rest) throws IOException {
        String[] parts = rest.split(" ", 2);
        if (parts.length < 2) {
            System.out.println("Usage: /accept <offerId> <saveDir>");
            return;
        }
        String offerId = parts[0];
        IncomingOffer offer = incomingOffers.remove(offerId);
        if (offer == null) {
            System.out.println("Unknown offerId: " + offerId);
            return;
        }
        Path savePath = Path.of(parts[1].trim()).resolve(offer.filename());
        ServerSocket ss = new ServerSocket(0);
        int localPort = ss.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                FileTransfer.receiveFile(ss, offerId, offer.size(), savePath, (done, total) -> {
                    int pct = total == 0 ? 100 : (int) (done * 100 / total);
                    if (done == total || pct % 25 == 0) {
                        System.out.println("[FILE RECV " + offerId + "] " + pct + "% (" + done + "/" + total + ")");
                    }
                });
                System.out.println("[FILE RECV " + offerId + "] Saved to " + savePath);
            } catch (IOException e) {
                System.err.println("[FILE RECV " + offerId + "] Error: " + e.getMessage());
            }
        }, "FileRecv-" + offerId);
        t.start();
        sendLine(Protocol.CMD_FILE_ACCEPT + " " + offerId + " " + localPort);
    }

    private void readLoop() {
        try {
            String line;
            while (running && (line = in.readLine()) != null) {
                System.out.println("[SERVER] " + line);
                handleServerLine(line);
            }
        } catch (IOException e) {
            if (running) {
                System.err.println("Disconnected: " + e.getMessage());
            }
        } finally {
            running = false;
        }
    }

    private void handleServerLine(String line) {
        if (line.startsWith(Protocol.RESP_OK + " ")) {
            String offerId = line.substring(3).trim();
            Path file = pendingSendFile.getAndSet(null);
            if (file != null && !offerId.isEmpty()) {
                outgoingFiles.put(offerId, file);
            }
        } else if (line.startsWith(Protocol.RESP_FILE_OFFER + " ")) {
            String[] parts = line.substring(Protocol.RESP_FILE_OFFER.length() + 1).split(" ", 4);
            if (parts.length == 4) {
                String from = parts[0];
                String offerId = parts[1];
                long size = Long.parseLong(parts[2]);
                String filename = parts[3];
                incomingOffers.put(offerId, new IncomingOffer(from, offerId, size, filename));
            }
        } else if (line.startsWith(Protocol.RESP_FILE_ACCEPT + " ")) {
            String[] parts = line.substring(Protocol.RESP_FILE_ACCEPT.length() + 1).split(" ", 3);
            if (parts.length == 3) {
                String offerId = parts[0];
                String ip = parts[1];
                int targetPort = Integer.parseInt(parts[2]);
                Path file = outgoingFiles.remove(offerId);
                if (file != null) {
                    Thread t = new Thread(() -> {
                        try {
                            FileTransfer.sendFile(ip, targetPort, offerId, file, (done, total) -> {
                                int pct = total == 0 ? 100 : (int) (done * 100 / total);
                                if (done == total || pct % 25 == 0) {
                                    System.out.println("[FILE SEND " + offerId + "] " + pct + "% (" + done + "/" + total + ")");
                                }
                            });
                            System.out.println("[FILE SEND " + offerId + "] Done");
                        } catch (IOException e) {
                            System.err.println("[FILE SEND " + offerId + "] Error: " + e.getMessage());
                        }
                    }, "FileSend-" + offerId);
                    t.start();
                }
            }
        } else if (line.startsWith(Protocol.RESP_FILE_REJECT + " ")) {
            String offerId = line.substring(Protocol.RESP_FILE_REJECT.length() + 1).trim();
            outgoingFiles.remove(offerId);
        }
    }

    private synchronized void sendLine(String line) throws IOException {
        out.write(line);
        out.newLine();
        out.flush();
    }

    private void close() {
        running = false;
        try {
            if (in != null) in.close();
        } catch (IOException ignored) {
        }
        try {
            if (out != null) out.close();
        } catch (IOException ignored) {
        }
        try {
            if (socket != null && !socket.isClosed()) socket.close();
        } catch (IOException ignored) {
        }
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : Protocol.DEFAULT_PORT;
        ConsoleClient client = new ConsoleClient(host, port);
        try {
            client.start();
        } catch (IOException e) {
            System.err.println("Client error: " + e.getMessage());
        }
    }
}

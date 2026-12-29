package client;

import common.Protocol;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class ClientConnection {

    public interface MessageListener {
        void onLineReceived(String line);
        void onDisconnected(String reason);

        default void onTypingReceived(String fromUser) {
        }
    }

    private final Socket socket;
    private final BufferedReader in;
    private final BufferedWriter out;
    private volatile boolean running = true;
    private volatile MessageListener listener;

    public ClientConnection(String host, int port) throws IOException {
        this.socket = new Socket(host, port);
        this.in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    public void setListener(MessageListener listener) {
        this.listener = listener;
    }

    public void startReader() {
        Thread reader = new Thread(() -> {
            try {
                String line;
                while (running && (line = in.readLine()) != null) {
                    MessageListener current = this.listener;
                    if (current != null) {
                        if (line.startsWith(Protocol.RESP_TYPING + " ")) {
                            String from = line.substring(Protocol.RESP_TYPING.length() + 1).trim();
                            if (!from.isEmpty()) {
                                current.onTypingReceived(from);
                            }
                        } else {
                            current.onLineReceived(line);
                        }
                    }
                }
                if (running) {
                    notifyDisconnect("Máy chủ đã đóng kết nối");
                }
            } catch (IOException e) {
                if (running) {
                    notifyDisconnect(e.getMessage());
                }
            }
        }, "ClientReader");
        reader.setDaemon(true);
        reader.start();
    }

    public String readLineSync() throws IOException {
        return in.readLine();
    }

    public synchronized void sendLine(String line) throws IOException {
        if (!running) {
            throw new IOException("Kết nối đã đóng");
        }
        out.write(line);
        out.newLine();
        out.flush();
    }

    public void sendTyping(String to) throws IOException {
        if (to == null || to.isBlank()) {
            return;
        }
        sendLine(Protocol.CMD_TYPING + " " + to.trim());
    }

    private void notifyDisconnect(String reason) {
        running = false;
        MessageListener current = this.listener;
        if (current != null) {
            current.onDisconnected(reason);
        }
    }

    public void close() {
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
}


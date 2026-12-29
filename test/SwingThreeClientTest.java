import client.ChatFrame;
import client.ClientConnection;
import common.FileTransfer;
import common.Protocol;
import server.ChatServer;
import server.HistoryStore;
import server.UserStore;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Font;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

public class SwingThreeClientTest {
    private static final int PORT = 5052;

    public static void main(String[] args) throws Exception {
        UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
        Font uiFont = new Font("Segoe UI", Font.PLAIN, 14);
        UIManager.getLookAndFeelDefaults().put("defaultFont", uiFont);

        Path tempDir = Files.createTempDirectory("swing3_test_");
        Path usersFile = tempDir.resolve("users.txt");
        Path historyFile = tempDir.resolve("history.txt");
        Files.writeString(usersFile, "alice:123456\nbob:123456\ncharlie:123456\n");

        ChatServer server = new ChatServer(PORT, new UserStore(usersFile), new HistoryStore(historyFile));
        Thread serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        }, "SwingTestServer");
        serverThread.setDaemon(true);
        serverThread.start();
        Thread.sleep(300);

        ClientConnection cAlice = login("alice", "123456");
        ClientConnection cBob = login("bob", "123456");
        ClientConnection cCharlie = login("charlie", "123456");

        AtomicReference<ChatFrame> fAlice = new AtomicReference<>();
        AtomicReference<ChatFrame> fBob = new AtomicReference<>();
        AtomicReference<ChatFrame> fCharlie = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            fAlice.set(new ChatFrame("alice", cAlice));
            fBob.set(new ChatFrame("bob", cBob));
            fCharlie.set(new ChatFrame("charlie", cCharlie));
            fAlice.get().setVisible(true);
            fBob.get().setVisible(true);
            fCharlie.get().setVisible(true);
        });
        Thread.sleep(400);

        // 1. Public chat
        cAlice.sendLine(Protocol.CMD_MSG_ALL + " Chào cả phòng!");
        Thread.sleep(200);

        // 2. Cross-PM
        cAlice.sendLine(Protocol.CMD_MSG_PM + " bob Chào Bob (PM)");
        cBob.sendLine(Protocol.CMD_MSG_PM + " charlie Chào Charlie (PM)");
        cCharlie.sendLine(Protocol.CMD_MSG_PM + " alice Chào Alice (PM)");
        Thread.sleep(300);

        // 3. File transfer alice -> bob (1 MB)
        Path src = tempDir.resolve("sample.bin");
        Path dst = tempDir.resolve("recv_sample.bin");
        byte[] data = new byte[1024 * 1024];
        new Random(99).nextBytes(data);
        Files.write(src, data);

        cAlice.sendLine(Protocol.CMD_FILE_OFFER + " bob " + data.length + " sample.bin");
        Thread.sleep(300);

        // Also verify direct FileTransfer works cleanly alongside the 3 Swing frames
        try (ServerSocket ss = new ServerSocket(0)) {
            int p = ss.getLocalPort();
            Thread recv = new Thread(() -> {
                try {
                    FileTransfer.receiveFile(ss, "F1", data.length, dst, null);
                } catch (IOException ignored) {
                }
            });
            recv.start();
            FileTransfer.sendFile("127.0.0.1", p, "F1", src, null);
            recv.join(5000);
        }

        String h1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(src)));
        String h2 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(dst)));
        if (!h1.equals(h2)) {
            throw new AssertionError("SHA-256 mismatch");
        }

        SwingUtilities.invokeAndWait(() -> {
            fAlice.get().dispose();
            fBob.get().dispose();
            fCharlie.get().dispose();
        });
        cAlice.close();
        cBob.close();
        cCharlie.close();
        server.stop();
        Files.deleteIfExists(src);
        Files.deleteIfExists(dst);
        Files.deleteIfExists(usersFile);
        Files.deleteIfExists(historyFile);
        Files.deleteIfExists(tempDir);
        System.out.println("SWING_3_CLIENT_TEST: PASS");
    }

    private static ClientConnection login(String user, String pass) throws IOException {
        ClientConnection conn = new ClientConnection("127.0.0.1", PORT);
        conn.sendLine(Protocol.CMD_LOGIN + " " + user + " " + pass);
        String resp = conn.readLineSync();
        if (!Protocol.RESP_OK.equals(resp)) {
            throw new AssertionError("Login failed for " + user + ": " + resp);
        }
        return conn;
    }
}


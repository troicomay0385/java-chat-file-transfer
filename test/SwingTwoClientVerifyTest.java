import client.ChatFrame;
import client.ClientConnection;
import common.FileTransfer;
import common.Protocol;
import server.ChatServer;
import server.HistoryStore;
import server.UserStore;

import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

public class SwingTwoClientVerifyTest {
    private static final int PORT = 5053;

    public static void main(String[] args) throws Exception {
        UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
        Font uiFont = new Font("Segoe UI", Font.PLAIN, 14);
        UIManager.getLookAndFeelDefaults().put("defaultFont", uiFont);

        Path tempDir = Files.createTempDirectory("swing2_verify_");
        Path usersFile = tempDir.resolve("users.txt");
        Path historyFile = tempDir.resolve("history.txt");
        Files.writeString(usersFile, "alice:123456\nbob:123456\n");

        ChatServer server = new ChatServer(PORT, new UserStore(usersFile), new HistoryStore(historyFile));
        Thread serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        }, "VerifyServer");
        serverThread.setDaemon(true);
        serverThread.start();
        Thread.sleep(300);

        ClientConnection cAlice = login("alice", "123456");
        ClientConnection cBob = login("bob", "123456");

        AtomicReference<ChatFrame> fAlice = new AtomicReference<>();
        AtomicReference<ChatFrame> fBob = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            fAlice.set(new ChatFrame("alice", cAlice));
            fBob.set(new ChatFrame("bob", cBob));
            fAlice.get().setVisible(true);
            fBob.get().setVisible(true);
        });
        Thread.sleep(400);

        System.out.println("STEP 1: frames visible");
        // Public chat + bidirectional PM
        cAlice.sendLine(Protocol.CMD_MSG_ALL + " Xin chào phòng chung");
        cAlice.sendLine(Protocol.CMD_MSG_PM + " bob Chào Bob");
        cBob.sendLine(Protocol.CMD_MSG_PM + " alice Chào Alice");
        Thread.sleep(400);
        System.out.println("STEP 2: verifying UI");

        // Verify left list has no duplicate "Phòng chung" and sender bubble has transparent bg + white text
        SwingUtilities.invokeAndWait(() -> {
            JList<?> list = findFirst(fAlice.get(), JList.class);
            ListModel<?> model = list.getModel();
            int roomCount = 0;
            for (int i = 0; i < model.getSize(); i++) {
                if ("Phòng chung".equals(model.getElementAt(i))) roomCount++;
            }
            if (roomCount != 1) {
                throw new AssertionError("Số dòng 'Phòng chung' sai: " + roomCount);
            }

            List<JTextArea> areas = new ArrayList<>();
            collectAll(fAlice.get(), JTextArea.class, areas);
            boolean foundSelfBubble = false;
            for (JTextArea ta : areas) {
                if ("Xin chào phòng chung".equals(ta.getText())) {
                    foundSelfBubble = true;
                    if (ta.isOpaque() || ta.getBackground().getAlpha() != 0 || !Color.WHITE.equals(ta.getForeground())) {
                        throw new AssertionError("Bong bóng tin mình sai màu/nền: opaque=" + ta.isOpaque()
                                + ", bgAlpha=" + ta.getBackground().getAlpha() + ", fg=" + ta.getForeground());
                    }
                }
            }
            if (!foundSelfBubble) {
                throw new AssertionError("Không tìm thấy bong bóng tin nhắn của người gửi");
            }
        });

        System.out.println("STEP 3: file transfer");
        // File transfer test (512 KB)
        Path src = tempDir.resolve("test.bin");
        Path dst = tempDir.resolve("recv_test.bin");
        byte[] data = new byte[512 * 1024];
        new Random(7).nextBytes(data);
        Files.write(src, data);
        cAlice.sendLine(Protocol.CMD_FILE_OFFER + " bob " + data.length + " test.bin");
        Thread.sleep(200);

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

        System.out.println("STEP 3b: sha256 check");
        String h1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(src)));
        String h2 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(dst)));
        if (!h1.equals(h2)) throw new AssertionError("SHA-256 mismatch");
        System.out.println("STEP 3c: closing");

        cAlice.close();
        cBob.close();
        server.stop();
        Files.deleteIfExists(src);
        Files.deleteIfExists(dst);
        Files.deleteIfExists(usersFile);
        Files.deleteIfExists(historyFile);
        Files.deleteIfExists(tempDir);
        System.out.println("SWING_2_CLIENT_VERIFY: PASS");
        System.exit(0);
    }

    private static ClientConnection login(String user, String pass) throws IOException {
        ClientConnection conn = new ClientConnection("127.0.0.1", PORT);
        conn.sendLine(Protocol.CMD_LOGIN + " " + user + " " + pass);
        if (!Protocol.RESP_OK.equals(conn.readLineSync())) {
            throw new AssertionError("Login failed for " + user);
        }
        return conn;
    }

    private static <T extends Component> T findFirst(Container root, Class<T> cls) {
        List<T> out = new ArrayList<>();
        collectAll(root, cls, out);
        return out.isEmpty() ? null : out.get(0);
    }

    private static <T extends Component> void collectAll(Container root, Class<T> cls, List<T> out) {
        for (Component c : root.getComponents()) {
            if (cls.isInstance(c)) out.add(cls.cast(c));
            if (c instanceof Container sub) collectAll(sub, cls, out);
        }
    }
}


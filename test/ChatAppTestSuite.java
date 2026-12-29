import client.ClientConnection;
import common.FileTransfer;
import common.Protocol;
import server.ChatServer;
import server.HistoryStore;
import server.UserStore;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class ChatAppTestSuite {
    private static final int TEST_PORT = 5051;

    private static class TestClient implements AutoCloseable {
        final String user;
        final ClientConnection conn;
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();

        TestClient(String user, String pass) throws IOException {
            this.user = user;
            this.conn = new ClientConnection("127.0.0.1", TEST_PORT);
            this.conn.setListener(new ClientConnection.MessageListener() {
                @Override
                public void onLineReceived(String line) {
                    lines.offer(line);
                }

                @Override
                public void onDisconnected(String reason) {
                    lines.offer("__DISCONNECTED__ " + reason);
                }
            });
            this.conn.startReader();
            send(Protocol.CMD_LOGIN + " " + user + " " + pass);
            String resp = waitForPrefix(Protocol.RESP_OK, 5000);
            if (resp == null) {
                throw new AssertionError("Login failed for " + user);
            }
        }

        void send(String cmd) throws IOException {
            conn.sendLine(cmd);
        }

        String waitForPrefix(String prefix, long timeoutMs) {
            long deadline = System.currentTimeMillis() + timeoutMs;
            List<String> buffer = new ArrayList<>();
            try {
                while (System.currentTimeMillis() < deadline) {
                    long rem = Math.max(1, deadline - System.currentTimeMillis());
                    String line = lines.poll(rem, TimeUnit.MILLISECONDS);
                    if (line == null) break;
                    if (line.equals(prefix) || line.startsWith(prefix + " ")) {
                        for (String b : buffer) lines.offer(b);
                        return line;
                    }
                    buffer.add(line);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            for (String b : buffer) lines.offer(b);
            return null;
        }

        String waitForExact(String exact, long timeoutMs) {
            long deadline = System.currentTimeMillis() + timeoutMs;
            List<String> buffer = new ArrayList<>();
            try {
                while (System.currentTimeMillis() < deadline) {
                    long rem = Math.max(1, deadline - System.currentTimeMillis());
                    String line = lines.poll(rem, TimeUnit.MILLISECONDS);
                    if (line == null) break;
                    if (line.equals(exact)) {
                        for (String b : buffer) lines.offer(b);
                        return line;
                    }
                    buffer.add(line);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            for (String b : buffer) lines.offer(b);
            return null;
        }

        @Override
        public void close() {
            try {
                send(Protocol.CMD_QUIT);
            } catch (IOException ignored) {
            }
            conn.close();
        }
    }

    public static void main(String[] args) throws Exception {
        Path tempDir = Files.createTempDirectory("chatapp_test_");
        Path usersFile = tempDir.resolve("users.txt");
        Path historyFile = tempDir.resolve("history.txt");
        Files.writeString(usersFile,
                "alice:123456\nbob:123456\nuser1:p1\nuser2:p2\nuser3:p3\nuser4:p4\nuser5:p5\n");

        ChatServer server = new ChatServer(TEST_PORT, new UserStore(usersFile), new HistoryStore(historyFile));
        Thread serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        }, "TestServer");
        serverThread.setDaemon(true);
        serverThread.start();
        Thread.sleep(400);

        try {
            runTest("1. IP trong FILE_ACCEPT", () -> testFileAcceptIp(tempDir));
            runTest("2. Tệp lớn 100MB & 300MB", () -> testLargeFiles(tempDir));
            runTest("3. Ngắt kết nối giữa chừng", () -> testMidTransferDisconnect(tempDir));
            runTest("4. Nhiều client (5 online, 2 thoát)", ChatAppTestSuite::testMultiClients);
            runTest("5. Sai pass, trùng user, sai cú pháp", ChatAppTestSuite::testErrorHandling);
            runTest("6. Hai cặp truyền tệp song song", () -> testParallelTransfers(tempDir));
            runTest("7. Đăng ký tài khoản (REGISTER)", () -> testRegister(usersFile));
        } finally {
            server.stop();
            deleteRecursively(tempDir);
        }
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void runTest(String name, ThrowingRunnable fn) {
        try {
            fn.run();
        } catch (Throwable t) {
            System.out.println("RESULT|" + name + "|LỖI|" + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void testFileAcceptIp(Path tempDir) throws Exception {
        Path src = tempDir.resolve("ip_test.bin");
        Path dst = tempDir.resolve("ip_test_recv.bin");
        createRandomFile(src, 16 * 1024, 1);

        try (TestClient alice = new TestClient("alice", "123456");
             TestClient bob = new TestClient("bob", "123456")) {
            alice.send(Protocol.CMD_FILE_OFFER + " bob " + Files.size(src) + " " + src.getFileName());
            String ok = alice.waitForPrefix(Protocol.RESP_OK, 3000);
            String offerId = ok.split(" ")[1];
            String offerLine = bob.waitForPrefix(Protocol.RESP_FILE_OFFER, 3000);
            if (offerLine == null) throw new AssertionError("Bob did not receive FILE_OFFER");

            ServerSocket ss = new ServerSocket(0);
            AtomicReference<IOException> recvErr = new AtomicReference<>();
            Thread recvT = new Thread(() -> {
                try {
                    FileTransfer.receiveFile(ss, offerId, 16 * 1024, dst, null);
                } catch (IOException e) {
                    recvErr.set(e);
                }
            });
            recvT.start();

            bob.send(Protocol.CMD_FILE_ACCEPT + " " + offerId + " " + ss.getLocalPort());
            String acceptLine = alice.waitForPrefix(Protocol.RESP_FILE_ACCEPT, 3000);
            if (acceptLine == null) throw new AssertionError("Alice did not receive FILE_ACCEPT");

            String[] parts = acceptLine.split(" ");
            String ip = parts[2];
            int port = Integer.parseInt(parts[3]);
            if ("127.0.0.1".equals(ip) || "0.0.0.0".equals(ip) || InetAddress.getByName(ip).isLoopbackAddress()) {
                throw new AssertionError("IP không phải LAN thật: " + ip);
            }

            FileTransfer.sendFile(ip, port, offerId, src, null);
            recvT.join(5000);
            if (recvErr.get() != null) throw recvErr.get();
            System.out.println("RESULT|1. IP trong FILE_ACCEPT|ĐẠT|IP trả về là " + ip + " (không phải 127.0.0.1/0.0.0.0) và truyền thành công.");
        } finally {
            Files.deleteIfExists(src);
            Files.deleteIfExists(dst);
        }
    }

    private static void testLargeFiles(Path tempDir) throws Exception {
        long t100 = transferAndVerify(tempDir, "large100.bin", 100L * 1024 * 1024, 100);
        long t300 = transferAndVerify(tempDir, "large300.bin", 300L * 1024 * 1024, 300);
        System.out.println("RESULT|2. Tệp lớn 100MB & 300MB|ĐẠT|SHA-256 khớp hoàn toàn; 100MB: " + t100 + " ms, 300MB: " + t300 + " ms.");
    }

    private static long transferAndVerify(Path tempDir, String name, long sizeBytes, int seed) throws Exception {
        Path src = tempDir.resolve(name);
        Path dst = tempDir.resolve("recv_" + name);
        createRandomFile(src, sizeBytes, seed);
        String expectedHash = sha256(src);

        try (TestClient alice = new TestClient("alice", "123456");
             TestClient bob = new TestClient("bob", "123456")) {
            alice.send(Protocol.CMD_FILE_OFFER + " bob " + sizeBytes + " " + name);
            String offerId = alice.waitForPrefix(Protocol.RESP_OK, 5000).split(" ")[1];
            bob.waitForPrefix(Protocol.RESP_FILE_OFFER, 5000);

            ServerSocket ss = new ServerSocket(0);
            AtomicReference<IOException> recvErr = new AtomicReference<>();
            Thread recvT = new Thread(() -> {
                try {
                    FileTransfer.receiveFile(ss, offerId, sizeBytes, dst, null);
                } catch (IOException e) {
                    recvErr.set(e);
                }
            });
            recvT.start();

            bob.send(Protocol.CMD_FILE_ACCEPT + " " + offerId + " " + ss.getLocalPort());
            String[] parts = alice.waitForPrefix(Protocol.RESP_FILE_ACCEPT, 5000).split(" ");
            long start = System.currentTimeMillis();
            FileTransfer.sendFile(parts[2], Integer.parseInt(parts[3]), offerId, src, null);
            recvT.join(120_000);
            long elapsed = System.currentTimeMillis() - start;
            if (recvErr.get() != null) throw recvErr.get();

            String actualHash = sha256(dst);
            if (!expectedHash.equals(actualHash)) {
                throw new AssertionError("SHA-256 không khớp cho " + name);
            }
            return elapsed;
        } finally {
            Files.deleteIfExists(src);
            Files.deleteIfExists(dst);
        }
    }

    private static void testMidTransferDisconnect(Path tempDir) throws Exception {
        // (a) Kill sender mid-transfer
        long totalSize = 50L * 1024 * 1024;
        Path dstA = tempDir.resolve("partial_a.bin");
        ServerSocket ssA = new ServerSocket(0);
        AtomicReference<IOException> recvErrA = new AtomicReference<>();
        Thread recvA = new Thread(() -> {
            try {
                FileTransfer.receiveFile(ssA, "FA", totalSize, dstA, null);
            } catch (IOException e) {
                recvErrA.set(e);
            }
        });
        recvA.start();

        try (Socket s = new Socket("127.0.0.1", ssA.getLocalPort());
             DataOutputStream dos = new DataOutputStream(s.getOutputStream())) {
            dos.writeUTF("FA");
            dos.writeLong(totalSize);
            dos.write(new byte[512 * 1024]);
            dos.flush();
            // Abruptly close sender
        }
        recvA.join(5000);
        if (recvA.isAlive()) throw new AssertionError("Bên nhận bị treo khi bên gửi ngắt");
        if (recvErrA.get() == null) throw new AssertionError("Bên nhận không báo lỗi khi bên gửi ngắt");
        if (Files.exists(dstA)) throw new AssertionError("Tệp dở vẫn tồn tại sau khi bên gửi ngắt");
        if (!ssA.isClosed()) throw new AssertionError("ServerSocket bên nhận chưa đóng");

        // (b) Kill receiver mid-transfer
        Path srcB = tempDir.resolve("src_b.bin");
        createRandomFile(srcB, 50L * 1024 * 1024, 7);
        ServerSocket ssB = new ServerSocket(0);
        Thread recvB = new Thread(() -> {
            try (ServerSocket ss = ssB;
                 Socket sock = ss.accept();
                 DataInputStream dis = new DataInputStream(sock.getInputStream())) {
                dis.readUTF();
                dis.readLong();
                dis.readNBytes(256 * 1024);
                // Abruptly close receiver
            } catch (IOException ignored) {
            }
        });
        recvB.start();

        IOException sendErrB = null;
        try {
            FileTransfer.sendFile("127.0.0.1", ssB.getLocalPort(), "FB", srcB, null);
        } catch (IOException e) {
            sendErrB = e;
        } finally {
            Files.deleteIfExists(srcB);
        }
        recvB.join(5000);
        if (sendErrB == null) throw new AssertionError("Bên gửi không báo lỗi khi bên nhận ngắt");

        System.out.println("RESULT|3. Ngắt kết nối giữa chừng|ĐẠT|Cả 2 chiều đều báo IOException, không treo, đóng socket và xóa tệp dở.");
    }

    private static void testMultiClients() throws Exception {
        TestClient c1 = new TestClient("user1", "p1");
        TestClient c2 = new TestClient("user2", "p2");
        TestClient c3 = new TestClient("user3", "p3");
        TestClient c4 = new TestClient("user4", "p4");
        TestClient c5 = new TestClient("user5", "p5");
        try {
            c1.send(Protocol.CMD_USERS);
            String u5 = c1.waitForPrefix(Protocol.RESP_USERS, 3000);
            if (u5 == null || !u5.equals("USERS user1,user2,user3,user4,user5")) {
                throw new AssertionError("USERS 5 client sai: " + u5);
            }

            c1.send(Protocol.CMD_MSG_ALL + " hello_all");
            for (TestClient c : List.of(c1, c2, c3, c4, c5)) {
                if (c.waitForExact("MSG_ALL user1 hello_all", 3000) == null) {
                    throw new AssertionError(c.user + " không nhận được MSG_ALL");
                }
            }

            c1.send(Protocol.CMD_MSG_PM + " user3 secret_pm");
            if (c3.waitForExact("MSG_PM user1 secret_pm", 3000) == null) {
                throw new AssertionError("user3 không nhận được MSG_PM");
            }
            if (c2.waitForPrefix(Protocol.RESP_MSG_PM, 300) != null) {
                throw new AssertionError("user2 nhận nhầm MSG_PM của user3");
            }

            c4.close();
            c5.close();
            if (c1.waitForExact("USER_LEAVE user4", 3000) == null || c1.waitForExact("USER_LEAVE user5", 3000) == null) {
                throw new AssertionError("Thiếu thông báo USER_LEAVE");
            }

            c1.send(Protocol.CMD_USERS);
            String u3 = c1.waitForPrefix(Protocol.RESP_USERS, 3000);
            if (u3 == null || !u3.equals("USERS user1,user2,user3")) {
                throw new AssertionError("USERS sau khi 2 client thoát sai: " + u3);
            }
            System.out.println("RESULT|4. Nhiều client (5 online, 2 thoát)|ĐẠT|Chat chung/riêng, USER_LEAVE và USERS trước/sau khi thoát đều chính xác.");
        } finally {
            c1.close(); c2.close(); c3.close(); c4.close(); c5.close();
        }
    }

    private static void testErrorHandling() throws Exception {
        try (TestClient online = new TestClient("user1", "p1")) {
            // Wrong password
            ClientConnection badPass = new ClientConnection("127.0.0.1", TEST_PORT);
            try {
                badPass.sendLine("LOGIN alice wrongpass");
                String r1 = badPass.readLineSync();
                if (r1 == null || !r1.startsWith("ERR ")) throw new AssertionError("Sai pass không trả ERR: " + r1);
            } finally {
                badPass.close();
            }

            // Duplicate online user
            ClientConnection dup = new ClientConnection("127.0.0.1", TEST_PORT);
            try {
                dup.sendLine("LOGIN user1 p1");
                String r2 = dup.readLineSync();
                if (r2 == null || !r2.startsWith("ERR ")) throw new AssertionError("Trùng user không trả ERR: " + r2);
            } finally {
                dup.close();
            }

            // Invalid syntax commands
            online.send("UNKNOWN_CMD");
            if (online.waitForPrefix(Protocol.RESP_ERR, 3000) == null) throw new AssertionError("UNKNOWN_CMD không trả ERR");
            online.send("MSG_PM only_one_arg");
            if (online.waitForPrefix(Protocol.RESP_ERR, 3000) == null) throw new AssertionError("MSG_PM thiếu tham số không trả ERR");
            online.send("HISTORY not_a_number");
            if (online.waitForPrefix(Protocol.RESP_ERR, 3000) == null) throw new AssertionError("HISTORY sai số không trả ERR");

            // Server still alive
            online.send(Protocol.CMD_USERS);
            if (online.waitForPrefix(Protocol.RESP_USERS, 3000) == null) throw new AssertionError("Server không phản hồi sau các lệnh lỗi");

            System.out.println("RESULT|5. Sai pass, trùng user, sai cú pháp|ĐẠT|Server trả ERR cho mọi trường hợp và vẫn hoạt động bình thường.");
        }
    }

    private static void testParallelTransfers(Path tempDir) throws Exception {
        long size = 20L * 1024 * 1024;
        Path src1 = tempDir.resolve("p1.bin");
        Path dst1 = tempDir.resolve("recv_p1.bin");
        Path src2 = tempDir.resolve("p2.bin");
        Path dst2 = tempDir.resolve("recv_p2.bin");
        createRandomFile(src1, size, 11);
        createRandomFile(src2, size, 22);
        String h1 = sha256(src1);
        String h2 = sha256(src2);

        try (TestClient u1 = new TestClient("user1", "p1");
             TestClient u2 = new TestClient("user2", "p2");
             TestClient u3 = new TestClient("user3", "p3");
             TestClient u4 = new TestClient("user4", "p4")) {

            CountDownLatch done = new CountDownLatch(2);
            AtomicReference<Throwable> err = new AtomicReference<>();

            Thread pair1 = new Thread(() -> {
                try {
                    runPairTransfer(u1, u2, src1, dst1);
                } catch (Throwable t) {
                    err.compareAndSet(null, t);
                } finally {
                    done.countDown();
                }
            });
            Thread pair2 = new Thread(() -> {
                try {
                    runPairTransfer(u3, u4, src2, dst2);
                } catch (Throwable t) {
                    err.compareAndSet(null, t);
                } finally {
                    done.countDown();
                }
            });
            pair1.start();
            pair2.start();
            if (!done.await(60, TimeUnit.SECONDS)) throw new AssertionError("Truyền song song quá thời gian");
            if (err.get() != null) throw new RuntimeException(err.get());

            if (!h1.equals(sha256(dst1)) || !h2.equals(sha256(dst2))) {
                throw new AssertionError("Dữ liệu bị lẫn hoặc sai SHA-256 khi truyền song song");
            }
            System.out.println("RESULT|6. Hai cặp truyền tệp song song|ĐẠT|Cả 2 tệp 20MB khớp SHA-256, không lẫn dữ liệu.");
        } finally {
            Files.deleteIfExists(src1);
            Files.deleteIfExists(dst1);
            Files.deleteIfExists(src2);
            Files.deleteIfExists(dst2);
        }
    }

    private static void testRegister(Path usersFile) throws Exception {
        // 1. Register new user -> OK, then LOGIN -> OK
        try (TestClient c = registerAndClose("new_user_1", "pass123")) {
            // registered
        }
        try (TestClient loggedIn = new TestClient("new_user_1", "pass123")) {
            // login OK
        }

        // 2. Duplicate name (case-insensitive) -> ERR USER_EXISTS
        String dupResp = sendRegisterRaw("NEW_USER_1", "pass123");
        if (dupResp == null || !dupResp.startsWith("ERR " + Protocol.ERR_USER_EXISTS + " ")) {
            throw new AssertionError("Trùng tên khác hoa thường không trả ERR USER_EXISTS: " + dupResp);
        }

        // 3. Bad name (spaces / too short) & bad pass (<4 chars)
        String badSpace = sendRegisterRaw("bad name", "1234");
        if (badSpace == null || !badSpace.startsWith("ERR " + Protocol.ERR_BAD_NAME + " ")) {
            throw new AssertionError("Tên có khoảng trắng không trả ERR BAD_NAME: " + badSpace);
        }
        String badShort = sendRegisterRaw("ab", "1234");
        if (badShort == null || !badShort.startsWith("ERR " + Protocol.ERR_BAD_NAME + " ")) {
            throw new AssertionError("Tên quá ngắn không trả ERR BAD_NAME: " + badShort);
        }
        String badPass = sendRegisterRaw("valid_name", "123");
        if (badPass == null || !badPass.startsWith("ERR " + Protocol.ERR_BAD_PASS + " ")) {
            throw new AssertionError("Mật khẩu <4 ký tự không trả ERR BAD_PASS: " + badPass);
        }

        // 4. Two clients register concurrently -> users.txt has both intact
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(2);
        AtomicReference<String> rA = new AtomicReference<>();
        AtomicReference<String> rB = new AtomicReference<>();
        new Thread(() -> {
            try { startLatch.await(); rA.set(sendRegisterRaw("conc_user_a", "passA")); }
            catch (Exception e) { rA.set("ERR " + e.getMessage()); }
            finally { doneLatch.countDown(); }
        }).start();
        new Thread(() -> {
            try { startLatch.await(); rB.set(sendRegisterRaw("conc_user_b", "passB")); }
            catch (Exception e) { rB.set("ERR " + e.getMessage()); }
            finally { doneLatch.countDown(); }
        }).start();
        startLatch.countDown();
        if (!doneLatch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Đăng ký đồng thời quá thời gian");
        if (!Protocol.RESP_OK.equals(rA.get()) || !Protocol.RESP_OK.equals(rB.get())) {
            throw new AssertionError("Đăng ký đồng thời thất bại: A=" + rA.get() + ", B=" + rB.get());
        }
        List<String> lines = Files.readAllLines(usersFile);
        if (!lines.contains("conc_user_a:passA") || !lines.contains("conc_user_b:passB")) {
            throw new AssertionError("users.txt thiếu hoặc hỏng dòng sau đăng ký đồng thời");
        }
        System.out.println("RESULT|7. Đăng ký tài khoản (REGISTER)|ĐẠT|Đăng ký mới, chặn trùng hoa thường, validate tên/pass và đồng thời đều đúng.");
    }

    private static TestClient registerAndClose(String user, String pass) throws IOException {
        String resp = sendRegisterRaw(user, pass);
        if (!Protocol.RESP_OK.equals(resp)) {
            throw new AssertionError("Register failed for " + user + ": " + resp);
        }
        return null;
    }

    private static String sendRegisterRaw(String user, String pass) throws IOException {
        ClientConnection conn = new ClientConnection("127.0.0.1", TEST_PORT);
        try {
            conn.sendLine(Protocol.CMD_REGISTER + " " + user + " " + pass);
            return conn.readLineSync();
        } finally {
            conn.close();
        }
    }

    private static void runPairTransfer(TestClient sender, TestClient receiver, Path src, Path dst) throws Exception {
        long size = Files.size(src);
        sender.send(Protocol.CMD_FILE_OFFER + " " + receiver.user + " " + size + " " + src.getFileName());
        String offerId = sender.waitForPrefix(Protocol.RESP_OK, 5000).split(" ")[1];
        receiver.waitForPrefix(Protocol.RESP_FILE_OFFER, 5000);

        ServerSocket ss = new ServerSocket(0);
        AtomicReference<IOException> recvErr = new AtomicReference<>();
        Thread recvT = new Thread(() -> {
            try {
                FileTransfer.receiveFile(ss, offerId, size, dst, null);
            } catch (IOException e) {
                recvErr.set(e);
            }
        });
        recvT.start();

        receiver.send(Protocol.CMD_FILE_ACCEPT + " " + offerId + " " + ss.getLocalPort());
        String[] parts = sender.waitForPrefix(Protocol.RESP_FILE_ACCEPT, 5000).split(" ");
        FileTransfer.sendFile(parts[2], Integer.parseInt(parts[3]), offerId, src, null);
        recvT.join(30_000);
        if (recvErr.get() != null) throw recvErr.get();
    }

    private static void createRandomFile(Path path, long sizeBytes, int seed) throws IOException {
        Random rnd = new Random(seed);
        byte[] buf = new byte[64 * 1024];
        long rem = sizeBytes;
        try (OutputStream os = Files.newOutputStream(path)) {
            while (rem > 0) {
                rnd.nextBytes(buf);
                int w = (int) Math.min(buf.length, rem);
                os.write(buf, 0, w);
                rem -= w;
            }
        }
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[64 * 1024];
        try (InputStream is = new BufferedInputStream(Files.newInputStream(path))) {
            int r;
            while ((r = is.read(buf)) != -1) {
                md.update(buf, 0, r);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static void deleteRecursively(Path root) {
        try {
            if (Files.exists(root)) {
                Files.walk(root)
                        .sorted((a, b) -> b.compareTo(a))
                        .forEach(p -> {
                            try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                        });
            }
        } catch (IOException ignored) {
        }
    }
}

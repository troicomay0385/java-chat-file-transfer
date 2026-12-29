package server;

import common.Protocol;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

public class ClientHandler implements Runnable {
    private final Socket socket;
    private final ChatServer server;
    private BufferedReader in;
    private BufferedWriter out;
    private volatile String username;
    private volatile boolean running = true;

    public ClientHandler(Socket socket, ChatServer server) {
        this.socket = socket;
        this.server = server;
    }

    public String getUsername() {
        return username;
    }

    public String getRemoteIp() {
        InetAddress addr = socket.getInetAddress();
        if (addr != null && !addr.isLoopbackAddress() && !addr.isAnyLocalAddress()) {
            return addr.getHostAddress();
        }
        String lanIp = findLocalLanIpv4();
        return lanIp != null ? lanIp : (addr != null ? addr.getHostAddress() : "127.0.0.1");
    }

    private static String findLocalLanIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            String fallback = null;
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback() || iface.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isAnyLocalAddress()) {
                        if (a.isSiteLocalAddress()) {
                            return a.getHostAddress();
                        }
                        if (fallback == null) {
                            fallback = a.getHostAddress();
                        }
                    }
                }
            }
            return fallback;
        } catch (SocketException e) {
            return null;
        }
    }

    public synchronized void sendLine(String line) {
        if (!running || out == null) {
            return;
        }
        try {
            out.write(line);
            out.newLine();
            out.flush();
        } catch (IOException e) {
            close();
        }
    }

    @Override
    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            String line;
            while (running && (line = in.readLine()) != null) {
                if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                    line = line.substring(1);
                }
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                handleCommand(line);
            }
        } catch (IOException e) {
            if (running) {
                System.err.println("[Server] Connection error for " + (username != null ? username : getRemoteIp()) + ": " + e.getMessage());
            }
        } finally {
            cleanup();
        }
    }

    private void handleCommand(String line) {
        String[] parts = line.split(" ", 2);
        String cmd = parts[0];
        String rest = parts.length > 1 ? parts[1] : "";

        if (Protocol.CMD_REGISTER.equals(cmd)) {
            handleRegister(rest);
            return;
        }

        if (Protocol.CMD_LOGIN.equals(cmd)) {
            handleLogin(rest);
            return;
        }

        if (username == null) {
            sendLine(Protocol.RESP_ERR + " 401 Chưa đăng nhập");
            return;
        }

        switch (cmd) {
            case Protocol.CMD_USERS -> sendLine(Protocol.RESP_USERS + " " + server.getOnlineUsersCsv());
            case Protocol.CMD_MSG_ALL -> handleMsgAll(rest);
            case Protocol.CMD_MSG_PM -> handleMsgPm(rest);
            case Protocol.CMD_TYPING -> handleTyping(rest);
            case Protocol.CMD_HISTORY -> handleHistory(rest);
            case Protocol.CMD_FILE_OFFER -> handleFileOffer(rest);
            case Protocol.CMD_FILE_ACCEPT -> handleFileAccept(rest);
            case Protocol.CMD_FILE_REJECT -> handleFileReject(rest);
            case Protocol.CMD_QUIT -> {
                sendLine(Protocol.RESP_OK);
                running = false;
            }
            default -> sendLine(Protocol.RESP_ERR + " 400 Lệnh không hợp lệ");
        }
    }

    private void handleRegister(String rest) {
        String trimmed = rest.trim();
        if (trimmed.isEmpty()) {
            sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_NAME + " Tên đăng nhập không hợp lệ");
            return;
        }
        String[] args = trimmed.split(" ");
        if (args.length > 2) {
            sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_NAME + " Tên đăng nhập không được chứa khoảng trắng");
            return;
        }
        if (args.length < 2) {
            if (!args[0].matches("^[A-Za-z0-9_]{3,20}$")) {
                sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_NAME + " Tên đăng nhập phải 3-20 ký tự (chữ, số, _)");
            } else {
                sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_PASS + " Mật khẩu phải có ít nhất 4 ký tự");
            }
            return;
        }
        String user = args[0];
        String pass = args[1];
        UserStore.RegisterResult result = server.getUserStore().register(user, pass);
        switch (result) {
            case OK -> {
                System.out.println("[Server] User registered: " + user);
                sendLine(Protocol.RESP_OK);
            }
            case USER_EXISTS -> sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_USER_EXISTS + " Tên đăng nhập đã tồn tại");
            case BAD_NAME -> sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_NAME + " Tên đăng nhập phải 3-20 ký tự (chữ, số, _), không khoảng trắng");
            case BAD_PASS -> sendLine(Protocol.RESP_ERR + " " + Protocol.ERR_BAD_PASS + " Mật khẩu phải có ít nhất 4 ký tự");
            case IO_ERROR -> sendLine(Protocol.RESP_ERR + " 500 Lỗi lưu tài khoản");
        }
    }

    private void handleLogin(String rest) {
        if (username != null) {
            sendLine(Protocol.RESP_ERR + " 409 Đã đăng nhập");
            return;
        }
        String[] args = rest.split(" ", 2);
        if (args.length < 2 || args[0].isEmpty() || args[1].isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Thiếu tên đăng nhập hoặc mật khẩu");
            return;
        }
        String user = args[0];
        String pass = args[1];

        if (!server.getUserStore().authenticate(user, pass)) {
            System.out.println("[Server] Failed login attempt for user: " + user);
            sendLine(Protocol.RESP_ERR + " 401 Sai tên đăng nhập hoặc mật khẩu");
            return;
        }

        if (!server.registerClient(user, this)) {
            sendLine(Protocol.RESP_ERR + " 409 Tài khoản đang trực tuyến");
            return;
        }

        this.username = user;
        System.out.println("[Server] User logged in: " + user);
        sendLine(Protocol.RESP_OK);
        server.broadcastExcept(Protocol.RESP_USER_JOIN + " " + user, user);
    }

    private void handleMsgAll(String text) {
        String clean = Protocol.sanitizeSingleLine(text);
        if (clean.isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Tin nhắn rỗng");
            return;
        }
        server.getHistoryStore().append(username, clean);
        server.broadcastAll(Protocol.RESP_MSG_ALL + " " + username + " " + clean);
    }

    private void handleHistory(String rest) {
        int n;
        try {
            n = Integer.parseInt(rest.trim());
        } catch (NumberFormatException e) {
            sendLine(Protocol.RESP_ERR + " 400 Cú pháp: HISTORY <n>");
            return;
        }
        if (n < 0) {
            sendLine(Protocol.RESP_ERR + " 400 Số dòng phải >= 0");
            return;
        }
        for (String line : server.getHistoryStore().getRecent(n)) {
            sendLine(Protocol.RESP_HIST + " " + line);
        }
        sendLine(Protocol.RESP_HIST_END);
    }

    private void handleFileOffer(String rest) {
        String[] args = rest.split(" ", 3);
        if (args.length < 3 || args[0].isEmpty() || args[2].trim().isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Cú pháp: FILE_OFFER <to> <size> <filename>");
            return;
        }
        String to = args[0];
        long size;
        try {
            size = Long.parseLong(args[1]);
        } catch (NumberFormatException e) {
            sendLine(Protocol.RESP_ERR + " 400 Kích thước tệp không hợp lệ");
            return;
        }
        if (size < 0) {
            sendLine(Protocol.RESP_ERR + " 400 Kích thước tệp phải >= 0");
            return;
        }
        String filename = Protocol.sanitizeSingleLine(args[2].trim());
        ClientHandler target = server.getClient(to);
        if (target == null) {
            sendLine(Protocol.RESP_ERR + " 404 Người dùng không trực tuyến");
            return;
        }
        String offerId = server.createOffer(username, to, size, filename);
        sendLine(Protocol.RESP_OK + " " + offerId);
        target.sendLine(Protocol.RESP_FILE_OFFER + " " + username + " " + offerId + " " + size + " " + filename);
    }

    private void handleFileAccept(String rest) {
        String[] args = rest.split(" ", 2);
        if (args.length < 2) {
            sendLine(Protocol.RESP_ERR + " 400 Cú pháp: FILE_ACCEPT <offerId> <port>");
            return;
        }
        String offerId = args[0];
        int port;
        try {
            port = Integer.parseInt(args[1].trim());
        } catch (NumberFormatException e) {
            sendLine(Protocol.RESP_ERR + " 400 Cổng không hợp lệ");
            return;
        }
        if (port <= 0 || port > 65535) {
            sendLine(Protocol.RESP_ERR + " 400 Cổng phải trong khoảng 1..65535");
            return;
        }
        ChatServer.FileOffer offer = server.removeOffer(offerId);
        if (offer == null || !username.equals(offer.to())) {
            sendLine(Protocol.RESP_ERR + " 404 Không tìm thấy yêu cầu tệp");
            return;
        }
        ClientHandler sender = server.getClient(offer.from());
        if (sender == null) {
            sendLine(Protocol.RESP_ERR + " 404 Người gửi đã ngắt kết nối");
            return;
        }
        sender.sendLine(Protocol.RESP_FILE_ACCEPT + " " + offerId + " " + getRemoteIp() + " " + port);
    }

    private void handleFileReject(String rest) {
        String offerId = rest.trim();
        if (offerId.isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Cú pháp: FILE_REJECT <offerId>");
            return;
        }
        ChatServer.FileOffer offer = server.removeOffer(offerId);
        if (offer == null || !username.equals(offer.to())) {
            sendLine(Protocol.RESP_ERR + " 404 Không tìm thấy yêu cầu tệp");
            return;
        }
        ClientHandler sender = server.getClient(offer.from());
        if (sender != null) {
            sender.sendLine(Protocol.RESP_FILE_REJECT + " " + offerId);
        }
    }

    private void handleMsgPm(String rest) {
        String[] args = rest.split(" ", 2);
        if (args.length < 2 || args[0].isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Cú pháp: MSG_PM <to> <text>");
            return;
        }
        String to = args[0];
        String text = Protocol.sanitizeSingleLine(args[1]);
        if (text.isEmpty()) {
            sendLine(Protocol.RESP_ERR + " 400 Tin nhắn rỗng");
            return;
        }
        ClientHandler target = server.getClient(to);
        if (target == null) {
            sendLine(Protocol.RESP_ERR + " 404 Người dùng không trực tuyến");
            return;
        }
        target.sendLine(Protocol.RESP_MSG_PM + " " + username + " " + text);
        if (!to.equals(username)) {
            sendLine(Protocol.RESP_OK);
        }
    }

    private void handleTyping(String rest) {
        String to = rest.trim();
        if (to.isEmpty() || to.contains(" ")) {
            return;
        }
        ClientHandler target = server.getClient(to);
        if (target != null && !to.equals(username)) {
            target.sendLine(Protocol.RESP_TYPING + " " + username);
        }
    }

    public void close() {
        running = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private void cleanup() {
        running = false;
        if (username != null) {
            server.unregisterClient(username, this);
            server.broadcastExcept(Protocol.RESP_USER_LEAVE + " " + username, username);
            System.out.println("[Server] User disconnected: " + username);
        }
        try {
            if (in != null) in.close();
        } catch (IOException ignored) {
        }
        try {
            if (out != null) out.close();
        } catch (IOException ignored) {
        }
        try {
            if (!socket.isClosed()) socket.close();
        } catch (IOException ignored) {
        }
    }
}

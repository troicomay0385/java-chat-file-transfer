package client;

import common.FileTransfer;
import common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicTextAreaUI;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

public class ChatFrame extends JFrame implements ClientConnection.MessageListener {
    private static final String ROOM_ALL = "Phòng chung";
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final Color PRIMARY_BLUE = new Color(0x1A, 0x73, 0xE8);
    private static final Color SELF_BUBBLE = new Color(0x1A, 0x73, 0xE8);
    private static final Color OTHER_BUBBLE = new Color(0xEE, 0xF0, 0xF3);
    private static final Color SELECTED_BG = new Color(0xE8, 0xF0, 0xFE);
    private static final Color ONLINE_GREEN = new Color(0x22, 0xC5, 0x5E);
    private static final Color OFFLINE_GRAY = new Color(0x9C, 0xA3, 0xAF);
    private static final Color UNREAD_RED = new Color(0xDC, 0x35, 0x45);
    private static final Color SYSTEM_GRAY = new Color(110, 118, 129);
    private static final Font BASE_FONT = new Font("Segoe UI", Font.PLAIN, 14);
    private static final Font CHAT_FONT = EmojiPicker.createChatFont(14);
    private static final Font META_FONT = new Font("Segoe UI", Font.PLAIN, 11);
    private static final Font CHAT_META_FONT = EmojiPicker.createChatFont(11);
    private static final long TYPING_THROTTLE_MS = 2000L;
    private static final int TYPING_HIDE_DELAY_MS = 3000;

    private record OutgoingOffer(String targetUser, Path file) {
    }

    private enum BubbleType {
        SELF, OTHER, SYSTEM
    }

    private final String currentUser;
    private final ClientConnection connection;

    private final DefaultListModel<String> userListModel = new DefaultListModel<>();
    private final JList<String> userList = new JList<>(userListModel);
    private final Set<String> onlineUsers = new HashSet<>();
    private final Map<String, Integer> unreadCounts = new HashMap<>();

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel chatCardsPanel = new JPanel(cardLayout);
    private final Map<String, ConversationPanel> conversations = new LinkedHashMap<>();
    private String activeConversation = ROOM_ALL;

    private final JLabel headerAvatarLabel = new JLabel();
    private final JLabel chatHeaderLabel = new JLabel(ROOM_ALL);
    private final JLabel chatHeaderStatus = new JLabel("Phòng trò chuyện chung");
    private final JTextField inputField = new JTextField();
    private final JButton emojiButton = EmojiPicker.createToggleButton(inputField);
    private final JButton sendButton = new JButton("Gửi");
    private final JButton sendFileButton = new JButton("Gửi tệp...");
    private final JLabel statusLabel = new JLabel("Đã kết nối (" + ROOM_ALL + ")");

    private final AtomicReference<OutgoingOffer> pendingOffer = new AtomicReference<>();
    private final Map<String, OutgoingOffer> outgoingOffers = new ConcurrentHashMap<>();
    private final Map<String, Long> lastTypingSentByTarget = new HashMap<>();

    public ChatFrame(String currentUser, ClientConnection connection) {
        super("Chat 1-1 & Truyền tệp - " + currentUser);
        this.currentUser = currentUser;
        this.connection = connection;

        setSize(860, 580);
        setMinimumSize(new Dimension(680, 460));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        initUI();
        initActions();

        connection.setListener(this);
        connection.startReader();

        try {
            connection.sendLine(Protocol.CMD_USERS);
            connection.sendLine(Protocol.CMD_HISTORY + " 50");
        } catch (IOException e) {
            appendSystemMessage(ROOM_ALL, "Không thể tải danh sách/lịch sử: " + e.getMessage());
        }
    }

    private void initUI() {
        getOrCreateConversation(ROOM_ALL);
        userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userList.setCellRenderer(new ConversationListRenderer());
        userList.setFixedCellHeight(46);
        userList.setBorder(null);
        userList.setBackground(Color.WHITE);
        userList.setSelectedIndex(0);

        JScrollPane userScroll = new JScrollPane(userList);
        userScroll.setPreferredSize(new Dimension(220, 0));
        userScroll.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, new Color(229, 231, 235)));
        userScroll.getViewport().setBackground(Color.WHITE);

        JPanel leftPanel = new JPanel(new BorderLayout());
        leftPanel.setBackground(Color.WHITE);
        JLabel leftTitle = new JLabel("Cuộc trò chuyện");
        leftTitle.setFont(new Font("Segoe UI", Font.BOLD, 14));
        leftTitle.setForeground(new Color(33, 37, 41));
        leftTitle.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 1, new Color(229, 231, 235)),
                new EmptyBorder(12, 14, 12, 14)));
        leftPanel.add(leftTitle, BorderLayout.NORTH);
        leftPanel.add(userScroll, BorderLayout.CENTER);

        headerAvatarLabel.setIcon(new AvatarIcon(ROOM_ALL, true, true, 34));
        chatHeaderLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        chatHeaderLabel.setForeground(new Color(33, 37, 41));
        chatHeaderStatus.setFont(META_FONT);
        chatHeaderStatus.setForeground(SYSTEM_GRAY);

        JPanel headerText = new JPanel();
        headerText.setLayout(new BoxLayout(headerText, BoxLayout.Y_AXIS));
        headerText.setOpaque(false);
        headerText.add(chatHeaderLabel);
        headerText.add(chatHeaderStatus);

        JPanel headerPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        headerPanel.setBackground(Color.WHITE);
        headerPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(229, 231, 235)));
        headerPanel.add(headerAvatarLabel);
        headerPanel.add(headerText);

        JPanel centerContainer = new JPanel(new BorderLayout());
        centerContainer.setBackground(Color.WHITE);
        centerContainer.add(headerPanel, BorderLayout.NORTH);
        centerContainer.add(chatCardsPanel, BorderLayout.CENTER);

        inputField.setFont(CHAT_FONT);
        inputField.setOpaque(false);
        inputField.setBorder(new EmptyBorder(6, 12, 6, 12));
        JPanel inputWrap = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
                g2.setColor(new Color(203, 213, 225));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
                g2.dispose();
            }
        };
        inputWrap.setOpaque(false);
        inputWrap.add(inputField, BorderLayout.CENTER);

        sendButton.setBackground(PRIMARY_BLUE);
        sendButton.setForeground(Color.WHITE);
        sendButton.setFont(new Font("Segoe UI", Font.BOLD, 14));
        sendButton.setFocusPainted(false);

        sendFileButton.setFont(BASE_FONT);
        sendFileButton.setForeground(PRIMARY_BLUE);
        sendFileButton.setBackground(Color.WHITE);
        sendFileButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(PRIMARY_BLUE, 1, true),
                new EmptyBorder(6, 12, 6, 12)));
        sendFileButton.setFocusPainted(false);

        JPanel inputPanel = new JPanel(new BorderLayout(8, 0));
        inputPanel.setOpaque(false);
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnPanel.setOpaque(false);
        btnPanel.add(emojiButton);
        btnPanel.add(sendButton);
        btnPanel.add(sendFileButton);
        inputPanel.add(inputWrap, BorderLayout.CENTER);
        inputPanel.add(btnPanel, BorderLayout.EAST);

        statusLabel.setFont(META_FONT);
        statusLabel.setForeground(SYSTEM_GRAY);

        JPanel bottomPanel = new JPanel(new BorderLayout(4, 6));
        bottomPanel.setBackground(new Color(248, 250, 252));
        bottomPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(229, 231, 235)),
                new EmptyBorder(10, 12, 8, 12)));
        bottomPanel.add(inputPanel, BorderLayout.CENTER);
        bottomPanel.add(statusLabel, BorderLayout.SOUTH);

        JPanel rightContainer = new JPanel(new BorderLayout());
        rightContainer.add(centerContainer, BorderLayout.CENTER);
        rightContainer.add(bottomPanel, BorderLayout.SOUTH);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(leftPanel, BorderLayout.WEST);
        root.add(rightContainer, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void initActions() {
        sendButton.addActionListener(e -> sendMessage());
        inputField.addActionListener(e -> sendMessage());
        sendFileButton.addActionListener(e -> chooseAndOfferFile());
        inputField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                maybeSendTyping();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                maybeSendTyping();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        userList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String selected = userList.getSelectedValue();
                if (selected != null) {
                    switchConversation(selected);
                }
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                try {
                    connection.sendLine(Protocol.CMD_QUIT);
                } catch (IOException ignored) {
                }
                connection.close();
                dispose();
                System.exit(0);
            }
        });
    }

    private void switchConversation(String name) {
        getOrCreateConversation(name);
        activeConversation = name;
        unreadCounts.put(name, 0);
        cardLayout.show(chatCardsPanel, name);
        updateHeader(name);
        statusLabel.setText("Đang mở: " + name);
        userList.repaint();
        inputField.requestFocusInWindow();
    }

    private void updateHeader(String name) {
        boolean isRoom = ROOM_ALL.equals(name);
        boolean isOnline = !isRoom && onlineUsers.contains(name);
        headerAvatarLabel.setIcon(new AvatarIcon(name, isRoom, isOnline, 34));
        chatHeaderLabel.setText(name);
        if (isRoom) {
            chatHeaderStatus.setText("Phòng trò chuyện chung");
            chatHeaderStatus.setForeground(SYSTEM_GRAY);
        } else if (isOnline) {
            chatHeaderStatus.setText("Online");
            chatHeaderStatus.setForeground(ONLINE_GREEN);
        } else {
            chatHeaderStatus.setText("Offline");
            chatHeaderStatus.setForeground(OFFLINE_GRAY);
        }
    }

    private ConversationPanel getOrCreateConversation(String name) {
        ConversationPanel panel = conversations.get(name);
        if (panel == null) {
            panel = new ConversationPanel();
            conversations.put(name, panel);
            chatCardsPanel.add(panel, name);
            if (!userListModel.contains(name)) {
                userListModel.addElement(name);
            }
        }
        return panel;
    }

    private void sendMessage() {
        String text = Protocol.sanitizeSingleLine(inputField.getText()).trim();
        if (text.isEmpty()) {
            return;
        }
        String target = activeConversation;
        try {
            if (ROOM_ALL.equals(target)) {
                connection.sendLine(Protocol.CMD_MSG_ALL + " " + text);
            } else {
                connection.sendLine(Protocol.CMD_MSG_PM + " " + target + " " + text);
                appendChatBubble(target, currentUser, text, BubbleType.SELF);
            }
            inputField.setText("");
        } catch (IOException ex) {
            appendSystemMessage(target, "Lỗi gửi tin: " + ex.getMessage());
        }
    }

    private void chooseAndOfferFile() {
        if (ROOM_ALL.equals(activeConversation) || activeConversation.equals(currentUser)) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một người dùng cụ thể ở danh sách bên trái.",
                    "Chưa chọn người nhận", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        String target = activeConversation;
        try {
            long size = Files.size(file);
            pendingOffer.set(new OutgoingOffer(target, file));
            connection.sendLine(Protocol.CMD_FILE_OFFER + " " + target + " " + size + " " + file.getFileName());
            appendSystemMessage(target, "Đã gửi yêu cầu truyền \"" + file.getFileName() + "\" ("
                    + FileTransferDialog.formatSize(size) + ")");
        } catch (IOException ex) {
            pendingOffer.set(null);
            JOptionPane.showMessageDialog(this, "Không thể gửi yêu cầu tệp: " + ex.getMessage(),
                    "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void maybeSendTyping() {
        if (ROOM_ALL.equals(activeConversation) || activeConversation.equals(currentUser)) {
            return;
        }
        if (!onlineUsers.contains(activeConversation) || inputField.getText().isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long lastSent = lastTypingSentByTarget.getOrDefault(activeConversation, 0L);
        if (now - lastSent < TYPING_THROTTLE_MS) {
            return;
        }
        lastTypingSentByTarget.put(activeConversation, now);
        try {
            connection.sendTyping(activeConversation);
        } catch (IOException ignored) {
        }
    }

    private void showTypingIndicator(String fromUser) {
        if (fromUser == null || fromUser.isBlank() || fromUser.equals(currentUser)) {
            return;
        }
        ConversationPanel panel = getOrCreateConversation(fromUser);
        panel.showTyping(fromUser + " đang nhập...");
    }

    @Override
    public void onLineReceived(String line) {
        SwingUtilities.invokeLater(() -> handleServerLine(line));
    }

    @Override
    public void onTypingReceived(String fromUser) {
        SwingUtilities.invokeLater(() -> showTypingIndicator(fromUser));
    }

    @Override
    public void onDisconnected(String reason) {
        SwingUtilities.invokeLater(() -> {
            statusLabel.setText("Mất kết nối: " + reason);
            emojiButton.setEnabled(false);
            sendButton.setEnabled(false);
            sendFileButton.setEnabled(false);
            appendSystemMessage(activeConversation, "Đã mất kết nối tới máy chủ (" + reason + ")");
        });
    }

    private void handleServerLine(String line) {
        if (line.startsWith(Protocol.RESP_OK + " ")) {
            String offerId = line.substring(3).trim();
            OutgoingOffer offer = pendingOffer.getAndSet(null);
            if (offer != null && !offerId.isEmpty()) {
                outgoingOffers.put(offerId, offer);
            }
        } else if (line.equals(Protocol.RESP_OK)) {
            // Normal ack
        } else if (line.startsWith(Protocol.RESP_ERR + " ")) {
            pendingOffer.set(null);
            appendSystemMessage(activeConversation, "Lỗi: " + line.substring(4));
        } else if (line.startsWith(Protocol.RESP_USERS + " ")) {
            updateUserList(line.substring(Protocol.RESP_USERS.length() + 1));
        } else if (line.equals(Protocol.RESP_USERS)) {
            updateUserList("");
        } else if (line.startsWith(Protocol.RESP_USER_JOIN + " ")) {
            String user = line.substring(Protocol.RESP_USER_JOIN.length() + 1).trim();
            if (!user.isEmpty() && !user.equals(currentUser)) {
                onlineUsers.add(user);
                getOrCreateConversation(user);
                userList.repaint();
                if (user.equals(activeConversation)) updateHeader(user);
            }
            appendSystemMessage(ROOM_ALL, user + " đã tham gia.");
        } else if (line.startsWith(Protocol.RESP_USER_LEAVE + " ")) {
            String user = line.substring(Protocol.RESP_USER_LEAVE.length() + 1).trim();
            onlineUsers.remove(user);
            ConversationPanel panel = conversations.get(user);
            if (panel != null) {
                panel.hideTyping();
            }
            userList.repaint();
            if (user.equals(activeConversation)) updateHeader(user);
            appendSystemMessage(ROOM_ALL, user + " đã rời khỏi.");
        } else if (line.startsWith(Protocol.RESP_MSG_ALL + " ")) {
            String[] parts = line.substring(Protocol.RESP_MSG_ALL.length() + 1).split(" ", 2);
            if (parts.length == 2) {
                BubbleType type = parts[0].equals(currentUser) ? BubbleType.SELF : BubbleType.OTHER;
                appendChatBubble(ROOM_ALL, parts[0], parts[1], type);
            }
        } else if (line.startsWith(Protocol.RESP_MSG_PM + " ")) {
            String[] parts = line.substring(Protocol.RESP_MSG_PM.length() + 1).split(" ", 2);
            if (parts.length == 2) {
                appendChatBubble(parts[0], parts[0], parts[1], BubbleType.OTHER);
            }
        } else if (line.startsWith(Protocol.RESP_HIST + " ")) {
            appendSystemMessage(ROOM_ALL, "[Lịch sử] " + line.substring(Protocol.RESP_HIST.length() + 1));
        } else if (line.equals(Protocol.RESP_HIST_END)) {
            appendSystemMessage(ROOM_ALL, "--- Hết lịch sử ---");
        } else if (line.startsWith(Protocol.RESP_FILE_OFFER + " ")) {
            String[] parts = line.substring(Protocol.RESP_FILE_OFFER.length() + 1).split(" ", 4);
            if (parts.length == 4) {
                String from = parts[0];
                String offerId = parts[1];
                long size = Long.parseLong(parts[2]);
                String filename = parts[3];
                appendSystemMessage(from, from + " muốn gửi tệp \"" + filename + "\" ("
                        + FileTransferDialog.formatSize(size) + ")");
                FileTransferDialog dialog = new FileTransferDialog(
                        this, from, offerId, size, filename, connection,
                        new FileTransferDialog.ReceiveResultListener() {
                            @Override
                            public void onIntact(String sha256Hex) {
                                appendSystemMessage(from, "Đã nhận xong tệp \"" + filename + "\" - Tệp nguyên vẹn"
                                        + " (SHA-256: " + shortHash(sha256Hex) + ")");
                            }

                            @Override
                            public void onCorrupted(String reason) {
                                appendSystemMessage(from, "Nhận \"" + filename + "\" thất bại - Tệp bị lỗi"
                                        + " (SHA-256 không khớp), đã xóa tệp nhận");
                            }
                        });
                dialog.setVisible(true);
            }
        } else if (line.startsWith(Protocol.RESP_FILE_ACCEPT + " ")) {
            String[] parts = line.substring(Protocol.RESP_FILE_ACCEPT.length() + 1).split(" ", 3);
            if (parts.length == 3) {
                startSendingFile(parts[0], parts[1], Integer.parseInt(parts[2]));
            }
        } else if (line.startsWith(Protocol.RESP_FILE_REJECT + " ")) {
            String offerId = line.substring(Protocol.RESP_FILE_REJECT.length() + 1).trim();
            OutgoingOffer removed = outgoingOffers.remove(offerId);
            String target = removed != null ? removed.targetUser() : activeConversation;
            String name = removed != null ? removed.file().getFileName().toString() : offerId;
            appendSystemMessage(target, "Yêu cầu gửi \"" + name + "\" đã bị từ chối hoặc hủy.");
        }
    }

    private void startSendingFile(String offerId, String ip, int port) {
        OutgoingOffer offer = outgoingOffers.remove(offerId);
        if (offer == null) {
            return;
        }
        String target = offer.targetUser();
        Path file = offer.file();
        long size = 0;
        try {
            size = Files.size(file);
        } catch (IOException ignored) {
        }

        ConversationPanel panel = getOrCreateConversation(target);
        InlineFileProgress progressWidget = panel.addFileProgress(file.getFileName().toString(), size);
        markUnreadIfInactive(target);

        Thread sendThread = new Thread(() -> {
            try {
                String sha256 = FileTransfer.sendFile(ip, port, offerId, file, (done, total) -> {
                    int pct = total == 0 ? 100 : (int) (done * 100 / total);
                    SwingUtilities.invokeLater(() -> {
                        progressWidget.bar.setValue(pct);
                        progressWidget.label.setText("Đang gửi " + file.getFileName() + ": " + pct + "%");
                        statusLabel.setText("Đang gửi " + file.getFileName() + ": " + pct + "%");
                    });
                });
                SwingUtilities.invokeLater(() -> {
                    progressWidget.bar.setValue(100);
                    progressWidget.label.setText("Đã gửi xong: " + file.getFileName());
                    statusLabel.setText("Đã gửi xong " + file.getFileName());
                    appendSystemMessage(target, "Đã gửi \"" + file.getFileName() + "\" - Tệp nguyên vẹn"
                            + " (SHA-256: " + shortHash(sha256) + ")");
                });
            } catch (FileTransfer.IntegrityException ex) {
                SwingUtilities.invokeLater(() -> {
                    progressWidget.label.setText("Tệp bị lỗi: " + file.getFileName());
                    statusLabel.setText("Tệp bị lỗi");
                    appendSystemMessage(target, "Gửi \"" + file.getFileName() + "\" thất bại - Tệp bị lỗi"
                            + " (người nhận báo SHA-256 không khớp)");
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    progressWidget.label.setText("Lỗi gửi " + file.getFileName() + ": " + ex.getMessage());
                    statusLabel.setText("Lỗi gửi tệp");
                });
            }
        }, "SwingFileSend-" + offerId);
        sendThread.setDaemon(true);
        sendThread.start();
    }

    private void updateUserList(String csv) {
        onlineUsers.clear();
        if (!csv.isBlank()) {
            for (String u : csv.split(",")) {
                String trimmed = u.trim();
                if (!trimmed.isEmpty() && !trimmed.equals(currentUser)) {
                    onlineUsers.add(trimmed);
                    getOrCreateConversation(trimmed);
                }
            }
        }
        userList.repaint();
    }

    private void appendChatBubble(String conversation, String sender, String text, BubbleType type) {
        ConversationPanel panel = getOrCreateConversation(conversation);
        if (type == BubbleType.OTHER) {
            panel.hideTyping();
        }
        panel.addMessage(sender, text, LocalTime.now().format(TIME_FMT), type);
        markUnreadIfInactive(conversation);
    }

    /** Rút gọn mã băm để hiển thị trong khung chat, ví dụ "3f2a9c1b…e07d". */
    private static String shortHash(String hex) {
        if (hex == null || hex.length() <= 16) {
            return hex;
        }
        return hex.substring(0, 8) + "…" + hex.substring(hex.length() - 4);
    }

    private void appendSystemMessage(String conversation, String text) {
        ConversationPanel panel = getOrCreateConversation(conversation);
        panel.addMessage(null, text, LocalTime.now().format(TIME_FMT), BubbleType.SYSTEM);
        markUnreadIfInactive(conversation);
    }

    private void markUnreadIfInactive(String conversation) {
        if (!conversation.equals(activeConversation)) {
            unreadCounts.merge(conversation, 1, Integer::sum);
            userList.repaint();
        }
    }

    private static class InlineFileProgress {
        final JLabel label;
        final JProgressBar bar;

        InlineFileProgress(JLabel label, JProgressBar bar) {
            this.label = label;
            this.bar = bar;
        }
    }

    private static class ConversationPanel extends JPanel {
        private final JPanel messagesBox = new JPanel();
        private final JScrollPane scrollPane;
        private final JLabel typingLabel = new JLabel();
        private Timer typingTimer;

        ConversationPanel() {
            super(new BorderLayout());
            messagesBox.setLayout(new BoxLayout(messagesBox, BoxLayout.Y_AXIS));
            messagesBox.setBackground(Color.WHITE);
            messagesBox.setBorder(new EmptyBorder(10, 12, 10, 12));

            JPanel wrapper = new JPanel(new BorderLayout());
            wrapper.setBackground(Color.WHITE);
            wrapper.add(messagesBox, BorderLayout.NORTH);

            scrollPane = new JScrollPane(wrapper);
            scrollPane.setBorder(null);
            scrollPane.getVerticalScrollBar().setUnitIncrement(16);
            add(scrollPane, BorderLayout.CENTER);

            typingLabel.setFont(META_FONT.deriveFont(Font.ITALIC));
            typingLabel.setForeground(SYSTEM_GRAY);
            typingLabel.setBorder(new EmptyBorder(4, 14, 6, 14));
            typingLabel.setOpaque(true);
            typingLabel.setBackground(Color.WHITE);
            typingLabel.setVisible(false);
            add(typingLabel, BorderLayout.SOUTH);
        }

        void showTyping(String text) {
            typingLabel.setText(text);
            typingLabel.setVisible(true);
            if (typingTimer == null) {
                typingTimer = new Timer(TYPING_HIDE_DELAY_MS, e -> hideTyping());
                typingTimer.setRepeats(false);
            }
            typingTimer.restart();
            revalidate();
            repaint();
        }

        void hideTyping() {
            if (typingTimer != null && typingTimer.isRunning()) {
                typingTimer.stop();
            }
            if (typingLabel.isVisible()) {
                typingLabel.setVisible(false);
                typingLabel.setText("");
                revalidate();
                repaint();
            }
        }

        void addMessage(String sender, String text, String time, BubbleType type) {
            if (type == BubbleType.SYSTEM) {
                JLabel sysLabel = new JLabel(text + " (" + time + ")", SwingConstants.CENTER);
                sysLabel.setFont(CHAT_META_FONT);
                sysLabel.setForeground(SYSTEM_GRAY);
                JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 4));
                row.setOpaque(false);
                row.add(sysLabel);
                messagesBox.add(row);
            } else {
                boolean isSelf = type == BubbleType.SELF;
                JPanel col = new JPanel();
                col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
                col.setOpaque(false);

                JLabel meta = new JLabel((isSelf ? "Bạn" : sender) + " • " + time);
                meta.setFont(META_FONT);
                meta.setForeground(SYSTEM_GRAY);
                meta.setAlignmentX(isSelf ? Component.RIGHT_ALIGNMENT : Component.LEFT_ALIGNMENT);

                JTextArea bubbleText = new JTextArea(text);
                bubbleText.setUI(new BasicTextAreaUI());
                bubbleText.setEditable(false);
                bubbleText.setLineWrap(true);
                bubbleText.setWrapStyleWord(true);
                bubbleText.setFont(CHAT_FONT);
                bubbleText.setOpaque(false);
                bubbleText.setBackground(new Color(0, 0, 0, 0));
                bubbleText.setBorder(null);
                bubbleText.setForeground(isSelf ? Color.WHITE : new Color(24, 24, 27));

                int vpWidth = scrollPane.getViewport().getWidth();
                int maxW = vpWidth > 0 ? Math.max(180, (int) (vpWidth * 0.60)) : 340;
                FontMetrics fm = bubbleText.getFontMetrics(CHAT_FONT);
                int singleW = fm.stringWidth(text) + 4;
                if (!text.contains("\n") && singleW <= maxW) {
                    bubbleText.setPreferredSize(new Dimension(Math.max(20, singleW), fm.getHeight() + 2));
                } else {
                    bubbleText.setSize(new Dimension(maxW, Short.MAX_VALUE));
                    Dimension pref = bubbleText.getPreferredSize();
                    bubbleText.setPreferredSize(new Dimension(maxW, pref.height + 2));
                }

                JPanel bubble = new JPanel(new BorderLayout()) {
                    @Override
                    protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(isSelf ? SELF_BUBBLE : OTHER_BUBBLE);
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                        g2.dispose();
                    }
                };
                bubble.setOpaque(false);
                bubble.setBorder(new EmptyBorder(8, 12, 8, 12));
                bubble.add(bubbleText, BorderLayout.CENTER);
                bubble.setAlignmentX(isSelf ? Component.RIGHT_ALIGNMENT : Component.LEFT_ALIGNMENT);

                col.add(meta);
                col.add(Box.createVerticalStrut(2));
                col.add(bubble);

                JPanel row = new JPanel(new FlowLayout(isSelf ? FlowLayout.RIGHT : FlowLayout.LEFT, 0, 4));
                row.setOpaque(false);
                row.add(col);
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height + 8));
                messagesBox.add(row);
            }
            scrollToBottom();
        }

        InlineFileProgress addFileProgress(String filename, long size) {
            JLabel label = new JLabel("Đang gửi " + filename + " (" + FileTransferDialog.formatSize(size) + ")...");
            label.setFont(META_FONT);
            label.setForeground(new Color(33, 37, 41));

            JProgressBar bar = new JProgressBar(0, 100);
            bar.setStringPainted(true);
            bar.setPreferredSize(new Dimension(280, 20));

            JPanel card = new JPanel(new BorderLayout(4, 4));
            card.setBackground(new Color(241, 245, 249));
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(203, 213, 225), 1, true),
                    new EmptyBorder(8, 12, 8, 12)));
            card.add(label, BorderLayout.NORTH);
            card.add(bar, BorderLayout.CENTER);

            JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
            row.setOpaque(false);
            row.add(card);
            messagesBox.add(row);
            scrollToBottom();
            return new InlineFileProgress(label, bar);
        }

        private void scrollToBottom() {
            revalidate();
            repaint();
            SwingUtilities.invokeLater(() -> {
                JScrollBar sb = scrollPane.getVerticalScrollBar();
                sb.setValue(sb.getMaximum());
            });
        }
    }

    private static class AvatarIcon implements Icon {
        private final String letter;
        private final boolean isRoom;
        private final boolean isOnline;
        private final int size;

        AvatarIcon(String name, boolean isRoom, boolean isOnline, int size) {
            this.letter = (name != null && !name.isEmpty()) ? name.substring(0, 1).toUpperCase() : "?";
            this.isRoom = isRoom;
            this.isOnline = isOnline;
            this.size = size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isRoom ? PRIMARY_BLUE : new Color(99, 102, 241));
            g2.fillOval(x, y, size, size);

            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, size / 2 - 2)));
            FontMetrics fm = g2.getFontMetrics();
            int tx = x + (size - fm.stringWidth(letter)) / 2;
            int ty = y + (size - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(letter, tx, ty);

            if (!isRoom) {
                int dot = Math.max(8, size / 3);
                int dx = x + size - dot + 1;
                int dy = y + size - dot + 1;
                g2.setColor(Color.WHITE);
                g2.fillOval(dx - 1, dy - 1, dot + 2, dot + 2);
                g2.setColor(isOnline ? ONLINE_GREEN : OFFLINE_GRAY);
                g2.fillOval(dx, dy, dot, dot);
            }
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    private class ConversationListRenderer extends JPanel implements ListCellRenderer<String> {
        private final JLabel avatarLabel = new JLabel();
        private final JLabel nameLabel = new JLabel();
        private final JLabel unreadLabel = new JLabel();

        ConversationListRenderer() {
            super(new BorderLayout(10, 0));
            setBorder(new EmptyBorder(6, 12, 6, 12));
            nameLabel.setFont(BASE_FONT);
            unreadLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
            unreadLabel.setForeground(Color.WHITE);
            unreadLabel.setOpaque(true);
            unreadLabel.setBackground(UNREAD_RED);
            unreadLabel.setBorder(new EmptyBorder(2, 7, 2, 7));
            add(avatarLabel, BorderLayout.WEST);
            add(nameLabel, BorderLayout.CENTER);
            add(unreadLabel, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends String> list, String value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            boolean isRoom = ROOM_ALL.equals(value);
            boolean isOnline = !isRoom && onlineUsers.contains(value);
            int unread = unreadCounts.getOrDefault(value, 0);

            avatarLabel.setIcon(new AvatarIcon(value, isRoom, isOnline, 30));
            nameLabel.setText(value);
            unreadLabel.setVisible(unread > 0);
            unreadLabel.setText(String.valueOf(unread));

            if (isSelected) {
                setBackground(SELECTED_BG);
                nameLabel.setForeground(new Color(26, 115, 232));
                nameLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
            } else {
                setBackground(Color.WHITE);
                nameLabel.setForeground(new Color(33, 37, 41));
                nameLabel.setFont(BASE_FONT);
            }
            return this;
        }
    }
}

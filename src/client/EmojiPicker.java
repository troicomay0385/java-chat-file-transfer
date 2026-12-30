package client;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.text.BadLocationException;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowStateListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Bảng chọn 30 emoji phổ biến dùng phông Segoe UI Emoji (fallback Dialog nếu hệ điều hành không có).
 * Hỗ trợ:
 * - Giữ bảng mở để chọn nhiều emoji liên tiếp; chỉ tắt khi bấm ×, bấm ra ngoài, nhấn Esc hoặc kéo/thu nhỏ cửa sổ.
 * - Hàng "Dùng gần đây" (tối đa 6 emoji).
 * - Nút xóa nhanh 1 emoji / ký tự (⌫) xử lý đúng cặp surrogate UTF-16.
 */
public class EmojiPicker extends JPopupMenu {
    public static final String EMOJI_FONT_NAME = "Segoe UI Emoji";
    private static final Color BORDER_COLOR = new Color(203, 213, 225);
    private static final Color HOVER_BG = new Color(0xE8, 0xF0, 0xFE);
    private static final Color CLOSE_HOVER_BG = new Color(0xFE, 0xE2, 0xE2);
    private static final Color CLOSE_HOVER_FG = new Color(0xDC, 0x35, 0x45);
    private static final Color HEADER_TEXT = new Color(71, 85, 105);
    private static final Color SUBTLE_TEXT = new Color(100, 116, 139);
    private static final Color DIVIDER_COLOR = new Color(229, 231, 235);
    private static final int COLUMNS = 6;
    private static final int ROWS = 5;
    private static final int MAX_RECENT = 6;
    private static final long TOGGLE_SUPPRESS_MS = 400L;

    // 30 emoji Unicode 1 code point, hiển thị ổn định trên cả Segoe UI Emoji và Dialog (JDK 17)
    public static final String[] EMOJIS = {
            "\uD83D\uDE00", // grinning face
            "\uD83D\uDE01", // beaming face
            "\uD83D\uDE02", // face with tears of joy
            "\uD83E\uDD23", // rolling on the floor laughing
            "\uD83D\uDE03", // grinning face with big eyes
            "\uD83D\uDE04", // grinning face with smiling eyes
            "\uD83D\uDE05", // grinning face with sweat
            "\uD83D\uDE06", // grinning squinting face
            "\uD83D\uDE09", // winking face
            "\uD83D\uDE0A", // smiling face with smiling eyes
            "\uD83D\uDE0B", // face savoring food
            "\uD83D\uDE0E", // smiling face with sunglasses
            "\uD83D\uDE0D", // heart eyes
            "\uD83D\uDE18", // face blowing a kiss
            "\uD83D\uDE1C", // winking face with tongue
            "\uD83E\uDD14", // thinking face
            "\uD83D\uDE22", // crying face
            "\uD83D\uDE2D", // loudly crying face
            "\uD83D\uDE21", // pouting face
            "\uD83D\uDE31", // face screaming in fear
            "\uD83D\uDE34", // sleeping face
            "\uD83E\uDD17", // smiling face with open hands
            "\uD83D\uDE07", // smiling face with halo
            "\uD83D\uDC96", // sparkling heart
            "\uD83D\uDC4D", // thumbs up
            "\uD83D\uDC4E", // thumbs down
            "\uD83D\uDC4F", // clapping hands
            "\uD83D\uDE4F", // folded hands
            "\uD83C\uDF89", // party popper
            "\uD83D\uDD25"  // fire
    };

    // Chú thích tiếng Việt tương ứng với 30 emoji ở trên
    public static final String[] EMOJI_TOOLTIPS = {
            "Cười toe", "Cười rạng rỡ", "Cười ra nước mắt", "Cười lăn lộn", "Cười mắt to", "Cười tít mắt",
            "Cười đổ mồ hôi", "Cười nhăn mắt", "Nháy mắt", "Cười mỉm", "Ngon miệng", "Ngầu",
            "Mắt trái tim", "Hôn gió", "Lè lưỡi nháy mắt", "Suy nghĩ", "Khóc nhẹ", "Khóc lớn",
            "Tức giận", "Hoảng hốt", "Buồn ngủ", "Ôm", "Thiên thần", "Trái tim lấp lánh",
            "Thích", "Không thích", "Vỗ tay", "Cảm ơn / Chắp tay", "Chúc mừng", "Cháy / Tuyệt"
    };

    private static final Map<String, String> TOOLTIP_MAP = buildTooltipMap();
    private static final boolean HAS_SEGOE_UI_EMOJI = checkSegoeUiEmoji();

    private final Consumer<String> onEmojiSelected;
    private final List<String> recentEmojis = new ArrayList<>();
    private final JPanel recentSection = new JPanel(new BorderLayout(0, 2));
    private final JPanel recentRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
    private final Font emojiFont = createEmojiFont(20);

    private Component currentAnchor;
    private Window attachedWindow;
    private final ComponentAdapter windowMoveListener = new ComponentAdapter() {
        @Override
        public void componentMoved(ComponentEvent e) {
            if (isVisible()) {
                setVisible(false);
            }
        }

        @Override
        public void componentResized(ComponentEvent e) {
            if (isVisible()) {
                setVisible(false);
            }
        }

        @Override
        public void componentHidden(ComponentEvent e) {
            if (isVisible()) {
                setVisible(false);
            }
        }
    };
    private final WindowStateListener windowStateListener = e -> {
        if (isVisible()) {
            setVisible(false);
        }
    };

    private static Map<String, String> buildTooltipMap() {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < EMOJIS.length && i < EMOJI_TOOLTIPS.length; i++) {
            map.put(EMOJIS[i], EMOJI_TOOLTIPS[i]);
        }
        return map;
    }

    private static boolean checkSegoeUiEmoji() {
        String[] families = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        return Arrays.stream(families).anyMatch(name -> name.equalsIgnoreCase(EMOJI_FONT_NAME));
    }

    /** Tạo font chuyên hiển thị emoji (dùng cho nút mở bảng và các ô emoji). */
    public static Font createEmojiFont(int size) {
        return new Font(HAS_SEGOE_UI_EMOJI ? EMOJI_FONT_NAME : Font.DIALOG, Font.PLAIN, size);
    }

    /**
     * Tạo font cho ô nhập tin và bong bóng chat.
     * Lưu ý: trên JDK 17 Windows, đặt trực tiếp Segoe UI Emoji cho cả câu tiếng Việt sẽ làm các
     * nguyên âm có dấu (ă, đ, ệ, ơ, ư...) thành ô vuông; dùng Font.DIALOG giúp hiển thị đồng thời
     * cả tiếng Việt lẫn 30 emoji mà không bị lỗi ô vuông và giữ đúng vị trí con trỏ khi gõ.
     */
    public static Font createChatFont(int size) {
        return new Font(Font.DIALOG, Font.PLAIN, size);
    }

    public EmojiPicker(Consumer<String> onEmojiSelected) {
        this(onEmojiSelected, null);
    }

    public EmojiPicker(Consumer<String> onEmojiSelected, Runnable onDeleteRequested) {
        this.onEmojiSelected = onEmojiSelected;

        setBackground(Color.WHITE);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1, true),
                new EmptyBorder(4, 6, 6, 6)));

        JLabel title = new JLabel("Emoji");
        title.setFont(new Font("Segoe UI", Font.BOLD, 12));
        title.setForeground(HEADER_TEXT);

        JPanel headerButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        headerButtons.setOpaque(false);

        if (onDeleteRequested != null) {
            JButton deleteBtn = createHeaderButton("\u232B", createChatFont(13),
                    "Xóa 1 ký tự / emoji", HOVER_BG, HEADER_TEXT);
            deleteBtn.setPreferredSize(new Dimension(26, 22));
            deleteBtn.addActionListener(e -> onDeleteRequested.run());
            headerButtons.add(deleteBtn);
        }

        JButton closeBtn = createHeaderButton("\u00D7", new Font("Segoe UI", Font.BOLD, 15),
                "Đóng", CLOSE_HOVER_BG, CLOSE_HOVER_FG);
        closeBtn.setPreferredSize(new Dimension(24, 22));
        closeBtn.addActionListener(e -> setVisible(false));
        headerButtons.add(closeBtn);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, DIVIDER_COLOR),
                new EmptyBorder(2, 4, 4, 0)));
        header.add(title, BorderLayout.WEST);
        header.add(headerButtons, BorderLayout.EAST);

        // Khu vực "Dùng gần đây" (ẩn khi chưa chọn emoji nào)
        JLabel recentLabel = new JLabel("Gần đây");
        recentLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        recentLabel.setForeground(SUBTLE_TEXT);
        recentLabel.setBorder(new EmptyBorder(2, 4, 0, 0));

        recentRow.setBackground(Color.WHITE);
        recentSection.setBackground(Color.WHITE);
        recentSection.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, DIVIDER_COLOR),
                new EmptyBorder(0, 0, 4, 0)));
        recentSection.add(recentLabel, BorderLayout.NORTH);
        recentSection.add(recentRow, BorderLayout.CENTER);
        recentSection.setVisible(false);

        JPanel grid = new JPanel(new GridLayout(ROWS, COLUMNS, 2, 2));
        grid.setBackground(Color.WHITE);
        for (int i = 0; i < EMOJIS.length; i++) {
            grid.add(createEmojiButton(EMOJIS[i], i < EMOJI_TOOLTIPS.length ? EMOJI_TOOLTIPS[i] : null));
        }

        JPanel body = new JPanel(new BorderLayout(0, 4));
        body.setBackground(Color.WHITE);
        body.add(recentSection, BorderLayout.NORTH);
        body.add(grid, BorderLayout.CENTER);

        JPanel container = new JPanel(new BorderLayout(0, 4));
        container.setBackground(Color.WHITE);
        container.add(header, BorderLayout.NORTH);
        container.add(body, BorderLayout.CENTER);
        add(container);

        addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                detachWindowListeners();
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
                detachWindowListeners();
            }
        });
    }

    private JButton createHeaderButton(String text, Font font, String tooltip, Color hoverBg, Color hoverFg) {
        JButton btn = new JButton(text);
        btn.setUI(new BasicButtonUI());
        btn.setFont(font);
        btn.setForeground(HEADER_TEXT);
        btn.setToolTipText(tooltip);
        btn.setBorder(null);
        btn.setMargin(new Insets(0, 0, 0, 0));
        btn.setFocusPainted(false);
        btn.setFocusable(false);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(true);
        btn.setOpaque(true);
        btn.setBackground(Color.WHITE);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btn.setBackground(hoverBg);
                btn.setForeground(hoverFg);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                btn.setBackground(Color.WHITE);
                btn.setForeground(HEADER_TEXT);
            }
        });
        return btn;
    }

    private JButton createEmojiButton(String emoji, String tooltip) {
        JButton btn = new JButton(emoji);
        btn.setUI(new BasicButtonUI());
        btn.setFont(emojiFont);
        btn.setToolTipText(tooltip);
        btn.setPreferredSize(new Dimension(42, 38));
        btn.setBorder(null);
        btn.setMargin(new Insets(0, 0, 0, 0));
        btn.setFocusPainted(false);
        btn.setFocusable(false);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(true);
        btn.setOpaque(true);
        btn.setBackground(Color.WHITE);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btn.setBackground(HOVER_BG);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                btn.setBackground(Color.WHITE);
            }
        });
        btn.addActionListener(e -> {
            recordRecent(emoji);
            if (onEmojiSelected != null) {
                onEmojiSelected.accept(emoji);
            }
        });
        return btn;
    }

    private void recordRecent(String emoji) {
        boolean wasHidden = !recentSection.isVisible();
        recentEmojis.remove(emoji);
        recentEmojis.add(0, emoji);
        while (recentEmojis.size() > MAX_RECENT) {
            recentEmojis.remove(recentEmojis.size() - 1);
        }

        recentRow.removeAll();
        for (String recent : recentEmojis) {
            recentRow.add(createEmojiButton(recent, TOOLTIP_MAP.get(recent)));
        }
        recentSection.setVisible(true);
        recentRow.revalidate();
        recentRow.repaint();

        if (isVisible()) {
            pack();
            if (wasHidden && currentAnchor != null && currentAnchor.isShowing()) {
                // Dịch bảng lên trên mượt mà để không che nút emoji khi hàng "Gần đây" vừa xuất hiện
                Point loc = computePopupScreenLocation(currentAnchor, getPreferredSize());
                setLocation(loc.x, loc.y);
            }
        }
    }

    /** Danh sách emoji dùng gần đây (mới nhất đứng đầu). */
    public List<String> getRecentEmojis() {
        return List.copyOf(recentEmojis);
    }

    private void attachWindowListeners(Component anchor) {
        detachWindowListeners();
        Window win = SwingUtilities.getWindowAncestor(anchor);
        if (win != null) {
            attachedWindow = win;
            win.addComponentListener(windowMoveListener);
            win.addWindowStateListener(windowStateListener);
        }
    }

    private void detachWindowListeners() {
        if (attachedWindow != null) {
            attachedWindow.removeComponentListener(windowMoveListener);
            attachedWindow.removeWindowStateListener(windowStateListener);
            attachedWindow = null;
        }
    }

    private Point computePopupScreenLocation(Component anchor, Dimension pref) {
        int relX = anchor.getWidth() - pref.width;
        int relY = -pref.height - 6;

        Point screenPos = new Point(0, 0);
        SwingUtilities.convertPointToScreen(screenPos, anchor);
        int popupX = screenPos.x + relX;
        int popupY = screenPos.y + relY;

        GraphicsConfiguration gc = anchor.getGraphicsConfiguration();
        if (gc != null) {
            Rectangle bounds = gc.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            int minX = bounds.x + insets.left;
            int maxX = bounds.x + bounds.width - insets.right;
            int minY = bounds.y + insets.top;

            if (popupX < minX) {
                popupX = minX;
            } else if (popupX + pref.width > maxX) {
                popupX = maxX - pref.width;
            }
            if (popupY < minY) {
                popupY = screenPos.y + anchor.getHeight() + 6;
            }
        }
        return new Point(popupX, popupY);
    }

    /** Hiển thị bảng emoji phía trên nút kích hoạt, canh phải và kẹp trong biên màn hình. */
    public void showAbove(Component anchor) {
        currentAnchor = anchor;
        pack();
        Dimension pref = getPreferredSize();
        int x = anchor.getWidth() - pref.width;
        int y = -pref.height - 6;

        if (anchor.isShowing()) {
            Point screenPos = new Point(0, 0);
            SwingUtilities.convertPointToScreen(screenPos, anchor);
            Point clamped = computePopupScreenLocation(anchor, pref);
            x = clamped.x - screenPos.x;
            y = clamped.y - screenPos.y;
            attachWindowListeners(anchor);
        }
        show(anchor, x, y);
    }

    /** Chèn emoji vào đúng vị trí con trỏ (hoặc thay vùng đang chọn) trong ô nhập tin. */
    public static void insertEmoji(JTextField inputField, String emoji) {
        if (inputField == null || emoji == null) {
            return;
        }
        inputField.replaceSelection(emoji);
        inputField.requestFocusInWindow();
    }

    /** Xóa vùng đang chọn hoặc xóa trọn 1 ký tự / 1 emoji (cặp surrogate UTF-16) trước con trỏ. */
    public static void deleteBeforeCaret(JTextField inputField) {
        if (inputField == null) {
            return;
        }
        int selStart = inputField.getSelectionStart();
        int selEnd = inputField.getSelectionEnd();
        if (selStart != selEnd) {
            inputField.replaceSelection("");
            inputField.requestFocusInWindow();
            return;
        }
        int pos = inputField.getCaretPosition();
        if (pos <= 0) {
            inputField.requestFocusInWindow();
            return;
        }
        String text = inputField.getText();
        int start = pos - 1;
        if (start > 0
                && Character.isLowSurrogate(text.charAt(start))
                && Character.isHighSurrogate(text.charAt(start - 1))) {
            start--;
        }
        try {
            inputField.getDocument().remove(start, pos - start);
        } catch (BadLocationException ignored) {
        }
        inputField.requestFocusInWindow();
    }

    /** Tạo nút emoji cạnh ô nhập tin và gắn sẵn EmojiPicker. */
    public static JButton createToggleButton(JTextField inputField) {
        JButton button = new JButton("\uD83D\uDE0A");
        button.setUI(new BasicButtonUI());
        button.setFont(createEmojiFont(17));
        button.setToolTipText("Chọn emoji");
        button.setOpaque(true);
        button.setBackground(Color.WHITE);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1, true),
                new EmptyBorder(2, 6, 2, 6)));
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setPreferredSize(new Dimension(42, 34));
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                if (button.isEnabled()) {
                    button.setBackground(HOVER_BG);
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                button.setBackground(Color.WHITE);
            }
        });

        EmojiPicker picker = new EmojiPicker(
                emoji -> insertEmoji(inputField, emoji),
                () -> deleteBeforeCaret(inputField));
        AtomicLong dismissedOnButtonAt = new AtomicLong(0L);
        picker.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                dismissedOnButtonAt.set(0L);
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                if (button.getMousePosition() != null) {
                    dismissedOnButtonAt.set(System.currentTimeMillis());
                }
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
                if (button.getMousePosition() != null) {
                    dismissedOnButtonAt.set(System.currentTimeMillis());
                }
            }
        });
        button.addActionListener(e -> {
            long dismissed = dismissedOnButtonAt.getAndSet(0L);
            if (dismissed > 0L && System.currentTimeMillis() - dismissed < TOGGLE_SUPPRESS_MS) {
                return;
            }
            if (!picker.isVisible()) {
                picker.showAbove(button);
            } else {
                picker.setVisible(false);
            }
        });
        return button;
    }
}

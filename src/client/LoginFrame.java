package client;

import common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.IOException;

public class LoginFrame extends JFrame {
    private static final Color PRIMARY_BLUE = new Color(0x1A, 0x73, 0xE8);

    private final JTextField serverField = new JTextField("127.0.0.1:" + Protocol.DEFAULT_PORT);
    private final JTextField userField = new JTextField();
    private final JPasswordField passField = new JPasswordField();
    private final JButton loginButton = new JButton("Đăng nhập");
    private final JButton registerButton = new JButton("Đăng ký");
    private final JLabel statusLabel = new JLabel(" ");

    public LoginFrame() {
        super("Đăng nhập - Chat 1-1 & Truyền tệp");
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        JLabel titleLabel = new JLabel("Đăng nhập hệ thống Chat", SwingConstants.CENTER);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
        titleLabel.setForeground(PRIMARY_BLUE);
        titleLabel.setBorder(BorderFactory.createEmptyBorder(18, 16, 12, 16));

        Font labelFont = new Font("Segoe UI", Font.PLAIN, 14);
        Font inputFont = new Font("Segoe UI", Font.PLAIN, 15);
        var inputBorder = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(203, 213, 225), 1, true),
                BorderFactory.createEmptyBorder(6, 8, 6, 8));
        Dimension inputSize = new Dimension(280, 38);

        for (JTextField field : new JTextField[]{serverField, userField, passField}) {
            field.setFont(inputFont);
            field.setBorder(inputBorder);
            field.setPreferredSize(inputSize);
            field.setMinimumSize(inputSize);
        }
        passField.setEchoChar('•');

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 16, 8, 16);
        gbc.anchor = GridBagConstraints.WEST;

        String[] labels = {"Máy chủ (ip:port):", "Tên đăng nhập:", "Mật khẩu:"};
        JTextField[] fields = {serverField, userField, passField};
        for (int i = 0; i < labels.length; i++) {
            gbc.gridx = 0;
            gbc.gridy = i;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            JLabel lbl = new JLabel(labels[i]);
            lbl.setFont(labelFont);
            form.add(lbl, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            form.add(fields[i], gbc);
        }

        statusLabel.setForeground(Color.RED);
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        loginButton.setBackground(PRIMARY_BLUE);
        loginButton.setForeground(Color.WHITE);
        loginButton.setFont(new Font("Segoe UI", Font.BOLD, 15));
        loginButton.setFocusPainted(false);
        loginButton.setPreferredSize(new Dimension(0, 42));

        registerButton.setBackground(Color.WHITE);
        registerButton.setForeground(PRIMARY_BLUE);
        registerButton.setFont(new Font("Segoe UI", Font.BOLD, 15));
        registerButton.setBorder(BorderFactory.createLineBorder(PRIMARY_BLUE, 1, true));
        registerButton.setFocusPainted(false);
        registerButton.setPreferredSize(new Dimension(0, 42));

        JPanel btnRow = new JPanel(new GridLayout(1, 2, 10, 0));
        btnRow.add(loginButton);
        btnRow.add(registerButton);

        JPanel bottom = new JPanel(new BorderLayout(6, 8));
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 16, 18, 16));
        bottom.add(statusLabel, BorderLayout.NORTH);
        bottom.add(btnRow, BorderLayout.SOUTH);

        setLayout(new BorderLayout());
        add(titleLabel, BorderLayout.NORTH);
        add(form, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        pack();
        setMinimumSize(getSize());
        setSize(Math.max(480, getWidth()), Math.max(360, getHeight()));
        setResizable(true);
        setLocationRelativeTo(null);

        SwingUtilities.invokeLater(() -> {
            serverField.requestFocusInWindow();
            serverField.selectAll();
        });

        loginButton.addActionListener(e -> attemptLogin());
        registerButton.addActionListener(e -> showRegisterDialog());
        passField.addActionListener(e -> attemptLogin());
        userField.addActionListener(e -> passField.requestFocusInWindow());
    }

    private void showRegisterDialog() {
        JDialog dialog = new JDialog(this, "Đăng ký tài khoản", true);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JTextField regUser = new JTextField();
        JPasswordField regPass = new JPasswordField();
        JPasswordField regConfirm = new JPasswordField();
        regPass.setEchoChar('•');
        regConfirm.setEchoChar('•');

        Font labelFont = new Font("Segoe UI", Font.PLAIN, 14);
        Font inputFont = new Font("Segoe UI", Font.PLAIN, 15);
        var inputBorder = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(203, 213, 225), 1, true),
                BorderFactory.createEmptyBorder(6, 8, 6, 8));
        Dimension inputSize = new Dimension(240, 36);
        for (JTextField f : new JTextField[]{regUser, regPass, regConfirm}) {
            f.setFont(inputFont);
            f.setBorder(inputBorder);
            f.setPreferredSize(inputSize);
            f.setMinimumSize(inputSize);
        }

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 16, 8, 16);
        gbc.anchor = GridBagConstraints.WEST;

        String[] labels = {"Tên đăng nhập:", "Mật khẩu:", "Nhập lại mật khẩu:"};
        JTextField[] fields = {regUser, regPass, regConfirm};
        for (int i = 0; i < labels.length; i++) {
            gbc.gridx = 0;
            gbc.gridy = i;
            gbc.weightx = 0;
            gbc.fill = GridBagConstraints.NONE;
            JLabel lbl = new JLabel(labels[i]);
            lbl.setFont(labelFont);
            form.add(lbl, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            form.add(fields[i], gbc);
        }

        JLabel regStatus = new JLabel(" ");
        regStatus.setForeground(Color.RED);
        regStatus.setFont(new Font("Segoe UI", Font.PLAIN, 13));

        JButton submitBtn = new JButton("Đăng ký");
        submitBtn.setBackground(PRIMARY_BLUE);
        submitBtn.setForeground(Color.WHITE);
        submitBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        submitBtn.setFocusPainted(false);
        submitBtn.setPreferredSize(new Dimension(0, 38));

        JButton cancelBtn = new JButton("Hủy");
        cancelBtn.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        cancelBtn.setFocusPainted(false);
        cancelBtn.setPreferredSize(new Dimension(0, 38));

        JPanel btnRow = new JPanel(new GridLayout(1, 2, 10, 0));
        btnRow.add(submitBtn);
        btnRow.add(cancelBtn);

        JPanel bottom = new JPanel(new BorderLayout(6, 8));
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 16, 16, 16));
        bottom.add(regStatus, BorderLayout.NORTH);
        bottom.add(btnRow, BorderLayout.SOUTH);

        dialog.setLayout(new BorderLayout());
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(this);

        cancelBtn.addActionListener(e -> dialog.dispose());
        Runnable submitAction = () -> {
            String serverAddr = serverField.getText().trim();
            String u = regUser.getText().trim();
            String p = new String(regPass.getPassword());
            String c = new String(regConfirm.getPassword());

            if (serverAddr.isEmpty() || u.isEmpty() || p.isEmpty() || c.isEmpty()) {
                regStatus.setText("Vui lòng nhập đầy đủ thông tin.");
                return;
            }
            if (!p.equals(c)) {
                regStatus.setText("Mật khẩu nhập lại không khớp.");
                return;
            }

            String host = serverAddr;
            int port = Protocol.DEFAULT_PORT;
            int colon = serverAddr.lastIndexOf(':');
            if (colon > 0) {
                host = serverAddr.substring(0, colon).trim();
                try {
                    port = Integer.parseInt(serverAddr.substring(colon + 1).trim());
                } catch (NumberFormatException ex) {
                    regStatus.setText("Cổng máy chủ không hợp lệ.");
                    return;
                }
            }

            submitBtn.setEnabled(false);
            regStatus.setForeground(Color.DARK_GRAY);
            regStatus.setText("Đang đăng ký...");

            String finalHost = host;
            int finalPort = port;
            Thread t = new Thread(() -> {
                ClientConnection conn = null;
                try {
                    conn = new ClientConnection(finalHost, finalPort);
                    conn.sendLine(Protocol.CMD_REGISTER + " " + u + " " + p);
                    String resp = conn.readLineSync();
                    conn.close();
                    SwingUtilities.invokeLater(() -> {
                        if (Protocol.RESP_OK.equals(resp)) {
                            dialog.dispose();
                            userField.setText(u);
                            passField.setText("");
                            statusLabel.setForeground(new Color(0x16, 0xA3, 0x4A));
                            statusLabel.setText("Đăng ký thành công, hãy đăng nhập");
                            passField.requestFocusInWindow();
                        } else {
                            regStatus.setForeground(Color.RED);
                            regStatus.setText(mapRegisterError(resp));
                            submitBtn.setEnabled(true);
                        }
                    });
                } catch (IOException ex) {
                    if (conn != null) conn.close();
                    SwingUtilities.invokeLater(() -> {
                        regStatus.setForeground(Color.RED);
                        regStatus.setText("Lỗi kết nối: " + ex.getMessage());
                        submitBtn.setEnabled(true);
                    });
                }
            }, "RegisterWorker");
            t.setDaemon(true);
            t.start();
        };

        submitBtn.addActionListener(e -> submitAction.run());
        regConfirm.addActionListener(e -> submitAction.run());
        dialog.setVisible(true);
    }

    private static String mapRegisterError(String resp) {
        if (resp == null) return "Không nhận được phản hồi từ máy chủ.";
        if (resp.contains(Protocol.ERR_USER_EXISTS)) return "Tên đăng nhập đã tồn tại.";
        if (resp.contains(Protocol.ERR_BAD_NAME)) return "Tên phải dài 3-20 ký tự (chữ, số, _), không khoảng trắng.";
        if (resp.contains(Protocol.ERR_BAD_PASS)) return "Mật khẩu phải có ít nhất 4 ký tự.";
        return resp;
    }

    private void attemptLogin() {
        String serverAddr = serverField.getText().trim();
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());

        if (serverAddr.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            statusLabel.setText("Vui lòng nhập đầy đủ thông tin.");
            return;
        }

        String host = serverAddr;
        int port = Protocol.DEFAULT_PORT;
        int colon = serverAddr.lastIndexOf(':');
        if (colon > 0) {
            host = serverAddr.substring(0, colon).trim();
            try {
                port = Integer.parseInt(serverAddr.substring(colon + 1).trim());
            } catch (NumberFormatException ex) {
                statusLabel.setText("Cổng không hợp lệ.");
                return;
            }
        }

        loginButton.setEnabled(false);
        statusLabel.setForeground(Color.DARK_GRAY);
        statusLabel.setText("Đang kết nối...");

        String finalHost = host;
        int finalPort = port;
        Thread t = new Thread(() -> {
            ClientConnection conn = null;
            try {
                conn = new ClientConnection(finalHost, finalPort);
                conn.sendLine(Protocol.CMD_LOGIN + " " + user + " " + pass);
                String resp = conn.readLineSync();
                if (resp != null && resp.equals(Protocol.RESP_OK)) {
                    ClientConnection activeConn = conn;
                    SwingUtilities.invokeLater(() -> {
                        new ChatFrame(user, activeConn).setVisible(true);
                        dispose();
                    });
                    return;
                }
                String errMsg = resp != null ? resp : "Không nhận được phản hồi";
                conn.close();
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setForeground(Color.RED);
                    statusLabel.setText(errMsg);
                    loginButton.setEnabled(true);
                });
            } catch (IOException ex) {
                if (conn != null) {
                    conn.close();
                }
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setForeground(Color.RED);
                    statusLabel.setText("Lỗi kết nối: " + ex.getMessage());
                    loginButton.setEnabled(true);
                });
            }
        }, "LoginWorker");
        t.setDaemon(true);
        t.start();
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
            Font uiFont = new Font("Segoe UI", Font.PLAIN, 14);
            UIManager.getLookAndFeelDefaults().put("defaultFont", uiFont);
            for (Object key : UIManager.getLookAndFeelDefaults().keySet()) {
                if (key.toString().endsWith(".font")) {
                    UIManager.put(key, uiFont);
                }
            }
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new LoginFrame().setVisible(true));
    }
}


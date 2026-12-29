package client;

import common.FileTransfer;
import common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;

public class FileTransferDialog extends JDialog {
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel statusLabel = new JLabel("Đang chờ xác nhận...");
    private final JButton acceptBtn = new JButton("Chấp nhận");
    private final JButton rejectBtn = new JButton("Từ chối");

    /** Báo kết quả kiểm tra toàn vẹn của tệp nhận (gọi trên luồng Swing). */
    public interface ReceiveResultListener {
        void onIntact(String sha256Hex);

        void onCorrupted(String reason);
    }

    public FileTransferDialog(JFrame owner, String from, String offerId, long size, String filename,
                              ClientConnection connection, ReceiveResultListener onLogComplete) {
        super(owner, "Nhận tệp từ " + from, false);
        setSize(420, 200);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JPanel infoPanel = new JPanel(new GridLayout(4, 1, 4, 4));
        infoPanel.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        infoPanel.add(new JLabel("Người gửi: " + from));
        infoPanel.add(new JLabel("Tên tệp: " + filename));
        infoPanel.add(new JLabel("Dung lượng: " + formatSize(size)));
        infoPanel.add(statusLabel);

        progressBar.setStringPainted(true);
        JPanel progressPanel = new JPanel(new BorderLayout());
        progressPanel.setBorder(BorderFactory.createEmptyBorder(0, 12, 6, 12));
        progressPanel.add(progressBar, BorderLayout.CENTER);

        acceptBtn.setBackground(new Color(0x1A, 0x73, 0xE8));
        acceptBtn.setForeground(Color.WHITE);
        acceptBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        acceptBtn.setFocusPainted(false);

        rejectBtn.setBackground(new Color(0xE5, 0xE7, 0xEB));
        rejectBtn.setForeground(new Color(33, 37, 41));
        rejectBtn.setFocusPainted(false);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        btnPanel.add(acceptBtn);
        btnPanel.add(rejectBtn);

        acceptBtn.addActionListener(e -> handleAccept(owner, offerId, size, filename, connection, onLogComplete));
        rejectBtn.addActionListener(e -> {
            try {
                connection.sendLine(Protocol.CMD_FILE_REJECT + " " + offerId);
            } catch (IOException ignored) {
            }
            dispose();
        });

        setLayout(new BorderLayout());
        add(infoPanel, BorderLayout.NORTH);
        add(progressPanel, BorderLayout.CENTER);
        add(btnPanel, BorderLayout.SOUTH);
    }

    private void handleAccept(JFrame owner, String offerId, long size, String filename,
                              ClientConnection connection, ReceiveResultListener onLogComplete) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File(filename));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path savePath = chooser.getSelectedFile().toPath();

        acceptBtn.setEnabled(false);
        rejectBtn.setEnabled(false);
        statusLabel.setText("Đang mở cổng nhận tệp...");

        try {
            ServerSocket serverSocket = new ServerSocket(0);
            int port = serverSocket.getLocalPort();

            Thread recvThread = new Thread(() -> {
                try {
                    String sha256 = FileTransfer.receiveFile(serverSocket, offerId, size, savePath, (done, total) -> {
                        int pct = total == 0 ? 100 : (int) (done * 100 / total);
                        SwingUtilities.invokeLater(() -> {
                            progressBar.setValue(pct);
                            statusLabel.setText("Đang nhận: " + formatSize(done) + " / " + formatSize(total));
                        });
                    });
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setValue(100);
                        statusLabel.setText("Hoàn tất! Tệp nguyên vẹn, đã lưu: " + savePath.getFileName());
                        showCloseButton();
                        if (onLogComplete != null) {
                            onLogComplete.onIntact(sha256);
                        }
                    });
                } catch (FileTransfer.IntegrityException ex) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Tệp bị lỗi (SHA-256 không khớp), đã xóa tệp nhận");
                        statusLabel.setForeground(new Color(0xC6, 0x28, 0x28));
                        showCloseButton();
                        if (onLogComplete != null) {
                            onLogComplete.onCorrupted(ex.getMessage());
                        }
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Lỗi nhận tệp: " + ex.getMessage());
                        showCloseButton();
                    });
                }
            }, "SwingFileRecv-" + offerId);
            recvThread.setDaemon(true);
            recvThread.start();

            connection.sendLine(Protocol.CMD_FILE_ACCEPT + " " + offerId + " " + port);
        } catch (IOException ex) {
            statusLabel.setText("Lỗi: " + ex.getMessage());
            rejectBtn.setText("Đóng");
            rejectBtn.setEnabled(true);
        }
    }

    private void showCloseButton() {
        rejectBtn.setText("Đóng");
        rejectBtn.setEnabled(true);
        for (var al : rejectBtn.getActionListeners()) {
            rejectBtn.removeActionListener(al);
        }
        rejectBtn.addActionListener(ev -> dispose());
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        return String.format("%.2f MB", mb);
    }
}


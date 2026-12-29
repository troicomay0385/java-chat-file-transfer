package common;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Kênh dữ liệu truyền tệp trực tiếp giữa 2 client.
 *
 * <pre>
 * Người gửi  -> offerId (UTF) | size (long) | nội dung tệp (size byte) | SHA-256 (32 byte)
 * Người nhận -> ack (1 byte): 1 = tệp nguyên vẹn, 2 = tệp bị lỗi (mã băm không khớp)
 * </pre>
 */
public final class FileTransfer {

    public static final String HASH_ALGORITHM = "SHA-256";
    public static final int HASH_LENGTH = 32;
    public static final byte ACK_OK = 1;
    public static final byte ACK_CORRUPTED = 2;

    public interface ProgressListener {
        void onProgress(long transferredBytes, long totalBytes);
    }

    /** Tệp đã truyền hết nhưng mã SHA-256 bên nhận tính lại không khớp với bên gửi. */
    public static final class IntegrityException extends IOException {
        private static final long serialVersionUID = 1L;

        public IntegrityException(String message) {
            super(message);
        }
    }

    private FileTransfer() {
    }

    /**
     * Gửi tệp và mã SHA-256 của nó.
     *
     * @return mã SHA-256 (hex) của tệp, đã được người nhận xác nhận là khớp
     * @throws IntegrityException nếu người nhận báo mã băm không khớp
     */
    public static String sendFile(String host, int port, String offerId, Path filePath, ProgressListener listener)
            throws IOException {
        long fileSize = Files.size(filePath);
        MessageDigest digest = newDigest();
        try (Socket socket = new Socket(host, port);
             DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
             DataInputStream dis = new DataInputStream(socket.getInputStream());
             BufferedInputStream fis = new BufferedInputStream(Files.newInputStream(filePath))) {

            socket.setSoTimeout(30_000);
            dos.writeUTF(offerId);
            dos.writeLong(fileSize);

            byte[] buffer = new byte[Protocol.FILE_CHUNK_SIZE];
            long totalSent = 0;
            int read;
            while ((read = fis.read(buffer)) != -1) {
                dos.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                totalSent += read;
                if (listener != null) {
                    listener.onProgress(totalSent, fileSize);
                }
            }
            byte[] hash = digest.digest();
            dos.write(hash);
            dos.flush();

            byte ack = dis.readByte();
            if (ack == ACK_CORRUPTED) {
                throw new IntegrityException("Người nhận báo tệp bị lỗi (SHA-256 không khớp)");
            }
            if (ack != ACK_OK) {
                throw new IOException("Phản hồi xác nhận không hợp lệ từ người nhận");
            }
            return HexFormat.of().formatHex(hash);
        }
    }

    /**
     * Nhận tệp, tính lại SHA-256 và so với mã băm người gửi gửi kèm.
     * Nếu lỗi (mất kết nối hoặc mã băm không khớp) thì tệp nhận bị xóa.
     *
     * @return mã SHA-256 (hex) của tệp đã nhận
     * @throws IntegrityException nếu mã băm không khớp (tệp nhận đã bị xóa)
     */
    public static String receiveFile(ServerSocket serverSocket, String expectedOfferId, long expectedSize,
                                     Path destinationPath, ProgressListener listener) throws IOException {
        serverSocket.setSoTimeout(30_000);
        try (ServerSocket ss = serverSocket;
             Socket socket = ss.accept();
             DataInputStream dis = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {

            socket.setSoTimeout(30_000);
            String offerId = dis.readUTF();
            long size = dis.readLong();
            if (!expectedOfferId.equals(offerId) || size != expectedSize) {
                throw new IOException("Thông tin tệp không khớp offerId/size");
            }

            if (destinationPath.getParent() != null) {
                Files.createDirectories(destinationPath.getParent());
            }

            MessageDigest digest = newDigest();
            byte[] actualHash;
            try {
                // Đóng tệp trước khi so mã băm để có thể xóa ngay nếu lỗi (Windows không xóa được tệp đang mở).
                try (BufferedOutputStream fos = new BufferedOutputStream(Files.newOutputStream(destinationPath))) {
                    byte[] buffer = new byte[Protocol.FILE_CHUNK_SIZE];
                    long remaining = size;
                    long totalRead = 0;
                    while (remaining > 0) {
                        int toRead = (int) Math.min(buffer.length, remaining);
                        int read = dis.read(buffer, 0, toRead);
                        if (read == -1) {
                            throw new EOFException("Mất kết nối giữa chừng khi nhận tệp");
                        }
                        fos.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        remaining -= read;
                        totalRead += read;
                        if (listener != null) {
                            listener.onProgress(totalRead, size);
                        }
                    }
                }

                byte[] expectedHash = new byte[HASH_LENGTH];
                try {
                    dis.readFully(expectedHash);
                } catch (EOFException e) {
                    throw new EOFException("Mất kết nối trước khi nhận được mã SHA-256");
                }

                actualHash = digest.digest();
                if (!MessageDigest.isEqual(expectedHash, actualHash)) {
                    Files.deleteIfExists(destinationPath);
                    sendAckQuietly(dos, ACK_CORRUPTED);
                    throw new IntegrityException("Tệp bị lỗi: SHA-256 không khớp, đã xóa tệp nhận");
                }
            } catch (IOException e) {
                Files.deleteIfExists(destinationPath);
                throw e;
            }

            dos.writeByte(ACK_OK);
            dos.flush();
            return HexFormat.of().formatHex(actualHash);
        }
    }

    private static void sendAckQuietly(DataOutputStream dos, byte ack) {
        try {
            dos.writeByte(ack);
            dos.flush();
        } catch (IOException ignored) {
            // Người gửi đã ngắt thì không cần báo nữa; bên nhận vẫn báo lỗi toàn vẹn.
        }
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(HASH_ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM không hỗ trợ " + HASH_ALGORITHM, e);
        }
    }
}

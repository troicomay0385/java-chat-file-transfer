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

public final class FileTransfer {

    public interface ProgressListener {
        void onProgress(long transferredBytes, long totalBytes);
    }

    private FileTransfer() {
    }

    public static void sendFile(String host, int port, String offerId, Path filePath, ProgressListener listener)
            throws IOException {
        long fileSize = Files.size(filePath);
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
                totalSent += read;
                if (listener != null) {
                    listener.onProgress(totalSent, fileSize);
                }
            }
            dos.flush();

            byte ack = dis.readByte();
            if (ack != 1) {
                throw new IOException("Phản hồi xác nhận không hợp lệ từ người nhận");
            }
        }
    }

    public static void receiveFile(ServerSocket serverSocket, String expectedOfferId, long expectedSize,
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
                    remaining -= read;
                    totalRead += read;
                    if (listener != null) {
                        listener.onProgress(totalRead, size);
                    }
                }
                fos.flush();
            } catch (IOException e) {
                Files.deleteIfExists(destinationPath);
                throw e;
            }

            dos.writeByte(1);
            dos.flush();
        }
    }
}


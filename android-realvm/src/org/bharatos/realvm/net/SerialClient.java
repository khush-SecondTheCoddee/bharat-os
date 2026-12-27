package org.bharatos.realvm.net;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Real bidirectional TCP serial console client connected to QEMU's ttyAMA0 (-serial tcp:...).
 */
public final class SerialClient {
    public interface Listener {
        void onConnected(String endpoint);
        void onData(String text);
        void onClosed(String reason);
    }

    private Socket socket;
    private OutputStream out;
    private volatile boolean running = false;

    public boolean isConnected() {
        return running && socket != null && socket.isConnected() && !socket.isClosed();
    }

    public void connect(final String host, final int port, final Listener listener) {
        disconnect();
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    socket = new Socket();
                    socket.connect(new InetSocketAddress(host, port), 4500);
                    out = socket.getOutputStream();
                    listener.onConnected(host + ":" + port);

                    InputStream in = socket.getInputStream();
                    byte[] buf = new byte[4096];
                    while (running) {
                        int n = in.read(buf);
                        if (n <= 0) break;
                        String raw = new String(buf, 0, n, StandardCharsets.UTF_8);
                        // Clean basic ANSI cursor/color sequences for readable display
                        String clean = raw.replaceAll("\u001B\\[[0-9;?]*[a-zA-Z]", "")
                                .replace("\r", "");
                        listener.onData(clean);
                    }
                    listener.onClosed("Connection closed");
                } catch (Exception e) {
                    listener.onClosed(e.getMessage() == null ? e.toString() : e.getMessage());
                } finally {
                    disconnect();
                }
            }
        }).start();
    }

    public void sendLine(final String line) {
        sendRaw((line + "\n").getBytes(StandardCharsets.UTF_8));
    }

    public void sendRaw(final byte[] bytes) {
        if (!isConnected() || out == null || bytes == null || bytes.length == 0) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (SerialClient.this) {
                        if (out == null) return;
                        out.write(bytes);
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    public void disconnect() {
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
        out = null;
    }
}

package org.bharatos.realvm.net;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Pure-Java RFB 3.8 (VNC) client for QEMU -display vnc=127.0.0.1:0.
 * Negotiates Security None (1), sets 32-bit true-color RGBX pixel format,
 * requests Raw (0) framebuffer updates, and sends real pointer/key events.
 */
public final class VncClient {
    public interface Listener {
        void onConnected(int width, int height, String desktopName);
        void onFrameUpdated(int[] pixels, int width, int height);
        void onError(String message);
    }

    private Socket socket;
    private DataOutputStream out;
    private volatile boolean running = false;
    private int fbWidth = 0;
    private int fbHeight = 0;
    private int[] pixels;

    public boolean isConnected() {
        return running && socket != null && socket.isConnected() && !socket.isClosed();
    }

    public int getWidth() { return fbWidth; }
    public int getHeight() { return fbHeight; }

    public void connect(final String host, final int port, final Listener listener) {
        disconnect();
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    socket = new Socket();
                    socket.connect(new InetSocketAddress(host, port), 5000);
                    socket.setTcpNoDelay(true);
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    out = new DataOutputStream(socket.getOutputStream());

                    // 1. ProtocolVersion handshake
                    byte[] verBuf = new byte[12];
                    in.readFully(verBuf);
                    String serverVer = new String(verBuf, StandardCharsets.US_ASCII);
                    if (!serverVer.startsWith("RFB ")) {
                        throw new IllegalStateException("Not a VNC server: " + serverVer.trim());
                    }
                    out.write("RFB 003.008\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();

                    // 2. Security handshake (expect None = 1)
                    int numTypes = in.readUnsignedByte();
                    if (numTypes == 0) {
                        int reasonLen = in.readInt();
                        byte[] reason = new byte[Math.min(reasonLen, 1024)];
                        in.readFully(reason);
                        throw new IllegalStateException(new String(reason, StandardCharsets.UTF_8));
                    }
                    boolean hasNone = false;
                    for (int i = 0; i < numTypes; i++) {
                        int t = in.readUnsignedByte();
                        if (t == 1) hasNone = true;
                    }
                    if (!hasNone) {
                        throw new IllegalStateException("Server requires VNC auth (expected None=1)");
                    }
                    out.writeByte(1);
                    out.flush();

                    int secResult = in.readInt();
                    if (secResult != 0) {
                        throw new IllegalStateException("VNC security rejected: " + secResult);
                    }

                    // 3. ClientInit (shared = 1)
                    out.writeByte(1);
                    out.flush();

                    // 4. ServerInit
                    fbWidth = in.readUnsignedShort();
                    fbHeight = in.readUnsignedShort();
                    byte[] pixFmtSkip = new byte[16];
                    in.readFully(pixFmtSkip);
                    int nameLen = in.readInt();
                    byte[] nameBytes = new byte[Math.min(Math.max(0, nameLen), 512)];
                    in.readFully(nameBytes);
                    String desktopName = new String(nameBytes, StandardCharsets.UTF_8);

                    pixels = new int[fbWidth * fbHeight];
                    for (int i = 0; i < pixels.length; i++) pixels[i] = 0xFF000000;

                    // 5. SetPixelFormat: 32bpp, depth 24, little-endian, true-color, R@16, G@8, B@0
                    out.writeByte(0); // msg type SetPixelFormat
                    out.write(new byte[3]); // padding
                    out.writeByte(32); // bits-per-pixel
                    out.writeByte(24); // depth
                    out.writeByte(0);  // big-endian = false (little-endian)
                    out.writeByte(1);  // true-color = true
                    out.writeShort(255); // red-max
                    out.writeShort(255); // green-max
                    out.writeShort(255); // blue-max
                    out.writeByte(16); // red-shift
                    out.writeByte(8);  // green-shift
                    out.writeByte(0);  // blue-shift
                    out.write(new byte[3]); // padding

                    // 6. SetEncodings: Raw (0) only for zero-dependency reliability
                    out.writeByte(2); // SetEncodings
                    out.writeByte(0); // padding
                    out.writeShort(1); // 1 encoding
                    out.writeInt(0);   // Raw encoding
                    out.flush();

                    listener.onConnected(fbWidth, fbHeight, desktopName);

                    // 7. Request full initial frame, then incremental loop
                    requestUpdate(false);

                    while (running) {
                        int msgType = in.readUnsignedByte();
                        if (msgType == 0) { // FramebufferUpdate
                            in.readUnsignedByte(); // padding
                            int numRects = in.readUnsignedShort();
                            for (int r = 0; r < numRects; r++) {
                                int rx = in.readUnsignedShort();
                                int ry = in.readUnsignedShort();
                                int rw = in.readUnsignedShort();
                                int rh = in.readUnsignedShort();
                                int enc = in.readInt();
                                if (enc == 0) {
                                    byte[] raw = new byte[rw * rh * 4];
                                    in.readFully(raw);
                                    int idx = 0;
                                    for (int y = 0; y < rh; y++) {
                                        int dstY = ry + y;
                                        if (dstY < 0 || dstY >= fbHeight) { idx += rw * 4; continue; }
                                        int rowBase = dstY * fbWidth;
                                        for (int x = 0; x < rw; x++) {
                                            int dstX = rx + x;
                                            int b = raw[idx] & 0xFF;
                                            int g = raw[idx + 1] & 0xFF;
                                            int red = raw[idx + 2] & 0xFF;
                                            idx += 4;
                                            if (dstX >= 0 && dstX < fbWidth) {
                                                pixels[rowBase + dstX] = 0xFF000000 | (red << 16) | (g << 8) | b;
                                            }
                                        }
                                    }
                                } else {
                                    throw new IllegalStateException("Unsupported VNC encoding: " + enc);
                                }
                            }
                            listener.onFrameUpdated(pixels, fbWidth, fbHeight);
                            requestUpdate(true);
                        } else if (msgType == 1) { // SetColourMapEntries
                            in.readUnsignedByte();
                            in.readUnsignedShort();
                            int count = in.readUnsignedShort();
                            in.skipBytes(count * 6);
                        } else if (msgType == 2) { // Bell
                            // ignore
                        } else if (msgType == 3) { // ServerCutText
                            in.readFully(new byte[3]);
                            int len = in.readInt();
                            in.skipBytes(Math.max(0, len));
                        }
                    }
                } catch (Exception e) {
                    if (running) {
                        listener.onError(e.getMessage() == null ? e.toString() : e.getMessage());
                    }
                } finally {
                    disconnect();
                }
            }
        }).start();
    }

    private synchronized void requestUpdate(boolean incremental) throws Exception {
        if (out == null || !running) return;
        out.writeByte(3); // FramebufferUpdateRequest
        out.writeByte(incremental ? 1 : 0);
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(fbWidth);
        out.writeShort(fbHeight);
        out.flush();
    }

    public void sendPointer(final int buttonMask, final int x, final int y) {
        if (!isConnected()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (VncClient.this) {
                        if (out == null) return;
                        out.writeByte(5); // PointerEvent
                        out.writeByte(buttonMask);
                        out.writeShort(Math.max(0, Math.min(fbWidth - 1, x)));
                        out.writeShort(Math.max(0, Math.min(fbHeight - 1, y)));
                        out.flush();
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    public void sendKeySym(final int keysym, final boolean down) {
        if (!isConnected()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (VncClient.this) {
                        if (out == null) return;
                        out.writeByte(4); // KeyEvent
                        out.writeByte(down ? 1 : 0);
                        out.writeShort(0);
                        out.writeInt(keysym);
                        out.flush();
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    public void sendKeyCombo(final int modifierKeysym, final int keysym) {
        if (!isConnected()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (VncClient.this) {
                        if (out == null) return;
                        writeKeyLocked(modifierKeysym, true);
                        writeKeyLocked(keysym, true);
                        writeKeyLocked(keysym, false);
                        writeKeyLocked(modifierKeysym, false);
                        out.flush();
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    public void sendText(final String text) {
        if (!isConnected() || text == null || text.isEmpty()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (VncClient.this) {
                        if (out == null) return;
                        for (int i = 0; i < text.length(); i++) {
                            int ks = text.charAt(i);
                            if (ks == '\n') ks = 0xFF0D;
                            else if (ks == '\t') ks = 0xFF09;
                            writeKeyLocked(ks, true);
                            writeKeyLocked(ks, false);
                        }
                        out.flush();
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void writeKeyLocked(int keysym, boolean down) throws Exception {
        out.writeByte(4); // KeyEvent
        out.writeByte(down ? 1 : 0);
        out.writeShort(0);
        out.writeInt(keysym);
    }

    public void disconnect() {
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {}
        socket = null;
        out = null;
    }
}

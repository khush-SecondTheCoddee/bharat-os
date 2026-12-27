package org.bharatos.realvm.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.bharatos.realvm.net.VncClient;

/**
 * Hardware-accelerated VNC framebuffer display view with touch-to-pointer coordinate mapping.
 */
public final class VncSurfaceView extends View {
    private Bitmap frameBitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dstRect = new RectF();
    private VncClient client;
    private String placeholder = "Tap CONNECT to view live QEMU VNC framebuffer (port 5900)";

    public VncSurfaceView(Context ctx) {
        super(ctx);
        setBackgroundColor(0xFF04060A);
        textPaint.setColor(0xFF94A7C2);
        textPaint.setTextSize(34f);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void attachClient(VncClient client) {
        this.client = client;
    }

    public void setPlaceholder(String msg) {
        this.placeholder = msg;
        postInvalidate();
    }

    public void updateFrame(int[] pixels, int w, int h) {
        if (frameBitmap == null || frameBitmap.getWidth() != w || frameBitmap.getHeight() != h) {
            frameBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
        frameBitmap.setPixels(pixels, 0, w, 0, 0, w, h);
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (frameBitmap == null) {
            float pad = getResources().getDisplayMetrics().density * 28f;
            float maxW = Math.max(120f, getWidth() - pad * 2f);
            float ts = getResources().getDisplayMetrics().density * 13.5f;
            textPaint.setTextSize(ts);
            String[] words = placeholder.split("\\s+");
            java.util.List<String> lines = new java.util.ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (String w : words) {
                String test = cur.length() == 0 ? w : cur + " " + w;
                if (textPaint.measureText(test) > maxW && cur.length() > 0) {
                    lines.add(cur.toString());
                    cur = new StringBuilder(w);
                } else {
                    cur = new StringBuilder(test);
                }
            }
            if (cur.length() > 0) lines.add(cur.toString());
            float lineH = ts * 1.45f;
            float y = getHeight() / 2f - ((lines.size() - 1) * lineH) / 2f;
            for (String line : lines) {
                canvas.drawText(line, getWidth() / 2f, y, textPaint);
                y += lineH;
            }
            return;
        }
        float vw = getWidth();
        float vh = getHeight();
        float bw = frameBitmap.getWidth();
        float bh = frameBitmap.getHeight();
        float scale = Math.min(vw / bw, vh / bh);
        float dw = bw * scale;
        float dh = bh * scale;
        float left = (vw - dw) / 2f;
        float top = (vh - dh) / 2f;
        dstRect.set(left, top, left + dw, top + dh);
        canvas.drawBitmap(frameBitmap, null, dstRect, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (client == null || !client.isConnected() || frameBitmap == null || dstRect.width() <= 0) {
            return super.onTouchEvent(event);
        }
        float nx = (event.getX() - dstRect.left) / dstRect.width();
        float ny = (event.getY() - dstRect.top) / dstRect.height();
        int vx = Math.round(nx * frameBitmap.getWidth());
        int vy = Math.round(ny * frameBitmap.getHeight());
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            client.sendPointer(1, vx, vy);
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            client.sendPointer(0, vx, vy);
            return true;
        }
        return super.onTouchEvent(event);
    }
}

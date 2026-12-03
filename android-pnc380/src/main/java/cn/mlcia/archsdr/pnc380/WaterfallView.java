package cn.mlcia.archsdr.pnc380;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

final class WaterfallView extends View {
    private final Paint paint = new Paint();
    private Bitmap front;
    private Bitmap back;
    private float zoom = 1f;
    private long selectedFrequency;

    WaterfallView(Context context) {
        super(context);
        paint.setFilterBitmap(false);
    }

    void setZoom(float value) {
        zoom = Math.max(1f, Math.min(16f, value));
    }

    void setSelectedFrequency(long frequency) {
        selectedFrequency = frequency;
    }

    void clear() {
        resetBitmaps();
        invalidate();
    }

    void addFrame(SpectrumFrame frame) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0 || frame == null || frame.levels.length == 0) return;
        ensureBitmaps(width, height);
        Canvas canvas = new Canvas(back);
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(front, 0, 1, null);

        int count = frame.levels.length;
        int visibleCount = Math.max(64, (int) (count / zoom));
        visibleCount = Math.min(count, visibleCount);
        int startIndex = Math.max(0, (count - visibleCount) / 2);
        for (int x = 0; x < width; x++) {
            int start = startIndex + (int) ((long) x * visibleCount / width);
            int end = startIndex + (int) ((long) (x + 1) * visibleCount / width);
            if (end <= start) end = start + 1;
            end = Math.min(count, end);
            float level = -140f;
            for (int i = start; i < end; i++) level = Math.max(level, frame.levels[i]);
            paint.setColor(colorForLevel(level));
            canvas.drawRect(x, 0, x + 1, 1, paint);
        }
        Bitmap swap = front;
        front = back;
        back = swap;
        invalidate();
    }

    private void ensureBitmaps(int width, int height) {
        if (front != null && front.getWidth() == width && front.getHeight() == height
                && back != null && back.getWidth() == width && back.getHeight() == height) return;
        resetBitmaps();
        front = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        back = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        new Canvas(front).drawColor(Color.BLACK);
        new Canvas(back).drawColor(Color.BLACK);
    }

    private void resetBitmaps() {
        if (front != null) front.recycle();
        if (back != null) back.recycle();
        front = null;
        back = null;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        resetBitmaps();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (front != null) canvas.drawBitmap(front, 0, 0, paint);
        else canvas.drawColor(Color.BLACK);
        if (selectedFrequency > 0) {
            paint.setColor(Color.rgb(255, 170, 55));
            float x = getWidth() / 2f;
            canvas.drawRect(x - 1, 0, x + 1, getHeight(), paint);
        }
    }

    private int colorForLevel(float level) {
        float t = Math.max(0f, Math.min(1f, (level + 120f) / 90f));
        if (t < 0.25f) return blend(Color.BLACK, Color.rgb(20, 55, 130), t / 0.25f);
        if (t < 0.50f) return blend(Color.rgb(20, 55, 130), Color.rgb(20, 185, 210), (t - 0.25f) / 0.25f);
        if (t < 0.75f) return blend(Color.rgb(20, 185, 210), Color.rgb(245, 220, 45), (t - 0.50f) / 0.25f);
        return blend(Color.rgb(245, 220, 45), Color.rgb(235, 55, 35), (t - 0.75f) / 0.25f);
    }

    private int blend(int from, int to, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.rgb(r, g, b);
    }

    @Override protected void onDetachedFromWindow() {
        resetBitmaps();
        super.onDetachedFromWindow();
    }
}

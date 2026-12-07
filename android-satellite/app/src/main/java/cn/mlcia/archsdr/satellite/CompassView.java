package cn.mlcia.archsdr.satellite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

public final class CompassView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private float magneticHeading = 0f;
    private float magneticDeclination = 0f;
    private float targetAzimuth = 0f;
    private boolean hasTarget = false;

    public CompassView(Context context) { this(context, null); }
    public CompassView(Context context, AttributeSet attrs) { super(context, attrs); init(); }

    private void init() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
    }

    public void setAngles(float magneticHeading, float magneticDeclination, float satelliteAzimuth, boolean hasSatellite) {
        this.magneticHeading = magneticHeading;
        this.magneticDeclination = magneticDeclination;
        this.targetAzimuth = satelliteAzimuth;
        this.hasTarget = hasSatellite;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - 28f;
        float trueHeading = magneticHeading + magneticDeclination;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(Color.rgb(72, 82, 96));
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setColor(Color.rgb(44, 52, 64));
        canvas.drawCircle(cx, cy, radius * 0.7f, paint);
        canvas.drawCircle(cx, cy, radius * 0.36f, paint);

        textPaint.setTextSize(Math.max(15f, radius * 0.14f));
        textPaint.setColor(Color.rgb(235, 242, 250));
        drawCardinal(canvas, cx, cy, radius * 0.82f, "北", trueHeading, 0);
        drawCardinal(canvas, cx, cy, radius * 0.82f, "东", trueHeading, 90);
        drawCardinal(canvas, cx, cy, radius * 0.82f, "南", trueHeading, 180);
        drawCardinal(canvas, cx, cy, radius * 0.82f, "西", trueHeading, 270);

        drawNorthMarker(canvas, cx, cy, radius, trueHeading, 0, Color.rgb(42, 215, 255), "真北");
        drawNorthMarker(canvas, cx, cy, radius, trueHeading, magneticDeclination, Color.rgb(255, 184, 77), "磁北");

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(245, 245, 247));
        canvas.drawCircle(cx, cy, 5f, paint);
        if (hasTarget) {
            float radians = (float) Math.toRadians(targetAzimuth - trueHeading - 90);
            float length = radius * 0.72f;
            float x = cx + (float) Math.cos(radians) * length;
            float y = cy + (float) Math.sin(radians) * length;
            arrow.reset();
            arrow.moveTo(x, y);
            arrow.lineTo(cx + (float) Math.cos(radians + 2.6) * 18f, cy + (float) Math.sin(radians + 2.6) * 18f);
            arrow.lineTo(cx + (float) Math.cos(radians - 2.6) * 18f, cy + (float) Math.sin(radians - 2.6) * 18f);
            arrow.close();
            paint.setColor(Color.rgb(10, 132, 255));
            canvas.drawPath(arrow, paint);
            canvas.drawLine(cx, cy, x, y, paint);
        }
        textPaint.setTextSize(Math.max(12f, radius * 0.10f));
        textPaint.setColor(Color.rgb(142, 142, 147));
        canvas.drawText(String.format(java.util.Locale.US, "真北朝向 %03.0f°", (trueHeading + 360f) % 360f), cx, cy + radius + 20f, textPaint);
    }

    private void drawCardinal(Canvas canvas, float cx, float cy, float radius, String label, float heading, float azimuth) {
        double radians = Math.toRadians(azimuth - heading - 90);
        float x = cx + (float) Math.cos(radians) * radius;
        float y = cy + (float) Math.sin(radians) * radius;
        canvas.drawText(label, x, y + textPaint.getTextSize() / 3f, textPaint);
    }

    private void drawNorthMarker(Canvas canvas, float cx, float cy, float radius, float heading, float azimuth, int color, String label) {
        double radians = Math.toRadians(azimuth - heading - 90);
        float x = cx + (float) Math.cos(radians) * radius;
        float y = cy + (float) Math.sin(radians) * radius;
        textPaint.setColor(color);
        textPaint.setTextSize(Math.max(10f, radius * 0.08f));
        canvas.drawText(label, x, y - 10f, textPaint);
    }
}

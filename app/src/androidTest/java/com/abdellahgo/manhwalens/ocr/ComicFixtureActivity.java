package com.abdellahgo.manhwalens.ocr;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

/** Synthetic reader in the test APK, also launchable without instrumentation. */
public final class ComicFixtureActivity extends Activity {
    static final RectF[] AREAS = {
        new RectF(50, 55, 470, 224), new RectF(491, 175, 870, 315), new RectF(137, 410, 765, 565)
    };
    static final String[][] LINES = {
        {"Nous partons", "ce soir."}, {"Attends-moi !"}, {"Où allons-nous ?"}
    };
    static final float[] SIZES = {49, 47, 52};
    static final int[] COLORS = {0xFFECF1DD, 0xFFF9E2B6, 0xFF14232D};
    static final int[] INKS = {Color.BLACK, Color.BLACK, Color.WHITE};

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().getBooleanExtra("secure", false)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        setContentView(new View(this) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                if (getIntent().getBooleanExtra("smart", false)) {
                    canvas.drawColor(0xFF243344);
                    float scale = Math.min(getWidth() / 900f, getHeight() / 990f);
                    canvas.save();
                    canvas.scale(scale, scale);
                    drawSmart(canvas);
                    canvas.restore();
                    return;
                }
                canvas.drawColor(0xFF26313F);
                float scale = Math.min(getWidth() / 900f, getHeight() / 650f);
                canvas.save();
                canvas.translate((getWidth() - 900 * scale) / 2, (getHeight() - 650 * scale) / 2);
                canvas.scale(scale, scale);
                for (int i = 0; i < AREAS.length; i++) {
                    RectF area = AREAS[i];
                    paint.setColor(COLORS[i]);
                    canvas.drawRoundRect(area, 18, 18, paint);
                    paint.setColor(INKS[i]);
                    paint.setTextSize(SIZES[i]);
                    paint.setTextAlign(Paint.Align.CENTER);
                    float spacing = SIZES[i] * 1.07f;
                    float baseline = area.centerY() - (paint.ascent() + paint.descent()) / 2
                        - spacing * (LINES[i].length - 1) / 2;
                    for (int line = 0; line < LINES[i].length; line++) {
                        canvas.drawText(LINES[i][line], area.centerX(), baseline + spacing * line, paint);
                    }
                }
                canvas.restore();
            }
        });
    }

    static void drawSmart(Canvas canvas) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawColor(0xFF243344);
        p.setColor(0xFFF9F8FC);
        canvas.drawRect(0, 0, 900, 128, p);
        p.setColor(0xFFF2F1EE);
        canvas.drawRect(0, 896, 900, 990, p);
        drawText(canvas, p, "m.exemple.fr/lecture-", 72, 53, 32, Color.BLACK);
        drawText(canvas, p, "Menu", 711, 55, 27, Color.BLACK);
        drawText(canvas, p, "E Ep. 1", 80, 101, 28, Color.BLACK);
        drawText(canvas, p, "98", 738, 103, 26, Color.BLACK);
        drawText(canvas, p, "EXEMPLES.FR", 542, 556, 28, 0xFF9CA8B1);
        drawText(canvas, p, "n", 841, 518, 16, 0xFFE1E2E9);
        drawText(canvas, p, "m.exemples.fr/fr/a A", 102, 941, 30, Color.BLACK);
        drawText(canvas, p, "42", 733, 942, 25, Color.BLACK);
        p.setColor(0xFFF6DFAD);
        canvas.drawRoundRect(52, 150, 410, 278, 26, 26, p);
        p.setColor(0xFF101A22);
        canvas.drawRoundRect(432, 166, 867, 291, 26, 26, p);
        drawText(canvas, p, "Hé, toi !", 105, 235, 51, Color.BLACK);
        drawText(canvas, p, "YA", 545, 246, 51, 0xFFF0E8F7);
        drawText(canvas, p, "98 ans.", 231, 385, 43, 0xFFEBCCBD);
        drawText(canvas, p, "… !", 614, 722, 50, Color.WHITE);
        drawText(canvas, p, "CRAC !", 91, 685, 53, 0xFFFFCE98);
        drawText(canvas, p, "Je te vois.", -13, 835, 54, Color.WHITE);
    }

    private static void drawText(Canvas canvas, Paint p, String text, int x, int y, int size, int color) {
        p.setColor(color);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(size);
        canvas.drawText(text, x, y, p);
    }
}

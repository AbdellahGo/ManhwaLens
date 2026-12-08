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
}

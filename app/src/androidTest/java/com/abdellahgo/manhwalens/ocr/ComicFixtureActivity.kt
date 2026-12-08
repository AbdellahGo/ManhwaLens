package com.abdellahgo.manhwalens.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

internal data class Bubble(
    val area: RectF,
    val lines: List<String>,
    val size: Float,
    val color: Int = Color.WHITE,
    val ink: Int = Color.BLACK,
    val font: Typeface = Typeface.DEFAULT,
)

internal data class ComicFixture(
    val name: String,
    val bubbles: List<Bubble>,
    val width: Int = 900,
    val height: Int = 650,
    val background: Int = 0xFF26313F.toInt(),
) {
    fun draw(canvas: Canvas) {
        canvas.drawColor(background)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (bubble in bubbles) {
            paint.color = bubble.color
            canvas.drawRoundRect(bubble.area, 18f, 18f, paint)
            paint.color = bubble.ink
            paint.typeface = bubble.font
            paint.textSize = bubble.size
            paint.textAlign = Paint.Align.CENTER
            val spacing = bubble.size * 1.07f
            val baseline = bubble.area.centerY() - (paint.ascent() + paint.descent()) / 2 -
                spacing * (bubble.lines.size - 1) / 2
            bubble.lines.forEachIndexed { index, text ->
                canvas.drawText(text, bubble.area.centerX(), baseline + spacing * index, paint)
            }
        }
    }

    fun bitmap() = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        draw(Canvas(this))
    }
}

internal val liveFixture = ComicFixture("dark_panel", ComicFixtureActivity.AREAS.indices.map { index ->
    Bubble(
        ComicFixtureActivity.AREAS[index],
        ComicFixtureActivity.LINES[index].toList(),
        ComicFixtureActivity.SIZES[index],
        ComicFixtureActivity.COLORS[index],
        ComicFixtureActivity.INKS[index],
    )
})

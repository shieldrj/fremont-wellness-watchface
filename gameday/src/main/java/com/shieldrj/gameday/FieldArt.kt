package com.shieldrj.gameday

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint.Align
import android.graphics.Paint.Style
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Paint as Brush

/**
 * Everything on the field that depends on the game. The grass, the lines, our end zone and the dark panel are
 * field.png in the :bengals face, and the face draws the time itself at x 320, y 184. The places here must
 * match that picture (art/faces.html, layer bengals-field).
 *
 * We always drive up. A yard is 2.88 px, and our goal line is at y 384.
 */
object FieldArt {
    private const val WHITE = 0xFFF6EE
    private const val LANE = 128f
    private const val MIDDLE = 320f
    private fun y(yards: Int) = 384f - yards * 2.88f

    private var fonts: Pair<Typeface, Typeface>? = null
    private fun fonts(context: Context) = fonts ?: context.applicationContext.resources
        .let { it.getFont(R.font.barlow_bold) to it.getFont(R.font.barlow_semibold) }.also { fonts = it }

    private fun fill(color: Int, alpha: Int = 255) = Brush(Brush.ANTI_ALIAS_FLAG).apply {
        this.color = color or (alpha shl 24)
    }

    private fun line(color: Int, width: Float) = fill(color).apply { style = Style.STROKE; strokeWidth = width }

    private fun Canvas.words(text: String, x: Float, y: Float, size: Float, color: Int, font: Typeface, room: Float = 244f) {
        val brush = fill(color).apply { typeface = font; textSize = size; textAlign = Align.CENTER }
        val width = brush.measureText(text)
        if (width > room) brush.textSize = size * room / width
        drawText(text, x, y, brush)
    }

    private fun Canvas.logo(bitmap: Bitmap?, x: Float, y: Float, size: Float): Boolean {
        bitmap ?: return false
        drawBitmap(bitmap, null, RectF(x - size / 2, y - size / 2, x + size / 2, y + size / 2), Brush(Brush.FILTER_BITMAP_FLAG))
        return true
    }

    private fun Canvas.football(x: Float, y: Float, scale: Float, upright: Boolean, asleep: Boolean = false) {
        save()
        translate(x, y)
        if (upright) rotate(-90f)
        scale(scale, scale)
        val skin = Path().apply { moveTo(-15f, 0f); cubicTo(-9f, -10f, 9f, -10f, 15f, 0f); cubicTo(9f, 10f, -9f, 10f, -15f, 0f); close() }
        drawPath(skin, fill(if (asleep) 0 else 0x9A4A1F))
        val laces = line(if (asleep) 0x8D8580 else WHITE, 1.7f)
        drawPath(skin, laces)
        drawLine(-6f, 0f, 6f, 0f, laces)
        for (i in -1..1) drawLine(i * 3.5f, -3f, i * 3.5f, 3f, laces)
        restore()
    }

    private fun Canvas.timeouts(left: Int, y: Float, color: Int) {
        for (i in 0..2) {
            val x = 232f + i * 19f
            drawRoundRect(x, y, x + 14f, y + 5f, 2.5f, 2.5f, fill(color, if (i < left) 255 else 70))
        }
    }

    fun draw(context: Context, canvas: Canvas, game: Game?, touchdown: Boolean) = with(canvas) {
        val (bold, semi) = fonts(context)
        if (game == null) {
            words("Bengals", MIDDLE, 272f, 46f, WHITE, bold)
            return@with
        }
        val (us, them) = game.us to game.them
        val theirZone = if (touchdown) Paint.ORANGE else Paint.endZone(them)
        val onZone = if (Paint.brightness(theirZone) > 0.6 || touchdown) 0x0A0908 else WHITE
        val ourLogo = Logos.get(context, us)
        val theirLogo = Logos.get(context, them)
        drawRect(0f, 0f, 480f, 93.5f, fill(theirZone))

        if (game.phase == Phase.BEFORE) {
            if (!logo(theirLogo, 240f, 50f, 78f)) words(them.abbr, 240f, 70f, 56f, onZone, bold)
            if (!logo(ourLogo, 186f, 428f, 62f)) words(us.abbr, 186f, 440f, 34f, Paint.ORANGE, bold)
            words(us.record, 278f, 442f, 42f, WHITE, bold, 90f)
            logo(ourLogo, 106f, 240f, 138f)
            words(game.matchup, MIDDLE, 274f, 42f, WHITE, bold)
            return@with
        }

        // Each score in its own end zone, with the ball beside the team that has it.
        if (!logo(theirLogo, 182f, 54f, 62f)) words(them.abbr, 182f, 68f, 34f, onZone, bold, 60f)
        words("${them.score}", 260f, 83f, 74f, onZone, bold)
        if (!logo(ourLogo, 182f, 426f, 62f)) words(us.abbr, 182f, 438f, 34f, Paint.ORANGE, bold, 60f)
        words("${us.score}", 260f, 451f, 72f, WHITE, bold)
        if (game.phase == Phase.LIVE) {
            timeouts(them.timeouts, 16f, onZone)
            timeouts(us.timeouts, 461f, Paint.ORANGE)
            when (game.ourBall) {
                true -> football(322f, 426f, 0.95f, false)
                false -> football(322f, 58f, 0.95f, false)
                null -> Unit
            }
        }

        if (touchdown) {
            logo(ourLogo, 106f, 240f, 138f)
            words("TOUCH", MIDDLE, 268f, 84f, Paint.ORANGE, bold)
            words("DOWN", MIDDLE, 344f, 84f, Paint.ORANGE, bold)
            return@with
        }

        if (game.clock.isEmpty()) {
            words(game.period, MIDDLE, 234f, 40f, Paint.ORANGE, bold)
        } else {
            words(game.period, 254f, 234f, 40f, Paint.ORANGE, bold, 100f)
            words(game.clock, 366f, 234f, 40f, WHITE, bold, 120f)
        }
        drawLine(216f, 254f, 424f, 254f, line(0x55625A, 2f))

        if (game.phase == Phase.FINAL) {
            val result = when {
                us.score > them.score -> "${us.name} win"
                us.score < them.score -> "${them.name} win"
                else -> "Tie game"
            }
            words(result, MIDDLE, 308f, 48f, WHITE, bold)
            words(us.record, MIDDLE, 346f, 32f, 0xC7D3CA, semi)
            logo(ourLogo, 106f, 240f, 138f)
            return@with
        }

        words(game.headline, MIDDLE, 308f, 56f, WHITE, bold)
        words(game.spot, MIDDLE, 346f, 32f, 0xC7D3CA, semi)
        val ball = game.ball
        if (ball == null) {
            logo(ourLogo, 106f, 240f, 138f)
            return@with
        }
        val color = if (game.ourBall == true) Paint.ORANGE else Paint.onGrass(Paint.endZone(them))
        for (yards in listOf(20, 40, 50, 60, 80)) {
            words("${minOf(yards, 100 - yards)}", 58f, y(yards) + 9, 26f, 0x8A998F, bold)
        }
        game.driveStart?.let { start ->
            drawRect(LANE - 15, minOf(y(start), y(ball)), LANE + 15, maxOf(y(start), y(ball)), fill(color, 200))
            drawLine(LANE - 15, y(start), LANE + 15, y(start), line(color, 5f))
        }
        game.firstDown?.let { drawLine(0f, y(it), 186f, y(it), line(0xFFD23E, 5f)) }
        football(LANE, y(ball), 1.35f, true)
    }

    /** Wrist down: thin and dim, to save the battery and the screen. The face draws the time at x 300, y 236. */
    fun drawAsleep(context: Context, canvas: Canvas, game: Game?) = with(canvas) {
        val (_, semi) = fonts(context)
        val dim = 0x8D8580
        val ours = 0xB9451B
        game ?: return@with
        // Midfield stops short of the time.
        for (yards in listOf(0, 50, 100)) drawLine(0f, y(yards), if (yards == 50) 160f else 480f, y(yards), line(0x4C5A50, 2f))
        if (game.phase == Phase.BEFORE) {
            words(game.them.abbr, 240f, 76f, 54f, dim, semi)
            words("${game.us.abbr} ${game.us.record}", 240f, 440f, 48f, ours, semi)
            words(game.kickoffText(java.time.ZonedDateTime.now()), 300f, 284f, 32f, dim, semi, 260f)
            return@with
        }
        words("${game.them.abbr} ${game.them.score}", 240f, 76f, 54f, dim, semi)
        words("${game.us.abbr} ${game.us.score}", 240f, 440f, 54f, ours, semi)
        words("${game.period}  ${game.clock}".trim(), 300f, 286f, 36f, dim, semi)
        if (game.phase == Phase.LIVE) words(game.headline, 300f, 326f, 32f, dim, semi)
        game.ball?.let { football(96f, y(it), 1.2f, true, asleep = true) }
    }
}

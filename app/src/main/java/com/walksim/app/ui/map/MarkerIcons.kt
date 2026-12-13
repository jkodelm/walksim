package com.walksim.app.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.acos

object MarkerIcons {
    fun teardrop(cx: Float, cy: Float, r: Float, tipY: Float): Path {
        val alpha = Math.toDegrees(acos((r / (tipY - cy)).toDouble().coerceIn(-1.0, 1.0))).toFloat()
        return Path().apply {
            fillType = Path.FillType.WINDING
            moveTo(cx, tipY)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 90f + alpha, 360f - 2 * alpha, false)
            close()
        }
    }

    private fun opaque(color: Int) = color or 0xFF000000.toInt()

    fun pin(d: Float, color: Int): Bitmap {
        val w = (26 * d).toInt()
        val h = (34 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = 2.5f * d
        val r = w / 2f - stroke
        val cx = w / 2f
        val cy = r + stroke
        val shape = teardrop(cx, cy, r, h - stroke)
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = stroke; strokeJoin = Paint.Join.ROUND })
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = opaque(color); style = Paint.Style.FILL })
        c.drawCircle(cx, cy, r * 0.38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE })
        return bmp
    }

    fun distancePin(d: Float, number: Int): Bitmap {
        val w = (26 * d).toInt()
        val h = (34 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = 2.5f * d
        val r = w / 2f - stroke
        val cx = w / 2f
        val cy = r + stroke
        val shape = teardrop(cx, cy, r, h - stroke)
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = stroke; strokeJoin = Paint.Join.ROUND })
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL })
        val label = number.coerceIn(1, 99).toString()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = (if (label.length >= 2) 9.5f else 11.5f) * d
        }
        val fm = textPaint.fontMetrics
        c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        return bmp
    }

    fun flag(d: Float, color: Int): Bitmap {
        val w = (28 * d).toInt()
        val h = (32 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val poleX = w * FLAG_POLE_U
        val half = 1.2f * d
        val pole = Path().apply { addRect(poleX - half, 3 * d, poleX + half, h - 2 * d, Path.Direction.CW) }
        val pennant = Path().apply {
            moveTo(poleX, 3 * d)
            lineTo(w - 3 * d, 9.5f * d)
            lineTo(poleX, 16 * d)
            close()
        }
        val union = Path().apply { op(pole, pennant, Path.Op.UNION) }
        c.drawPath(union, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3.5f * d; strokeJoin = Paint.Join.ROUND })
        c.drawPath(pole, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.rgb(40, 40, 40) })
        c.drawPath(pennant, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = opaque(color) })
        return bmp
    }

    const val FLAG_POLE_U = 0.2f

    fun photo(d: Float): Bitmap {
        val w = (31 * d).toInt()
        val h = (40 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = 2.5f * d
        val r = w / 2f - stroke
        val cx = w / 2f
        val cy = r + stroke
        val shape = teardrop(cx, cy, r, h - stroke)
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = stroke; strokeJoin = Paint.Join.ROUND })
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 40); style = Paint.Style.FILL })
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val bw = r * 1.05f
        val bh = r * 0.72f
        c.drawRoundRect(RectF(cx - bw / 2, cy - bh / 2 + 0.6f * d, cx + bw / 2, cy + bh / 2 + 0.6f * d), 2 * d, 2 * d, white)
        c.drawRect(cx - bw * 0.18f, cy - bh / 2 - 1.6f * d, cx + bw * 0.18f, cy - bh / 2 + 0.8f * d, white)
        c.drawCircle(cx, cy + 0.6f * d, bh * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 40) })
        return bmp
    }
}

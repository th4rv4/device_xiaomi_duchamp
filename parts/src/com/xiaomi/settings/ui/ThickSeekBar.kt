/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.SeekBar
import com.xiaomi.settings.R

/**
 * Thick filled slider: a full-height rounded track, a filled part up to the current value
 * and a short handle bar just inside the end of the fill. Touch handling stays the stock
 * SeekBar one, so SeekBarPreference keeps working with it.
 */
class ThickSeekBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : SeekBar(context, attrs) {

    private val density = resources.displayMetrics.density
    private val endRadius = 8f * density
    private val handleWidth = 4f * density
    private val handleInset = 10f * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.m3_surface_container_highest)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.m3_primary)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.m3_on_primary)
    }

    private val rect = RectF()
    private val path = Path()

    init {
        thumb = null
        progressDrawable = null
        background = null
        splitTrack = false
        setPadding(0, 0, 0, 0)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = h / 2f
        val alpha = if (isEnabled) 255 else 97

        trackPaint.alpha = alpha
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radius, radius, trackPaint)

        val range = (max - min).coerceAtLeast(1)
        val fraction = ((progress - min).toFloat() / range).coerceIn(0f, 1f)
        // Never narrower than the handle area, so the lowest value still shows a pill.
        val fillEnd = (w * fraction).coerceIn(h, w)

        val right = if (fillEnd >= w) radius else endRadius
        path.reset()
        rect.set(0f, 0f, fillEnd, h)
        path.addRoundRect(
            rect,
            floatArrayOf(radius, radius, right, right, right, right, radius, radius),
            Path.Direction.CW
        )
        fillPaint.alpha = alpha
        canvas.drawPath(path, fillPaint)

        val handleH = h * 0.5f
        val hx = (fillEnd - handleInset - handleWidth).coerceAtLeast(handleInset)
        rect.set(hx, (h - handleH) / 2f, hx + handleWidth, (h + handleH) / 2f)
        handlePaint.alpha = alpha
        canvas.drawRoundRect(rect, handleWidth / 2f, handleWidth / 2f, handlePaint)
    }
}

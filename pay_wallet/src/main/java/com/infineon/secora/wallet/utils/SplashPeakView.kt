// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: SplashPeakView.kt is a custom FrameLayout used on the splash screen.
 * It fills its area with the teal brand colour and cuts a "V" shaped notch into the top edge,
 * and it clips its child views to that shape.
 **/
package com.infineon.secora.wallet.utils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.infineon.secora.wallet.R

/**
 * A FrameLayout that draws a teal panel whose top edge dips down into a "V" shape.
 *
 * The shape is drawn behind the children, and the children are clipped to the same shape,
 * so nothing is shown inside the notch at the top of the view.
 *
 * @param context The context the view is running in.
 * @param attrs The attributes of the XML tag that is inflating the view.
 * @param defStyleAttr An attribute in the current theme that supplies default style values.
 */
class SplashPeakView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Paint used to fill the panel with the teal brand colour. */
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.tealGreen)
        style = Paint.Style.FILL
    }

    /** The panel outline. It is rebuilt whenever the size of the view changes. */
    private val path = Path()

    /** Depth of the "V" notch, in dp. Increase it to make the notch deeper. */
    private val peakHeightDp = 72f

    /** Depth of the "V" notch in pixels for the current screen density. */
    private val peakHeightPx: Float
        get() = peakHeightDp * resources.displayMetrics.density

    init {
        setBackgroundColor(Color.TRANSPARENT)
        // A ViewGroup does not call onDraw() by default, and this view draws its own shape.
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    /**
     * Builds the panel outline for the current width and height.
     *
     * The top edge starts at the top-left corner, dips down to the bottom of the notch
     * at 40% of the width, and goes back up to the top-right corner. The notch is never
     * deeper than the view itself.
     */
    private fun createShapePath() {
        val peakHeight = peakHeightPx.coerceAtMost(height.toFloat())
        val centerX = width * 0.40f

        path.reset()
        path.moveTo(0f, 0f)
        path.lineTo(centerX, peakHeight)
        path.lineTo(width.toFloat(), 0f)
        path.lineTo(width.toFloat(), height.toFloat())
        path.lineTo(0f, height.toFloat())
        path.close()
    }

    /**
     * Called when the size of the view changes. Rebuilds the outline for the new size.
     *
     * @param w The new width of the view.
     * @param h The new height of the view.
     * @param oldw The previous width of the view.
     * @param oldh The previous height of the view.
     */
    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        createShapePath()
    }

    /**
     * Draws the teal panel behind the child views.
     *
     * @param canvas The canvas the panel is drawn on.
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }

    /**
     * Draws the child views, clipped to the panel outline so they stay inside the "V" shape.
     *
     * @param canvas The canvas the children are drawn on.
     */
    override fun dispatchDraw(canvas: Canvas) {
        val saveCount = canvas.save()
        canvas.clipPath(path)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveCount)
    }
}

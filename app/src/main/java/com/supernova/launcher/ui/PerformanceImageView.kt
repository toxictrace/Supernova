package com.supernova.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import com.supernova.launcher.PerformanceLogger

// Measures icon drawing in drawer tiles and frequent-app rows.
class PerformanceImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    override fun onDraw(canvas: Canvas) {
        PerformanceLogger.measure("drawer.item.icon_draw") {
            super.onDraw(canvas)
        }
    }
}

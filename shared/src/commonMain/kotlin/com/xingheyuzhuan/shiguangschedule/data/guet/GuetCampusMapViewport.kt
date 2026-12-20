package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.math.min

/** guet.32: local image coordinates only; never geographic coordinates or navigation. */
data class GuetCampusMapViewport(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun transform(zoom: Float, panX: Float, panY: Float, width: Float, height: Float): GuetCampusMapViewport {
        if (!zoom.isFinite() || zoom <= 0f || !panX.isFinite() || !panY.isFinite() ||
            !width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return this
        val nextScale = (scale * zoom).coerceIn(1f, 6f)
        if (nextScale == 1f) return GuetCampusMapViewport()
        val fit = min(width / IMAGE_WIDTH, height / IMAGE_HEIGHT)
        val maxX = ((IMAGE_WIDTH * fit * nextScale - width) / 2f).coerceAtLeast(0f)
        val maxY = ((IMAGE_HEIGHT * fit * nextScale - height) / 2f).coerceAtLeast(0f)
        val ratio = nextScale / scale
        return GuetCampusMapViewport(nextScale,
            (x * ratio + panX).coerceIn(-maxX, maxX),
            (y * ratio + panY).coerceIn(-maxY, maxY))
    }

    companion object {
        const val IMAGE_WIDTH = 3981f
        const val IMAGE_HEIGHT = 4609f
        const val DATA_DATE = "2023-07-01"
    }
}

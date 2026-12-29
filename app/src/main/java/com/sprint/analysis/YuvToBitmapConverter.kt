package com.sprint.analysis

import java.nio.ByteBuffer

internal data class YuvPlane(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int,
)

internal data class YuvCropRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun isValidWithin(width: Int, height: Int): Boolean =
        left >= 0 && top >= 0 && right > left && bottom > top && right <= width && bottom <= height
}

internal enum class YuvColorStandard {
    BT601,
    BT709,
    BT2020,
}

internal enum class YuvColorRange {
    LIMITED,
    FULL,
}

internal object YuvToBitmapConverter {
    fun resolveCrop(
        width: Int,
        height: Int,
        imageCrop: YuvCropRect?,
        formatCrop: YuvCropRect?,
    ): YuvCropRect {
        require(width > 0 && height > 0) { "Invalid YUV image dimensions ${width}x$height" }
        val full = YuvCropRect(0, 0, width, height)
        if (imageCrop != null && imageCrop != full && imageCrop.isValidWithin(width, height)) {
            return imageCrop
        }
        if (formatCrop != null && formatCrop != full && formatCrop.isValidWithin(width, height)) {
            return formatCrop
        }
        return full
    }

    fun convertToArgb(
        y: YuvPlane,
        u: YuvPlane,
        v: YuvPlane,
        width: Int,
        height: Int,
        crop: YuvCropRect? = null,
        colorStandard: YuvColorStandard = YuvColorStandard.BT601,
        colorRange: YuvColorRange = YuvColorRange.LIMITED,
        output: IntArray? = null,
    ): IntArray {
        require(width > 0 && height > 0) { "Invalid YUV image dimensions ${width}x$height" }
        val activeCrop = crop ?: YuvCropRect(0, 0, width, height)
        require(activeCrop.isValidWithin(width, height)) { "YUV crop exceeds the image" }
        val pixelCount = activeCrop.width.toLong() * activeCrop.height.toLong()
        require(pixelCount <= Int.MAX_VALUE) { "YUV crop is too large" }
        val target = output ?: IntArray(pixelCount.toInt())
        require(target.size >= pixelCount) { "Output array is smaller than the cropped image" }
        require(y.rowStride > 0 && u.rowStride > 0 && v.rowStride > 0) {
            "YUV row strides must be positive"
        }
        require(y.pixelStride > 0 && u.pixelStride > 0 && v.pixelStride > 0) {
            "YUV pixel strides must be positive"
        }

        val coefficients = coefficients(colorStandard, colorRange)
        val yBuffer = y.buffer.duplicate()
        val uBuffer = u.buffer.duplicate()
        val vBuffer = v.buffer.duplicate()
        val yOrigin = yBuffer.position()
        val uOrigin = uBuffer.position()
        val vOrigin = vBuffer.position()
        val yOffset = if (colorRange == YuvColorRange.LIMITED) 16 else 0
        var outputIndex = 0

        for (sourceY in activeCrop.top until activeCrop.bottom) {
            val yRow = yOrigin + sourceY * y.rowStride
            val uRow = uOrigin + (sourceY / 2) * u.rowStride
            val vRow = vOrigin + (sourceY / 2) * v.rowStride
            for (sourceX in activeCrop.left until activeCrop.right) {
                val luma = (yBuffer.get(yRow + sourceX * y.pixelStride).toInt() and 0xFF) - yOffset
                val chromaX = sourceX / 2
                val cb = (uBuffer.get(uRow + chromaX * u.pixelStride).toInt() and 0xFF) - 128
                val cr = (vBuffer.get(vRow + chromaX * v.pixelStride).toInt() and 0xFF) - 128
                val scaledLuma = coefficients.luma * luma
                val red = channel(scaledLuma + coefficients.redV * cr)
                val green = channel(
                    scaledLuma - coefficients.greenU * cb - coefficients.greenV * cr,
                )
                val blue = channel(scaledLuma + coefficients.blueU * cb)
                target[outputIndex++] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return target
    }

    private fun channel(value: Int): Int = ((value + ROUNDING) shr COEFFICIENT_BITS).coerceIn(0, 255)

    private fun coefficients(standard: YuvColorStandard, range: YuvColorRange): ColorCoefficients =
        when (range) {
            YuvColorRange.LIMITED -> when (standard) {
                YuvColorStandard.BT601 -> ColorCoefficients(1192, 1635, 400, 832, 2066)
                YuvColorStandard.BT709 -> ColorCoefficients(1192, 1836, 218, 547, 2166)
                YuvColorStandard.BT2020 -> ColorCoefficients(1192, 1719, 191, 666, 2192)
            }
            YuvColorRange.FULL -> when (standard) {
                YuvColorStandard.BT601 -> ColorCoefficients(1024, 1436, 352, 731, 1815)
                YuvColorStandard.BT709 -> ColorCoefficients(1024, 1613, 191, 478, 1900)
                YuvColorStandard.BT2020 -> ColorCoefficients(1024, 1509, 168, 584, 1921)
            }
        }

    private data class ColorCoefficients(
        val luma: Int,
        val redV: Int,
        val greenU: Int,
        val greenV: Int,
        val blueU: Int,
    )

    private const val COEFFICIENT_BITS = 10
    private const val ROUNDING = 1 shl (COEFFICIENT_BITS - 1)
}

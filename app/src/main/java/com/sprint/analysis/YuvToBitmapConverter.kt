package com.sprint.analysis

import java.nio.ByteBuffer
import kotlin.math.floor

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
        validateStrides(y, u, v)
        val reader = PixelReader(y, u, v, colorStandard, colorRange)
        var outputIndex = 0
        for (sourceY in activeCrop.top until activeCrop.bottom) {
            for (sourceX in activeCrop.left until activeCrop.right) {
                target[outputIndex++] = reader.readArgb(sourceX, sourceY)
            }
        }
        return target
    }

    fun convertToArgbTarget(
        y: YuvPlane,
        u: YuvPlane,
        v: YuvPlane,
        width: Int,
        height: Int,
        crop: YuvCropRect,
        outWidth: Int,
        outHeight: Int,
        rotationDegrees: Int,
        colorStandard: YuvColorStandard = YuvColorStandard.BT601,
        colorRange: YuvColorRange = YuvColorRange.LIMITED,
        output: IntArray,
    ): IntArray {
        require(width > 0 && height > 0) { "Invalid YUV image dimensions ${width}x$height" }
        require(outWidth > 0 && outHeight > 0) { "Invalid target dimensions ${outWidth}x$outHeight" }
        require(crop.isValidWithin(width, height)) { "YUV crop exceeds the image" }
        val pixelCount = outWidth.toLong() * outHeight.toLong()
        require(output.size >= pixelCount) { "Output array is smaller than the target image" }
        val rotation = ((rotationDegrees % 360) + 360) % 360
        require(rotation % 90 == 0) { "Rotation must be a multiple of 90 degrees" }
        validateStrides(y, u, v)
        val reader = PixelReader(y, u, v, colorStandard, colorRange)
        val rotatedWidth = if (rotation % 180 == 0) crop.width else crop.height
        val rotatedHeight = if (rotation % 180 == 0) crop.height else crop.width

        for (targetY in 0 until outHeight) {
            val rotatedV = (targetY + 0.5) * (rotatedHeight.toDouble() / outHeight)
            for (targetX in 0 until outWidth) {
                val rotatedU = (targetX + 0.5) * (rotatedWidth.toDouble() / outWidth)
                val sourceX: Double
                val sourceY: Double
                when (rotation) {
                    0 -> {
                        sourceX = rotatedU
                        sourceY = rotatedV
                    }
                    90 -> {
                        sourceX = rotatedV
                        sourceY = crop.height - rotatedU
                    }
                    180 -> {
                        sourceX = crop.width - rotatedU
                        sourceY = crop.height - rotatedV
                    }
                    else -> {
                        sourceX = crop.width - rotatedV
                        sourceY = rotatedU
                    }
                }
                val cropX = floor(sourceX).toInt().coerceIn(0, crop.width - 1)
                val cropY = floor(sourceY).toInt().coerceIn(0, crop.height - 1)
                output[targetY * outWidth + targetX] = reader.readArgb(
                    crop.left + cropX,
                    crop.top + cropY,
                )
            }
        }
        return output
    }

    private fun validateStrides(y: YuvPlane, u: YuvPlane, v: YuvPlane) {
        require(y.rowStride > 0 && u.rowStride > 0 && v.rowStride > 0) {
            "YUV row strides must be positive"
        }
        require(y.pixelStride > 0 && u.pixelStride > 0 && v.pixelStride > 0) {
            "YUV pixel strides must be positive"
        }
    }

    private class PixelReader(
        y: YuvPlane,
        u: YuvPlane,
        v: YuvPlane,
        colorStandard: YuvColorStandard,
        colorRange: YuvColorRange,
    ) {
        private val yPlane = y
        private val uPlane = u
        private val vPlane = v
        private val yBuffer = y.buffer.duplicate()
        private val uBuffer = u.buffer.duplicate()
        private val vBuffer = v.buffer.duplicate()
        private val yOrigin = yBuffer.position()
        private val uOrigin = uBuffer.position()
        private val vOrigin = vBuffer.position()
        private val yOffset = if (colorRange == YuvColorRange.LIMITED) 16 else 0
        private val coefficients = coefficients(colorStandard, colorRange)

        fun readArgb(sourceX: Int, sourceY: Int): Int {
            val yRow = yOrigin + sourceY * yPlane.rowStride
            val uRow = uOrigin + (sourceY / 2) * uPlane.rowStride
            val vRow = vOrigin + (sourceY / 2) * vPlane.rowStride
            val luma = (yBuffer.get(yRow + sourceX * yPlane.pixelStride).toInt() and 0xFF) - yOffset
            val chromaX = sourceX / 2
            val cb = (uBuffer.get(uRow + chromaX * uPlane.pixelStride).toInt() and 0xFF) - 128
            val cr = (vBuffer.get(vRow + chromaX * vPlane.pixelStride).toInt() and 0xFF) - 128
            val scaledLuma = coefficients.luma * luma
            val red = channel(scaledLuma + coefficients.redV * cr)
            val green = channel(
                scaledLuma - coefficients.greenU * cb - coefficients.greenV * cr,
            )
            val blue = channel(scaledLuma + coefficients.blueU * cb)
            return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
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

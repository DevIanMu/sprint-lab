package com.sprint.analysis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class YuvToBitmapConverterTest {
    @Test
    fun limitedBt601ConvertsReferenceColors() {
        val colors = listOf(
            ColorSample("black", 16, 128, 128, 0, 0, 0),
            ColorSample("white", 235, 128, 128, 255, 255, 255),
            ColorSample("gray", 126, 128, 128, 128, 128, 128),
            ColorSample("red", 81, 90, 240, 255, 0, 0),
            ColorSample("green", 145, 54, 34, 0, 255, 0),
            ColorSample("blue", 41, 240, 110, 0, 0, 255),
        )

        colors.forEach { color ->
            val pixels = convertUniformColor(color, YuvColorStandard.BT601, YuvColorRange.LIMITED)

            pixels.forEach { pixel -> color.assertMatches(pixel) }
        }
    }

    @Test
    fun fullBt601ConvertsReferenceColors() {
        val colors = listOf(
            ColorSample("black", 0, 128, 128, 0, 0, 0),
            ColorSample("white", 255, 128, 128, 255, 255, 255),
            ColorSample("gray", 126, 128, 128, 126, 126, 126),
            ColorSample("red", 76, 85, 255, 255, 0, 0),
            ColorSample("green", 150, 44, 21, 0, 255, 0),
            ColorSample("blue", 29, 255, 107, 0, 0, 255),
        )

        colors.forEach { color ->
            val pixels = convertUniformColor(color, YuvColorStandard.BT601, YuvColorRange.FULL)

            pixels.forEach { pixel -> color.assertMatches(pixel) }
        }
    }

    @Test
    fun limitedBt709UsesHighDefinitionColorCoefficients() {
        val red = ColorSample("BT.709 red", 63, 102, 240, 255, 0, 0)

        val pixels = convertUniformColor(red, YuvColorStandard.BT709, YuvColorRange.LIMITED)

        pixels.forEach { pixel -> red.assertMatches(pixel) }
    }

    @Test
    fun paddedRowStridesDoNotShiftFollowingRows() {
        val y = ByteBuffer.wrap(
            byteArrayOf(
                50, 100, 7, 7, 7, 7,
                150.toByte(), 200.toByte(), 7, 7, 7, 7,
            ),
        )
        val u = ByteBuffer.wrap(byteArrayOf(128.toByte(), 7, 7, 7))
        val v = ByteBuffer.wrap(byteArrayOf(128.toByte(), 7, 7, 7))

        val pixels = YuvToBitmapConverter.convertToArgb(
            y = YuvPlane(y, rowStride = 6, pixelStride = 1),
            u = YuvPlane(u, rowStride = 4, pixelStride = 1),
            v = YuvPlane(v, rowStride = 4, pixelStride = 1),
            width = 2,
            height = 2,
            colorRange = YuvColorRange.FULL,
        )

        assertArrayEquals(
            intArrayOf(gray(50), gray(100), gray(150), gray(200)),
            pixels,
        )
    }

    @Test
    fun nv12SemiPlanarChromaUsesPixelStrideAndPlanePositions() {
        val chroma = ByteBuffer.wrap(byteArrayOf(90, 240.toByte()))
        val red = ColorSample("NV12 red", 81, 90, 240, 255, 0, 0)

        val pixels = convertSemiPlanar(chroma, uPosition = 0, vPosition = 1)

        pixels.forEach { pixel -> red.assertMatches(pixel) }
    }

    @Test
    fun nv21SemiPlanarChromaUsesPixelStrideAndPlanePositions() {
        val chroma = ByteBuffer.wrap(byteArrayOf(240.toByte(), 90))
        val red = ColorSample("NV21 red", 81, 90, 240, 255, 0, 0)

        val pixels = convertSemiPlanar(chroma, uPosition = 1, vPosition = 0)

        pixels.forEach { pixel -> red.assertMatches(pixel) }
    }

    @Test
    fun oddCropMapsLumaAndSubsampledChromaIntoReusableOutput() {
        val yBytes = ByteArray(16) { 126 }
        yBytes[1 + 1 * 4] = 76
        yBytes[2 + 1 * 4] = 150.toByte()
        yBytes[1 + 2 * 4] = 29
        yBytes[2 + 2 * 4] = 126
        val output = IntArray(4)

        val pixels = YuvToBitmapConverter.convertToArgb(
            y = YuvPlane(ByteBuffer.wrap(yBytes), rowStride = 4, pixelStride = 1),
            u = YuvPlane(
                ByteBuffer.wrap(byteArrayOf(85, 44, 255.toByte(), 128.toByte())),
                rowStride = 2,
                pixelStride = 1,
            ),
            v = YuvPlane(
                ByteBuffer.wrap(byteArrayOf(255.toByte(), 21, 107, 128.toByte())),
                rowStride = 2,
                pixelStride = 1,
            ),
            width = 4,
            height = 4,
            crop = YuvCropRect(left = 1, top = 1, right = 3, bottom = 3),
            colorRange = YuvColorRange.FULL,
            output = output,
        )

        assertSame(output, pixels)
        assertColor(255, 0, 0, pixels[0])
        assertColor(0, 255, 0, pixels[1])
        assertColor(0, 0, 255, pixels[2])
        assertColor(126, 126, 126, pixels[3])
    }

    @Test
    fun nonFullImageCropTakesPrecedenceOverMediaFormatCrop() {
        val imageCrop = YuvCropRect(left = 2, top = 1, right = 6, bottom = 5)
        val formatCrop = YuvCropRect(left = 0, top = 0, right = 4, bottom = 4)

        val resolved = YuvToBitmapConverter.resolveCrop(
            width = 8,
            height = 6,
            imageCrop = imageCrop,
            formatCrop = formatCrop,
        )

        assertEquals(imageCrop, resolved)
    }

    @Test
    fun mediaFormatCropIsUsedWhenImageCropIsFull() {
        val formatCrop = YuvCropRect(left = 1, top = 1, right = 7, bottom = 5)

        val resolved = YuvToBitmapConverter.resolveCrop(
            width = 8,
            height = 6,
            imageCrop = YuvCropRect(left = 0, top = 0, right = 8, bottom = 6),
            formatCrop = formatCrop,
        )

        assertEquals(formatCrop, resolved)
    }

    @Test
    fun invalidCropAndUndersizedOutputAreRejected() {
        val plane = YuvPlane(ByteBuffer.wrap(ByteArray(16)), rowStride = 4, pixelStride = 1)

        assertThrows(IllegalArgumentException::class.java) {
            YuvToBitmapConverter.convertToArgb(
                y = plane,
                u = plane,
                v = plane,
                width = 4,
                height = 4,
                crop = YuvCropRect(left = 3, top = 0, right = 5, bottom = 2),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            YuvToBitmapConverter.convertToArgb(
                y = plane,
                u = plane,
                v = plane,
                width = 4,
                height = 4,
                output = IntArray(15),
            )
        }
    }

    private fun convertUniformColor(
        color: ColorSample,
        standard: YuvColorStandard,
        range: YuvColorRange,
    ): IntArray = YuvToBitmapConverter.convertToArgb(
        y = uniformPlane(color.y, rowStride = 2, planeSize = 4),
        u = uniformPlane(color.u, rowStride = 1, planeSize = 1),
        v = uniformPlane(color.v, rowStride = 1, planeSize = 1),
        width = 2,
        height = 2,
        colorStandard = standard,
        colorRange = range,
    )

    private fun convertSemiPlanar(
        chroma: ByteBuffer,
        uPosition: Int,
        vPosition: Int,
    ): IntArray {
        val uBuffer = chroma.duplicate().apply { position(uPosition) }
        val vBuffer = chroma.duplicate().apply { position(vPosition) }
        return YuvToBitmapConverter.convertToArgb(
            y = uniformPlane(81, rowStride = 2, planeSize = 4),
            u = YuvPlane(uBuffer, rowStride = 2, pixelStride = 2),
            v = YuvPlane(vBuffer, rowStride = 2, pixelStride = 2),
            width = 2,
            height = 2,
        )
    }

    private fun uniformPlane(value: Int, rowStride: Int, planeSize: Int): YuvPlane =
        YuvPlane(
            ByteBuffer.wrap(ByteArray(planeSize) { value.toByte() }),
            rowStride = rowStride,
            pixelStride = 1,
        )

    private data class ColorSample(
        val name: String,
        val y: Int,
        val u: Int,
        val v: Int,
        val red: Int,
        val green: Int,
        val blue: Int,
    ) {
        fun assertMatches(pixel: Int) {
            try {
                assertColor(red, green, blue, pixel)
            } catch (failure: AssertionError) {
                throw AssertionError("$name: ${failure.message}", failure)
            }
        }
    }

    private companion object {
        const val TOLERANCE = 2

        fun gray(value: Int): Int = argb(value, value, value)

        fun argb(red: Int, green: Int, blue: Int): Int =
            (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

        fun assertColor(red: Int, green: Int, blue: Int, actual: Int) {
            assertEquals("alpha", 255, actual ushr 24)
            assertChannel("red", red, (actual shr 16) and 0xFF)
            assertChannel("green", green, (actual shr 8) and 0xFF)
            assertChannel("blue", blue, actual and 0xFF)
        }

        fun assertChannel(name: String, expected: Int, actual: Int) {
            assertTrue(
                "$name expected=$expected actual=$actual",
                abs(expected - actual) <= TOLERANCE,
            )
        }
    }
}

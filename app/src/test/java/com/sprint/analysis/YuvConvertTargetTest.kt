package com.sprint.analysis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer

class YuvConvertTargetTest {
    @Test
    fun `rotations match clockwise matrix corner mapping`() {
        val source = convertSource()
        val expectedIndices = mapOf(
            0 to intArrayOf(0, 1, 2, 3),
            90 to intArrayOf(2, 0, 3, 1),
            180 to intArrayOf(3, 2, 1, 0),
            270 to intArrayOf(1, 3, 0, 2),
            360 to intArrayOf(0, 1, 2, 3),
            -90 to intArrayOf(1, 3, 0, 2),
        )

        expectedIndices.forEach { (rotation, indices) ->
            val output = IntArray(6) { UNTOUCHED }
            val converted = YuvToBitmapConverter.convertToArgbTarget(
                y = lumaPlane(),
                u = chromaPlane(),
                v = chromaPlane(),
                width = 2,
                height = 2,
                crop = YuvCropRect(0, 0, 2, 2),
                outWidth = 2,
                outHeight = 2,
                rotationDegrees = rotation,
                colorRange = YuvColorRange.FULL,
                output = output,
            )

            assertSame(output, converted)
            assertArrayEquals(indices.map { source[it] }.toIntArray(), output.copyOf(4))
            assertArrayEquals(intArrayOf(UNTOUCHED, UNTOUCHED), output.copyOfRange(4, 6))
        }
    }

    @Test
    fun `scaled target samples from pixel centers within crop`() {
        val source = convertSource()
        val output = IntArray(2) { UNTOUCHED }

        YuvToBitmapConverter.convertToArgbTarget(
            y = lumaPlane(),
            u = chromaPlane(),
            v = chromaPlane(),
            width = 2,
            height = 2,
            crop = YuvCropRect(0, 0, 2, 2),
            outWidth = 1,
            outHeight = 1,
            rotationDegrees = 0,
            colorRange = YuvColorRange.FULL,
            output = output,
        )

        assertArrayEquals(intArrayOf(source[3]), output.copyOf(1))
        assertArrayEquals(intArrayOf(UNTOUCHED), output.copyOfRange(1, 2))
    }

    @Test
    fun `invalid target rotation and buffer size are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            target(outWidth = 1, outHeight = 1, rotationDegrees = 45, output = IntArray(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            target(outWidth = 2, outHeight = 2, rotationDegrees = 0, output = IntArray(3))
        }
        assertThrows(IllegalArgumentException::class.java) {
            target(outWidth = 0, outHeight = 2, rotationDegrees = 0, output = IntArray(4))
        }
    }

    private fun target(outWidth: Int, outHeight: Int, rotationDegrees: Int, output: IntArray) =
        YuvToBitmapConverter.convertToArgbTarget(
            y = lumaPlane(),
            u = chromaPlane(),
            v = chromaPlane(),
            width = 2,
            height = 2,
            crop = YuvCropRect(0, 0, 2, 2),
            outWidth = outWidth,
            outHeight = outHeight,
            rotationDegrees = rotationDegrees,
            colorRange = YuvColorRange.FULL,
            output = output,
        )

    private fun convertSource(): IntArray = YuvToBitmapConverter.convertToArgb(
        y = lumaPlane(),
        u = chromaPlane(),
        v = chromaPlane(),
        width = 2,
        height = 2,
        colorRange = YuvColorRange.FULL,
    )

    private fun lumaPlane() = YuvPlane(
        ByteBuffer.wrap(byteArrayOf(0, 64, 128.toByte(), 255.toByte())),
        rowStride = 2,
        pixelStride = 1,
    )

    private fun chromaPlane() = YuvPlane(
        ByteBuffer.wrap(byteArrayOf(128.toByte())),
        rowStride = 1,
        pixelStride = 1,
    )

    private companion object {
        const val UNTOUCHED = 0x12345678
    }
}

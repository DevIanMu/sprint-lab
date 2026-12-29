package com.sprint.analysis

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

class CodecVideoFrameDecoder private constructor(
    source: VideoSource,
) : VideoFrameDecoder {
    constructor(file: File) : this(openVideoSource(file))

    private val extractor = source.extractor
    private val trackFormat = source.format
    private val rotationDegrees = source.rotationDegrees
    private val sequencer = DecodedFrameSequencer()
    private val bufferInfo = MediaCodec.BufferInfo()
    private val releaseGate = FrameReleaseGate { releaseResources() }
    private val codec: MediaCodec

    private var outputFormat = source.format
    private var argbPixels: IntArray? = null
    private var inputDone = false
    private var outputDone = false
    private var closed = false

    override val actualFrameRate: Double? = source.frameRate

    init {
        var pendingCodec: MediaCodec? = null
        try {
            pendingCodec = MediaCodec.createDecoderByType(source.mime)
            pendingCodec.configure(trackFormat, null, null, 0)
            pendingCodec.start()
        } catch (failure: Throwable) {
            runCatching { pendingCodec?.stop() }
            runCatching { pendingCodec?.release() }
            runCatching { extractor.release() }
            throw failure
        }
        codec = pendingCodec!!
    }

    @Synchronized
    override fun next(): VideoFrame? {
        check(!closed) { "Decoder is closed" }
        while (!outputDone) {
            feedInput()
            when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = codec.outputFormat
                else -> {
                    if (outputIndex < 0) continue
                    val endOfStream = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val codecConfig = bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    val render = bufferInfo.size > 0 && !codecConfig
                    try {
                        if (render) {
                            requireDecodedImage(
                                codec.getOutputImage(outputIndex),
                                bufferInfo.presentationTimeUs,
                            ).use { image ->
                                val bitmap = orient(decodeYuv(image))
                                try {
                                    return VideoFrame(
                                        index = sequencer.accept(bufferInfo.presentationTimeUs),
                                        timestampUs = bufferInfo.presentationTimeUs,
                                        bitmap = bitmap,
                                    )
                                } catch (failure: Throwable) {
                                    bitmap.recycle()
                                    throw failure
                                }
                            }
                        }
                    } finally {
                        if (endOfStream) outputDone = true
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
        }
        return null
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        releaseGate.close()
    }

    private fun feedInput() {
        if (inputDone) return
        val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
        if (inputIndex < 0) return
        val inputBuffer = codec.getInputBuffer(inputIndex)
            ?: throw IllegalStateException("Codec returned a null input buffer")
        inputBuffer.clear()
        val sampleSize = extractor.readSampleData(inputBuffer, 0)
        if (sampleSize < 0) {
            codec.queueInputBuffer(
                inputIndex,
                0,
                0,
                0,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
            )
            inputDone = true
            return
        }
        val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
            MediaCodec.BUFFER_FLAG_KEY_FRAME
        } else {
            0
        }
        codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, flags)
        extractor.advance()
    }

    private fun decodeYuv(image: Image): Bitmap {
        check(image.format == ImageFormat.YUV_420_888 || image.format == ImageFormat.YV12) {
            "Unexpected decoder image format ${image.format}"
        }
        val planes = image.planes
        check(planes.size == 3) { "Expected three YUV planes, got ${planes.size}" }
        val imageCrop = image.cropRect.let {
            YuvCropRect(it.left, it.top, it.right, it.bottom)
        }
        val crop = YuvToBitmapConverter.resolveCrop(
            width = image.width,
            height = image.height,
            imageCrop = imageCrop,
            formatCrop = outputFormat.cropRect(image.width, image.height),
        )
        val pixelCount = crop.width * crop.height
        val pixels = argbPixels?.takeIf { it.size >= pixelCount }
            ?: IntArray(pixelCount).also { argbPixels = it }
        YuvToBitmapConverter.convertToArgb(
            y = planes[0].toYuvPlane(),
            u = planes[1].toYuvPlane(),
            v = planes[2].toYuvPlane(),
            width = image.width,
            height = image.height,
            crop = crop,
            colorStandard = outputFormat.yuvColorStandard(),
            colorRange = outputFormat.yuvColorRange(),
            output = pixels,
        )
        val bitmap = Bitmap.createBitmap(crop.width, crop.height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.setPixels(pixels, 0, crop.width, 0, 0, crop.width, crop.height)
            return bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    private fun orient(source: Bitmap): Bitmap {
        val rotation = ((rotationDegrees % FULL_ROTATION) + FULL_ROTATION) % FULL_ROTATION
        if (rotation == 0) return source
        try {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (transformed !== source) source.recycle()
            return transformed
        } catch (failure: Throwable) {
            source.recycle()
            throw failure
        }
    }

    private fun Image.Plane.toYuvPlane(): YuvPlane = YuvPlane(buffer, rowStride, pixelStride)

    private fun MediaFormat.cropRect(imageWidth: Int, imageHeight: Int): YuvCropRect? {
        if (!containsKey(MediaFormat.KEY_CROP_LEFT) &&
            !containsKey(MediaFormat.KEY_CROP_TOP) &&
            !containsKey(MediaFormat.KEY_CROP_RIGHT) &&
            !containsKey(MediaFormat.KEY_CROP_BOTTOM)
        ) {
            return null
        }
        return YuvCropRect(
            left = intOrDefault(MediaFormat.KEY_CROP_LEFT, 0),
            top = intOrDefault(MediaFormat.KEY_CROP_TOP, 0),
            right = intOrDefault(MediaFormat.KEY_CROP_RIGHT, imageWidth - 1) + 1,
            bottom = intOrDefault(MediaFormat.KEY_CROP_BOTTOM, imageHeight - 1) + 1,
        )
    }

    private fun MediaFormat.yuvColorStandard(): YuvColorStandard =
        when (intOrDefault(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)) {
            MediaFormat.COLOR_STANDARD_BT709 -> YuvColorStandard.BT709
            MediaFormat.COLOR_STANDARD_BT2020 -> YuvColorStandard.BT2020
            else -> YuvColorStandard.BT601
        }

    private fun MediaFormat.yuvColorRange(): YuvColorRange =
        if (intOrDefault(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED) ==
            MediaFormat.COLOR_RANGE_FULL
        ) {
            YuvColorRange.FULL
        } else {
            YuvColorRange.LIMITED
        }

    private fun releaseResources() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
    }

    private data class VideoSource(
        val extractor: MediaExtractor,
        val format: MediaFormat,
        val mime: String,
        val frameRate: Double?,
        val rotationDegrees: Int,
    )

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val FULL_ROTATION = 360

        fun openVideoSource(file: File): VideoSource {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                for (trackIndex in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(trackIndex)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("video/")) continue
                    extractor.selectTrack(trackIndex)
                    val frameRate = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        runCatching { format.getNumber(MediaFormat.KEY_FRAME_RATE)!!.toDouble() }
                            .getOrNull()
                            ?.takeIf { it > 0 }
                    } else {
                        null
                    }
                    val rotation = format.intOrDefault(MediaFormat.KEY_ROTATION, 0)
                    return VideoSource(extractor, format, mime, frameRate, rotation)
                }
                throw IllegalArgumentException("No video track in ${file.absolutePath}")
            } catch (failure: Throwable) {
                extractor.release()
                throw failure
            }
        }
    }
}

internal class DecodedFrameSequencer {
    private var previousTimestampUs: Long? = null
    private var nextIndex = 0L

    fun accept(timestampUs: Long): Long {
        require(previousTimestampUs?.let { timestampUs > it } != false) {
            "Decoded presentationTimeUs values must strictly increase"
        }
        previousTimestampUs = timestampUs
        return nextIndex++
    }
}

internal fun requireDecodedImage(image: Image?, presentationTimeUs: Long): Image =
    image ?: throw IllegalStateException(
        "Decoded Image unavailable at presentationTimeUs=$presentationTimeUs",
    )

private fun MediaFormat.intOrDefault(key: String, defaultValue: Int): Int =
    if (containsKey(key)) getInteger(key) else defaultValue

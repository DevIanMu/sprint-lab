package com.sprint.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaRecorder
import android.util.Log

class Camera2Probe(context: Context) {
    private val manager: CameraManager? = context.getSystemService(CameraManager::class.java)

    fun probe(): List<CameraCapability> {
        val cameraManager = manager ?: return emptyList()
        val cameraIds = linkedSetOf<String>()
        val logicalIds = try {
            cameraManager.cameraIdList
        } catch (exception: Exception) {
            Log.w(TAG, "Unable to list cameras", exception)
            return emptyList()
        }
        logicalIds.forEach { id ->
            try {
                cameraIds += id
                cameraManager.getCameraCharacteristics(id).physicalCameraIds.forEach(cameraIds::add)
            } catch (exception: Exception) {
                Log.w(TAG, "Unable to inspect logical camera $id", exception)
            }
        }
        return cameraIds.mapNotNull(::readCapability).sortedWith(
            compareBy<CameraCapability> { it.id.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.id },
        )
    }

    private fun readCapability(id: String): CameraCapability? = try {
        val characteristics = manager!!.getCameraCharacteristics(id)
        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val facing = when (characteristics.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> "前置"
            CameraCharacteristics.LENS_FACING_BACK -> "后置"
            else -> "外接"
        }
        val sizes = streamMap?.getOutputSizes(MediaRecorder::class.java).orEmpty()
            .map { VideoSize(it.width, it.height) }
            .distinct()
        val normalFps = characteristics.get(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES,
        ).orEmpty()
            .map { FpsRange(it.lower, it.upper) }
            .distinct()
            .sortedWith(compareBy<FpsRange> { it.max }.thenBy { it.min })
        val highSpeed = streamMap?.let { map ->
            map.highSpeedVideoSizes.orEmpty().flatMap { size ->
                map.getHighSpeedVideoFpsRangesFor(size).map { range ->
                    HighSpeedMode(
                        VideoSize(size.width, size.height),
                        FpsRange(range.lower, range.upper),
                    )
                }
            }
        }.orEmpty().distinct().sortedWith(
            compareBy<HighSpeedMode> { it.size.width * it.size.height }.thenBy { it.range.max },
        )

        CameraCapability(
            id = id,
            displayName = "${facing}镜头 $id",
            focalLengthsMm = characteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS,
            )?.toList().orEmpty(),
            sizes = sizes,
            normalFps = normalFps,
            highSpeed = highSpeed,
        )
    } catch (exception: Exception) {
        Log.w(TAG, "Unable to inspect camera $id", exception)
        null
    }

    private companion object {
        const val TAG = "Camera2Probe"
    }
}

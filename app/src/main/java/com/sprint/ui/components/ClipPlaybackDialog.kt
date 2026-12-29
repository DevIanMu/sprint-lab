package com.sprint.ui.components

import android.net.Uri
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.isActive
import java.io.File
import java.util.Locale

@Composable
fun ClipPlaybackDialog(
    videoPath: String?,
    startUs: Long,
    finishUs: Long,
    onDismiss: () -> Unit,
    title: String = "过线片段回放",
) {
    val window = remember(startUs, finishUs) { ClipPlaybackWindow(startUs, finishUs) }
    var playerView by remember { mutableStateOf<VideoView?>(null) }
    var mediaDurationMs by remember(videoPath) { mutableLongStateOf(0L) }

    LaunchedEffect(playerView, window, mediaDurationMs) {
        val view = playerView ?: return@LaunchedEffect
        while (isActive) {
            kotlinx.coroutines.delay(50L)
            if (view.isPlaying) {
                val positionMs = runCatching { view.currentPosition.toLong() }.getOrDefault(0L)
                val action = window.onPlaybackPosition(
                    positionMs,
                    mediaDurationMs.takeIf { it > 0L },
                )
                if (action == ClipPlaybackAction.PauseAtWindowEnd) {
                    runCatching { view.pause() }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SprintSecondaryButton(
                    text = "重播片段",
                    onClick = {
                        playerView?.let { v ->
                            runCatching {
                                window.resetForReplay()
                                v.seekTo(window.windowStartMs.coerceAtLeast(0L).toInt())
                                v.start()
                            }
                        }
                    },
                    tag = "clipReplayButton",
                )
                SprintPrimaryButton(text = "关闭", onClick = onDismiss, modifier = Modifier.width(120.dp))
            }
        },
        title = { Text(title, color = SprintColors.Ink, style = SprintType.HeadingSm) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().background(SprintColors.CameraCanvas).padding(8.dp),
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "片段窗口：%.2fs – %.2fs（到达片段终点自动暂停，仅本地解码）",
                        window.windowStartUs / 1_000_000.0,
                        window.windowEndUs / 1_000_000.0,
                    ),
                    color = SprintColors.CameraInkMuted,
                    style = SprintType.Caption,
                )
                val playable = !videoPath.isNullOrBlank() && (
                    videoPath.startsWith("content://") || File(videoPath).isFile
                )
                if (!playable) {
                    Text(
                        "未找到可播放的本地视频文件，视频路径未被修改",
                        color = SprintColors.CameraInk,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("clipPlaybackMissing"),
                    )
                } else {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp)
                            .testTag("clipVideoView"),
                        factory = { ctx: android.content.Context ->
                            VideoView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                                val mc = MediaController(ctx)
                                mc.setAnchorView(this)
                                setMediaController(mc)
                                if (videoPath.startsWith("content://")) {
                                    setVideoURI(Uri.parse(videoPath))
                                } else {
                                    setVideoPath(videoPath)
                                }
                                setOnPreparedListener { mp ->
                                    runCatching {
                                        mp.isLooping = false
                                        mediaDurationMs = mp.duration.toLong()
                                        window.resetForReplay()
                                        seekTo(window.windowStartMs.coerceAtLeast(0L).toInt())
                                        start()
                                    }
                                }
                                playerView = this
                            }
                        },
                    )
                }
            }
        },
        modifier = Modifier.testTag("clipPlaybackDialog"),
    )

    DisposableEffect(videoPath) {
        onDispose {
            runCatching { playerView?.stopPlayback() }
            playerView = null
        }
    }
}

package com.sprint.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sprint.camera.CameraCapability
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType

@Composable
fun CameraDiagnosticsScreen(
    capabilities: List<CameraCapability>,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (capabilities.isEmpty()) {
            item {
                Text(
                    "未检测到可用的 Camera2 摄像头（模拟器无摄像头或权限受限时为空）",
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                )
            }
        }
        items(capabilities, key = { it.id }) { capability ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = SprintShapes.Md,
                colors = CardDefaults.cardColors(containerColor = SprintColors.Surface, contentColor = SprintColors.Ink),
                border = BorderStroke(1.dp, SprintColors.HairlineSoft),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(capability.displayName, color = SprintColors.Ink, style = SprintType.HeadingSm)
                    Text(
                        "焦距：${capability.focalLengthsMm.joinToString { "${it}mm" }}",
                        color = SprintColors.InkMuted,
                        style = SprintType.DataNumber,
                    )
                    Text(
                        "录像尺寸：${capability.sizes.joinToString { "${it.width}×${it.height}" }}",
                        color = SprintColors.InkMuted,
                        style = SprintType.DataNumber,
                    )
                    Text(
                        "普通帧率：${capability.normalFps.joinToString { "${it.min}–${it.max} fps" }}",
                        color = SprintColors.InkMuted,
                        style = SprintType.DataNumber,
                    )
                    Text(
                        if (capability.highSpeed.isEmpty()) {
                            "高速录像：未通过 Camera2 声明"
                        } else {
                            "高速录像：${capability.highSpeed.joinToString { it.label }}"
                        },
                        color = SprintColors.InkMuted,
                        style = SprintType.DataNumber,
                    )
                }
            }
        }
    }
}

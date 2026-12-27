@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simplecut.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MimeTypes
import com.simplecut.app.export.ExportService
import com.simplecut.app.export.ExportSettings
import com.simplecut.app.export.ExportStatus
import com.simplecut.app.export.encoderSupports
import com.simplecut.core.Project
import kotlin.math.roundToInt

@Composable
fun ExportSheet(project: Project, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val status by ExportService.status.collectAsState()
    var s by remember { mutableStateOf(ExportSettings()) }
    fun supports(mime: String, short: Int) = project.aspect.size(short).let { encoderSupports(mime, it.first, it.second) }
    val sizes = remember(project.aspect, s.hevc) {
        listOf(720, 1080, 1440, 2160).filter { supports(if (s.hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264, it) }
    }
    val hevcAvailable = remember(project.aspect) { supports(MimeTypes.VIDEO_H265, 1080) }
    val names = mapOf(720 to "720p", 1080 to "1080p", 1440 to "2K", 2160 to "4K")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(10.dp)) {
            val current = status
            if (current is ExportStatus.Running) {
                Text("Exporting… ${current.percent}%")
                LinearProgressIndicator(progress = { current.percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text("You can leave the app. The export keeps running.")
                TextButton({ ExportService.cancel(context) }) { Text("Cancel export") }
                return@Column
            }
            if (current is ExportStatus.Done) Text(current.message)
            if (current is ExportStatus.Failed) Text(current.message)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Audio only  ")
                Switch(s.audioOnly, { s = s.copy(audioOnly = it) })
            }
            if (!s.audioOnly) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sizes.forEach { v -> FilterChip(s.shortSide == v, { s = s.copy(shortSide = v) }, { Text(names.getValue(v)) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(24, 30, 60).forEach { f -> FilterChip(s.fps == f, { s = s.copy(fps = f) }, { Text("$f fps") }) }
                }
                Text("Frame rate is a maximum. Footage is never given extra frames.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!s.hevc, { s = s.copy(hevc = false) }, { Text("H.264") })
                    if (hevcAvailable) FilterChip(s.hevc, { s = s.copy(hevc = true) }, { Text("H.265") })
                }
                Text("Bitrate ${s.bitrateMbps} Mbps")
                Slider(s.bitrateMbps.toFloat(), { s = s.copy(bitrateMbps = it.roundToInt()) }, valueRange = 2f..60f)
            }
            Button(
                { ExportService.start(context, project, s) },
                enabled = s.audioOnly || s.shortSide in sizes,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Export") }
        }
    }
}

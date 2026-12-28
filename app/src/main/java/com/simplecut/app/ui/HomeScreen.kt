package com.simplecut.app.ui

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.simplecut.app.data.Media
import com.simplecut.app.data.projectStore
import com.simplecut.core.Aspect
import com.simplecut.core.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val store = projectStore(app)
    var projects by mutableStateOf<List<Project>>(emptyList())
        private set

    private fun io(work: () -> Unit = {}) = viewModelScope.launch {
        projects = withContext(Dispatchers.IO) { work(); store.list() }
    }

    fun refresh() = io()
    fun delete(p: Project) = io { store.delete(p.id) }
    fun duplicate(p: Project) = io { store.duplicate(p.id, UUID.randomUUID().toString(), System.currentTimeMillis()) }
    fun rename(p: Project, name: String) = io { store.save(p.copy(name = name, updatedAt = System.currentTimeMillis())) }

    fun create(aspect: Aspect, onReady: (String) -> Unit) = viewModelScope.launch {
        val p = Project(UUID.randomUUID().toString(), "Project ${projects.size + 1}", System.currentTimeMillis(), aspect)
        withContext(Dispatchers.IO) { store.save(p) }
        onReady(p.id)
    }
}

@Composable
fun HomeScreen(onOpen: (String) -> Unit, vm: HomeViewModel = viewModel()) {
    LaunchedEffect(Unit) { vm.refresh() }
    var choosingRatio by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Simple Cut", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 20.dp))
        Button(
            onClick = { choosingRatio = true }, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(72.dp),
        ) { Text("+  New Project", fontSize = 20.sp) }
        Text("Recent projects", modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
        if (vm.projects.isEmpty()) Text("Your projects will appear here.", color = MaterialTheme.colorScheme.outline)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.projects, key = { it.id }) { p ->
                ProjectRow(p, { onOpen(p.id) }, { renaming = p }, { vm.duplicate(p) }, { deleting = p })
            }
        }
    }

    if (choosingRatio) {
        RatioDialog(onPick = { choosingRatio = false; vm.create(it, onOpen) }, onDismiss = { choosingRatio = false })
    }

    renaming?.let { p ->
        var name by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton({ vm.rename(p, name.trim()); renaming = null }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${p.name}?") },
            text = { Text("Your original videos are not affected.") },
            confirmButton = { TextButton({ vm.delete(p); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Asked once, when a project is created. Each box is drawn in the shape it stands for. */
@Composable
private fun RatioDialog(onPick: (Aspect) -> Unit, onDismiss: () -> Unit) {
    val uses = mapOf(
        Aspect.PORTRAIT to "Reels, Shorts", Aspect.LANDSCAPE to "YouTube",
        Aspect.SQUARE to "Square post", Aspect.SOCIAL to "Feed post",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a ratio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Aspect.values().forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onPick(a) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(48.dp), Alignment.Center) {
                            val longest = maxOf(a.w, a.h).toFloat()
                            Box(
                                Modifier.size((44 * a.w / longest).dp, (44 * a.h / longest).dp)
                                    .clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(a.label, fontWeight = FontWeight.SemiBold)
                            Text(uses.getValue(a), fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ProjectRow(p: Project, open: () -> Unit, rename: () -> Unit, duplicate: () -> Unit, delete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = open).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val first = p.clips.firstOrNull()
        val thumb = rememberThumbnail(first?.uri, first?.trimStartMs ?: 0)
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.background)) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                if (p.clips.isEmpty()) "Draft" else "${formatTime(p.durationMs)} · ${p.clips.size} clips",
                color = MaterialTheme.colorScheme.outline, fontSize = 13.sp,
            )
        }
        Box {
            TextButton({ menu = true }) { Text("⋮", fontSize = 22.sp) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Rename") }, { menu = false; rename() })
                DropdownMenuItem({ Text("Duplicate") }, { menu = false; duplicate() })
                DropdownMenuItem({ Text("Delete") }, { menu = false; delete() })
            }
        }
    }
}

@Composable
fun rememberThumbnail(uri: String?, atMs: Long): android.graphics.Bitmap? {
    val context = androidx.compose.ui.platform.LocalContext.current
    var bitmap by remember(uri, atMs) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(uri, atMs) {
        if (uri != null) bitmap = withContext(Dispatchers.IO) { Media.thumbnail(context, uri, atMs) }
    }
    return bitmap
}

fun formatTime(ms: Long): String = "%d:%02d.%d".format(ms / 60000, ms / 1000 % 60, ms % 1000 / 100)

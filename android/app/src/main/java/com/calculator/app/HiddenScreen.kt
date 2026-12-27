package com.calculator.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.DateFormat
import java.util.Date

// Colors from the Windows app's src/manager.css / calculator.css
private val Bg = Color(0xFF1C1C1C)
private val Card = Color(0xFF2D2D2D)
private val Card2 = Color(0xFF383838)
private val Accent = Color(0xFF0078D4)
private val TextColor = Color.White
private val TextDim = Color(0xFFAAAAAA)
private val Danger = Color(0xFFC42B1C)
private val Warn = Color(0xFFE8A317)

@Composable
fun HiddenScreen(vm: AppViewModel, onAddPhotos: () -> Unit) {
    // Full-screen pages opened from a tab
    vm.editingNote?.let { NoteEditor(vm, it); return }
    vm.viewingPhoto?.let { PhotoViewer(vm, it); return }
    if (vm.choosingApp) { AppChooser(vm); return }

    BackHandler { vm.lock() }
    var showAddMenu by remember { mutableStateOf(false) }
    var addingLink by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = Bg,
        topBar = { HiddenTopBar(vm) },
        bottomBar = {
            NavigationBar(containerColor = Card) {
                for (t in HiddenTab.entries) {
                    NavigationBarItem(
                        selected = vm.tab == t,
                        onClick = { vm.tab = t },
                        icon = { Text(t.emoji, fontSize = 20.sp) },
                        label = { Text(t.title) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedTextColor = TextColor, unselectedTextColor = TextDim,
                            indicatorColor = Card2
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            when (vm.tab) {
                HiddenTab.APPS -> Box {
                    AddButton { showAddMenu = true }
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(text = { Text("📱  Add an app") }, onClick = {
                            showAddMenu = false; vm.openAppChooser()
                        })
                        DropdownMenuItem(text = { Text("🔗  Add a link") }, onClick = {
                            showAddMenu = false; addingLink = true
                        })
                    }
                }
                HiddenTab.NOTES -> AddButton { vm.newNote() }
                HiddenTab.PHOTOS -> AddButton(onAddPhotos)
                HiddenTab.SETTINGS -> {}
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (vm.tab) {
                HiddenTab.APPS -> AppsTab(vm)
                HiddenTab.NOTES -> NotesTab(vm)
                HiddenTab.PHOTOS -> PhotosTab(vm)
                HiddenTab.SETTINGS -> SettingsTab(vm)
            }
        }
    }

    if (addingLink) AddLinkDialog(vm) { addingLink = false }
}

@Composable
private fun HiddenTopBar(vm: AppViewModel) {
    Column(Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                vm.tab.title, color = TextColor, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = vm::lock) { Text("🔒  Lock") }
        }
        vm.alert?.let { AlertBar(vm, it) }
    }
}

@Composable
private fun AlertBar(vm: AppViewModel, alert: Alert) {
    LaunchedEffect(alert.id) {
        kotlinx.coroutines.delay(3500)
        vm.clearAlert(alert.id)
    }
    Text(
        alert.text,
        color = if (alert.danger) Color.White else Color(0xFF1A1A1A),
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (alert.danger) Danger else Warn)
            .padding(10.dp)
    )
}

@Composable
private fun AddButton(onClick: () -> Unit) {
    FloatingActionButton(onClick = onClick, containerColor = Accent, contentColor = Color.White) {
        Text("+", fontSize = 28.sp)
    }
}

@Composable
private fun EmptyState(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = TextColor, fontSize = 18.sp, textAlign = TextAlign.Center)
        Text(body, color = TextDim, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

// ─── Apps & links ─────────────────────────────────────────────────────────────

@Composable
private fun AppsTab(vm: AppViewModel) {
    if (vm.launcherItems.isEmpty()) {
        EmptyState("No apps or links yet", "Tap + to add apps from this phone or web links. Open them from here with one tap.")
        return
    }
    val context = LocalContext.current
    var renaming by remember { mutableStateOf<LauncherItem?>(null) }
    var deleting by remember { mutableStateOf<LauncherItem?>(null) }

    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp)) {
        items(vm.launcherItems, key = { it.id }) { item ->
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Card)
                    .clickable { vm.open(context, item) }
                    .padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LauncherIcon(vm, item)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(item.label, color = TextColor, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (item.kind == LauncherKind.LINK) item.target else "App",
                        color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    TextButton(onClick = { menu = true }) { Text("⋮", color = TextDim, fontSize = 20.sp) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = item })
                        DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; vm.moveItem(item, -1) })
                        DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; vm.moveItem(item, 1) })
                        DropdownMenuItem(text = { Text("Remove", color = Danger) }, onClick = { menu = false; deleting = item })
                    }
                }
            }
        }
    }

    renaming?.let { item ->
        TextInputDialog("Rename", item.label, "Name", onDismiss = { renaming = null }) {
            vm.renameItem(item, it); renaming = null
        }
    }
    deleting?.let { item ->
        ConfirmDialog(
            "Remove ${item.label}?",
            if (item.kind == LauncherKind.APP) "This only removes it from this list. The app stays installed." else "This removes the link from this list.",
            "Remove", onDismiss = { deleting = null }
        ) { vm.deleteItem(item); deleting = null }
    }
}

@Composable
private fun LauncherIcon(vm: AppViewModel, item: LauncherItem) {
    val icon by produceState<ImageBitmap?>(null, item.target) {
        value = if (item.kind == LauncherKind.APP) vm.appIcon(item.target) else null
    }
    AppIconBox(icon, if (item.kind == LauncherKind.LINK) "🔗" else "📱")
}

@Composable
private fun AppIconBox(icon: ImageBitmap?, fallback: String) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Card2), contentAlignment = Alignment.Center) {
        if (icon != null) Image(icon, null, Modifier.fillMaxSize())
        else Text(fallback, fontSize = 20.sp)
    }
}

@Composable
private fun AppChooser(vm: AppViewModel) {
    BackHandler { vm.choosingApp = false }
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.choosingApp = false }) { Text("←  Back") }
            Text("Add an app", color = TextColor, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search apps") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
        )
        val apps = vm.installedApps
        if (apps == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return
        }
        val shown = apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
        LazyColumn(contentPadding = PaddingValues(12.dp)) {
            items(shown, key = { it.packageName }) { app ->
                val icon by produceState<ImageBitmap?>(null, app.packageName) { value = vm.appIcon(app.packageName) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { vm.addApp(app) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIconBox(icon, "📱")
                    Text(app.label, color = TextColor, fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun AddLinkDialog(vm: AppViewModel, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Add a link") },
        text = {
            Column {
                OutlinedTextField(
                    value = url, onValueChange = { url = it; error = null }, singleLine = true,
                    label = { Text("Web address") }, placeholder = { Text("example.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = error != null, supportingText = error?.let { { Text(it) } }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Name (optional)") }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = vm.addLink(name, url)
                if (error == null) onDone()
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } }
    )
}

// ─── Notes ────────────────────────────────────────────────────────────────────

@Composable
private fun NotesTab(vm: AppViewModel) {
    if (vm.notes.isEmpty()) {
        EmptyState("No notes yet", "Tap + to write a note. Notes stay on this phone, behind your passcode.")
        return
    }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp)) {
        items(vm.notes, key = { it.id }) { note ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Card)
                    .clickable { vm.editingNote = note }
                    .padding(12.dp)
            ) {
                val title = note.title.ifBlank { note.body.lineSequence().firstOrNull { it.isNotBlank() } ?: "" }
                Text(title, color = TextColor, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val preview = if (note.title.isBlank()) note.body.substringAfter(title, "").trim() else note.body.trim()
                if (preview.isNotEmpty()) {
                    Text(preview, color = TextDim, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(dateFormat.format(Date(note.updatedAt)), color = TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun NoteEditor(vm: AppViewModel, note: Note) {
    var title by rememberSaveable(note.id) { mutableStateOf(note.title) }
    var body by rememberSaveable(note.id) { mutableStateOf(note.body) }
    var confirmDelete by remember { mutableStateOf(false) }
    val current = note.copy(title = title, body = body)
    // Keep the open note in the view model, so locking the app saves what was typed
    LaunchedEffect(title, body) { vm.editingNote = current }
    fun close() {
        vm.saveNote(current)
        vm.editingNote = null
    }
    BackHandler { close() }

    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = ::close) { Text("←  Save") }
            Spacer(Modifier.weight(1f))
            if (vm.notes.any { it.id == note.id }) {
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Danger) }
            }
        }
        OutlinedTextField(
            value = title, onValueChange = { title = it }, singleLine = true,
            placeholder = { Text("Title") },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextColor),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
        )
        OutlinedTextField(
            value = body, onValueChange = { body = it },
            placeholder = { Text("Note") },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(12.dp)
        )
    }

    if (confirmDelete) {
        ConfirmDialog("Delete this note?", "It can't be brought back.", "Delete", onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteNote(note)
        }
    }
}

// ─── Photos ───────────────────────────────────────────────────────────────────

@Composable
private fun PhotosTab(vm: AppViewModel) {
    Column(Modifier.fillMaxSize()) {
        if (vm.importing > 0) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Hiding ${vm.importing} photo${if (vm.importing == 1) "" else "s"}…", color = TextDim, modifier = Modifier.padding(start = 10.dp))
            }
        }
        if (vm.photos.isEmpty()) {
            if (vm.importing == 0) {
                EmptyState(
                    "No hidden photos",
                    "Tap + to choose photos from your gallery. Copies are kept here; delete the originals from your gallery if you want them gone."
                )
            }
            return
        }
        val density = LocalDensity.current
        val thumbPx = with(density) { 120.dp.roundToPx() }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 96.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(vm.photos, key = { _, f -> f.name }) { index, file ->
                val bitmap by produceState<ImageBitmap?>(null, file) { value = vm.loadPhoto(file, thumbPx) }
                Box(
                    Modifier.aspectRatio(1f).padding(2.dp).background(Card).clickable { vm.viewingPhoto = index },
                    contentAlignment = Alignment.Center
                ) {
                    bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
        }
    }
}

@Composable
private fun PhotoViewer(vm: AppViewModel, start: Int) {
    val photos = vm.photos
    if (photos.isEmpty()) { vm.viewingPhoto = null; return }
    BackHandler { vm.viewingPhoto = null }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.lastIndex)) { photos.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { vm.viewingPhoto = it } }
    LaunchedEffect(start) { if (pager.currentPage != start && start in photos.indices) pager.scrollToPage(start) }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    val screenPx = with(LocalDensity.current) {
        val config = LocalConfiguration.current
        maxOf(config.screenWidthDp, config.screenHeightDp).dp.roundToPx()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { photos[it].name }) { page ->
            val file = photos[page]
            val bitmap by produceState<ImageBitmap?>(null, file) { value = vm.loadPhoto(file, screenPx) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val b = bitmap
                if (b == null) CircularProgressIndicator()
                else Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0x99000000))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { vm.viewingPhoto = null }) { Text("←  Back", color = Color.White) }
            Text("${pager.currentPage + 1} / ${photos.size}", color = TextDim, modifier = Modifier.weight(1f))
            TextButton(onClick = { photos.getOrNull(pager.currentPage)?.let(vm::unhidePhoto) }) { Text("Unhide", color = Color.White) }
            TextButton(onClick = { confirmDelete = photos.getOrNull(pager.currentPage) }) { Text("Delete", color = Danger) }
        }
        vm.alert?.let {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) { AlertBar(vm, it) }
        }
    }

    confirmDelete?.let { file ->
        ConfirmDialog("Delete this photo?", "It's removed from Calculatory for good. Any copy in your gallery stays.", "Delete",
            onDismiss = { confirmDelete = null }) {
            confirmDelete = null
            vm.deletePhoto(file)
        }
    }
}

// ─── Settings ─────────────────────────────────────────────────────────────────

@Composable
private fun SettingsTab(vm: AppViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CodeChangeCard(
            title = "Change passcode",
            newLabel = "New passcode",
            onSave = vm::changePasscode
        )
        CodeChangeCard(
            title = "Change restore code",
            newLabel = "New restore code",
            onSave = vm::changeRestoreCode
        )
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp)) {
            Text("How the lock works", color = TextColor, fontWeight = FontWeight.SemiBold)
            Text(
                "• Type the passcode on the calculator and press = to open this screen.\n" +
                    "• Every = after typing digits counts as a try. 3 wrong tries in a row erase the passcode and hide " +
                    "everything here.\n" +
                    "• Type the restore code and press = to bring it all back. Then set a passcode again.\n" +
                    "• Leaving the app or pressing Lock locks it again.",
                color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun CodeChangeCard(title: String, newLabel: String, onSave: (String, String, String) -> Pair<Boolean, String>) {
    var current by rememberSaveable { mutableStateOf("") }
    var new by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp)) {
        Text(title, color = TextColor, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        CodeField(current, "Current passcode") { current = it; message = null }
        CodeField(new, newLabel) { new = it; message = null }
        CodeField(confirm, "Repeat $newLabel".replace("Repeat New", "Repeat new")) { confirm = it; message = null }
        message?.let { (ok, text) ->
            Text(text, color = if (ok) Color(0xFF6CCB5F) else Color(0xFFFF6B5B), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Button(
            onClick = {
                val result = onSave(current, new, confirm)
                message = result
                if (result.first) { current = ""; new = ""; confirm = "" }
            },
            enabled = current.isNotEmpty() && new.isNotEmpty() && confirm.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            modifier = Modifier.padding(top = 8.dp)
        ) { Text("Save") }
    }
}

@Composable
private fun CodeField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter { it.isDigit() }.take(15)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
}

// ─── Shared dialogs ───────────────────────────────────────────────────────────

@Composable
private fun TextInputDialog(title: String, initial: String, label: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text(label) }) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ConfirmDialog(title: String, body: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

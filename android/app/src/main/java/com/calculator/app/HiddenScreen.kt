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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.LinearProgressIndicator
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

/** Shown while an app is copied into the work profile; apps that didn't come with the phone need Android's OK. */
private const val CLONING_HINT = "Cloning %s… For downloaded apps, Android asks once to allow Calculatory " +
    "to install apps, then to confirm the install."

// Colors from the Windows app's src/manager.css / calculator.css
private val Bg = Color(0xFF1C1C1C)
private val Card = Color(0xFF2D2D2D)
private val Card2 = Color(0xFF383838)
private val Accent = Color(0xFF0078D4)
private val TextColor = Color.White
private val TextDim = Color(0xFFAAAAAA)
private val Danger = Color(0xFFC42B1C)
private val Warn = Color(0xFFE8A317)

/** Things the hidden screen needs the activity for. */
interface HiddenActions {
    fun addPhotos()
    /** Starts Android's work-profile setup for cloned apps. */
    fun setUpClonedApps()
    /** Sends [cmd] to the work profile; [onDone] gets an error, or null when it worked. */
    fun profileCommand(cmd: String, pkg: String? = null, stayUnlocked: Boolean = true, onDone: (String?) -> Unit = {})
    /** Locks, hiding any cloned app that was opened first. */
    fun lock()
}

@Composable
fun HiddenScreen(vm: AppViewModel, actions: HiddenActions) {
    // Open Android's installer as soon as an update finishes downloading, whichever tab is showing
    val context = LocalContext.current
    val update = vm.update
    LaunchedEffect(update) {
        if (update is UpdateState.Ready && update.openNow) vm.installUpdate(context)
    }

    // Cloned apps opened last time are hidden again, so the launcher's Work tab stays empty
    LaunchedEffect(vm.profileReady) {
        if (vm.profileReady && ClonedApps.clonesShown(context)) {
            actions.profileCommand(ClonedApps.CMD_HIDE_ALL) { error ->
                if (error == null) ClonedApps.setClonesShown(context, false)
            }
        }
    }

    // Full-screen pages opened from a tab
    vm.browsing?.let { PrivateBrowserScreen(vm, it, Bg, Card, Accent, TextColor, TextDim); return }
    vm.editingNote?.let { NoteEditor(vm, it); return }
    vm.viewingPhoto?.let { PhotoViewer(vm, it); return }
    if (vm.choosingApp) {
        AppChooser(vm, "Add an app", onBack = { vm.choosingApp = false }, onPick = vm::addApp)
        return
    }
    if (vm.choosingClone) {
        AppChooser(vm, "Clone an app", onBack = { vm.choosingClone = false }) { app ->
            vm.showAlert(CLONING_HINT.format(app.label))
            actions.profileCommand(ClonedApps.CMD_CLONE, app.packageName) { error ->
                if (error == null) vm.addClone(app) else vm.showAlert(error, danger = true)
            }
        }
        return
    }

    BackHandler { actions.lock() }
    var showAddMenu by remember { mutableStateOf(false) }
    var addingLink by rememberSaveable { mutableStateOf(false) }
    var explainingClones by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = Bg,
        topBar = { HiddenTopBar(vm, actions) },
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
                        DropdownMenuItem(text = { Text("🧬  Add a cloned app") }, onClick = {
                            showAddMenu = false
                            vm.refreshProfile()
                            if (vm.profileReady) vm.openCloneChooser() else explainingClones = true
                        })
                        DropdownMenuItem(text = { Text("🔗  Add a link") }, onClick = {
                            showAddMenu = false; addingLink = true
                        })
                    }
                }
                HiddenTab.NOTES -> AddButton { vm.newNote() }
                HiddenTab.PHOTOS -> AddButton(actions::addPhotos)
                HiddenTab.SETTINGS -> {}
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (vm.tab) {
                HiddenTab.APPS -> AppsTab(vm, actions) { explainingClones = true }
                HiddenTab.NOTES -> NotesTab(vm)
                HiddenTab.PHOTOS -> PhotosTab(vm)
                HiddenTab.SETTINGS -> SettingsTab(vm, actions)
            }
        }
    }

    if (addingLink) AddLinkDialog(vm) { addingLink = false }
    if (explainingClones) {
        AlertDialog(
            onDismissRequest = { explainingClones = false },
            title = { Text("Set up cloned apps?") },
            text = {
                Text(
                    "Cloned apps are second copies of apps like Chrome or YouTube, with their own accounts and " +
                        "data. What you do in them doesn't show in the normal apps.\n\n" +
                        "Android keeps them in a work profile that Calculatory sets up now. Your phone's app " +
                        "drawer will get a Work tab; Calculatory keeps the cloned apps hidden there while it's locked."
                )
            },
            confirmButton = {
                TextButton(onClick = { explainingClones = false; actions.setUpClonedApps() }) { Text("Set up") }
            },
            dismissButton = { TextButton(onClick = { explainingClones = false }) { Text("Cancel") } }
        )
    }
    if (vm.settingUpProfile) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Setting up cloned apps…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text("This takes a few seconds.", modifier = Modifier.padding(start = 12.dp))
            } },
            confirmButton = {}
        )
    }
}

@Composable
private fun HiddenTopBar(vm: AppViewModel, actions: HiddenActions) {
    Column(Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                vm.tab.title, color = TextColor, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = actions::lock) { Text("🔒  Lock") }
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
private fun AppsTab(vm: AppViewModel, actions: HiddenActions, onNeedSetup: () -> Unit) {
    val context = LocalContext.current
    var renaming by remember { mutableStateOf<LauncherItem?>(null) }
    var deleting by remember { mutableStateOf<LauncherItem?>(null) }

    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp)) {
        item(key = "browser") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Card2)
                    .clickable { vm.openBrowser() }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconBox(null, "🕶")
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Private browser", color = TextColor, fontSize = 16.sp)
                    Text("History and sign-ins stay here, not in Chrome", color = TextDim, fontSize = 12.sp)
                }
            }
        }
        if (vm.launcherItems.isEmpty()) {
            item(key = "empty") {
                Text(
                    "Tap + to add apps, cloned apps with their own accounts, or web links. An app added with " +
                        "\"Add an app\" opens the normal app; a cloned app keeps its own accounts and history.",
                    color = TextDim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(24.dp)
                )
            }
        }
        items(vm.launcherItems, key = { it.id }) { item ->
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Card)
                    .clickable {
                        if (item.kind == LauncherKind.CLONE) {
                            ClonedApps.setClonesShown(context, true)
                            actions.profileCommand(ClonedApps.CMD_OPEN, item.target, stayUnlocked = false) { error ->
                                error?.let { vm.showAlert(it, danger = true) }
                            }
                        } else {
                            vm.open(context, item)
                        }
                    }
                    .padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LauncherIcon(vm, item)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(item.label, color = TextColor, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when (item.kind) {
                            LauncherKind.LINK -> item.target
                            LauncherKind.CLONE -> "Cloned app · own accounts and data"
                            LauncherKind.APP -> "App"
                        },
                        color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    TextButton(onClick = { menu = true }) { Text("⋮", color = TextDim, fontSize = 20.sp) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (item.kind == LauncherKind.APP) {
                            DropdownMenuItem(text = { Text("Use a clone (own accounts and data)") }, onClick = {
                                menu = false
                                vm.refreshProfile()
                                if (!vm.profileReady) {
                                    onNeedSetup()
                                } else {
                                    vm.showAlert(CLONING_HINT.format(item.label))
                                    actions.profileCommand(ClonedApps.CMD_CLONE, item.target) { error ->
                                        if (error == null) vm.convertToClone(item) else vm.showAlert(error, danger = true)
                                    }
                                }
                            })
                        }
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
            when (item.kind) {
                LauncherKind.APP -> "This only removes it from this list. The app stays installed."
                LauncherKind.LINK -> "This removes the link from this list."
                LauncherKind.CLONE -> "This erases the clone's accounts and data. The normal ${item.label} isn't touched."
            },
            "Remove", onDismiss = { deleting = null }
        ) {
            if (item.kind == LauncherKind.CLONE) {
                actions.profileCommand(ClonedApps.CMD_REMOVE, item.target) { error ->
                    if (error == null) vm.deleteItem(item) else vm.showAlert(error, danger = true)
                }
            } else {
                vm.deleteItem(item)
            }
            deleting = null
        }
    }
}

@Composable
private fun LauncherIcon(vm: AppViewModel, item: LauncherItem) {
    val icon by produceState<ImageBitmap?>(null, item.target) {
        value = if (item.kind == LauncherKind.LINK) null else vm.appIcon(item.target)
    }
    // A little room at the bottom-right so a clone's badge sits on the corner, not over the logo
    Box(Modifier.size(46.dp)) {
        Box(Modifier.align(Alignment.TopStart)) {
            AppIconBox(icon, if (item.kind == LauncherKind.LINK) "🔗" else "📱")
        }
        if (item.kind == LauncherKind.CLONE) {
            // Marks the copy, like Android's own "dual app" badge: a small round "2" with a ring
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Card)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(Accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "2", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}

@Composable
private fun AppIconBox(icon: ImageBitmap?, fallback: String) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Card2), contentAlignment = Alignment.Center) {
        if (icon != null) Image(icon, null, Modifier.fillMaxSize())
        else Text(fallback, fontSize = 20.sp)
    }
}

@Composable
private fun AppChooser(vm: AppViewModel, title: String, onBack: () -> Unit, onPick: (InstalledApp) -> Unit) {
    BackHandler(onBack = onBack)
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("←  Back") }
            Text(title, color = TextColor, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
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
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(app) }.padding(10.dp),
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
private fun SettingsTab(vm: AppViewModel, actions: HiddenActions) {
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
        ClonedAppsCard(vm, actions)
        BrowserDataCard(vm)
        UpdateCard(vm)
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
private fun ClonedAppsCard(vm: AppViewModel, actions: HiddenActions) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp)) {
        Text("Cloned apps", color = TextColor, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(
            if (vm.profileReady) "Set up. Cloned apps have their own accounts and data, and are hidden from the " +
                "Work tab while Calculatory is locked."
            else "Not set up. Add one from the Apps tab with + → Add a cloned app.",
            color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
        )
        if (vm.profileReady) {
            Button(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.buttonColors(containerColor = Danger),
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("Delete all cloned apps") }
        } else {
            Button(
                onClick = actions::setUpClonedApps,
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("Set up") }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Delete all cloned apps?",
            "This deletes Calculatory's work profile with every cloned app and all their accounts and data. " +
                "The normal apps aren't touched.",
            "Delete", onDismiss = { confirmDelete = false }
        ) {
            confirmDelete = false
            actions.profileCommand(ClonedApps.CMD_DELETE_PROFILE) { _ -> }
            ClonedApps.setClonesShown(context, false)
            vm.forgetClones()
            vm.showAlert("Cloned apps deleted")
        }
    }
}

@Composable
private fun BrowserDataCard(vm: AppViewModel) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp)) {
        Text("Private browser", color = TextColor, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(
            "Sites you open here never show in Chrome. Sign-ins are kept until you clear them.",
            color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Button(
            onClick = { confirm = true },
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            modifier = Modifier.padding(top = 8.dp)
        ) { Text("Clear browsing data") }
    }
    if (confirm) {
        ConfirmDialog(
            "Clear browsing data?",
            "Signs you out of every site in the private browser and erases its cookies, cache and site data.",
            "Clear", onDismiss = { confirm = false }
        ) {
            confirm = false
            PrivateBrowser.clearData(context)
            vm.showAlert("Browsing data cleared")
        }
    }
}

@Composable
private fun UpdateCard(vm: AppViewModel) {
    val context = LocalContext.current
    val state = vm.update

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Card).padding(14.dp)) {
        Text("App updates", color = TextColor, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text("Version ${vm.currentVersion}", color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))

        val ok = Color(0xFF6CCB5F)
        val bad = Color(0xFFFF6B5B)
        when (state) {
            UpdateState.Idle, UpdateState.Checking -> Unit
            is UpdateState.UpToDate ->
                StatusText("You have the latest version.", ok)
            is UpdateState.Available ->
                StatusText("Version ${state.release.version} is available.", TextColor)
            is UpdateState.Downloading -> {
                StatusText("Downloading version ${state.release.version}…", TextColor)
                if (state.progress < 0f) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Accent)
                } else {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = Accent
                    )
                }
            }
            is UpdateState.Ready ->
                StatusText("Version ${state.release.version} is downloaded. Tap Install, then confirm.", ok)
            is UpdateState.Failed ->
                StatusText(state.message, bad)
        }

        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val accent = ButtonDefaults.buttonColors(containerColor = Accent)
            when (state) {
                is UpdateState.Available -> {
                    if (state.release.apkUrl != null) {
                        val size = if (state.release.apkSize > 0) " (%.1f MB)".format(state.release.apkSize / 1_048_576.0) else ""
                        Button(onClick = { vm.downloadUpdate(state.release) }, colors = accent) { Text("Download$size") }
                    } else {
                        Button(onClick = { vm.openReleasePage(context, state.release) }, colors = accent) { Text("Open release page") }
                    }
                    TextButton(onClick = { vm.openReleasePage(context, state.release) }) { Text("What's new") }
                }
                is UpdateState.Downloading -> Unit
                is UpdateState.Ready ->
                    Button(onClick = { vm.installUpdate(context) }, colors = accent) { Text("Install") }
                is UpdateState.Failed ->
                    Button(
                        onClick = { state.release?.let(vm::downloadUpdate) ?: vm.checkForUpdate() },
                        colors = accent
                    ) { Text("Try again") }
                UpdateState.Checking -> {
                    Button(onClick = {}, enabled = false) { Text("Checking…") }
                    CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
                }
                UpdateState.Idle, is UpdateState.UpToDate ->
                    Button(onClick = vm::checkForUpdate, colors = accent) { Text("Check for updates") }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, color: Color) {
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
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

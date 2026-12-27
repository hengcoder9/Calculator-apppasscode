package com.calculator.app

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

data class Alert(val text: String, val danger: Boolean, val id: Long = System.nanoTime())

/** An installed app that can be added to the hidden launcher. */
data class InstalledApp(val packageName: String, val label: String)

/** Where the "Check for updates" card is. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: String) : UpdateState
    data class Available(val release: Release) : UpdateState
    /** [progress] runs from 0 to 1, or is -1 when GitHub didn't send the size. */
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    /** Downloaded; [openNow] opens Android's installer as soon as the screen sees it. */
    data class Ready(val release: Release, val apk: File, val openNow: Boolean) : UpdateState
    data class Failed(val message: String, val release: Release?) : UpdateState
}

enum class HiddenTab(val emoji: String, val title: String) {
    APPS("📱", "Apps"), NOTES("📝", "Notes"), PHOTOS("🖼", "Photos"), SETTINGS("⚙", "Settings")
}

/** Holds the calculator, lock state and hidden data across screen rotations. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val engine = CalculatorEngine()
    private val vault = VaultRepository(app.filesDir)
    private val passcode = PasscodeStore(
        PrefsKeyValueStore(app.getSharedPreferences("calculatory", Context.MODE_PRIVATE)),
        vault
    )
    private val pm: PackageManager get() = getApplication<Application>().packageManager

    // ── Calculator state ──
    /** Bumped after every change to [engine], so the screen redraws. */
    var version by mutableIntStateOf(0)
        private set
    var unlocked by mutableStateOf(false)
        private set
    var alert by mutableStateOf<Alert?>(null)
        private set
    var failedAttempts by mutableIntStateOf(passcode.failedAttempts)
        private set
    /** True until a passcode exists: shows the "set your passcode" hint. */
    var needsSetup by mutableStateOf(!passcode.hasPasscode)
        private set
    /** Length of the passcode just saved, for the confirmation dialog (0 = hidden). */
    var savedPasscodeLength by mutableIntStateOf(0)
        private set
    var wiping by mutableStateOf(false)
        private set

    // ── Hidden screen state ──
    var tab by mutableStateOf(HiddenTab.APPS)
    var launcherItems by mutableStateOf(emptyList<LauncherItem>())
        private set
    var notes by mutableStateOf(emptyList<Note>())
        private set
    var photos by mutableStateOf(emptyList<File>())
        private set
    /** The note open in the editor (a new one has an id not yet in [notes]). */
    var editingNote by mutableStateOf<Note?>(null)
    /** Index in [photos] of the photo open full screen. */
    var viewingPhoto by mutableStateOf<Int?>(null)
    var choosingApp by mutableStateOf(false)
    /** The app chooser, picking an app to clone into the work profile. */
    var choosingClone by mutableStateOf(false)
    /** The page open in the private browser, or null when it's closed. */
    var browsing by mutableStateOf<String?>(null)
    /** Calculatory's work profile for cloned apps exists and answers. */
    var profileReady by mutableStateOf(false)
        private set
    /** Set while Android's work-profile setup runs. */
    var settingUpProfile by mutableStateOf(false)
    var installedApps by mutableStateOf<List<InstalledApp>?>(null)
        private set
    var importing by mutableIntStateOf(0)
        private set
    var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    /** Set while the photo picker is open, so leaving for it doesn't lock the app. */
    var keepUnlockedForPicker = false

    private val iconCache = LruCache<String, ImageBitmap>(200)
    private val thumbCache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    // ── Calculator ──
    fun press(action: CalculatorEngine.() -> Unit) {
        engine.action()
        version++
    }

    fun pressWithMessage(action: CalculatorEngine.() -> String?) {
        engine.action()?.let { showAlert(it) }
        version++
    }

    fun equals() {
        val code = engine.equals()
        version++
        if (code == null) return

        when (val result = passcode.verify(code)) {
            PasscodeResult.FirstSetup -> {
                needsSetup = false
                savedPasscodeLength = code.length
            }
            PasscodeResult.Unlocked -> {
                failedAttempts = 0
                press { clear() }
                unlock()
            }
            is PasscodeResult.Restored -> {
                failedAttempts = 0
                showAlert(if (result.dataRestored) "Data Restored!" else "Attempts reset")
            }
            is PasscodeResult.Wrong -> {
                failedAttempts = result.failedAttempts
                if (result.remaining == 1) {
                    showAlert("⚠ Last chance — 1 attempt remaining", danger = true)
                } else {
                    showAlert("Wrong passcode — ${result.remaining} attempts left")
                }
            }
            PasscodeResult.Wiped -> {
                failedAttempts = 0
                wiping = true
            }
        }
    }

    fun dismissSavedDialog() {
        savedPasscodeLength = 0
        showAlert("Passcode set! Use it next time to unlock.")
    }

    /** Called when the wipe animation finishes: start again as on first launch. */
    fun finishWipe() {
        wiping = false
        needsSetup = true
        alert = null
        press { clear() }
    }

    private fun unlock() {
        alert = null
        tab = HiddenTab.APPS
        refreshProfile()
        reloadVault()
        unlocked = true
        // Check GitHub once per app run; a newer version downloads by itself
        if (!autoChecked) {
            autoChecked = true
            checkForUpdate()
        }
    }

    fun lock() {
        if (!unlocked) return
        unlocked = false
        editingNote?.let { saveNote(it) }
        editingNote = null
        viewingPhoto = null
        choosingApp = false
        choosingClone = false
        browsing = null
        launcherItems = emptyList()
        notes = emptyList()
        photos = emptyList()
        thumbCache.evictAll()
        alert = null
        press { clear() }
    }

    private fun reloadVault() {
        launcherItems = vault.loadLauncher()
        notes = vault.loadNotes().sortedByDescending { it.updatedAt }
        photos = vault.photos()
    }

    fun clearAlert(id: Long) {
        if (alert?.id == id) alert = null
    }

    fun showAlert(text: String, danger: Boolean = false) {
        alert = Alert(text, danger)
    }

    // ── Apps & links ──
    fun openAppChooser() {
        choosingApp = true
        if (installedApps != null) return
        viewModelScope.launch {
            installedApps = withContext(Dispatchers.IO) {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val own = getApplication<Application>().packageName
                pm.queryIntentActivities(intent, 0)
                    .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                    .filter { it.packageName != own }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }
        }
    }

    fun openCloneChooser() {
        openAppChooser()
        choosingApp = false
        choosingClone = true
    }

    fun addClone(app: InstalledApp) {
        choosingClone = false
        if (launcherItems.any { it.kind == LauncherKind.CLONE && it.target == app.packageName }) {
            showAlert("${app.label} is already cloned")
            return
        }
        saveLauncher(launcherItems + LauncherItem(VaultRepository.newId(), LauncherKind.CLONE, app.label, app.packageName))
        showAlert("${app.label} cloned. Sign in to it with any account: it's separate from the normal app.")
    }

    /** Turns a normal app entry into its clone, after the profile has copied the app in. */
    fun convertToClone(item: LauncherItem) {
        if (launcherItems.any { it.kind == LauncherKind.CLONE && it.target == item.target }) {
            deleteItem(item)
        } else {
            saveLauncher(launcherItems.map { if (it.id == item.id) it.copy(kind = LauncherKind.CLONE) else it })
        }
        showAlert("${item.label} now opens its clone, with its own accounts and data.")
    }

    /** Forgets every cloned app, after the work profile was deleted. */
    fun forgetClones() {
        saveLauncher(launcherItems.filter { it.kind != LauncherKind.CLONE })
        profileReady = false
    }

    fun refreshProfile() {
        profileReady = ClonedApps.isReady(getApplication())
    }

    fun openBrowser(url: String = PrivateBrowser.HOME) {
        browsing = url
    }

    fun closeBrowser() {
        browsing = null
    }

    fun addApp(app: InstalledApp) {
        choosingApp = false
        if (launcherItems.any { it.kind == LauncherKind.APP && it.target == app.packageName }) {
            showAlert("${app.label} is already in the list")
            return
        }
        saveLauncher(launcherItems + LauncherItem(VaultRepository.newId(), LauncherKind.APP, app.label, app.packageName))
    }

    /** Returns an error to show in the dialog, or null when the link was added. */
    fun addLink(label: String, url: String): String? {
        val clean = Links.normalize(url) ?: return "Enter a web address, like example.com"
        val name = label.trim().ifEmpty { Links.host(clean) ?: clean }
        saveLauncher(launcherItems + LauncherItem(VaultRepository.newId(), LauncherKind.LINK, name, clean))
        return null
    }

    fun renameItem(item: LauncherItem, label: String) {
        val name = label.trim()
        if (name.isEmpty()) return
        saveLauncher(launcherItems.map { if (it.id == item.id) it.copy(label = name) else it })
    }

    fun deleteItem(item: LauncherItem) = saveLauncher(launcherItems.filter { it.id != item.id })

    fun moveItem(item: LauncherItem, offset: Int) {
        val list = launcherItems.toMutableList()
        val from = list.indexOfFirst { it.id == item.id }
        val to = from + offset
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        saveLauncher(list)
    }

    private fun saveLauncher(items: List<LauncherItem>) {
        vault.saveLauncher(items)
        launcherItems = items
    }

    /** The intent that opens [item], or null if its app is no longer installed. */
    fun intentFor(item: LauncherItem): Intent? = when (item.kind) {
        LauncherKind.APP -> pm.getLaunchIntentForPackage(item.target)
        LauncherKind.LINK, LauncherKind.CLONE -> null
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens an app or link; links open in the private browser. Cloned apps are opened by the screen. */
    fun open(context: Context, item: LauncherItem) {
        if (item.kind == LauncherKind.LINK) {
            openBrowser(item.target)
            return
        }
        val intent = intentFor(item)
        if (intent == null) {
            showAlert("${item.label} isn't installed anymore", danger = true)
            return
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            showAlert("No app can open this link", danger = true)
        }
    }

    suspend fun appIcon(packageName: String): ImageBitmap? {
        iconCache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(packageName).toBitmap(144, 144).asImageBitmap() }.getOrNull()
        }?.also { iconCache.put(packageName, it) }
    }

    // ── Notes ──
    fun newNote() {
        editingNote = Note(VaultRepository.newId(), "", "", System.currentTimeMillis())
    }

    /** Saves the note being edited; an empty note is dropped instead. */
    fun saveNote(note: Note) {
        val others = notes.filter { it.id != note.id }
        val existing = notes.firstOrNull { it.id == note.id }
        val updated = when {
            note.title.isBlank() && note.body.isBlank() -> others
            existing != null && existing.title == note.title && existing.body == note.body -> notes
            else -> listOf(note.copy(updatedAt = System.currentTimeMillis())) + others
        }
        if (updated !== notes) {
            vault.saveNotes(updated)
            notes = updated
        }
    }

    fun deleteNote(note: Note) {
        val updated = notes.filter { it.id != note.id }
        vault.saveNotes(updated)
        notes = updated
        editingNote = null
    }

    // ── Photos ──
    fun importPhotos(uris: List<Uri>) {
        keepUnlockedForPicker = false
        if (uris.isEmpty() || !unlocked) return
        val resolver = getApplication<Application>().contentResolver
        importing += uris.size
        viewModelScope.launch {
            var failed = 0
            for (uri in uris) {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val mime = resolver.getType(uri) ?: "image/jpeg"
                        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
                        resolver.openInputStream(uri)!!.use { vault.importPhoto(it, ext) }
                    }.isSuccess
                }
                if (!ok) failed++
                importing--
                if (unlocked) photos = vault.photos()
            }
            val added = uris.size - failed
            if (unlocked) {
                showAlert(
                    if (failed == 0) "Hid $added photo${if (added == 1) "" else "s"}. The originals are still in your gallery."
                    else "Hid $added, couldn't copy $failed",
                    danger = failed > 0
                )
            }
        }
    }

    suspend fun loadPhoto(file: File, maxSide: Int): ImageBitmap? {
        val key = "${file.path}@$maxSide"
        thumbCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val scale = maxSide.toFloat() / max(info.size.width, info.size.height)
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).toInt()),
                            max(1, (info.size.height * scale).toInt())
                        )
                    }
                }.asImageBitmap()
            }.getOrNull()
        }?.also { thumbCache.put(key, it) }
    }

    fun deletePhoto(file: File) {
        file.delete()
        afterPhotoRemoved()
    }

    /** Copies the photo back to the gallery (Pictures/Calculatory) and removes it from here. */
    fun unhidePhoto(file: File) {
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "image/jpeg"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calculatory")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values
                    )!!
                    try {
                        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                    file.delete()
                }.isSuccess
            }
            if (ok) {
                afterPhotoRemoved()
                showAlert("Moved to your gallery: Pictures/Calculatory")
            } else {
                showAlert("Couldn't save the photo to your gallery", danger = true)
            }
        }
    }

    private fun afterPhotoRemoved() {
        photos = vault.photos()
        val index = viewingPhoto ?: return
        viewingPhoto = if (photos.isEmpty()) null else index.coerceAtMost(photos.lastIndex)
    }

    // ── Settings ──
    /** Returns a message to show; success is true when the passcode changed. */
    fun changePasscode(current: String, new: String, confirm: String): Pair<Boolean, String> {
        if (!passcode.isPasscode(current)) return false to "Current passcode is wrong"
        validateCode(new, confirm)?.let { return false to it }
        if (passcode.isRestoreCode(new)) return false to "The passcode can't be the same as the restore code"
        passcode.changePasscode(current, new)
        return true to "Passcode changed"
    }

    fun changeRestoreCode(current: String, new: String, confirm: String): Pair<Boolean, String> {
        if (!passcode.isPasscode(current)) return false to "Current passcode is wrong"
        validateCode(new, confirm)?.let { return false to it }
        if (passcode.isPasscode(new)) return false to "The restore code can't be the same as the passcode"
        passcode.changeRestoreCode(new)
        return true to "Restore code changed"
    }

    // ── Updates ──
    private val ownPackage: String get() = getApplication<Application>().packageName
    val currentVersion: String by lazy { pm.getPackageInfo(ownPackage, 0).versionName ?: "?" }
    private val currentVersionCode: Long by lazy { PackageInfoCompat.getLongVersionCode(pm.getPackageInfo(ownPackage, 0)) }
    private val updateDir: File get() = File(getApplication<Application>().cacheDir, "updates")
    private var autoChecked = false

    fun checkForUpdate() {
        if (update is UpdateState.Checking || update is UpdateState.Downloading) return
        update = UpdateState.Checking
        viewModelScope.launch {
            update = try {
                val release = withContext(Dispatchers.IO) { UpdateChecker.fetchLatest() }
                if (UpdateChecker.isNewer(release.version, currentVersion)) UpdateState.Available(release)
                else UpdateState.UpToDate(release.version)
            } catch (e: Exception) {
                UpdateState.Failed("Couldn't reach GitHub. Check your internet connection.", null)
            }
            // A newer version with an APK downloads straight away, then Android's installer opens
            (update as? UpdateState.Available)?.release?.takeIf { it.apkUrl != null }?.let {
                if (unlocked) showAlert("Downloading version ${it.version}…")
                downloadUpdate(it)
            }
        }
    }

    fun downloadUpdate(release: Release) {
        val url = release.apkUrl ?: return
        if (update is UpdateState.Downloading) return
        update = UpdateState.Downloading(release, 0f)
        viewModelScope.launch {
            update = try {
                val apk = withContext(Dispatchers.IO) {
                    updateDir.listFiles()?.forEach { it.delete() }
                    val file = File(updateDir, "Calculatory-${release.version}.apk")
                    UpdateChecker.download(url, file) { progress ->
                        viewModelScope.launch(Dispatchers.Main) {
                            if (update is UpdateState.Downloading) update = UpdateState.Downloading(release, progress)
                        }
                    }
                    file
                }
                checkApk(apk)?.let { problem ->
                    apk.delete()
                    UpdateState.Failed(problem, release)
                } ?: UpdateState.Ready(release, apk, openNow = true)
            } catch (e: Exception) {
                UpdateState.Failed("The download didn't finish. Try again.", release)
            }
        }
    }

    /** Makes sure the file is a newer Calculatory before handing it to Android's installer. */
    private fun checkApk(apk: File): String? {
        val info = pm.getPackageArchiveInfo(apk.path, 0) ?: return "The downloaded file isn't a valid app"
        if (info.packageName != ownPackage) return "The downloaded file isn't Calculatory"
        if (PackageInfoCompat.getLongVersionCode(info) <= currentVersionCode) return "The download isn't newer than this version"
        return null
    }

    /** Opens Android's installer for the downloaded APK. Android asks the user to confirm. */
    fun installUpdate(context: Context) {
        val ready = update as? UpdateState.Ready ?: return
        update = ready.copy(openNow = false)
        if (!ready.apk.exists()) {
            update = UpdateState.Available(ready.release)
            return
        }
        val uri = FileProvider.getUriForFile(context, "$ownPackage.updates", ready.apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            showAlert("This phone has no app installer", danger = true)
        }
    }

    fun openReleasePage(context: Context, release: Release) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            showAlert("No app can open this link", danger = true)
        }
    }

    private fun validateCode(new: String, confirm: String): String? = when {
        new.length < 4 -> "Use at least 4 digits"
        !new.all { it.isDigit() } -> "Use digits only"
        new != confirm -> "The two codes don't match"
        else -> null
    }
}

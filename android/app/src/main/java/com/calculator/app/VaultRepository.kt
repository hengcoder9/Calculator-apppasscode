package com.calculator.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/** CLONE: an app copied into Calculatory's work profile, with its own data (see ClonedApps). */
enum class LauncherKind { APP, LINK, CLONE }

/** One entry in the hidden launcher: an installed app (target = package name) or a web link (target = URL). */
data class LauncherItem(
    val id: String,
    val kind: LauncherKind,
    val label: String,
    val target: String,
)

data class Note(
    val id: String,
    val title: String,
    val body: String,
    val updatedAt: Long,
)

/** What the passcode check needs from the hidden data: move it aside, and bring it back. */
interface WipeTarget {
    /** Moves all hidden data into the backup, leaving the hidden screen empty. */
    fun backupAndWipe()
    /** Merges the backup back into the hidden data. Returns false if there was no backup. */
    fun restoreBackup(): Boolean
}

/**
 * Everything behind the passcode, stored in the app's private folder:
 *   vault/launcher.json, vault/notes.json, vault/photos/
 * A wipe moves vault/ to vault_backup/ (like the Windows app's backupAndWipe), and the
 * restore code merges it back, so nothing is lost for good by mistyped codes.
 */
class VaultRepository(private val root: File) : WipeTarget {
    private val vault get() = File(root, "vault")
    private val backup get() = File(root, "vault_backup")
    val photosDir: File get() = File(vault, PHOTOS).apply { mkdirs() }

    // ── Launcher ──
    fun loadLauncher(): List<LauncherItem> = loadLauncher(vault)
    fun saveLauncher(items: List<LauncherItem>) = saveLauncher(vault, items)

    // ── Notes ──
    fun loadNotes(): List<Note> = loadNotes(vault)
    fun saveNotes(notes: List<Note>) = saveNotes(vault, notes)

    // ── Photos ──
    /** Newest first: file names start with the time they were added. */
    fun photos(): List<File> =
        File(vault, PHOTOS).listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedByDescending { it.name } ?: emptyList()

    fun importPhoto(input: InputStream, extension: String): File {
        val name = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.$extension"
        val tmp = File(photosDir, "$name.tmp")
        tmp.outputStream().use { input.copyTo(it) }
        val file = File(photosDir, name)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("Could not save photo")
        }
        return file
    }

    fun hasContent(): Boolean = hasContent(vault)

    override fun backupAndWipe() {
        if (!hasContent(vault)) {
            // Nothing new since the last wipe: keep the existing backup as it is
            vault.deleteRecursively()
            return
        }
        if (backup.exists()) mergeInto(from = vault, to = backup) else moveDir(vault, backup)
        vault.deleteRecursively()
    }

    override fun restoreBackup(): Boolean {
        if (!backup.exists()) return false
        if (vault.exists()) mergeInto(from = backup, to = vault) else moveDir(backup, vault)
        backup.deleteRecursively()
        return true
    }

    /** Adds [from]'s launcher items, notes and photos to [to]; entries in [to] win when ids match. */
    private fun mergeInto(from: File, to: File) {
        to.mkdirs()
        val launcher = loadLauncher(to)
        val launcherIds = launcher.map { it.id }.toSet()
        saveLauncher(to, launcher + loadLauncher(from).filter { it.id !in launcherIds })

        val notes = loadNotes(to)
        val noteIds = notes.map { it.id }.toSet()
        saveNotes(to, notes + loadNotes(from).filter { it.id !in noteIds })

        val toPhotos = File(to, PHOTOS).apply { mkdirs() }
        File(from, PHOTOS).listFiles()?.filter { it.isFile }?.forEach { photo ->
            val dest = File(toPhotos, photo.name)
            if (!dest.exists() && !photo.renameTo(dest)) photo.copyTo(dest)
        }
    }

    private fun moveDir(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) {
            from.copyRecursively(to, overwrite = true)
            from.deleteRecursively()
        }
    }

    companion object {
        private const val PHOTOS = "photos"
        private const val LAUNCHER_FILE = "launcher.json"
        private const val NOTES_FILE = "notes.json"

        fun newId(): String = UUID.randomUUID().toString()

        private fun hasContent(dir: File): Boolean =
            loadLauncher(dir).isNotEmpty() || loadNotes(dir).isNotEmpty() ||
                (File(dir, PHOTOS).listFiles()?.any { it.isFile } == true)

        private fun loadLauncher(dir: File): List<LauncherItem> = readArray(File(dir, LAUNCHER_FILE)).mapNotNull {
            runCatching {
                LauncherItem(
                    id = it.getString("id"),
                    kind = LauncherKind.valueOf(it.getString("kind")),
                    label = it.getString("label"),
                    target = it.getString("target"),
                )
            }.getOrNull()
        }

        private fun saveLauncher(dir: File, items: List<LauncherItem>) = writeArray(
            File(dir, LAUNCHER_FILE),
            items.map {
                JSONObject().put("id", it.id).put("kind", it.kind.name).put("label", it.label).put("target", it.target)
            }
        )

        private fun loadNotes(dir: File): List<Note> = readArray(File(dir, NOTES_FILE)).mapNotNull {
            runCatching {
                Note(
                    id = it.getString("id"),
                    title = it.optString("title"),
                    body = it.optString("body"),
                    updatedAt = it.optLong("updatedAt"),
                )
            }.getOrNull()
        }

        private fun saveNotes(dir: File, notes: List<Note>) = writeArray(
            File(dir, NOTES_FILE),
            notes.map {
                JSONObject().put("id", it.id).put("title", it.title).put("body", it.body).put("updatedAt", it.updatedAt)
            }
        )

        private fun readArray(file: File): List<JSONObject> {
            if (!file.exists()) return emptyList()
            return runCatching {
                val array = JSONArray(file.readText())
                (0 until array.length()).map { array.getJSONObject(it) }
            }.getOrDefault(emptyList())
        }

        /** Writes to a temporary file first, so a crash mid-write can't corrupt the saved data. */
        private fun writeArray(file: File, objects: List<JSONObject>) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(JSONArray(objects).toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) error("Could not save ${file.name}")
            }
        }
    }
}

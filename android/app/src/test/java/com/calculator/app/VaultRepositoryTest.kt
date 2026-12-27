package com.calculator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val repo by lazy { VaultRepository(tmp.root) }

    private fun note(id: String, title: String = id) = Note(id, title, "body $id", 1000L)
    private fun link(id: String) = LauncherItem(id, LauncherKind.LINK, "Site $id", "https://$id.example")
    private fun addPhoto(name: String) = repo.importPhoto(name.byteInputStream(), "jpg")

    @Test fun savesAndLoadsLauncherAndNotes() {
        val items = listOf(link("a"), LauncherItem("b", LauncherKind.APP, "Chrome", "com.android.chrome"))
        repo.saveLauncher(items)
        repo.saveNotes(listOf(note("n1")))
        val fresh = VaultRepository(tmp.root)
        assertEquals(items, fresh.loadLauncher())
        assertEquals(listOf(note("n1")), fresh.loadNotes())
    }

    @Test fun importedPhotosAreListedNewestFirst() {
        val first = addPhoto("one")
        Thread.sleep(5)
        val second = addPhoto("two")
        assertEquals(listOf(second, first), repo.photos())
        assertEquals("two", second.readText())
    }

    @Test fun wipeHidesEverythingAndRestoreBringsItBack() {
        repo.saveLauncher(listOf(link("a")))
        repo.saveNotes(listOf(note("n1")))
        addPhoto("p")

        repo.backupAndWipe()
        assertTrue(repo.loadLauncher().isEmpty())
        assertTrue(repo.loadNotes().isEmpty())
        assertTrue(repo.photos().isEmpty())
        assertFalse(repo.hasContent())

        assertTrue(repo.restoreBackup())
        assertEquals(listOf(link("a")), repo.loadLauncher())
        assertEquals(listOf(note("n1")), repo.loadNotes())
        assertEquals(1, repo.photos().size)
        assertFalse("backup is used up", repo.restoreBackup())
    }

    @Test fun restoreMergesWithDataAddedAfterTheWipe() {
        repo.saveNotes(listOf(note("old")))
        repo.backupAndWipe()
        repo.saveNotes(listOf(note("new")))
        addPhoto("new photo")

        repo.restoreBackup()
        assertEquals(setOf("old", "new"), repo.loadNotes().map { it.id }.toSet())
        assertEquals(1, repo.photos().size)
    }

    @Test fun secondWipeKeepsTheFirstBackup() {
        repo.saveNotes(listOf(note("first")))
        repo.backupAndWipe()
        repo.saveNotes(listOf(note("second")))
        repo.backupAndWipe()
        repo.backupAndWipe() // nothing new: must not drop anything

        repo.restoreBackup()
        assertEquals(setOf("first", "second"), repo.loadNotes().map { it.id }.toSet())
    }

    @Test fun restoreWithoutBackupDoesNothing() {
        repo.saveNotes(listOf(note("n")))
        assertFalse(repo.restoreBackup())
        assertEquals(1, repo.loadNotes().size)
    }

    @Test fun corruptFileReadsAsEmpty() {
        java.io.File(tmp.root, "vault").mkdirs()
        java.io.File(tmp.root, "vault/notes.json").writeText("{not json")
        assertTrue(repo.loadNotes().isEmpty())
    }

    @Test fun linksGetHttpsAndRejectNonAddresses() {
        assertEquals("https://example.com", Links.normalize(" example.com "))
        assertEquals("http://example.com/a?b=1", Links.normalize("http://example.com/a?b=1"))
        assertNull(Links.normalize("hello"))
        assertNull(Links.normalize("two words.com"))
        assertNull(Links.normalize(""))
        assertEquals("example.com", Links.host("https://example.com/path"))
    }
}

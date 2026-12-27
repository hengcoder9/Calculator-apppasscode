package com.calculator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryStore : KeyValueStore {
    val strings = mutableMapOf<String, String>()
    val ints = mutableMapOf<String, Int>()
    override fun getString(key: String) = strings[key]
    override fun getInt(key: String, default: Int) = ints[key] ?: default
    override fun putString(key: String, value: String?) {
        if (value == null) strings.remove(key) else strings[key] = value
    }
    override fun putInt(key: String, value: Int) { ints[key] = value }
}

/** Records wipes and restores instead of touching files. */
private class FakeData : WipeTarget {
    var hasBackup = false
    var wipes = 0
    override fun backupAndWipe() { wipes++; hasBackup = true }
    override fun restoreBackup(): Boolean = hasBackup.also { hasBackup = false }
}

class PasscodeStoreTest {

    private val data = FakeData()
    private val store = PasscodeStore(MemoryStore(), data)

    @Test fun firstCodeBecomesPasscodeThenUnlocks() {
        assertEquals(PasscodeResult.FirstSetup, store.verify("2580"))
        assertEquals(PasscodeResult.Unlocked, store.verify("2580"))
    }

    @Test fun usesSameHashAsWindowsApp() {
        // Value from the Windows app's hashPasscode("1234") in main.js (Node crypto)
        val windowsHash = "5c1e5c78f46bf9d61970d41d55763ab2b0d80598708351b6b57ea8be0569a6cb"
        assertEquals(windowsHash, PasscodeStore.hash("1234"))
        val kv = MemoryStore()
        PasscodeStore(kv, FakeData()).verify("1234")
        assertEquals(windowsHash, kv.strings["passcodeHash"])
    }

    @Test fun threeWrongCodesWipeAndNextCodeIsNewPasscode() {
        store.verify("2580")
        assertEquals(PasscodeResult.Wrong(1, 2), store.verify("1"))
        assertEquals(PasscodeResult.Wrong(2, 1), store.verify("2"))
        assertEquals(PasscodeResult.Wiped, store.verify("3"))
        assertEquals(1, data.wipes)
        assertFalse(store.hasPasscode)
        assertEquals(PasscodeResult.FirstSetup, store.verify("1111"))
        assertEquals(PasscodeResult.Unlocked, store.verify("1111"))
    }

    @Test fun restoreCodeAfterWipeBringsDataBackBeforeNewPasscodeIsSet() {
        store.verify("2580")
        repeat(3) { store.verify("1") }
        assertEquals(PasscodeResult.Restored(dataRestored = true), store.verify(PasscodeStore.DEFAULT_RESTORE_CODE))
        assertFalse(data.hasBackup)
        // The passcode was erased by the wipe, so the next code sets a new one
        assertEquals(PasscodeResult.FirstSetup, store.verify("2580"))
    }

    @Test fun restoreCodeResetsAttempts() {
        store.verify("2580")
        store.verify("1")
        store.verify("2")
        assertEquals(PasscodeResult.Restored(dataRestored = false), store.verify(PasscodeStore.DEFAULT_RESTORE_CODE))
        assertEquals(0, store.failedAttempts)
        assertEquals(PasscodeResult.Wrong(1, 2), store.verify("3"))
    }

    @Test fun restoreCodeWithNothingToRestoreCountsAsWrong() {
        store.verify("2580")
        assertEquals(PasscodeResult.Wrong(1, 2), store.verify(PasscodeStore.DEFAULT_RESTORE_CODE))
    }

    @Test fun changedRestoreCodeSurvivesWipe() {
        store.verify("2580")
        store.changeRestoreCode("7777")
        repeat(3) { store.verify("1") }
        assertTrue(store.isRestoreCode("7777"))
        assertFalse(store.isRestoreCode(PasscodeStore.DEFAULT_RESTORE_CODE))
        assertEquals(PasscodeResult.Restored(dataRestored = true), store.verify("7777"))
    }

    @Test fun correctPasscodeResetsAttempts() {
        store.verify("2580")
        store.verify("1")
        store.verify("2580")
        assertEquals(0, store.failedAttempts)
    }

    @Test fun changePasscodeNeedsOldOne() {
        store.verify("2580")
        assertFalse(store.changePasscode("0000", "4444"))
        assertTrue(store.changePasscode("2580", "4444"))
        assertEquals(PasscodeResult.Unlocked, store.verify("4444"))
    }
}

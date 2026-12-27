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

class PasscodeStoreTest {

    @Test fun firstCodeBecomesPasscodeThenUnlocks() {
        val store = PasscodeStore(MemoryStore())
        assertEquals(PasscodeResult.FirstSetup, store.verify("2580"))
        assertEquals(PasscodeResult.Unlocked, store.verify("2580"))
    }

    @Test fun usesSameHashAsWindowsApp() {
        // Value from the Windows app's hashPasscode("1234") in main.js (Node crypto)
        val windowsHash = "5c1e5c78f46bf9d61970d41d55763ab2b0d80598708351b6b57ea8be0569a6cb"
        assertEquals(windowsHash, PasscodeStore.hash("1234"))
        val kv = MemoryStore()
        PasscodeStore(kv).verify("1234")
        assertEquals(windowsHash, kv.strings["passcodeHash"])
    }

    @Test fun threeWrongCodesWipeAndNextCodeIsNewPasscode() {
        val store = PasscodeStore(MemoryStore())
        store.verify("2580")
        assertEquals(PasscodeResult.Wrong(1, 2), store.verify("1"))
        assertEquals(PasscodeResult.Wrong(2, 1), store.verify("2"))
        assertEquals(PasscodeResult.Wiped, store.verify("3"))
        assertFalse(store.hasPasscode)
        assertEquals(PasscodeResult.FirstSetup, store.verify("1111"))
        assertEquals(PasscodeResult.Unlocked, store.verify("1111"))
    }

    @Test fun restoreCodeResetsAttempts() {
        val store = PasscodeStore(MemoryStore())
        store.verify("2580")
        store.verify("1")
        store.verify("2")
        assertEquals(PasscodeResult.Restored, store.verify(PasscodeStore.DEFAULT_RESTORE_CODE))
        assertEquals(0, store.failedAttempts)
        assertEquals(PasscodeResult.Wrong(1, 2), store.verify("3"))
    }

    @Test fun correctPasscodeResetsAttempts() {
        val store = PasscodeStore(MemoryStore())
        store.verify("2580")
        store.verify("1")
        store.verify("2580")
        assertEquals(0, store.failedAttempts)
    }

    @Test fun changePasscodeNeedsOldOne() {
        val store = PasscodeStore(MemoryStore())
        store.verify("2580")
        assertFalse(store.changePasscode("0000", "4444"))
        assertTrue(store.changePasscode("2580", "4444"))
        assertEquals(PasscodeResult.Unlocked, store.verify("4444"))
    }
}

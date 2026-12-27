package com.calculator.app

import android.content.SharedPreferences
import java.security.MessageDigest

/** The little storage the passcode needs; kept as an interface so tests can run without Android. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun getInt(key: String, default: Int): Int
    fun putString(key: String, value: String?)
    fun putInt(key: String, value: Int)
}

class PrefsKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String) = prefs.getString(key, null)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }
    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).commit()
    }
}

sealed interface PasscodeResult {
    /** No passcode existed, so this code became the passcode. */
    data object FirstSetup : PasscodeResult
    data object Unlocked : PasscodeResult
    /** The restore code was entered: the wrong-attempt count is back to zero, and any wiped data is back. */
    data class Restored(val dataRestored: Boolean) : PasscodeResult
    data class Wrong(val failedAttempts: Int, val remaining: Int) : PasscodeResult
    /** Too many wrong attempts: the passcode was erased and the hidden data moved to the backup. */
    data object Wiped : PasscodeResult
}

/**
 * The secret passcode, with the same rules as the Windows app (main.js, verify-passcode):
 * the first code entered becomes the passcode, 3 wrong codes in a row erase the passcode and
 * move the hidden data to a backup, and the restore code (9999 unless changed) brings it back.
 * Codes are stored only as salted SHA-256 hashes, the same hashing the Windows app uses.
 */
class PasscodeStore(private val kv: KeyValueStore, private val data: WipeTarget) {

    val failedAttempts: Int get() = kv.getInt(KEY_FAILED, 0)

    val hasPasscode: Boolean get() = kv.getString(KEY_PASSCODE) != null

    private val restoreCodeHash: String
        get() = kv.getString(KEY_RESTORE) ?: hash(DEFAULT_RESTORE_CODE)

    fun verify(code: String): PasscodeResult {
        val h = hash(code)
        val passcodeHash = kv.getString(KEY_PASSCODE)

        if (passcodeHash != null && h == passcodeHash) {
            kv.putInt(KEY_FAILED, 0)
            return PasscodeResult.Unlocked
        }
        if (h == restoreCodeHash) {
            val dataRestored = data.restoreBackup()
            if (dataRestored || failedAttempts > 0) {
                kv.putInt(KEY_FAILED, 0)
                return PasscodeResult.Restored(dataRestored)
            }
        }
        if (passcodeHash == null) {
            kv.putString(KEY_PASSCODE, h)
            kv.putInt(KEY_FAILED, 0)
            return PasscodeResult.FirstSetup
        }

        val failed = failedAttempts + 1
        if (failed >= MAX_FAILS) {
            data.backupAndWipe()
            kv.putString(KEY_PASSCODE, null)
            kv.putInt(KEY_FAILED, 0)
            return PasscodeResult.Wiped
        }
        kv.putInt(KEY_FAILED, failed)
        return PasscodeResult.Wrong(failed, MAX_FAILS - failed)
    }

    fun isPasscode(code: String): Boolean = kv.getString(KEY_PASSCODE) == hash(code)

    fun isRestoreCode(code: String): Boolean = restoreCodeHash == hash(code)

    fun changePasscode(oldCode: String, newCode: String): Boolean {
        if (kv.getString(KEY_PASSCODE) != hash(oldCode)) return false
        kv.putString(KEY_PASSCODE, hash(newCode))
        return true
    }

    fun changeRestoreCode(newCode: String) {
        kv.putString(KEY_RESTORE, hash(newCode))
    }

    companion object {
        const val MAX_FAILS = 3
        const val DEFAULT_RESTORE_CODE = "9999"
        private const val KEY_PASSCODE = "passcodeHash"
        private const val KEY_RESTORE = "restoreCodeHash"
        private const val KEY_FAILED = "failedAttempts"

        fun hash(code: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest((code + "chrome-mgr-salt").toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}

package com.calculator.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

data class Alert(val text: String, val danger: Boolean, val id: Long = System.nanoTime())

/** Holds the calculator and lock state across screen rotations. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val engine = CalculatorEngine()
    private val passcode = PasscodeStore(
        PrefsKeyValueStore(app.getSharedPreferences("calculatory", Context.MODE_PRIVATE))
    )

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
                unlocked = true
            }
            PasscodeResult.Restored -> {
                failedAttempts = 0
                showAlert("Data Restored!")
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

    fun lock() {
        if (unlocked) {
            unlocked = false
            press { clear() }
        }
    }

    fun clearAlert(id: Long) {
        if (alert?.id == id) alert = null
    }

    private fun showAlert(text: String, danger: Boolean = false) {
        alert = Alert(text, danger)
    }
}

package com.calculator.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Colors from the Windows app's src/calculator.css
private val Bg = Color(0xFF1C1C1C)
private val Surface2 = Color(0xFF383838)
private val Accent = Color(0xFF0078D4)
private val TextColor = Color.White
private val TextDim = Color(0xFFAAAAAA)
private val OpBg = Color(0xFF3A3A3A)
private val NumBg = Color(0xFF2D2D2D)
private val FnBg = Color(0xFF252525)
private val Danger = Color(0xFFC42B1C)
private val Warn = Color(0xFFE8A317)

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    // The system photo picker: no storage permission needed
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.importPhotos(uris)
    }

    private fun openPhotoPicker() {
        vm.keepUnlockedForPicker = true
        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // ── Cloned apps (work profile) ──
    private var commandCallback: ((String?) -> Unit)? = null

    private val runCommand = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val error = if (result.resultCode == RESULT_OK) null
        else result.data?.getStringExtra(ClonedApps.EXTRA_ERROR) ?: "The cloned apps space didn't answer"
        commandCallback?.invoke(error)
        commandCallback = null
    }

    private val provision = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) {
            vm.settingUpProfile = false
            vm.showAlert("Cloned apps weren't set up. Android allows one work profile per phone, and only for its main user.", danger = true)
            return@registerForActivityResult
        }
        waitForProfile()
    }

    /** The profile finishes its own setup in the background: wait until it answers. */
    private fun waitForProfile() {
        lifecycleScope.launch {
            for (i in 0 until 30) {
                vm.refreshProfile()
                if (vm.profileReady) break
                delay(500)
            }
            if (!vm.settingUpProfile) return@launch
            vm.settingUpProfile = false
            if (vm.profileReady) vm.openCloneChooser()
            else vm.showAlert("The work profile was made, but isn't answering yet. Try again in a moment.", danger = true)
        }
    }

    private val actions = object : HiddenActions {
        override fun addPhotos() = openPhotoPicker()

        override fun setUpClonedApps() {
            vm.keepUnlockedForPicker = true
            vm.settingUpProfile = true
            try {
                provision.launch(ClonedApps.provisioningIntent(this@MainActivity))
            } catch (e: ActivityNotFoundException) {
                vm.keepUnlockedForPicker = false
                vm.settingUpProfile = false
                vm.showAlert("This phone doesn't support work profiles", danger = true)
            }
        }

        override fun profileCommand(cmd: String, pkg: String?, stayUnlocked: Boolean, onDone: (String?) -> Unit) {
            vm.keepUnlockedForPicker = stayUnlocked
            commandCallback = onDone
            try {
                runCommand.launch(ClonedApps.command(this@MainActivity, cmd, pkg))
            } catch (e: ActivityNotFoundException) {
                commandCallback = null
                vm.keepUnlockedForPicker = false
                vm.refreshProfile()
                onDone("The cloned apps space is turned off or missing. Turn on work apps, then try again.")
            }
        }

        override fun lock() {
            if (vm.profileReady && ClonedApps.clonesShown(this@MainActivity)) {
                profileCommand(ClonedApps.CMD_HIDE_ALL) { error ->
                    if (error == null) ClonedApps.setClonesShown(this@MainActivity, false)
                    vm.lock()
                }
            } else {
                vm.lock()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ClonedApps.disableCommandsHere(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Surface2)) {
                // Keep the hidden screen out of screenshots and the recent-apps preview
                // (debug builds allow screenshots, for testing)
                LaunchedEffect(vm.unlocked) {
                    val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
                    if (vm.unlocked && !debuggable) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (vm.unlocked) HiddenScreen(vm, actions) else CalculatorScreen(vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.keepUnlockedForPicker = false
        // Android's setup can end without handing back a result: don't leave the "Setting up" dialog stuck
        if (vm.settingUpProfile) waitForProfile()
    }

    override fun onStop() {
        super.onStop()
        // Leaving the app locks the hidden screen again (rotation and the photo picker do not)
        if (!isChangingConfigurations && !vm.keepUnlockedForPicker) vm.lock()
    }
}

@Composable
private fun CalculatorScreen(vm: AppViewModel) {
    @Suppress("UNUSED_VARIABLE") val redraw = vm.version
    val engine = vm.engine

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            if (vm.needsSetup) SetupHint(engine.passcodeBuffer.length)
            Box(Modifier.fillMaxWidth().weight(1f)) {
                DisplayArea(engine.expression, engine.display)
                Column(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
                    vm.alert?.let { AlertBanner(it, vm) }
                    FailDots(vm.failedAttempts)
                }
            }
            MemoryRow(vm)
            Keypad(vm, Modifier.fillMaxWidth().weight(2.4f))
        }

        if (vm.wiping) WipeOverlay(vm)
    }

    if (vm.savedPasscodeLength > 0) {
        AlertDialog(
            onDismissRequest = vm::dismissSavedDialog,
            confirmButton = { TextButton(onClick = vm::dismissSavedDialog) { Text("Got it") } },
            title = { Text("🔐  Passcode saved") },
            text = {
                Column {
                    Text("Saved: " + "•".repeat(vm.savedPasscodeLength), fontSize = 20.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("To open the hidden screen, type these digits on the calculator and press =.")
                }
            }
        )
    }
}

@Composable
private fun SetupHint(entered: Int) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Surface2)
            .padding(12.dp)
    ) {
        Text("🔐  Set your passcode", color = TextColor, fontWeight = FontWeight.SemiBold)
        Text(
            "Enter a number sequence on the calculator, then press = to save your passcode.",
            color = TextDim, fontSize = 13.sp
        )
        Text(
            "Entered: " + (if (entered > 0) "•".repeat(entered) else "—"),
            color = TextColor, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun DisplayArea(expression: String, display: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.End
    ) {
        Text(expression.ifEmpty { " " }, color = TextDim, fontSize = 16.sp, maxLines = 1)
        val size = when {
            display.length <= 10 -> 52.sp
            display.length <= 14 -> 40.sp
            display.length <= 18 -> 32.sp
            else -> 26.sp
        }
        Text(
            display, color = TextColor, fontSize = size, fontWeight = FontWeight.SemiBold,
            maxLines = 1, textAlign = TextAlign.End
        )
    }
}

@Composable
private fun AlertBanner(alert: Alert, vm: AppViewModel) {
    LaunchedEffect(alert.id) {
        delay(3000)
        vm.clearAlert(alert.id)
    }
    Text(
        alert.text,
        color = if (alert.danger) Color.White else Color(0xFF1A1A1A),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (alert.danger) Danger else Warn)
            .padding(10.dp)
    )
}

@Composable
private fun FailDots(count: Int) {
    if (count <= 0) return
    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Danger))
        }
    }
}

@Composable
private fun MemoryRow(vm: AppViewModel) {
    Row(Modifier.fillMaxWidth().height(40.dp)) {
        MemKey("MC") { vm.press { memoryClear() } }
        MemKey("MR") { vm.press { memoryRecall() } }
        MemKey("M+") { vm.press { memoryAdd() } }
        MemKey("M−") { vm.press { memorySubtract() } }
        MemKey("MS") { vm.press { memoryStore() } }
    }
}

@Composable
private fun RowScope.MemKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = TextDim, fontSize = 14.sp)
    }
}

private enum class KeyStyle(val bg: Color, val fg: Color) {
    FN(FnBg, TextColor), NUM(NumBg, TextColor), OP(OpBg, TextColor), EQ(Accent, Color.White)
}

private data class Key(val label: String, val style: KeyStyle, val onPress: (AppViewModel) -> Unit)

private fun digitKey(d: Char) = Key(d.toString(), KeyStyle.NUM) { it.press { digit(d) } }
private fun opKey(op: Op) = Key(op.symbol, KeyStyle.OP) { it.press { operator(op) } }

// Same layout as the Windows app's keypad
private val keyRows = listOf(
    listOf(
        Key("%", KeyStyle.FN) { it.press { percent() } },
        Key("CE", KeyStyle.FN) { it.press { clearEntry() } },
        Key("C", KeyStyle.FN) { it.press { clear() } },
        Key("⌫", KeyStyle.FN) { it.press { backspace() } },
    ),
    listOf(
        Key("¹⁄ₓ", KeyStyle.FN) { it.pressWithMessage { reciprocal() } },
        Key("x²", KeyStyle.FN) { it.press { square() } },
        Key("²√x", KeyStyle.FN) { it.pressWithMessage { squareRoot() } },
        opKey(Op.DIVIDE),
    ),
    listOf(digitKey('7'), digitKey('8'), digitKey('9'), opKey(Op.MULTIPLY)),
    listOf(digitKey('4'), digitKey('5'), digitKey('6'), opKey(Op.SUBTRACT)),
    listOf(digitKey('1'), digitKey('2'), digitKey('3'), opKey(Op.ADD)),
    listOf(
        Key("+/−", KeyStyle.FN) { it.press { negate() } },
        digitKey('0'),
        Key(".", KeyStyle.NUM) { it.press { dot() } },
        Key("=", KeyStyle.EQ) { it.equals() },
    ),
)

@Composable
private fun Keypad(vm: AppViewModel, modifier: Modifier) {
    Column(modifier) {
        for (row in keyRows) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (key in row) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(key.style.bg)
                            .clickable { key.onPress(vm) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(key.label, color = key.style.fg, fontSize = 22.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WipeOverlay(vm: AppViewModel) {
    var started by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(1400, easing = LinearEasing),
        label = "wipe"
    )
    LaunchedEffect(Unit) {
        started = true
        delay(1500)
        vm.finishWipe()
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xF2000000)).clickable(enabled = false) {},
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("💥", fontSize = 48.sp)
        Text("Access Denied", color = Danger, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("All data has been erased.", color = TextDim, modifier = Modifier.padding(top = 6.dp))
        Box(
            Modifier.padding(top = 20.dp).width(220.dp).height(6.dp)
                .clip(RoundedCornerShape(3.dp)).background(Surface2)
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Danger))
        }
    }
}

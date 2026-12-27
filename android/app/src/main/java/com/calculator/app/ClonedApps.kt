package com.calculator.app

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PersistableBundle
import android.os.UserManager
import android.util.Log
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Cloned apps live in an Android work profile that Calculatory creates and owns (the same idea as
 * Island or Shelter). Each app in it is a second copy with its own accounts and data, separate from
 * the copy on the home screen.
 *
 * Two copies of Calculatory are involved:
 *  - the normal one (the calculator the user sees), which asks for things by starting
 *    [ProfileCommandActivity] with [ACTION_COMMAND]. Android forwards that intent into the profile.
 *  - the one inside the work profile, which owns the profile and does the work there: copies apps in,
 *    opens them, hides them again, and can delete the whole profile.
 *
 * Cloned apps are kept hidden while they're not in use, so the launcher's Work tab stays empty.
 */
object ClonedApps {
    const val ACTION_COMMAND = "com.calculator.app.action.PROFILE_COMMAND"
    const val EXTRA_CMD = "cmd"
    const val EXTRA_PKG = "pkg"
    const val EXTRA_TOKEN = "token"
    const val EXTRA_ERROR = "error"
    /** The app's install files on the normal side, so the profile can copy a downloaded app in. */
    const val EXTRA_FILES = "files"

    const val CMD_PING = "ping"
    const val CMD_CLONE = "clone"
    const val CMD_OPEN = "open"
    const val CMD_HIDE_ALL = "hide_all"
    const val CMD_REMOVE = "remove"
    const val CMD_DELETE_PROFILE = "delete_profile"

    private const val PREFS = "cloned_apps"
    private const val KEY_TOKEN = "token"
    private const val KEY_SHOWN = "clonesShown"

    fun admin(context: Context) = ComponentName(context, ProfileAdminReceiver::class.java)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ── Normal side ──

    /**
     * A secret shared with the profile at setup. Commands must carry it, so no other app on the
     * phone can drive Calculatory's profile through the forwarded intent.
     */
    fun token(context: Context): String {
        val p = prefs(context)
        p.getString(KEY_TOKEN, null)?.let { return it }
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString(KEY_TOKEN, token).apply()
        return token
    }

    /**
     * On the normal side, this app's own command screen must be off, or starting a command would ask
     * "personal or work?" instead of going straight into the profile.
     */
    fun disableCommandsHere(context: Context) {
        if (isProfileOwner(context)) return
        val component = ComponentName(context, ProfileCommandActivity::class.java)
        val pm = context.packageManager
        if (pm.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
            pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }

    /** True when Calculatory's work profile exists and accepts commands. */
    fun isReady(context: Context): Boolean =
        context.packageManager.queryIntentActivities(command(context, CMD_PING), 0).isNotEmpty()

    /** Android's own setup screen for a new work profile, owned by Calculatory. */
    fun provisioningIntent(context: Context): Intent {
        val extras = PersistableBundle().apply { putString(KEY_TOKEN, token(context)) }
        return Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, admin(context))
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, extras)
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
    }

    fun command(context: Context, cmd: String, pkg: String? = null): Intent =
        Intent(ACTION_COMMAND)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .putExtra(EXTRA_CMD, cmd)
            .putExtra(EXTRA_TOKEN, prefs(context).getString(KEY_TOKEN, "") ?: "")
            .apply {
                if (pkg == null) return@apply
                putExtra(EXTRA_PKG, pkg)
                runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()?.let { app ->
                    val files = listOf(app.sourceDir) + (app.splitSourceDirs?.toList() ?: emptyList())
                    putExtra(EXTRA_FILES, files.toTypedArray())
                }
            }

    /** Whether a clone was opened, so it gets hidden again next time Calculatory opens. */
    fun clonesShown(context: Context): Boolean = prefs(context).getBoolean(KEY_SHOWN, false)

    fun setClonesShown(context: Context, shown: Boolean) = prefs(context).edit().putBoolean(KEY_SHOWN, shown).apply()

    // ── Profile side ──

    fun isProfileOwner(context: Context): Boolean =
        context.getSystemService(DevicePolicyManager::class.java).isProfileOwnerApp(context.packageName)

    /** Runs inside the new profile once Android has created it. Safe to run more than once. */
    fun finishSetup(context: Context, adminExtras: PersistableBundle?) {
        if (!isProfileOwner(context)) return
        adminExtras?.getString(KEY_TOKEN)?.let { prefs(context).edit().putString(KEY_TOKEN, it).apply() }

        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val admin = admin(context)
        val pm = context.packageManager
        runCatching { dpm.setProfileName(admin, "Calculatory") }
        // The calculator itself isn't needed in here: keep it out of the Work tab
        pm.setComponentEnabledSetting(
            ComponentName(context, MainActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
        // Accept commands forwarded from the normal side
        pm.setComponentEnabledSetting(
            ComponentName(context, ProfileCommandActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        // Both direction flags: on Android 17 (emulator), the parent→profile forwarding only appeared with
        // FLAG_MANAGED_CAN_ACCESS_PARENT added, against its documented meaning. The other direction is
        // harmless: the normal side's copy of the command screen is switched off.
        try {
            dpm.clearCrossProfileIntentFilters(admin)
            dpm.addCrossProfileIntentFilter(
                admin,
                IntentFilter(ACTION_COMMAND).apply { addCategory(Intent.CATEGORY_DEFAULT) },
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED or DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
            )
            Log.i(TAG, "Cross-profile command filter added")
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't add the cross-profile filter", e)
        }
        runCatching { dpm.setProfileEnabled(admin) }.onFailure { Log.w(TAG, "setProfileEnabled", it) }
        hideAll(context)
        Log.i(TAG, "Profile setup finished")
    }

    private const val TAG = "ClonedApps"

    /** Hides every app in the profile (they keep their data), so the Work tab shows nothing. */
    fun hideAll(context: Context) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val admin = admin(context)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .forEach { runCatching { dpm.setApplicationHidden(admin, it, true) } }
    }
}

/** Calculatory's admin role, used only inside its own work profile. */
class ProfileAdminReceiver : DeviceAdminReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // After an app update, set the profile up again (keeps the command forwarding in place)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ClonedApps.finishSetup(context, null)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        @Suppress("DEPRECATION")
        val extras = intent.getParcelableExtra<PersistableBundle>(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
        ClonedApps.finishSetup(context, extras)
    }
}

/**
 * Answers Android's questions while the work profile is being made (Android 12+ asks the app which kind
 * of setup it wants and lets it finish its own setup), and finishes setup inside the new profile.
 */
class ProvisioningActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> {
                setResult(RESULT_OK, Intent().putExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                    DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
                ))
            }
            else -> {
                // ADMIN_POLICY_COMPLIANCE or PROVISIONING_SUCCESSFUL, inside the new profile
                @Suppress("DEPRECATION")
                val extras = intent.getParcelableExtra<PersistableBundle>(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
                ClonedApps.finishSetup(this, extras)
                setResult(RESULT_OK)
            }
        }
        finish()
    }
}

/**
 * Runs inside the work profile, started by the normal Calculatory through Android's cross-profile
 * forwarding. Invisible: it does one job and closes. The work runs off the main thread, since copying a
 * downloaded app in can take a few seconds.
 */
class ProfileCommandActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread {
            val error = try {
                run()
            } catch (e: Exception) {
                Log.w(TAG, "command failed", e)
                e.message ?: "Something went wrong in the cloned apps space"
            }
            Log.i(TAG, "command ${intent.getStringExtra(ClonedApps.EXTRA_CMD)} ${intent.getStringExtra(ClonedApps.EXTRA_PKG)}: ${error ?: "ok"}")
            runOnUiThread {
                setResult(if (error == null) RESULT_OK else RESULT_FIRST_USER, Intent().putExtra(ClonedApps.EXTRA_ERROR, error))
                finish()
            }
        }.start()
    }

    /** Returns an error to show, or null when it worked. Runs on a background thread. */
    private fun run(): String? {
        if (!ClonedApps.isProfileOwner(this)) return "The cloned apps space isn't set up"
        val prefsToken = getSharedPreferences("cloned_apps", MODE_PRIVATE).getString("token", null)
        if (prefsToken == null || intent.getStringExtra(ClonedApps.EXTRA_TOKEN) != prefsToken) return "Not allowed"

        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ClonedApps.admin(this)
        val pkg = intent.getStringExtra(ClonedApps.EXTRA_PKG)

        return when (intent.getStringExtra(ClonedApps.EXTRA_CMD)) {
            ClonedApps.CMD_PING -> null
            ClonedApps.CMD_HIDE_ALL -> { ClonedApps.hideAll(this); null }
            ClonedApps.CMD_CLONE -> {
                pkg ?: return "No app given"
                bringIn(dpm, admin, pkg)?.let { return it }
                dpm.setApplicationHidden(admin, pkg, true)
                null
            }
            ClonedApps.CMD_OPEN -> {
                pkg ?: return "No app given"
                bringIn(dpm, admin, pkg)?.let { return it }
                val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return "This app can't be opened"
                runOnUiThread { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                null
            }
            ClonedApps.CMD_REMOVE -> {
                pkg ?: return "No app given"
                // The clone's accounts and data are erased; the app itself stays on the phone
                runCatching { dpm.setApplicationHidden(admin, pkg, false) }
                val cleared = runCatching {
                    dpm.clearApplicationUserData(admin, pkg, mainExecutor) { _, _ ->
                        runCatching { dpm.setApplicationHidden(admin, pkg, true) }
                    }
                }.isSuccess
                if (!cleared) runCatching { dpm.setApplicationHidden(admin, pkg, true) }
                null
            }
            ClonedApps.CMD_DELETE_PROFILE -> {
                @Suppress("DEPRECATION")
                dpm.wipeData(0)
                null
            }
            else -> "Unknown request"
        }
    }

    /**
     * Makes [pkg] usable in the profile: shown again if hidden, switched on if it came with the phone,
     * or copied in from the phone's own install. Returns an error, or null when it's ready.
     */
    private fun bringIn(dpm: DevicePolicyManager, admin: ComponentName, pkg: String): String? {
        fun ready() = packageManager.getLaunchIntentForPackage(pkg) != null
        runCatching { dpm.setApplicationHidden(admin, pkg, false) }
        if (ready()) return null
        // Apps that came with the phone (Chrome, YouTube...) are switched off in a new work profile
        runCatching { dpm.enableSystemApp(admin, pkg) }
        if (ready()) return null
        // Apps downloaded later: install the phone's copy of the app into the profile
        val error = installFromPhone(dpm, admin, pkg)
        runCatching { dpm.setApplicationHidden(admin, pkg, false) }
        return error ?: if (ready()) null else "This app can't be cloned"
    }

    private fun installFromPhone(dpm: DevicePolicyManager, admin: ComponentName, pkg: String): String? {
        // Paths come from the normal side; only real APKs under the system's app folder are accepted
        val files = intent.getStringArrayExtra(ClonedApps.EXTRA_FILES)?.toList().orEmpty()
            .filter { it.startsWith("/data/app/") && it.endsWith(".apk") && !it.contains("..") }
        if (files.isEmpty()) return "This app isn't on the phone anymore"
        Log.i(TAG, "installing $pkg from ${files.size} file(s)")

        // A new work profile blocks installs from outside the Play Store; this app's own installs are fine
        runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES) }

        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        val done = CountDownLatch(1)
        var status = PackageInstaller.STATUS_FAILURE
        var message: String? = null
        val action = "$packageName.CLONE_INSTALL_$sessionId"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // Android wants the user to confirm this install
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let {
                        context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    return
                }
                done.countDown()
            }
        }
        // On the app context: this screen may be gone while the user is in Settings or the installer
        val appContext = applicationContext
        appContext.registerReceiver(receiver, IntentFilter(action), RECEIVER_NOT_EXPORTED)
        try {
            installer.openSession(sessionId).use { session ->
                files.forEachIndexed { i, path ->
                    val file = File(path)
                    file.inputStream().use { input ->
                        session.openWrite("part$i.apk", 0, file.length()).use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }
                }
                val sender = PendingIntent.getBroadcast(
                    this, sessionId, Intent(action).setPackage(packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                ).intentSender
                session.commit(sender)
            }
            // Allowing installs in Settings, then confirming, can take the user a while
            if (!done.await(15, TimeUnit.MINUTES)) return "Copying the app took too long"
        } catch (e: Exception) {
            Log.w(TAG, "install $pkg", e)
            runCatching { installer.abandonSession(sessionId) }
            return "Couldn't copy this app"
        } finally {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
        Log.i(TAG, "install $pkg status=$status $message")
        return if (status == PackageInstaller.STATUS_SUCCESS) null else "Couldn't copy this app" + (message?.let { ": $it" } ?: "")
    }

    private companion object {
        const val TAG = "ClonedApps"
    }
}

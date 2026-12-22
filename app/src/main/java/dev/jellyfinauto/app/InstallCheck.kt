package dev.jellyfinauto.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock

// Install check (spec install-check): Android Auto in the car hides the video screen of apps whose recorded installer
// is not the Play Store, and KingInstaller is what records it; adb or opening the APK over it clears that.
internal const val KING_PACKAGE = "com.example.kinginstaller"
internal const val KING_RELEASES = "https://github.com/fcaronte/KingInstaller/releases"

/**
 * Whether to warn: installer not the Play Store, or the install requested by the shell ([requester], adb: Android Auto 14+
 * refuses it, spec install-shell; null when unknown), unless ignored for this very install ([updatedAt] = lastUpdateTime).
 */
internal fun installWarning(installer: String?, updatedAt: Long, ignoredAt: Long, requester: String? = null) =
    (installer != "com.android.vending" || requester == SHELL_PACKAGE) && ignoredAt != updatedAt

internal const val SHELL_PACKAGE = "com.android.shell"

internal enum class KingAction { OPEN, DOWNLOAD }

internal fun kingAction(kingInstalled: Boolean) = if (kingInstalled) KingAction.OPEN else KingAction.DOWNLOAD

/**
 * Title and text of the warning: with KingInstaller on the phone it was most likely used and its method did not
 * record the Play Store (the install origin is hidden from apps), so ask for another method (spec install-check, INST-08).
 */
internal fun installTexts(kingInstalled: Boolean, xiaomi: Boolean = false, shell: Boolean = false) = when {
    // Installed from a computer: the cause is the same on any phone (spec install-shell).
    shell -> R.string.install_title_shell to R.string.install_text_shell
    // Xiaomi, Redmi and POCO (HyperOS, MIUI): Shizuku works once two Xiaomi-only developer options are on (issue #15).
    kingInstalled && xiaomi -> R.string.install_title_king to R.string.install_text_king_xiaomi
    kingInstalled -> R.string.install_title_king to R.string.install_text_king
    else -> R.string.install_title to R.string.install_text
}

// Redmi and POCO phones report Xiaomi as their manufacturer.
internal fun isXiaomi(manufacturer: String?) = manufacturer.equals("xiaomi", ignoreCase = true)

internal fun Context.installTextsNow() =
    installTexts(kingInstalled(), isXiaomi(android.os.Build.MANUFACTURER), installRequester() == SHELL_PACKAGE)

// Who asked for this install ("Requested by"), Android 11+; null before or when it can't be read.
internal fun Context.installRequester() =
    if (android.os.Build.VERSION.SDK_INT < 30) null
    else runCatching { packageManager.getInstallSourceInfo(packageName).initiatingPackageName }.getOrNull()

internal fun Context.kingInstalled() = packageManager.getLaunchIntentForPackage(KING_PACKAGE) != null

/** Notify when Android Auto (the car) binds the media service and the install is wrong. */
internal fun notifyInstall(client: String, warning: Boolean) = warning && client == "com.google.android.projection.gearhead"

/** A car session opening (Android Auto connects without binding the media card) notifies whenever the install is wrong. */
internal fun notifyOnSession(warning: Boolean) = warning

// This install's recorded installer and lastUpdateTime, and whether to warn about it (see installWarning).
internal fun Context.installWarningNow(): Boolean {
    val installer = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(packageName).installingPackageName
        else @Suppress("DEPRECATION") packageManager.getInstallerPackageName(packageName)
    }.getOrNull()
    return installWarning(installer, installedAt(), prefs(this).getLong("installIgnoredAt", 0L), installRequester())
}

internal fun Context.installedAt() = packageManager.getPackageInfo(packageName, 0).lastUpdateTime

// Last wrong-install notification (uptime): the car session and the media card both bind on one connection.
private var installNotifiedAt = Long.MIN_VALUE / 2

/** Whether a wrong-install notification is due [now], the last one posted at [last]: at most once per 10 minutes. */
internal fun notifyDue(now: Long, last: Long) = now - last >= 600_000

/** Notification "Reinstale pelo KingInstaller"; tapping it opens the phone app with the strip. Once per 10 minutes. */
internal fun Context.notifyWrongInstall() {
    val now = SystemClock.uptimeMillis()
    if (!notifyDue(now, installNotifiedAt)) return
    installNotifiedAt = now
    val (title, text) = installTextsNow()
    val nm = getSystemService(android.app.NotificationManager::class.java)
    nm.createNotificationChannel(android.app.NotificationChannel(
        "install", getString(R.string.install_channel), android.app.NotificationManager.IMPORTANCE_HIGH))
    val open = android.app.PendingIntent.getActivity(this, 0, Intent(this, LoginActivity::class.java),
        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
    runCatching { // no permission (Android 13+ denied): the phone strip still shows
        nm.notify(1, android.app.Notification.Builder(this, "install")
            .setSmallIcon(R.drawable.ic_flag)
            .setContentTitle(getString(title))
            .setContentText(getString(text))
            .setStyle(android.app.Notification.BigTextStyle().bigText(getString(text)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}

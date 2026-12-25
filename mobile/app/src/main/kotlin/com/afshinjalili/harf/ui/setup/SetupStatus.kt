package com.afshinjalili.harf.ui.setup

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import com.afshinjalili.harf.accessibility.HarfAccessibilityService
import com.afshinjalili.harf.ime.HarfVoiceImeService

/** Reads what setup needs from Android: microphone permission, accessibility service and Voice keyboard. */
fun readSetupState(context: Context): SetupState = SetupState(
    microphoneAllowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
    serviceOn = isServiceOn(context),
    voiceKeyboardEnabled = isVoiceKeyboardEnabled(context),
    restrictedSettingsLikely = isRestrictedSettingsLikely(context),
)

private fun isRestrictedSettingsLikely(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val installer = runCatching {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
    }.getOrNull()
    return installer != PLAY_STORE_PACKAGE
}

private const val PLAY_STORE_PACKAGE = "com.android.vending"

private fun isServiceOn(context: Context): Boolean {
    val ours = ComponentName(context, HarfAccessibilityService::class.java)
    val manager = context.getSystemService(AccessibilityManager::class.java)
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
        val info = it.resolveInfo?.serviceInfo ?: return@any false
        ComponentName(info.packageName, info.name) == ours
    }
}

private fun isVoiceKeyboardEnabled(context: Context): Boolean {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return false
    val ours = ComponentName(context, HarfVoiceImeService::class.java)
    return imm.enabledInputMethodList.any { info ->
        info.packageName == ours.packageName && info.serviceName == ours.className
    }
}

/** Android's accessibility settings, with Harf's service highlighted where Settings supports it. */
fun accessibilitySettingsIntent(context: Context): Intent {
    val ours = ComponentName(context, HarfAccessibilityService::class.java).flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(":settings:fragment_args_key", ours)
        .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", ours) })
}

/** Android's Input Method settings, where the user enables Harf's Voice keyboard. */
fun inputMethodSettingsIntent(): Intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)

/** Harf's App info screen, where "Allow restricted settings" lives. */
fun appInfoIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

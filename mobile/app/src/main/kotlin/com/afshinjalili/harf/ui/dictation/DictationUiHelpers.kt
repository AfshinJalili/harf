package com.afshinjalili.harf.ui.dictation

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.MainActivity
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.dictation.Failure
import kotlin.time.Duration

/** One shared mapping from [DictationState] to [BubbleFace]. */
fun DictationState.toBubbleFace(): BubbleFace = when (this) {
    is DictationState.Listening -> BubbleFace.Listening
    is DictationState.Finishing -> BubbleFace.Busy
    is DictationState.Failed -> BubbleFace.Error
    else -> BubbleFace.Ready
}

@StringRes
fun Failure.messageRes(): Int = when (this) {
    Failure.MicrophoneMissing -> R.string.card_microphone_missing
    Failure.MicrophoneFailed -> R.string.card_microphone_failed
    Failure.ModelMissing -> R.string.card_model_missing
    Failure.ApiKeyMissing -> R.string.card_api_key_missing
    Failure.ApiKeyInvalid -> R.string.card_api_key_invalid
    Failure.QuotaExceeded -> R.string.card_quota_exceeded
    Failure.Offline -> R.string.card_offline
    Failure.EngineFailed -> R.string.card_engine_failed
    Failure.InsertionRefused -> R.string.card_insertion_refused
    Failure.NotInserted -> R.string.card_not_inserted
}

fun Failure.actionDestination(): CardActionDestination? = when (this) {
    Failure.MicrophoneMissing -> CardActionDestination.Permissions
    Failure.ModelMissing -> CardActionDestination.SpeechModel
    Failure.ApiKeyMissing, Failure.ApiKeyInvalid -> CardActionDestination.ApiKey
    else -> null
}

@StringRes
fun Failure.actionLabelRes(): Int? = when (this) {
    Failure.MicrophoneMissing -> R.string.card_microphone_missing_action
    Failure.ModelMissing -> R.string.card_model_missing_action
    Failure.ApiKeyMissing -> R.string.card_api_key_missing_action
    Failure.ApiKeyInvalid -> R.string.card_api_key_invalid_action
    else -> null
}

/** Minutes and seconds, in the locale's digits (۰:۰۶ in Persian). */
@Composable
fun formatElapsedText(elapsed: Duration): String {
    val locale = LocalConfiguration.current.locales[0]
    return elapsed.toComponents { minutes, seconds, _ -> String.format(locale, "%d:%02d", minutes, seconds) }
}

/** Resolves a human-readable app name from a package name without failing on uninstalled apps. */
fun Context.resolveAppLabel(pkg: String?): String {
    if (pkg.isNullOrBlank()) return ""
    return runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    }.getOrDefault("")
}

/** Intent opening Harf directly at the screen that resolves a Card or Voice keyboard error. */
fun Context.openHarfIntent(destination: CardActionDestination): Intent =
    Intent(this, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(MainActivity.EXTRA_DESTINATION, destination.name)

/** Subtle haptic tick when Dictation starts or finishes, honoring the user's setting. */
fun Context.performDictationHaptic(enabled: Boolean) {
    if (!enabled) return
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        } ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

/** Whether the system has animations disabled (Reduce Motion). */
fun Context.isReduceMotionEnabled(): Boolean = runCatching {
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/** Soft top alpha fade when a scrollable transcript box has scrolled past its first line. */
internal fun Modifier.topScrollFade(scrollState: ScrollState): Modifier =
    if (scrollState.value <= 0) {
        this
    } else {
        this
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val fadeHeight = 18.dp.toPx().coerceAtMost(size.height * 0.35f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black,
                        startY = 0f,
                        endY = fadeHeight,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
    }

package app.wallettracker.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wallettracker.R
import kotlinx.coroutines.launch

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Dots showing how many digits were typed. */
@Composable
fun PinDots(length: Int, filled: Int, shake: Animatable<Float, AnimationVector1D>) {
    Row(
        Modifier.offset { IntOffset(shake.value.toInt(), 0) },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(length) { i ->
            val on = i < filled
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
    }
}

/** Number keypad: 1–9, then [fingerprint] 0 [delete]. */
@Composable
fun PinPad(onDigit: (Char) -> Unit, onDelete: () -> Unit, onBiometric: (() -> Unit)? = null) {
    val rows = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { r.forEach { d -> Key({ onDigit(d) }) { Text(d.toString(), fontSize = 28.sp) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (onBiometric != null) {
                Key(onBiometric) { Icon(Icons.Rounded.Fingerprint, stringResource(R.string.use_fingerprint), Modifier.size(30.dp)) }
            } else {
                Spacer(Modifier.size(76.dp))
            }
            Key({ onDigit('0') }) { Text("0", fontSize = 28.sp) }
            Key(onDelete) { Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.delete), Modifier.size(26.dp)) }
        }
    }
}

@Composable
private fun Key(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Full-screen lock shown when the app opens (or comes back after a while). */
@Composable
fun LockScreen(
    pinLength: Int, biometric: Boolean, checkPin: (String) -> Boolean, onUnlock: () -> Unit, active: Boolean = true,
    /** Milliseconds until another PIN can be tried, after too many wrong ones. */
    pinWait: () -> Long = { 0L },
) {
    val ctx = LocalContext.current
    val canBio = biometric && remember { Biometrics.available(ctx) }
    val askBio = { ctx.findActivity()?.let { Biometrics.prompt(it, onUnlock) } }

    // Back leaves the app. Without this it reached the page behind the lock: a half-typed entry was gone after unlocking.
    // (Added a moment later: the one added last gets it, and the pages behind add theirs while they are laid out.)
    var backReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; backReady = true }
    if (backReady) androidx.activity.compose.BackHandler { ctx.findActivity()?.moveTaskToBack(true) }

    // Ask for the fingerprint once, when the app is actually in front. (The lock can switch on while
    // the app sits in recent apps; asking then would pop the prompt up over recent apps.)
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (canBio && active && !asked) {
            asked = true
            askBio()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(Icons.Rounded.Lock, MaterialTheme.colorScheme.primary, size = 72.dp)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        PinEntry(pinLength, stringResource(R.string.enter_pin), checkPin, onUnlock, pinWait, active, onBiometric = if (canBio) ({ askBio() }) else null, space = 24.dp, padSpace = 40.dp)
    }
}

/**
 * Asks for the PIN in use: the sentence, the dots and the number pad. After too many wrong ones it makes the user wait.
 * On the lock page, and before the PIN is changed or switched off.
 */
@Composable
fun PinEntry(
    pinLength: Int, prompt: String, checkPin: (String) -> Boolean, onRight: () -> Unit, pinWait: () -> Long = { 0L }, active: Boolean = true,
    onBiometric: (() -> Unit)? = null, space: androidx.compose.ui.unit.Dp = 16.dp, padSpace: androidx.compose.ui.unit.Dp = 24.dp,
) {
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(pinWait()) }
    LaunchedEffect(error, active) {
        wait = pinWait()
        while (wait > 0) {
            kotlinx.coroutines.delay(minOf(wait, 500L))
            wait = pinWait()
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (wait > 0) ((wait + 999) / 1000).let { s -> stringResource(R.string.lock_wait, "%d:%02d".format(s / 60, s % 60)) }
            else if (error) stringResource(R.string.wrong_pin) else prompt,
            color = if (error || wait > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(space))
        PinDots(pinLength, entered.length, shake)
        Spacer(Modifier.height(padSpace))
        PinPad(
            onDigit = { d ->
                if (wait <= 0 && entered.length < pinLength) {
                    entered += d
                    error = false
                    if (entered.length == pinLength) {
                        if (checkPin(entered)) onRight()
                        else {
                            error = true
                            entered = ""
                            wait = pinWait()
                            scope.launch { shakeIt(shake) }
                        }
                    }
                }
            },
            onDelete = { entered = entered.dropLast(1) },
            onBiometric = onBiometric,
        )
    }
}

/** Choose a PIN (4 or 6 digits), then type it again to confirm. */
@Composable
fun PinSetup(onDone: (String) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    var length by remember { mutableIntStateOf(4) }
    var first by remember { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (first == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4, 6).forEach { n ->
                    FilterChip(
                        selected = length == n,
                        onClick = { length = n; entered = "" },
                        label = { Text(stringResource(R.string.pin_digits, n)) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Text(
            stringResource(
                when {
                    mismatch -> R.string.pin_mismatch
                    first == null -> R.string.choose_pin
                    else -> R.string.confirm_pin
                }
            ),
            color = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        PinDots(length, entered.length, shake)
        Spacer(Modifier.height(24.dp))
        PinPad(
            onDigit = { d ->
                if (entered.length < length) {
                    entered += d
                    mismatch = false
                    if (entered.length == length) {
                        val f = first
                        when {
                            f == null -> {
                                first = entered
                                entered = ""
                            }
                            f == entered -> onDone(entered)
                            else -> {
                                mismatch = true
                                first = null
                                entered = ""
                                scope.launch { shakeIt(shake) }
                            }
                        }
                    }
                }
            },
            onDelete = { entered = entered.dropLast(1) },
        )
    }
}

private suspend fun shakeIt(a: Animatable<Float, AnimationVector1D>) {
    for (x in listOf(24f, -24f, 16f, -16f, 8f, 0f)) a.animateTo(x, tween(45))
}

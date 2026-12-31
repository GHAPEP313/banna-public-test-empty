package com.jaafar.prismdownload

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.lang.ref.WeakReference
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Haptics (Jaafar, 2026-12-29): one central helper instead of a vibration
 * scattered across screens. Three studied patterns only:
 *
 *  - Light   — a primary button, a tab switch, a settings switch, an item
 *              selection, a bottom sheet settling. A touch confirmation.
 *  - Success — a download started or finished. Something really happened.
 *  - Warning — a cancel, a rollback, or right before a delete.
 *
 * Primary path is View.performHapticFeedback, which already respects the
 * system "touch feedback" setting. When a device refuses every constant,
 * the same three patterns are played through the Vibrator (permission
 * already declared, manifest untouched) so the touch is still felt — but
 * only while the system touch feedback is switched on.
 * Rapid repeated taps do not stack vibrations: only the last action
 * within [MIN_GAP_MS] fires.
 */
enum class HapticKind { Light, Success, Warning }

object Haptics {
    private const val MIN_GAP_MS = 90L

    private var rootView: WeakReference<View>? = null
    private var lastFiredAt = 0L

    /** The real window view, attached once by the root composable. */
    fun attach(view: View?) {
        rootView = view?.let { WeakReference(it) }
    }

    fun fire(kind: HapticKind, minGapMs: Long = MIN_GAP_MS) {
        // Jaafar's switch in Settings > التنبيهات, on by default.
        if (!Engine.settings.value.hapticsEnabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastFiredAt < minGapMs) return
        lastFiredAt = now
        val view = rootView?.get() ?: return
        if (!view.isAttachedToWindow) return
        // The lightest constant this device actually accepts wins: a vendor
        // build that does not implement one returns false, so the next is
        // tried instead of silently doing nothing (Jaafar's report: the
        // tab bar felt dead).
        val chain = when (kind) {
            HapticKind.Light -> intArrayOf(
                HapticFeedbackConstants.VIRTUAL_KEY,
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.CLOCK_TICK
            )
            HapticKind.Success -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                intArrayOf(HapticFeedbackConstants.CONFIRM, HapticFeedbackConstants.LONG_PRESS)
            } else {
                intArrayOf(HapticFeedbackConstants.LONG_PRESS)
            }
            HapticKind.Warning -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                intArrayOf(HapticFeedbackConstants.REJECT, HapticFeedbackConstants.LONG_PRESS)
            } else {
                intArrayOf(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        for (constant in chain) {
            if (runCatching { view.performHapticFeedback(constant) }.getOrDefault(false)) return
        }
        // Nothing accepted. Use the model's own patterns so the touch is
        // still felt, but only while the system touch feedback is on — the
        // user's system setting is never overridden.
        val context = view.context.applicationContext
        if (systemTouchFeedbackOn(context)) playPattern(context, kind)
    }

    private fun systemTouchFeedbackOn(context: Context): Boolean = runCatching {
        Settings.System.getInt(
            context.contentResolver,
            Settings.System.HAPTIC_FEEDBACK_ENABLED, 1
        ) != 0
    }.getOrDefault(true)

    /** The model's own timings: light 10ms, success 15·40·25, warning 30·50·30. */
    private fun playPattern(context: Context, kind: HapticKind) {
        val timings = when (kind) {
            HapticKind.Light -> longArrayOf(0L, 10L)
            HapticKind.Success -> longArrayOf(0L, 15L, 40L, 25L)
            HapticKind.Warning -> longArrayOf(0L, 30L, 50L, 30L)
        }
        runCatching {
            val effect = VibrationEffect.createWaveform(timings, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                    as? VibratorManager
                manager?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vibrator?.vibrate(effect)
            }
        }
    }
}

/**
 * Toast behaviour (Jaafar, 2026-12-31, corrected): no style picker.
 * Exactly three event effects over the classic pill, each bound to its
 * event and nothing else:
 *  - Confetti: immediately when a download completes.
 *  - Shake: a download failure or a wrong vault PIN/password.
 *  - Undo: only after a delete, a real 3-second window (Engine defers
 *    the actual deletion until it expires; see Engine.removeWithUndo).
 * Paused/resumed/cancelled keep the plain classic pill.
 */
enum class ToastKind { Classic, Confetti, Shake, Undo }

/** One bottom task message. [warning] = amber pill. */
data class TaskToast(
    val id: Long,
    val text: String,
    val warning: Boolean = false,
    val kind: ToastKind = ToastKind.Classic,
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = 2400L
)

/**
 * The app's own bottom messages: one shared state, a new message
 * replaces the current one and restarts its timer — except an undo
 * message, which is never covered before its 3 seconds expire, so the
 * undo button stays reachable for the whole window.
 */
object TaskToasts {
    private const val VISIBLE_MS = 2400L
    const val UNDO_VISIBLE_MS = 3000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _current = MutableStateFlow<TaskToast?>(null)
    val current: StateFlow<TaskToast?> = _current
    private var hideJob: Job? = null
    private var counter = 0L

    fun show(
        text: String,
        warning: Boolean = false,
        kind: ToastKind = ToastKind.Classic,
        onAction: (() -> Unit)? = null
    ) {
        if (text.isBlank()) return
        if (_current.value?.kind == ToastKind.Undo && kind != ToastKind.Undo) return
        val toast = TaskToast(
            id = ++counter,
            text = text,
            warning = warning,
            kind = kind,
            onAction = onAction,
            durationMs = if (kind == ToastKind.Undo) UNDO_VISIBLE_MS else VISIBLE_MS
        )
        _current.value = toast
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(toast.durationMs)
            if (_current.value?.id == toast.id) _current.value = null
        }
    }

    fun runAction(toast: TaskToast) {
        if (_current.value?.id == toast.id) _current.value = null
        hideJob?.cancel()
        toast.onAction?.invoke()
    }
}

/**
 * What the download events sound and feel like. Called from the one
 * funnel (Engine) and from the few UI spots that own a gesture, so the
 * text is identical wherever the action was taken.
 */
object UiFeedback {
    fun light() = Haptics.fire(HapticKind.Light)

    fun started() = Haptics.fire(HapticKind.Success)

    fun paused() {
        Haptics.fire(HapticKind.Light)
        TaskToasts.show(tr("تم الإيقاف"))
    }

    fun resumed() {
        Haptics.fire(HapticKind.Success)
        TaskToasts.show(tr("رجع التنزيل"))
    }

    fun cancelled() {
        Haptics.fire(HapticKind.Warning)
        TaskToasts.show(tr("تم الإلغاء"))
    }

    /** Celebration fires immediately with the completion message. */
    fun completed() {
        Haptics.fire(HapticKind.Success)
        TaskToasts.show(tr("اكتمل التنزيل"), kind = ToastKind.Confetti)
    }

    /** Download failure: error shake, nothing else shakes. */
    fun failed() {
        Haptics.fire(HapticKind.Warning)
        TaskToasts.show(tr("فشل التنزيل"), warning = true, kind = ToastKind.Shake)
    }

    /** Wrong vault PIN/password: same error shake. */
    fun wrongPassword() {
        Haptics.fire(HapticKind.Warning)
        TaskToasts.show(tr("PIN غير صحيح"), warning = true, kind = ToastKind.Shake)
    }

    /** Delete only: 3-second undo window, deletion deferred by Engine. */
    fun deleted(onUndo: () -> Unit) {
        Haptics.fire(HapticKind.Warning)
        TaskToasts.show(tr("تم الحذف"), kind = ToastKind.Undo, onAction = onUndo)
    }

    /** A slider notch: light, but at most one pulse every 50ms. */
    fun sliderStep() = Haptics.fire(HapticKind.Light, minGapMs = 50L)

    /** The finger lifted after a real change: one clear pulse. */
    fun sliderRelease() = Haptics.fire(HapticKind.Light, minGapMs = 0L)

    /** Right before an irreversible delete: the warning pattern only. */
    fun deleteWarning() = Haptics.fire(HapticKind.Warning)
}

/**
 * One tap = one light pulse, whatever the control. Settings rows, list
 * rows, drawer categories and language/theme choices all go through this
 * so a new control cannot be added without the same feedback.
 */
fun Modifier.hapticClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(enabled = enabled) {
        if (enabled) UiFeedback.light()
        onClick()
    }

/**
 * Slider feedback (Jaafar, 2026-12-29): a light step per notch, throttled
 * so a fast drag never turns into a continuous buzz, plus exactly one
 * pulse when the finger lifts if the value actually changed.
 */
class SliderHaptics {
    private var startValue: Float? = null

    fun step(previousValue: Float) {
        if (startValue == null) startValue = previousValue
        UiFeedback.sliderStep()
    }

    fun finish(finalValue: Float) {
        val start = startValue
        startValue = null
        if (start != null && start != finalValue) UiFeedback.sliderRelease()
    }
}

/**
 * The toast host: one pill, horizontally centred, floating above the
 * navigation bar (safe inset + 86dp) so it never covers the tab bar or
 * the home indicator. Only the undo button takes touches. With system
 * animations off it appears and disappears at once (no confetti/shake).
 */
@Composable
fun TrismToastHost(modifier: Modifier = Modifier) {
    val toast by TaskToasts.current.collectAsState()
    var shown by remember { mutableStateOf<TaskToast?>(null) }
    LaunchedEffect(toast) { if (toast != null) shown = toast }
    val reduceMotion = remember { !ValueAnimator.areAnimatorsEnabled() }
    val slidePx = with(LocalDensity.current) { 16.dp.roundToPx() }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = toast != null && shown != null,
            enter = if (reduceMotion) {
                fadeIn(tween(0))
            } else {
                fadeIn(tween(160)) + slideInVertically(
                    spring(
                        dampingRatio = 0.82f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) { slidePx }
            },
            exit = if (reduceMotion) fadeOut(tween(0)) else fadeOut(tween(180)),
            modifier = Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 86.dp, start = 16.dp, end = 16.dp)
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                shown?.let { TrismToastPill(it, reduceMotion) }
            }
        }
    }
}

@Composable
private fun TrismToastPill(toast: TaskToast, reduceMotion: Boolean) {
    val gradient = if (toast.warning) {
        listOf(Color(0xFFB7791F), Color(0xFFF5B544))
    } else {
        listOf(Color(0xFF2E7CF6), Color(0xFF1FB6D4), Color(0xFF7C5CFF))
    }
    val rim = if (toast.warning) Color(0x80FFE7B0) else Color(0x80BFF3FF)
    val shape = RoundedCornerShape(50)
    val textColor = if (toast.warning) Color(0xFF2B1A00) else Color.White

    // Error shake: decaying horizontal keyframes on entry.
    val shakeX = remember(toast.id) { Animatable(0f) }
    LaunchedEffect(toast.id) {
        if (toast.kind == ToastKind.Shake && !reduceMotion) {
            listOf(-10f, 9f, -7f, 5f, -3f, 0f).forEach { target ->
                shakeX.animateTo(target, tween(55))
            }
        }
    }
    // Celebration: one confetti burst starting with the pill itself.
    val burst = remember(toast.id) { Animatable(0f) }
    LaunchedEffect(toast.id) {
        if (toast.kind == ToastKind.Confetti && !reduceMotion) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(950, easing = LinearEasing))
        }
    }

    Box(contentAlignment = Alignment.Center) {
        if (toast.kind == ToastKind.Confetti && !reduceMotion) {
            ConfettiBurst(toast.id, burst.value)
        }
        Row(
            Modifier
                .offset(x = shakeX.value.dp)
                .shadow(
                    14.dp, shape, clip = false,
                    ambientColor = Color(0x332E7CF6),
                    spotColor = Color(0x552E7CF6)
                )
                .clip(shape)
                .background(Brush.horizontalGradient(gradient))
                .border(1.dp, rim, shape)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                toast.text,
                color = textColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                textAlign = TextAlign.Center
            )
            if (toast.kind == ToastKind.Undo) {
                Spacer(Modifier.width(12.dp))
                Text(
                    tr("تراجع"),
                    color = textColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.22f))
                        .clickable { TaskToasts.runAction(toast) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/** Deterministic confetti: 28 pieces, seeded by the toast id. */
@Composable
private fun ConfettiBurst(seed: Long, t: Float) {
    val colors = listOf(
        Color(0xFF2E7CF6), Color(0xFF1FB6D4), Color(0xFF7C5CFF),
        Color(0xFFF2C14E), Color(0xFF3DDC84), Color(0xFFFF6B9D)
    )
    Canvas(Modifier.size(width = 300.dp, height = 190.dp)) {
        if (t <= 0f || t >= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        repeat(28) { i ->
            val angle = (seed % 17 + i * 47) % 360 * Math.PI / 180.0
            val speed = 0.45f + ((i * 37 + seed % 13) % 50) / 90f
            val x = cx + (cos(angle) * size.width * 0.46f * speed * t).toFloat()
            val y = cy + (sin(angle) * size.height * 0.42f * speed * t).toFloat() +
                size.height * 0.30f * t * t
            drawCircle(
                color = colors[i % colors.size].copy(alpha = 1f - t),
                radius = 3f + (i % 4),
                center = androidx.compose.ui.geometry.Offset(x, y)
            )
        }
    }
}

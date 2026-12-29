package com.jaafar.prismdownload

import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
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
 * No direct Vibrator and no new permission: everything goes through
 * View.performHapticFeedback, which already respects the system
 * "touch feedback" setting (when the user turned it off, nothing fires).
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

    fun fire(kind: HapticKind) {
        // Jaafar's switch in Settings > التنبيهات, on by default.
        if (!Engine.settings.value.hapticsEnabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastFiredAt < MIN_GAP_MS) return
        lastFiredAt = now
        val view = rootView?.get() ?: return
        if (!view.isAttachedToWindow) return
        val constant = when (kind) {
            HapticKind.Light -> HapticFeedbackConstants.TEXT_HANDLE_MOVE
            HapticKind.Success ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
            HapticKind.Warning ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
        }
        runCatching { view.performHapticFeedback(constant) }
    }
}

/** One bottom task message. [warning] switches to the amber failure pill. */
data class TaskToast(val id: Long, val text: String, val warning: Boolean = false)

/**
 * The app's own bottom messages (Jaafar, 2026-12-29). Not the system
 * Toast: one shared state, a new message replaces the current one and
 * restarts its timer, and it hides itself after [VISIBLE_MS].
 */
object TaskToasts {
    private const val VISIBLE_MS = 2400L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _current = MutableStateFlow<TaskToast?>(null)
    val current: StateFlow<TaskToast?> = _current
    private var hideJob: Job? = null
    private var counter = 0L

    fun show(text: String, warning: Boolean = false) {
        if (text.isBlank()) return
        val toast = TaskToast(++counter, text, warning)
        _current.value = toast
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(VISIBLE_MS)
            if (_current.value?.id == toast.id) _current.value = null
        }
    }
}

/**
 * What the four download events sound and feel like. Called from the one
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

    fun completed() {
        Haptics.fire(HapticKind.Success)
        TaskToasts.show(tr("اكتمل التنزيل"))
    }

    /** Right before an irreversible delete: the warning pattern only. */
    fun deleteWarning() = Haptics.fire(HapticKind.Warning)
}

/**
 * The toast host: one pill, horizontally centred, floating above the
 * navigation bar (safe inset + 86dp) so it never covers the tab bar or
 * the home indicator. It does not take touches, so nothing under it is
 * blocked. With system animations off it appears and disappears at once.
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
                .padding(bottom = 86.dp, start = 16.dp, end = 16.dp)
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                shown?.let { TrismToastPill(it) }
            }
        }
    }
}

@Composable
private fun TrismToastPill(toast: TaskToast) {
    val gradient = if (toast.warning) {
        listOf(Color(0xFFB7791F), Color(0xFFF5B544))
    } else {
        listOf(Color(0xFF2E7CF6), Color(0xFF1FB6D4), Color(0xFF7C5CFF))
    }
    val rim = if (toast.warning) Color(0x80FFE7B0) else Color(0x80BFF3FF)
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .shadow(
                14.dp, shape, clip = false,
                ambientColor = Color(0x332E7CF6),
                spotColor = Color(0x552E7CF6)
            )
            .clip(shape)
            .background(Brush.horizontalGradient(gradient))
            .border(1.dp, rim, shape)
            .padding(horizontal = 18.dp, vertical = 11.dp)
    ) {
        Text(
            toast.text,
            color = if (toast.warning) Color(0xFF2B1A00) else Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            textAlign = TextAlign.Center
        )
    }
}

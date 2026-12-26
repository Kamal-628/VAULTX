package com.vaultx.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Pure Kotlin motion policy helpers — respects user toggles, Battery Saver, and Reduce Motion. */
object MotionPolicy {
    fun shouldRunDecorativeEffects(
        effectsEnabled: Boolean,
        batterySaverActive: Boolean,
        reduceMotion: Boolean
    ): Boolean = effectsEnabled && !batterySaverActive && !reduceMotion

    fun shouldRunSnowfall(
        effectsEnabled: Boolean,
        snowfallEnabled: Boolean,
        batterySaverActive: Boolean,
        reduceMotion: Boolean
    ): Boolean = shouldRunDecorativeEffects(effectsEnabled, batterySaverActive, reduceMotion) && snowfallEnabled

    fun disabledReason(
        effectsEnabled: Boolean,
        batterySaverActive: Boolean,
        reduceMotion: Boolean
    ): String? = when {
        !effectsEnabled -> "Turn on Animation Effects to enable"
        batterySaverActive -> "Paused automatically in Battery Saver"
        reduceMotion -> "Paused due to system Reduce Motion"
        else -> null
    }
}

data class SystemMotionState(
    val batterySaverActive: Boolean = false,
    val reduceMotion: Boolean = false
)

/** Process-wide composition local populated once at the app root to avoid duplicate receivers. */
val LocalSystemMotionState = staticCompositionLocalOf { SystemMotionState() }

@Composable
fun rememberSystemMotionState(): SystemMotionState {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current

    fun readState(): SystemMotionState {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = pm?.isPowerSaveMode == true
        val animScale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return SystemMotionState(
            batterySaverActive = powerSave,
            reduceMotion = animScale <= 0f
        )
    }

    var state by remember { mutableStateOf(readState()) }

    DisposableEffect(context, owner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                state = readState()
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state = readState()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            owner.lifecycle.removeObserver(observer)
        }
    }
    return state
}

data class SnowflakeSpec(
    val xNorm: Float,
    val yOffset: Float,
    val radiusDp: Float,
    val speedNormPerSec: Float,
    val driftAmpNorm: Float,
    val driftFreq: Float,
    val phase: Float,
    val alpha: Float
)

object SnowfallModel {
    fun createFlakes(count: Int = 26, seed: Int = 2026): List<SnowflakeSpec> {
        val rng = Random(seed)
        return List(count.coerceIn(0, 48)) {
            SnowflakeSpec(
                xNorm = rng.nextFloat(),
                yOffset = rng.nextFloat(),
                radiusDp = 1.2f + rng.nextFloat() * 2.1f,
                speedNormPerSec = 0.032f + rng.nextFloat() * 0.055f,
                driftAmpNorm = 0.008f + rng.nextFloat() * 0.020f,
                driftFreq = 0.6f + rng.nextFloat() * 1.1f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                alpha = 0.16f + rng.nextFloat() * 0.30f
            )
        }
    }

    fun positionAt(flake: SnowflakeSpec, elapsedSec: Float): Pair<Float, Float> {
        val y = (flake.yOffset + elapsedSec * flake.speedNormPerSec) % 1.06f - 0.03f
        val x = (flake.xNorm + sin(elapsedSec * flake.driftFreq + flake.phase) * flake.driftAmpNorm)
            .coerceIn(-0.02f, 1.02f)
        return x to y
    }
}

/**
 * Lightweight, non-interactive snowfall overlay.
 * Stops its frame loop completely when disabled, backgrounded, or under Battery Saver / Reduce Motion.
 */
@Composable
fun SnowfallOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val owner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isResumed = true
                Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    if (!enabled || !isResumed) return

    val flakes = remember { SnowfallModel.createFlakes(count = 26) }
    val isDark = VXColors.isDark
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled, isResumed) {
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { frameNanos ->
                elapsedSec = ((frameNanos - startNanos) / 1_000_000_000.0).toFloat()
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val baseColor = if (isDark) Color(0xFFE9E6FF) else Color(0xFF7C3AED)
        flakes.forEach { flake ->
            val (xn, yn) = SnowfallModel.positionAt(flake, elapsedSec)
            val center = Offset(xn * w, yn * h)
            val r = flake.radiusDp * density
            val effectiveAlpha = if (isDark) flake.alpha else flake.alpha * 0.55f
            if (r >= 2.1f * density) {
                drawCircle(
                    color = baseColor.copy(alpha = effectiveAlpha * 0.28f),
                    radius = r * 2.2f,
                    center = center
                )
            }
            drawCircle(
                color = baseColor.copy(alpha = effectiveAlpha),
                radius = r,
                center = center
            )
        }
    }
}

data class CelebrationParticle(
    val originX: Float,
    val originY: Float,
    val vx: Float,
    val vy: Float,
    val radiusDp: Float,
    val colorIndex: Int,
    val startDelay: Float,
    val lifeFraction: Float
)

object CelebrationBurst {
    val PALETTE: List<Color> = listOf(
        Color(0xFFA855F7), // violet
        Color(0xFF60A5FA), // blue
        Color(0xFF22D3EE), // cyan
        Color(0xFF34D399), // emerald
        Color(0xFFFBBF24), // gold
        Color(0xFFF472B6)  // pink
    )

    fun createParticles(seed: Long): List<CelebrationParticle> {
        val rng = Random(seed)
        val bursts = listOf(
            Triple(0.24f, 0.26f, 0.00f),
            Triple(0.76f, 0.22f, 0.14f),
            Triple(0.50f, 0.18f, 0.26f)
        )
        return buildList {
            bursts.forEach { (ox, oy, delay) ->
                val count = 18
                for (i in 0 until count) {
                    val angle = (i.toFloat() / count) * (2f * PI.toFloat()) + (rng.nextFloat() - 0.5f) * 0.28f
                    val speed = 0.20f + rng.nextFloat() * 0.34f
                    add(
                        CelebrationParticle(
                            originX = ox,
                            originY = oy,
                            vx = cos(angle) * speed,
                            vy = sin(angle) * speed - 0.08f,
                            radiusDp = 2.0f + rng.nextFloat() * 2.4f,
                            colorIndex = rng.nextInt(PALETTE.size),
                            startDelay = delay,
                            lifeFraction = 0.52f + rng.nextFloat() * 0.20f
                        )
                    )
                }
            }
        }
    }

    /** Returns normalized `(x, y, alpha)` or `null` if particle is inactive/expired at [progress] in `0..1`. */
    fun sample(particle: CelebrationParticle, progress: Float): Triple<Float, Float, Float>? {
        val local = (progress - particle.startDelay) / particle.lifeFraction
        if (local <= 0f || local >= 1f) return null
        val drag = 1f - 0.42f * local
        val x = particle.originX + particle.vx * local * drag
        val y = particle.originY + particle.vy * local * drag + 0.36f * local * local
        val alpha = (1f - local * local).coerceIn(0f, 1f)
        return Triple(x, y, alpha)
    }
}

/**
 * Short, tasteful fireworks/cracker celebration overlay triggered strictly on meaningful
 * completed actions (first document import, backup, restore, or passkey creation).
 * Auto-terminates after 1.9 seconds with zero lingering CPU usage.
 */
@Composable
fun CelebrationOverlay(
    triggerId: Long,
    enabled: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!enabled || triggerId <= 0L) return

    val particles = remember(triggerId) { CelebrationBurst.createParticles(triggerId) }
    var progress by remember(triggerId) { mutableFloatStateOf(0f) }

    LaunchedEffect(triggerId, enabled) {
        val durationNanos = 1_900_000_000.0
        val start = withFrameNanos { it }
        while (true) {
            val done = withFrameNanos { now ->
                val p = ((now - start) / durationNanos).toFloat()
                progress = p.coerceIn(0f, 1f)
                p >= 1f
            }
            if (done) {
                onFinished()
                break
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        particles.forEach { p ->
            val sampled = CelebrationBurst.sample(p, progress) ?: return@forEach
            val (xn, yn, alpha) = sampled
            val center = Offset(xn * w, yn * h)
            val color = CelebrationBurst.PALETTE[p.colorIndex]
            val r = p.radiusDp * density * (0.65f + 0.45f * alpha)
            drawCircle(color = color.copy(alpha = alpha * 0.28f), radius = r * 2.1f, center = center)
            drawCircle(color = color.copy(alpha = alpha * 0.92f), radius = r, center = center)
        }
    }
}

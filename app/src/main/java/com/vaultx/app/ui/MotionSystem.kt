package com.vaultx.app.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Pure Kotlin motion math & policies shared by UI transitions and unit tests. */
object VaultXMotionSpecs {
    const val EXIT_MS = 140
    const val SHIMMER_MS = 1250
    const val COPY_CONFIRM_MS = 1500L
    const val STAGGER_STEP_MS = 38
    const val MAX_STAGGER_INDEX = 6
    const val FLOAT_CYCLE_MS = 3200

    /** Caps staggered first-entry delay so deep lists never feel sluggish. */
    fun staggerDelayMs(index: Int, reduceMotion: Boolean): Int {
        if (reduceMotion || index <= 0) return 0
        return index.coerceAtMost(MAX_STAGGER_INDEX) * STAGGER_STEP_MS
    }

    /** Returns `1` for forward navigation, `-1` for backward, `0` for neutral/same target. */
    fun navigationDirection(fromIndex: Int, toIndex: Int): Int = when {
        toIndex > fromIndex -> 1
        toIndex < fromIndex -> -1
        else -> 0
    }

    /** Shimmer and calm floating graphics run only when Reduce Motion and Battery Saver are off. */
    fun shouldAnimateAmbientMotion(reduceMotion: Boolean, batterySaverActive: Boolean): Boolean =
        !reduceMotion && !batterySaverActive

    /**
     * Smooth, jitter-free top-level route/tab transition.
     * Uses a single crossfade with `SizeTransform = null` so content dimensions stay locked
     * and outgoing/incoming screens never drift past each other.
     */
    fun routeTransition(forward: Boolean, reduceMotion: Boolean): ContentTransform {
        if (reduceMotion) {
            return ContentTransform(
                targetContentEnter = fadeIn(tween(1)),
                initialContentExit = fadeOut(tween(1)),
                sizeTransform = null
            )
        }
        return ContentTransform(
            targetContentEnter = fadeIn(tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing)),
            initialContentExit = fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing)),
            sizeTransform = null
        )
    }

    /** Subtle directional sub-tab transition for segmented controls without clipping jitter. */
    fun subTabTransition(forward: Boolean, reduceMotion: Boolean): ContentTransform {
        if (reduceMotion) {
            return ContentTransform(
                targetContentEnter = fadeIn(tween(1)),
                initialContentExit = fadeOut(tween(1)),
                sizeTransform = null
            )
        }
        val sign = if (forward) 1 else -1
        return ContentTransform(
            targetContentEnter = fadeIn(tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing)) +
                slideInHorizontally(
                    animationSpec = tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing),
                    initialOffsetX = { fullWidth -> (fullWidth * 0.03f * sign).toInt() }
                ),
            initialContentExit = fadeOut(tween(110, easing = FastOutLinearInEasing)),
            sizeTransform = null
        )
    }

    fun expandEnter(reduceMotion: Boolean) = if (reduceMotion) {
        fadeIn(tween(1))
    } else {
        expandVertically(tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing)) +
            fadeIn(tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing))
    }

    fun collapseExit(reduceMotion: Boolean) = if (reduceMotion) {
        fadeOut(tween(1))
    } else {
        shrinkVertically(tween(EXIT_MS, easing = FastOutLinearInEasing)) +
            fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing))
    }
}

/**
 * Spring-animated favorite/unfavorite toggle icon button (`>= 48dp` touch target)
 * with subtle bounce and haptic feedback. Never shifts surrounding layout bounds.
 */
@Composable
fun AnimatedFavoriteIconButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeTint: Color = VXColors.accentAmber,
    inactiveTint: Color = VXColors.textMuted,
    contentDescription: String = if (isFavorite) "Remove from favorites" else "Add to favorites"
) {
    val view = LocalView.current
    val systemMotion = LocalSystemMotionState.current
    val scale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(isFavorite) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (systemMotion.reduceMotion) {
            scale.snapTo(1f)
        } else {
            scale.snapTo(if (isFavorite) 0.76f else 0.88f)
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    val tint by animateColorAsState(
        targetValue = if (isFavorite) activeTint else inactiveTint,
        animationSpec = tween(if (systemMotion.reduceMotion) 1 else VaultXMotion.SMALL_MS),
        label = "FavTint"
    )

    IconButton(
        modifier = modifier,
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
        )
    }
}

/**
 * Copy-to-clipboard icon button that morphs briefly into a green checkmark on confirmation.
 * Stores only a boolean `copied` flag — never holds or animates sensitive clipboard values.
 */
@Composable
fun AnimatedCopyIconButton(
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Copy",
    iconSize: Dp = 20.dp,
    tint: Color = VXColors.accentBlue,
    confirmTint: Color = VXColors.accentMint,
    copiedOverride: Boolean? = null
) {
    val view = LocalView.current
    val systemMotion = LocalSystemMotionState.current
    var internalCopied by remember { mutableStateOf(false) }
    val copied = copiedOverride ?: internalCopied

    LaunchedEffect(internalCopied) {
        if (internalCopied) {
            delay(VaultXMotionSpecs.COPY_CONFIRM_MS)
            internalCopied = false
        }
    }

    IconButton(
        modifier = modifier,
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (copiedOverride == null) internalCopied = true
            onCopy()
        }
    ) {
        AnimatedContent(
            targetState = copied,
            transitionSpec = {
                if (systemMotion.reduceMotion) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    (fadeIn(tween(140)) + scaleIn(initialScale = 0.72f, animationSpec = spring(dampingRatio = 0.65f))) togetherWith
                        (fadeOut(tween(110)) + scaleOut(targetScale = 0.8f))
                }
            },
            label = "AnimatedCopyConfirm"
        ) { isCopied ->
            Icon(
                imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = if (isCopied) "Copied" else contentDescription,
                tint = if (isCopied) confirmTint else tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Subtle first-time entrance animation (fade + gentle upward translate in `graphicsLayer`).
 * Instant/no-op when Android Reduce Motion is enabled.
 */
@Composable
fun MotionEntrance(
    modifier: Modifier = Modifier,
    index: Int = 0,
    animateEntrance: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemMotion = LocalSystemMotionState.current
    val shouldAnimate = animateEntrance && !systemMotion.reduceMotion
    val alpha = remember { Animatable(if (shouldAnimate) 0f else 1f) }
    val offsetY = remember { Animatable(if (shouldAnimate) 14f else 0f) }

    LaunchedEffect(shouldAnimate) {
        if (!shouldAnimate) {
            alpha.snapTo(1f)
            offsetY.snapTo(0f)
        } else if (alpha.value < 1f) {
            val wait = VaultXMotionSpecs.staggerDelayMs(index, reduceMotion = false)
            if (wait > 0) delay(wait.toLong())
            alpha.animateTo(1f, tween(VaultXMotion.SCREEN_MS, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(shouldAnimate) {
        if (shouldAnimate && offsetY.value > 0f) {
            val wait = VaultXMotionSpecs.staggerDelayMs(index, reduceMotion = false)
            if (wait > 0) delay(wait.toLong())
            offsetY.animateTo(0f, tween(VaultXMotion.SCREEN_MS, easing = FastOutSlowInEasing))
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha.value
            this.translationY = offsetY.value
        }
    ) {
        content()
    }
}

/**
 * Calm vertical breathing float for non-sensitive empty-state icons.
 * Automatically disabled when Reduce Motion or Battery Saver is active.
 */
@Composable
fun EmptyStateFloat(
    modifier: Modifier = Modifier,
    amplitudeDp: Float = 3.5f,
    content: @Composable () -> Unit
) {
    val systemMotion = LocalSystemMotionState.current
    val animate = VaultXMotionSpecs.shouldAnimateAmbientMotion(
        reduceMotion = systemMotion.reduceMotion,
        batterySaverActive = systemMotion.batterySaverActive
    )
    if (!animate) {
        Box(modifier = modifier) { content() }
        return
    }
    val transition = rememberInfiniteTransition(label = "EmptyStateFloat")
    val shift by transition.animateFloat(
        initialValue = -amplitudeDp,
        targetValue = amplitudeDp,
        animationSpec = infiniteRepeatable(
            animation = tween(VaultXMotionSpecs.FLOAT_CYCLE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "EmptyFloatY"
    )
    Box(
        modifier = modifier.graphicsLayer {
            translationY = shift * density
        }
    ) {
        content()
    }
}

/**
 * Subtle shimmer skeleton placeholder for genuine asynchronous loading states
 * (never used with artificial delays). Falls back to a calm static tint under Reduce Motion
 * or Battery Saver.
 */
@Composable
fun ShimmerPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp)
) {
    val colors = VXColors
    val systemMotion = LocalSystemMotionState.current
    val animate = VaultXMotionSpecs.shouldAnimateAmbientMotion(
        reduceMotion = systemMotion.reduceMotion,
        batterySaverActive = systemMotion.batterySaverActive
    )
    val base = colors.cardElevated
    val highlight = if (colors.isDark) Color(0xFF2B2742) else Color(0xFFECE9F7)

    if (!animate) {
        Box(modifier = modifier.clip(shape).background(base))
        return
    }

    val transition = rememberInfiniteTransition(label = "VaultShimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(VaultXMotionSpecs.SHIMMER_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ShimmerProgress"
    )
    val brush = Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(progress * 320f, 0f),
        end = Offset((progress + 0.9f) * 320f, 120f)
    )
    Box(modifier = modifier.clip(shape).background(brush))
}

/** Smoothly animated expand/collapse section with rotating chevron. */
@Composable
fun VaultExpandableSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable () -> Unit
) {
    val colors = VXColors
    val systemMotion = LocalSystemMotionState.current
    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (systemMotion.reduceMotion) 1 else VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing),
        label = "ExpandChevron"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = colors.textMuted,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { rotationZ = chevronAngle }
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = VaultXMotionSpecs.expandEnter(systemMotion.reduceMotion),
            exit = VaultXMotionSpecs.collapseExit(systemMotion.reduceMotion)
        ) {
            content()
        }
    }
}

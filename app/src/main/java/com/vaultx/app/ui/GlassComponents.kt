package com.vaultx.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Shared motion timing tokens tuned for fast, crisp mobile interactions. */
object VaultXMotion {
    const val PRESS_MS = 120
    const val SMALL_MS = 180
    const val SCREEN_MS = 220
    const val CARD_FLIP_MS = 340
}

/**
 * Static obsidian-violet ambient backdrop drawn once behind the app chrome.
 * Uses simple radial gradients in Canvas (no per-frame blur) for smooth 60/120fps on all API 26+ phones.
 */
@Composable
fun GlassAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = VXColors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.auraPrimary, Color.Transparent),
                    center = Offset(w * 0.14f, h * 0.08f),
                    radius = w * 0.92f
                ),
                radius = w * 0.92f,
                center = Offset(w * 0.14f, h * 0.08f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.auraSecondary, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.24f),
                    radius = w * 0.78f
                ),
                radius = w * 0.78f,
                center = Offset(w * 0.88f, h * 0.24f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.auraPrimary.copy(alpha = colors.auraPrimary.alpha * 0.55f), Color.Transparent),
                    center = Offset(w * 0.55f, h * 0.92f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.55f, h * 0.92f)
            )
        }
        content()
    }
}

/** Subtle frosted-glass border brush (top specular catchlight fading toward soft colored edge). */
@Composable
fun glassBorderBrush(accentTint: Color? = null): Brush {
    val colors = VXColors
    val isDark = colors.isDark
    return remember(isDark, accentTint, colors.glassBorderTop, colors.glassBorderMid, colors.glassBorderBottom) {
        if (accentTint != null) {
            Brush.linearGradient(
                colors = listOf(
                    accentTint.copy(alpha = if (isDark) 0.56f else 0.42f),
                    Color.White.copy(alpha = if (isDark) 0.24f else 0.65f),
                    accentTint.copy(alpha = if (isDark) 0.26f else 0.22f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(colors.glassBorderTop, colors.glassBorderMid, colors.glassBorderBottom)
            )
        }
    }
}

/** Compact vector VAULTX violet `V` emblem echoing the launcher icon. */
@Composable
fun VaultXBrandMark(
    size: Dp = 34.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (VXColors.isDark) 8.dp else 3.dp,
                shape = shape,
                ambientColor = VXColors.accentViolet,
                spotColor = VXColors.accentViolet
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF281A4B), Color(0xFF161029), Color(0xFF0E0A1D))
                )
            )
            .border(1.dp, Brush.linearGradient(listOf(Color(0x66C4B5FD), Color(0x338B5CF6))), shape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.56f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.14f, h * 0.18f)
                lineTo(w * 0.50f, h * 0.84f)
                lineTo(w * 0.86f, h * 0.18f)
            }
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    listOf(Color(0xFFE9D5FF), Color(0xFFA855F7), Color(0xFF6366F1))
                ),
                style = Stroke(
                    width = (w * 0.21f).coerceAtLeast(3f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

/** Layered translucent glass container with specular border, controlled sheen, and press-scale + fade. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    accentGlow: Color? = null,
    surfaceStart: Color? = null,
    surfaceEnd: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = VXColors
    val shape = RoundedCornerShape(cornerRadius)
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.968f else 1f,
        animationSpec = tween(VaultXMotion.PRESS_MS),
        label = "GlassCardScale"
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.90f else 1f,
        animationSpec = tween(VaultXMotion.PRESS_MS),
        label = "GlassCardAlpha"
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        )
    } else Modifier

    val fillBrush = remember(surfaceStart, surfaceEnd, accentGlow, colors.glassFillTop, colors.glassFillBottom, colors.isDark) {
        when {
            surfaceStart != null && surfaceEnd != null -> Brush.linearGradient(
                listOf(
                    surfaceStart.copy(alpha = if (colors.isDark) 0.90f else 0.95f),
                    surfaceEnd.copy(alpha = if (colors.isDark) 0.84f else 0.96f)
                )
            )
            accentGlow != null -> Brush.verticalGradient(
                listOf(
                    colors.glassFillTop.copy(alpha = if (colors.isDark) 0.88f else 0.94f),
                    colors.glassFillBottom
                )
            )
            else -> Brush.verticalGradient(listOf(colors.glassFillTop, colors.glassFillBottom))
        }
    }

    val borderBrush = glassBorderBrush(accentGlow)
    val sheenMod = remember(accentGlow, colors.isDark) {
        Modifier.drawWithCache {
            val topSheen = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (colors.isDark) 0.09f else 0.45f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = size.height * 0.44f
            )
            val glowBrush = accentGlow?.let { glow ->
                Brush.radialGradient(
                    colors = listOf(
                        glow.copy(alpha = if (colors.isDark) 0.28f else 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.16f, size.height * 0.16f),
                    radius = size.maxDimension * 0.78f
                )
            }
            onDrawBehind {
                if (glowBrush != null) {
                    drawRect(brush = glowBrush)
                }
                drawRect(brush = topSheen)
            }
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = pressAlpha
            }
            .then(
                if (colors.isDark && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Modifier.shadow(
                        elevation = 4.dp,
                        shape = shape,
                        ambientColor = (accentGlow ?: colors.accentViolet).copy(alpha = 0.22f),
                        spotColor = Color.Black.copy(alpha = 0.65f)
                    )
                } else if (!colors.isDark) {
                    Modifier.shadow(
                        elevation = 3.dp,
                        shape = shape,
                        ambientColor = (accentGlow ?: colors.accentViolet).copy(alpha = 0.10f),
                        spotColor = Color.Black.copy(alpha = 0.08f)
                    )
                } else Modifier
            )
            .clip(shape)
            .background(fillBrush)
            .then(sheenMod)
            .border(0.95.dp, borderBrush, shape)
            .then(clickMod)
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Primary violet-gradient or secondary frosted glass button (min 48dp touch target). */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = true,
    enabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false
) {
    val colors = VXColors
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "GlassButtonScale"
    )
    val shape = RoundedCornerShape(14.dp)
    val bgBrush = when {
        !enabled && !loading -> SolidColor(colors.cardElevated.copy(alpha = 0.55f))
        destructive -> Brush.horizontalGradient(listOf(colors.dangerRed, Color(0xFFDC2626)))
        primary -> Brush.horizontalGradient(listOf(colors.accentVioletSolid, colors.accentBlue))
        else -> Brush.verticalGradient(listOf(colors.glassFillTop, colors.glassFillBottom))
    }
    val fg = when {
        !enabled && !loading -> colors.textMuted
        primary || destructive -> Color.White
        else -> colors.textPrimary
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bgBrush)
            .border(
                width = 0.9.dp,
                brush = if (primary && (enabled || loading)) {
                    Brush.horizontalGradient(listOf(Color(0x66FFFFFF), Color(0x33C4B5FD)))
                } else {
                    glassBorderBrush()
                },
                shape = shape
            )
            .clickable(
                enabled = enabled && !loading,
                interactionSource = interactionSource,
                indication = null
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = fg
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        AnimatedContent(
            targetState = text,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(90)) },
            label = "GlassButtonLabel"
        ) { label ->
            Text(
                text = label,
                color = fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Frosted glass search bar (editable or clickable trigger). */
@Composable
fun GlassSearchBar(
    placeholder: String = "Search",
    value: String = "",
    onValueChange: ((String) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    inputModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    val colors = VXColors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.glassFillTop.copy(alpha = if (colors.isDark) 0.78f else 0.88f),
                        colors.glassFillBottom.copy(alpha = if (colors.isDark) 0.65f else 0.80f)
                    )
                )
            )
            .border(0.9.dp, glassBorderBrush(), shape)
            .then(if (onClick != null && onValueChange == null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.accentVioletSoft,
            modifier = Modifier.size(19.dp)
        )
        if (onValueChange != null) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = colors.textMuted,
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = colors.textPrimary,
                        fontSize = 15.5.sp
                    ),
                    cursorBrush = SolidColor(colors.accentViolet),
                    modifier = inputModifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = colors.textMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") }
                )
            }
        } else {
            Text(
                text = placeholder,
                color = colors.textMuted,
                fontSize = 15.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Vibrant frosted glass category/hub tile with rich directional gradient, saturated icon badge, and animated count. */
@Composable
fun GlassCategoryTile(
    label: String,
    count: Int,
    icon: ImageVector,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badgeColorEnd: Color? = null,
    surfaceStart: Color? = null,
    surfaceEnd: Color? = null
) {
    val colors = VXColors
    val iconBrush = remember(badgeColor, badgeColorEnd) {
        val end = badgeColorEnd ?: Color(
            red = (badgeColor.red * 0.72f).coerceIn(0f, 1f),
            green = (badgeColor.green * 0.70f).coerceIn(0f, 1f),
            blue = (badgeColor.blue * 0.80f).coerceIn(0f, 1f),
            alpha = 1f
        )
        Brush.linearGradient(listOf(badgeColor, end))
    }
    val derivedSurfaceStart = surfaceStart ?: if (colors.isDark) {
        Color(
            red = (badgeColor.red * 0.20f + 0.04f).coerceIn(0f, 1f),
            green = (badgeColor.green * 0.20f + 0.04f).coerceIn(0f, 1f),
            blue = (badgeColor.blue * 0.22f + 0.06f).coerceIn(0f, 1f),
            alpha = 1f
        )
    } else null
    val derivedSurfaceEnd = surfaceEnd ?: if (colors.isDark) Color(0xFF0A0A12) else null

    GlassCard(
        modifier = modifier,
        cornerRadius = 20.dp,
        accentGlow = badgeColor,
        surfaceStart = derivedSurfaceStart,
        surfaceEnd = derivedSurfaceEnd,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconBrush)
                        .border(0.85.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                AnimatedContent(
                    targetState = count,
                    transitionSpec = {
                        (fadeIn(tween(VaultXMotion.SMALL_MS)) + slideInVertically { it / 3 }) togetherWith
                            (fadeOut(tween(120)) + slideOutVertically { -it / 3 })
                    },
                    label = "TileCount"
                ) { targetCount ->
                    Text(
                        text = targetCount.toString(),
                        style = MaterialTheme.typography.headlineSmall.tabular().copy(
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (targetCount > 0 || !colors.isDark) colors.textPrimary else colors.textPrimary.copy(alpha = 0.88f)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Semantic frosted status pill (Connected, Not configured, Backup available, Sync pending, Error). */
@Composable
fun GlassStatusBadge(
    label: String,
    tint: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    val colors = VXColors
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
        border = BorderStroke(0.8.dp, tint.copy(alpha = if (colors.isDark) 0.44f else 0.32f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(tint)
                )
            }
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint,
                maxLines = 1
            )
        }
    }
}

/** Consistent glass row for Settings & Backup lists (`>= 48dp` touch target). */
@Composable
fun GlassSettingsRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val colors = VXColors
    val clickMod = if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .then(clickMod)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        SettingsBadgeIcon(icon = icon, backgroundColor = badgeColor)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) colors.textPrimary else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    color = colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            if (value != null) {
                Text(value, fontSize = 14.5.sp, color = colors.textMuted, maxLines = 1)
            }
            if (showChevron && onClick != null) InsetChevron()
        }
    }
}

/** Floating frosted glass bottom navigation bar with animated violet selection indicator. */
@Composable
fun GlassNavigationBar(
    tabs: List<VaultNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val colors = VXColors
    val view = LocalView.current
    val reduceMotion = LocalSystemMotionState.current.reduceMotion
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bottomBar)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 0.6.dp, color = colors.glassBorderTop.copy(alpha = 0.65f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val selected = idx == selectedIndex
                val tint by animateColorAsState(
                    targetValue = if (selected) colors.accentVioletSoft else colors.textMuted,
                    animationSpec = tween(if (reduceMotion) 1 else VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing),
                    label = "NavTint"
                )
                val pillScale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.90f,
                    animationSpec = tween(if (reduceMotion) 1 else VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing),
                    label = "NavScale"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!selected) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onSelect(idx)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .graphicsLayer { scaleX = pillScale; scaleY = pillScale }
                            .clip(CircleShape)
                            .background(
                                if (selected) colors.accentViolet.copy(alpha = if (colors.isDark) 0.22f else 0.13f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Frosted glass ModalBottomSheet with consistent rounding, spring entrance & FLAG_SECURE protection. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    flagSecureEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val systemMotion = LocalSystemMotionState.current
    val alpha = remember { Animatable(if (systemMotion.reduceMotion) 1f else 0f) }
    val shiftY = remember { Animatable(if (systemMotion.reduceMotion) 0f else 22f) }
    LaunchedEffect(systemMotion.reduceMotion) {
        if (systemMotion.reduceMotion) {
            alpha.snapTo(1f)
            shiftY.snapTo(0f)
        } else {
            alpha.animateTo(1f, tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(systemMotion.reduceMotion) {
        if (!systemMotion.reduceMotion) {
            shiftY.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = VXColors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        scrimColor = VXColors.scrim
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Column(
            modifier = Modifier.graphicsLayer {
                this.alpha = alpha.value
                this.translationY = shiftY.value
            },
            content = content
        )
    }
}

/** Full-screen or centered frosted glass dialog with smooth entrance & frame-0 FLAG_SECURE protection. */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    flagSecureEnabled: Boolean = true,
    fullScreen: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemMotion = LocalSystemMotionState.current
    val alpha = remember { Animatable(if (systemMotion.reduceMotion) 1f else 0f) }
    val scale = remember { Animatable(if (systemMotion.reduceMotion || fullScreen) 1f else 0.94f) }
    LaunchedEffect(systemMotion.reduceMotion) {
        if (systemMotion.reduceMotion) {
            alpha.snapTo(1f)
            scale.snapTo(1f)
        } else {
            alpha.animateTo(1f, tween(VaultXMotion.SMALL_MS, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(systemMotion.reduceMotion) {
        if (!systemMotion.reduceMotion && !fullScreen) {
            scale.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMedium))
        }
    }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = !fullScreen)
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Box(
            modifier = Modifier.graphicsLayer {
                this.alpha = alpha.value
                this.scaleX = scale.value
                this.scaleY = scale.value
            }
        ) {
            if (fullScreen) {
                GlassAmbientBackdrop(content = content)
            } else {
                GlassCard(cornerRadius = 24.dp) {
                    content()
                }
            }
        }
    }
}

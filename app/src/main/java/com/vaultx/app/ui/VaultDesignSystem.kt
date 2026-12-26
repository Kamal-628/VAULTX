package com.vaultx.app.ui

import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.vaultx.app.passwords.StrengthLevel
import kotlin.math.abs

/**
 * Applies WindowManager.LayoutParams.FLAG_SECURE to a Dialog window when enabled,
 * because Activity-level FLAG_SECURE does not automatically cover separate Dialog windows.
 */
@Composable
fun ProtectDialogWindow(enabled: Boolean) {
    val view = LocalView.current
    val dialogWindow = remember(view) {
        var current: Any? = view
        var found: android.view.Window? = null
        while (current != null) {
            if (current is DialogWindowProvider) {
                found = current.window
                break
            }
            current = if (current is android.view.View) current.parent else null
        }
        found
    }
    DisposableEffect(dialogWindow, enabled) {
        if (dialogWindow != null) {
            if (enabled) {
                dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        onDispose { }
    }
}

/**
 * Apple Passwords-inspired large title navigation header.
 * Supports optional `< Back` text button and trailing blue actions (e.g. `+`, `Edit`, sort).
 */
@Composable
fun VaultLargeHeader(
    title: String,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        if (backLabel != null || trailing != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (backLabel != null && onBack != null) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onBack
                            )
                            .padding(end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Back",
                            tint = VXColors.accentBlue,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = backLabel,
                            color = VXColors.accentBlue,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Normal
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    trailing?.invoke(this)
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.displaySmall,
            color = VXColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Flat Apple-style rounded search bar (no outline stroke). */
@Composable
fun VaultSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "Search",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    inputModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    GlassSearchBar(
        placeholder = placeholder,
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        inputModifier = inputModifier,
        modifier = modifier
    )
}

/** Clickable search trigger styled identically to VaultSearchField. */
@Composable
fun VaultSearchButton(
    placeholder: String = "Search",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassSearchBar(
        placeholder = placeholder,
        onClick = onClick,
        modifier = modifier
    )
}

/** Exact Vaultly / Apple Passwords 2-column category tile elevated with glass styling. */
@Composable
fun VaultCategoryTile(
    label: String,
    count: Int,
    icon: ImageVector,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCategoryTile(
        label = label,
        count = count,
        icon = icon,
        badgeColor = badgeColor,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
fun InsetSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.4.sp,
        color = VXColors.textMuted,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
    )
}

@Composable
fun InsetSectionFooter(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        color = VXColors.textMuted,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)
    )
}

@Composable
fun InsetGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        content = content
    )
}

@Composable
fun InsetHairline(startIndent: Dp = 16.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 0.6.dp,
        color = VXColors.separator.copy(alpha = if (VXColors.isDark) 0.7f else 0.55f)
    )
}

@Composable
fun InsetChevron() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = VXColors.textTertiary,
        modifier = Modifier.size(20.dp)
    )
}

/** Colorful rounded-square monogram icon matching Vaultly's password list & detail header. */
private val monogramColors = listOf(
    Color(0xFF007AFF),
    Color(0xFFFF4F41),
    Color(0xFFE91E63),
    Color(0xFF5856D6),
    Color(0xFF34C759),
    Color(0xFFFF9500),
    Color(0xFF30B0C7),
    Color(0xFFAF52DE)
)

@Composable
fun SiteMonogramBadge(
    title: String,
    size: Dp = 36.dp,
    cornerRadius: Dp = 9.dp
) {
    val clean = title.trim().ifEmpty { "?" }
    val letters = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }.let { parts ->
        when {
            parts.size >= 2 && parts[0].length <= 6 -> "${parts[0].first()}${parts[1].first()}".uppercase()
            clean.length >= 2 && clean[0].isLetter() && clean[1].isLetter() && parts[0].length <= 2 -> clean.take(2).uppercase()
            else -> clean.take(1).uppercase()
        }
    }
    val bg = monogramColors[abs(clean.lowercase().hashCode()) % monogramColors.size]
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = letters,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (size >= 44.dp) 20.sp else if (letters.length > 1) 13.sp else 16.sp
        )
    }
}

/** Apple Settings-style 29dp rounded-square colored icon badge with subtle jewel gradient. */
@Composable
fun SettingsBadgeIcon(
    icon: ImageVector,
    backgroundColor: Color,
    gradientEnd: Color? = null
) {
    val brush = remember(backgroundColor, gradientEnd) {
        val end = gradientEnd ?: Color(
            red = (backgroundColor.red * 0.72f).coerceIn(0f, 1f),
            green = (backgroundColor.green * 0.70f).coerceIn(0f, 1f),
            blue = (backgroundColor.blue * 0.80f).coerceIn(0f, 1f),
            alpha = 1f
        )
        Brush.linearGradient(listOf(backgroundColor, end))
    }
    Box(
        modifier = Modifier
            .size(29.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(brush)
            .border(0.6.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(17.dp)
        )
    }
}

/** Smooth animated iOS-style capsule segmented control with sliding frosted pill thumb. */
@Composable
fun VaultSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = VXColors
    val view = LocalView.current
    val count = options.size.coerceAtLeast(1)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.segmentTrack)
            .border(0.8.dp, glassBorderBrush(), RoundedCornerShape(12.dp))
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / count
        val safeIndex = selectedIndex.coerceIn(0, count - 1)
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * safeIndex,
            animationSpec = spring(
                dampingRatio = 0.84f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "SegmentThumbOffset"
        )

        // Sliding thumb indicator (lambda offset runs strictly in draw/layout phase)
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .width(segmentWidth)
                .fillMaxHeight()
                .then(
                    if (!colors.isDark) Modifier.shadow(2.dp, RoundedCornerShape(9.dp))
                    else Modifier
                )
                .clip(RoundedCornerShape(9.dp))
                .background(
                    if (colors.isDark) {
                        Brush.verticalGradient(listOf(colors.segmentThumb, colors.segmentThumb.copy(alpha = 0.86f)))
                    } else {
                        Brush.verticalGradient(listOf(Color.White, Color(0xFFF6F5FA)))
                    }
                )
                .border(
                    0.75.dp,
                    if (colors.isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.06f),
                    RoundedCornerShape(9.dp)
                )
        )

        Row(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { idx, label ->
                val selected = idx == safeIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) colors.textPrimary else colors.textMuted,
                    animationSpec = tween(VaultXMotion.SMALL_MS),
                    label = "SegmentTextColor"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!selected) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSelect(idx)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Crisp Apple-green toggle switch. */
@Composable
fun VaultSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = VXColors.accentMint,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = if (VXColors.isDark) Color(0xFF39393D) else Color(0xFFE9E9EA),
            uncheckedBorderColor = Color.Transparent,
            checkedBorderColor = Color.Transparent
        )
    )
}

/** Renders a generated password with letters in primary ink, digits in blue, symbols in orange. */
@Composable
fun coloredPasswordAnnotated(password: String): AnnotatedString {
    val primary = VXColors.textPrimary
    val digitColor = VXColors.accentBlue
    val symbolColor = VXColors.accentAmber
    return buildAnnotatedString {
        password.forEach { ch ->
            val color = when {
                ch.isDigit() -> digitColor
                !ch.isLetter() -> symbolColor
                else -> primary
            }
            pushStyle(SpanStyle(color = color))
            append(ch)
            pop()
        }
    }
}

@Composable
fun ColoredPasswordDisplay(password: String, modifier: Modifier = Modifier) {
    Text(
        text = coloredPasswordAnnotated(password),
        fontFamily = FontFamily.Monospace,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.6.sp,
        modifier = modifier
    )
}

/** Smoothly animated 5-segment horizontal strength indicator. */
@Composable
fun StrengthSegmentsBar(level: StrengthLevel, modifier: Modifier = Modifier) {
    val activeCount = level.score.coerceIn(1, 5)
    val activeColor = when (level) {
        StrengthLevel.VERY_WEAK, StrengthLevel.WEAK -> VXColors.dangerRed
        StrengthLevel.FAIR -> VXColors.accentAmber
        StrengthLevel.STRONG, StrengthLevel.VERY_STRONG -> VXColors.accentMint
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for (i in 1..5) {
            val segColor by animateColorAsState(
                targetValue = if (i <= activeCount) activeColor else VXColors.outlineSubtle,
                animationSpec = tween(VaultXMotion.SMALL_MS),
                label = "StrengthSegColor_$i"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(segColor)
            )
        }
    }
}

data class VaultNavTab(val label: String, val icon: ImageVector)

/** Flat native bottom bar with hairline top divider and no chunky M3 pill indicators. */
@Composable
fun VaultBottomBar(
    tabs: List<VaultNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    GlassNavigationBar(tabs = tabs, selectedIndex = selectedIndex, onSelect = onSelect)
}

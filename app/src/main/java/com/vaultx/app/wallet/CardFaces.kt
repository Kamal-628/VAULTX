package com.vaultx.app.wallet

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vaultx.app.ui.tabular

val WalletCardPalettes: List<List<Color>> = listOf(
    listOf(Color(0xFF0A6C8F), Color(0xFF0B4F6C), Color(0xFF0F2C44)),
    listOf(Color(0xFF5D46D1), Color(0xFF3E2B9E), Color(0xFF1F1D48)),
    listOf(Color(0xFFB83E62), Color(0xFF832A52), Color(0xFF331B38)),
    listOf(Color(0xFF283449), Color(0xFF182030), Color(0xFF0E1420)),
    listOf(Color(0xFF0C7B5A), Color(0xFF0A5741), Color(0xFF0C2E2B))
)

@Composable
fun FlippableBankCard(
    card: WalletBankCard,
    flipped: Boolean,
    revealNumber: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val angle by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "WalletCardFlip"
    )
    val liftScale = 1f + 0.04f * kotlin.math.sin((angle / 180f) * kotlin.math.PI).toFloat()
    val sheenOffset = (angle / 180f)
    Box(
        modifier = modifier.graphicsLayer {
            rotationY = angle
            scaleX = liftScale
            scaleY = liftScale
            cameraDistance = 16f * density
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationY = if (angle > 90f) 180f else 0f }
        ) {
            if (angle <= 90f) {
                BankCardFrontFace(card = card, revealNumber = revealNumber, sheenProgress = sheenOffset, onClick = onClick)
            } else {
                BankCardBackFace(card = card, onClick = onClick)
            }
        }
    }
}

@Composable
fun BankCardFrontFace(
    card: WalletBankCard,
    revealNumber: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sheenProgress: Float = 0.18f
) {
    val palette = WalletCardPalettes[card.colorIndex.coerceIn(0, WalletCardPalettes.lastIndex)]
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(Brush.linearGradient(palette))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .clickable(onClick = onClick)
    ) {
        Canvas(Modifier.matchParentSize()) {
            val sheenX = size.width * (0.14f + sheenProgress * 0.55f)
            val sheen = Path().apply {
                moveTo(sheenX, 0f)
                cubicTo(
                    sheenX + size.width * 0.32f, size.height * 0.42f,
                    sheenX + size.width * 0.48f, size.height * 0.70f,
                    sheenX + size.width * 0.56f, size.height
                )
                lineTo(size.width, size.height)
                lineTo(size.width, 0f)
                close()
            }
            drawPath(sheen, Color.White.copy(alpha = 0.11f))
            // Subtle specular moving reflection band
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.08f), Color.Transparent),
                    start = Offset(sheenX - size.width * 0.18f, 0f),
                    end = Offset(sheenX + size.width * 0.24f, size.height)
                )
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.07f),
                radius = size.minDimension * 0.6f,
                center = Offset(size.width * 0.94f, size.height * 0.1f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.bank.ifBlank { card.title },
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!card.title.equals(card.bank, ignoreCase = true)) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.76f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (card.isFavorite) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFE082), modifier = Modifier.size(18.dp))
                    }
                    CardNetworkBadge(card.network)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EmvChipGlyph()
                ContactlessWaveGlyph()
            }

            Text(
                text = when {
                    card.number.isBlank() -> "Reference card"
                    revealNumber -> card.number.chunked(4).joinToString(" ")
                    else -> card.maskedNumber()
                },
                style = MaterialTheme.typography.titleLarge.tabular().copy(fontSize = 17.sp, letterSpacing = 1.1.sp),
                color = if (card.number.isBlank()) Color.White.copy(alpha = 0.7f) else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CARD HOLDER",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Text(
                        text = card.holder.ifBlank { "—" },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "VALID THRU",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Text(
                        text = card.expiry.ifBlank { "--/--" },
                        style = MaterialTheme.typography.bodyMedium.tabular().copy(fontWeight = FontWeight.Medium),
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun BankCardBackFace(
    card: WalletBankCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = WalletCardPalettes[card.colorIndex.coerceIn(0, WalletCardPalettes.lastIndex)]
    val shape = RoundedCornerShape(24.dp)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(Brush.linearGradient(palette))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .background(Color(0xFF141824))
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.88f))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = card.holder.ifBlank { "Authorized holder" },
                        style = MaterialTheme.typography.labelMedium.copy(fontStyle = FontStyle.Italic),
                        color = Color(0xFF283044),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.32f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = Color(0xFF7CE0B5), modifier = Modifier.size(14.dp))
                        Text("No CVV", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }
            Text(
                text = "Reference only — CVV, ATM PIN, and OTP are intentionally not stored.",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = card.bank.ifBlank { card.title },
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            CardNetworkBadge(card.network)
        }
    }
}

@Composable
private fun EmvChipGlyph() {
    Box(
        modifier = Modifier
            .size(36.dp, 26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFFFF0A6), Color(0xFFE5BA50), Color(0xFFC8952F))))
            .border(0.75.dp, Color(0xFF946B18).copy(alpha = 0.6f), RoundedCornerShape(6.dp))
    ) {
        Canvas(Modifier.matchParentSize()) {
            val line = Color(0xFF946B18).copy(alpha = 0.65f)
            val s = 1.dp.toPx()
            drawLine(line, Offset(size.width * 0.34f, 0f), Offset(size.width * 0.34f, size.height), s)
            drawLine(line, Offset(size.width * 0.66f, 0f), Offset(size.width * 0.66f, size.height), s)
            drawLine(line, Offset(0f, size.height * 0.5f), Offset(size.width * 0.34f, size.height * 0.5f), s)
            drawLine(line, Offset(size.width * 0.66f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), s)
        }
    }
}

@Composable
private fun ContactlessWaveGlyph() {
    Canvas(modifier = Modifier.size(16.dp)) {
        val color = Color.White.copy(alpha = 0.8f)
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        listOf(0.45f, 0.7f, 0.95f).forEach { factor ->
            val r = size.minDimension * factor * 0.55f
            drawArc(
                color = color,
                startAngle = -42f,
                sweepAngle = 84f,
                useCenter = false,
                topLeft = Offset(size.width * 0.15f - r, size.height * 0.5f - r),
                size = Size(r * 2f, r * 2f),
                style = stroke
            )
        }
    }
}

@Composable
fun CardNetworkBadge(network: String) {
    when {
        network.equals("Mastercard", ignoreCase = true) -> {
            Box(modifier = Modifier.size(30.dp, 20.dp)) {
                Box(Modifier.size(19.dp).clip(CircleShape).background(Color(0xFFEB001B)))
                Box(Modifier.padding(start = 11.dp).size(19.dp).clip(CircleShape).background(Color(0xFFF79E1B).copy(alpha = 0.92f)))
            }
        }
        network.equals("RuPay", ignoreCase = true) -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("RuPay", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.size(6.dp, 3.dp).background(Color(0xFFFF9933), CircleShape))
                        Box(Modifier.size(6.dp, 3.dp).background(Color(0xFF138808), CircleShape))
                    }
                }
            }
        }
        network.equals("Visa", ignoreCase = true) -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
            ) {
                Text(
                    "VISA",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic, letterSpacing = 1.sp),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        network.equals("Amex", ignoreCase = true) -> {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xFF006FCF),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
            ) {
                Text(
                    "AMEX",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        else -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.16f)
            ) {
                Text(network.ifBlank { "Card" }, style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}

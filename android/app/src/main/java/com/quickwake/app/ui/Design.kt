package com.quickwake.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.quickwake.app.R

object Ink {
    val Blue = Color(0xFF526BC0)
    val Dark = Color(0xFF22283A)
    val Title = Color(0xFF2D3448)
    val Muted = Color(0xFF83899E)
    val Pale = Color(0xFFEDF0FB)
    val Line = Color(0xFFE9ECF5)
    val Green = Color(0xFF5B8C83)
    val Lavender = Color(0xFF9D9BCC)
    val Danger = Color(0xFFC85C6B)
    val Card = Color(0xFFFCFCFF)
    val Surface = Color(0xFFF9FAFF)
    val Drawer = Color(0xFFF4F6FE)
}

fun Modifier.softShadow(radius: Dp = 26.dp, strength: Float = 0.10f, extent: Dp = 9.dp) = drawBehind {
    for (step in 14 downTo 1) {
        val spread = step / 14f * extent.toPx()
        drawRoundRect(
            color = Color(0xFF475471).copy(alpha = strength * (1f - step / 16f) / 14f),
            topLeft = Offset(-spread, 3.dp.toPx() - spread),
            size = Size(size.width + spread * 2, size.height + spread * 2),
            cornerRadius = CornerRadius(radius.toPx() + spread)
        )
    }
}

@Composable
fun QuickWakeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink.Blue,
            onPrimary = Color.White,
            background = Color(0xFFE9EEFC),
            surface = Ink.Surface,
            onSurface = Ink.Dark,
            onSurfaceVariant = Ink.Muted,
            outline = Ink.Line,
            secondaryContainer = Ink.Pale
        ),
        typography = Typography(
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
            titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        ),
        content = {
            CompositionLocalProvider(LocalContentColor provides Ink.Dark, content = content)
        }
    )
}

@Composable
fun MistBackground() {
    Canvas(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFE0E8FC), Color(0xFFEEF0FA), Color(0xFFF4F1FA))
                )
            )
    ) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.65f), Color.Transparent),
                center = Offset(size.width * 0.1f, size.height * 0.3f),
                radius = size.width * 0.9f
            ),
            radius = size.width * 0.9f,
            center = Offset(size.width * 0.1f, size.height * 0.3f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFD3DFFB).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width, 0f),
                radius = size.width
            ),
            radius = size.width,
            center = Offset(size.width, 0f)
        )
    }
}

@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_brand),
        contentDescription = stringResource(R.string.app_name),
        modifier = modifier
    )
}

@Composable
fun BrandTitle(text: String = stringResource(R.string.app_name), modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontFamily = FontFamily.SansSerif,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.25.sp,
        color = Ink.Title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

private fun makeVector(name: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = if (name == "power") 2.1f else 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            when (name) {
                "power" -> {
                    moveTo(12f, 3.5f); lineTo(12f, 12f)
                    moveTo(7.2f, 6.8f)
                    curveTo(4.7f, 8.8f, 3.9f, 12.2f, 5.2f, 15.1f)
                    curveTo(6.5f, 18.1f, 9.6f, 19.9f, 12.9f, 19.5f)
                    curveTo(16.4f, 19.0f, 19.0f, 16.0f, 19.0f, 12.5f)
                    curveTo(19.0f, 10.2f, 18.0f, 8.2f, 16.8f, 6.8f)
                }
                "menu" -> {
                    moveTo(5f, 6f); lineTo(19f, 6f)
                    moveTo(5f, 12f); lineTo(19f, 12f)
                    moveTo(5f, 18f); lineTo(15f, 18f)
                }
                "plus" -> {
                    moveTo(12f, 5f); lineTo(12f, 19f)
                    moveTo(5f, 12f); lineTo(19f, 12f)
                }
                "close" -> {
                    moveTo(6f, 6f); lineTo(18f, 18f)
                    moveTo(18f, 6f); lineTo(6f, 18f)
                }
                "back" -> {
                    moveTo(19f, 12f); lineTo(5f, 12f)
                    moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
                }
                "right" -> {
                    moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
                }
                "check" -> {
                    moveTo(5f, 12f); lineTo(10f, 17f); lineTo(19f, 7f)
                }
                "edit" -> {
                    moveTo(14f, 5f); lineTo(18f, 9f)
                    moveTo(5f, 15f); lineTo(16f, 4f)
                    quadTo(17f, 3f, 18f, 4f); lineTo(20f, 6f)
                    quadTo(21f, 7f, 20f, 8f); lineTo(9f, 19f)
                    lineTo(4f, 20f); close()
                }
                "search" -> {
                    moveTo(17f, 10f)
                    arcTo(7f, 7f, 0f, true, true, 3f, 10f)
                    arcTo(7f, 7f, 0f, true, true, 17f, 10f)
                    moveTo(15f, 15f); lineTo(21f, 21f)
                }
                "globe" -> {
                    moveTo(21f, 12f)
                    arcTo(9f, 9f, 0f, true, true, 3f, 12f)
                    arcTo(9f, 9f, 0f, true, true, 21f, 12f); close()
                    moveTo(3f, 12f); lineTo(21f, 12f)
                    moveTo(12f, 3f); curveTo(6f, 8f, 6f, 16f, 12f, 21f)
                    curveTo(18f, 16f, 18f, 8f, 12f, 3f)
                }
                "wifi" -> {
                    moveTo(3f, 9f); quadTo(12f, 2f, 21f, 9f)
                    moveTo(6.5f, 13f); quadTo(12f, 8.5f, 17.5f, 13f)
                    moveTo(10f, 17f); quadTo(12f, 15.2f, 14f, 17f)
                    moveTo(12f, 20f); lineTo(12.01f, 20f)
                }
                "trash" -> {
                    moveTo(4f, 6f); lineTo(20f, 6f)
                    moveTo(9f, 6f); lineTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 6f)
                    moveTo(6f, 6f); lineTo(7f, 21f); lineTo(17f, 21f); lineTo(18f, 6f)
                    moveTo(10f, 10f); lineTo(10f, 17f)
                    moveTo(14f, 10f); lineTo(14f, 17f)
                }
                "settings" -> {
                    moveTo(12f, 3f); lineTo(15f, 5f); lineTo(19f, 5f); lineTo(21f, 9f)
                    lineTo(19f, 12f); lineTo(21f, 15f); lineTo(19f, 19f); lineTo(15f, 19f)
                    lineTo(12f, 21f); lineTo(9f, 19f); lineTo(5f, 19f); lineTo(3f, 15f)
                    lineTo(5f, 12f); lineTo(3f, 9f); lineTo(5f, 5f); lineTo(9f, 5f); close()
                    moveTo(15f, 12f)
                    arcTo(3f, 3f, 0f, true, true, 9f, 12f)
                    arcTo(3f, 3f, 0f, true, true, 15f, 12f)
                }
                "reload" -> {
                    moveTo(19f, 7f)
                    curveTo(15f, 1f, 4f, 3f, 4f, 12f)
                    curveTo(4f, 21f, 17f, 25f, 21f, 14f)
                    moveTo(19f, 3f); lineTo(19f, 8f); lineTo(14f, 8f)
                }
                "clock" -> {
                    moveTo(21f, 12f)
                    arcTo(9f, 9f, 0f, true, true, 3f, 12f)
                    arcTo(9f, 9f, 0f, true, true, 21f, 12f)
                    moveTo(12f, 7f); lineTo(12f, 12f); lineTo(16f, 14f)
                }
                else -> {
                    moveTo(12f, 4f); lineTo(12f, 14f); moveTo(12f, 19f); lineTo(12.01f, 19f)
                }
            }
        }
    }.build()

@Composable
fun Glyph(
    name: String,
    modifier: Modifier = Modifier.size(21.dp),
    tint: Color = Ink.Dark,
    description: String? = null
) {
    val vector = remember(name) { makeVector(name) }
    Icon(vector, contentDescription = description, modifier = modifier, tint = tint)
}

@Composable
fun CircleAction(
    icon: String,
    description: String,
    modifier: Modifier = Modifier,
    tint: Color = Ink.Dark,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(46.dp)
            .softShadow(23.dp, 0.12f),
        shape = CircleShape,
        color = Ink.Surface
    ) {
        Box(contentAlignment = Alignment.Center) {
            Glyph(icon, tint = tint, description = description)
        }
    }
}

@Composable
fun TinyTag(text: String, color: Color = Ink.Blue) {
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

@Composable
fun PrimaryPillButton(
    text: String,
    icon: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Ink.Blue,
            disabledContainerColor = Ink.Blue.copy(alpha = 0.35f)
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (icon != null) {
            Glyph(icon, modifier = Modifier.size(18.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

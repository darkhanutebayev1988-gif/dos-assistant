package kz.utebayev.offlineassistant.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat

/** Extra brand colors on top of the Material scheme (deep emerald + warm gold; calm, security-minded). */
data class DosColors(
    val dark: Boolean,
    val gold: Color,
    val goldSoft: Color,
    val bgTop: Color,
    val bgBottom: Color,
    val headerStart: Color,
    val headerEnd: Color,
    val userStart: Color,
    val userEnd: Color,
    val onUser: Color,
    val ok: Color,
)

val LocalDos = compositionLocalOf {
    DosColors(false, Color(0xFFC8921A), Color(0xFFFFEFC2), Color(0xFFE6F5F1), Color(0xFFF7FBFA), Color(0xFF0B6B5A), Color(0xFF0F8F78),
        Color(0xFF0E8A72), Color(0xFF0B6B5A), Color.White, Color(0xFF1B9B6A))
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0B7A66), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFE6), onPrimaryContainer = Color(0xFF00382D),
    secondary = Color(0xFF9A6F00), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEFC2), onSecondaryContainer = Color(0xFF3A2A00),
    tertiary = Color(0xFF1F6F8B), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6EFF8), onTertiaryContainer = Color(0xFF00313F),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFFADAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF3FAF8), onBackground = Color(0xFF0F2420),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0F2420),
    surfaceVariant = Color(0xFFE4F2EE), onSurfaceVariant = Color(0xFF3C5A54),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7FCFA),
    surfaceContainer = Color(0xFFEEF7F4), surfaceContainerHigh = Color(0xFFE6F2EF), surfaceContainerHighest = Color(0xFFDDEDE9),
    outline = Color(0xFF6F928B), outlineVariant = Color(0xFFC3DCD6),
    inverseSurface = Color(0xFF16302B), inverseOnSurface = Color(0xFFE4F2EE), inversePrimary = Color(0xFF58DDBA),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF47DDB6), onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF0F5A4A), onPrimaryContainer = Color(0xFFBDF5E5),
    secondary = Color(0xFFEDBE55), onSecondary = Color(0xFF3A2A00),
    secondaryContainer = Color(0xFF4A3A12), onSecondaryContainer = Color(0xFFFFE7A8),
    tertiary = Color(0xFF86D3E8), onTertiary = Color(0xFF00343F),
    tertiaryContainer = Color(0xFF17404A), onTertiaryContainer = Color(0xFFCDEFFA),
    error = Color(0xFFFF8F86), onError = Color(0xFF4D0A06),
    errorContainer = Color(0xFF5E2220), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF061413), onBackground = Color(0xFFDDEFEA),
    surface = Color(0xFF0C1F1E), onSurface = Color(0xFFDDEFEA),
    surfaceVariant = Color(0xFF16322F), onSurfaceVariant = Color(0xFFA9C9C2),
    surfaceContainerLowest = Color(0xFF040E0D), surfaceContainerLow = Color(0xFF0A1B1A),
    surfaceContainer = Color(0xFF0F2423), surfaceContainerHigh = Color(0xFF153130), surfaceContainerHighest = Color(0xFF1B3B39),
    outline = Color(0xFF6E9A92), outlineVariant = Color(0xFF244744),
    inverseSurface = Color(0xFFDDEFEA), inverseOnSurface = Color(0xFF16302B), inversePrimary = Color(0xFF0B7A66),
)

private val DosShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(30.dp),
)

private val Base = Typography()
private val DosType = Typography(
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.copy(lineHeight = 24.sp),
    bodyMedium = Base.bodyMedium.copy(lineHeight = 21.sp),
    bodySmall = Base.bodySmall.copy(lineHeight = 18.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme: ColorScheme = if (dark) DarkScheme else LightScheme
    val dos = if (dark) DosColors(true, Color(0xFFEDBE55), Color(0xFF4A3A12), Color(0xFF0A2423), Color(0xFF061413),
        Color(0xFF0A3A33), Color(0xFF0E5648), Color(0xFF138A70), Color(0xFF0D6A57), Color.White, Color(0xFF47DDB6))
    else DosColors(false, Color(0xFFC8921A), Color(0xFFFFEFC2), Color(0xFFDDF1EB), Color(0xFFF6FBFA),
        Color(0xFF0B5E50), Color(0xFF0F8F78), Color(0xFF0E8A72), Color(0xFF0B6B5A), Color.White, Color(0xFF1B9B6A))
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val w = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        w.statusBarColor = dos.headerStart.toArgb()
        w.navigationBarColor = scheme.surfaceContainer.toArgb()
        val c = WindowCompat.getInsetsController(w, view)
        c.isAppearanceLightStatusBars = false
        c.isAppearanceLightNavigationBars = !dark
    }
    CompositionLocalProvider(LocalDos provides dos) {
        MaterialTheme(colorScheme = scheme, typography = DosType, shapes = DosShapes, content = content)
    }
}


@Composable
fun appBackground(): Brush { val d = LocalDos.current; return Brush.verticalGradient(listOf(d.bgTop, d.bgBottom)) }

/** All cards in the app: rounded, hairline border, no heavy shadow. Same call signature as the Material card. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.material3.Card(
        modifier = modifier, shape = MaterialTheme.shapes.large, colors = colors,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        content = content,
    )
}

/** Settings group: rounded card with an icon badge in the corner and a gold hairline accent. */
@Composable
fun SectionCard(icon: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val dos = LocalDos.current
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        Box {
            Box(
                Modifier.align(Alignment.TopEnd).padding(12.dp).size(38.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(dos.userStart, dos.userEnd))),
                contentAlignment = Alignment.Center,
            ) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) { icon() } }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}

/** Microphone glyph drawn by hand (the core icon set has none). */
@Composable
fun MicGlyph(color: Color, size: Dp = 24.dp, stop: Boolean = false) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        if (stop) {
            drawRoundRect(color, Offset(w * 0.28f, h * 0.28f), Size(w * 0.44f, h * 0.44f), CornerRadius(w * 0.08f))
            return@Canvas
        }
        val sw = w * 0.09f
        drawRoundRect(color, Offset(w * 0.36f, h * 0.10f), Size(w * 0.28f, h * 0.48f), CornerRadius(w * 0.14f))
        drawArc(color, 0f, 180f, false, Offset(w * 0.24f, h * 0.30f), Size(w * 0.52f, h * 0.44f), style = Stroke(sw, cap = StrokeCap.Round))
        drawLine(color, Offset(w * 0.5f, h * 0.74f), Offset(w * 0.5f, h * 0.90f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.36f, h * 0.90f), Offset(w * 0.64f, h * 0.90f), sw, StrokeCap.Round)
    }
}

/** The big central microphone: emerald at rest, gold with two pulsing rings while listening. */
@Composable
fun BigMic(listening: Boolean, onClick: () -> Unit) {
    val dos = LocalDos.current
    val t = rememberInfiniteTransition(label = "mic")
    val p1 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "p1")
    val p2 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, delayMillis = 0, easing = LinearEasing), RepeatMode.Restart), label = "p2")
    val breathe by t.animateFloat(0.97f, 1.04f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "b")
    val gold = dos.gold
    val core = if (listening) Brush.linearGradient(listOf(Color(0xFFF2C45A), Color(0xFFD9962A))) else Brush.linearGradient(listOf(dos.userStart, dos.userEnd))
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        if (listening) {
            Box(Modifier.size(104.dp).scale(0.62f + 0.38f * p1).alpha(0.55f * (1f - p1)).background(gold, CircleShape))
            val q = (p2 + 0.5f) % 1f
            Box(Modifier.size(104.dp).scale(0.62f + 0.38f * q).alpha(0.40f * (1f - q)).background(gold, CircleShape))
        } else {
            Box(Modifier.size(100.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), CircleShape))
            Box(Modifier.size(86.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape))
        }
        Box(
            Modifier.size(78.dp).scale(if (listening) breathe else 1f).clip(CircleShape).background(core)
                .border2(if (listening) Color(0x66FFFFFF) else Color(0x33FFFFFF)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { MicGlyph(if (listening) Color(0xFF3A2A00) else Color.White, 34.dp, stop = listening) }
    }
}

private fun Modifier.border2(c: Color): Modifier = this.then(Modifier.drawBehind {
    drawCircle(c, radius = size.minDimension / 2f - 1.5f, style = Stroke(3f))
})

/** App logo: emerald disc, gold ring, white shield. */
@Composable
fun DosLogo(size: Dp = 44.dp) {
    val dos = LocalDos.current
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        drawCircle(Brush.linearGradient(listOf(Color(0xFF19B596), Color(0xFF075A4B))), radius = w / 2f)
        drawCircle(dos.gold, radius = w / 2f - w * 0.035f, style = Stroke(w * 0.05f))
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, w * 0.22f); lineTo(w * 0.74f, w * 0.31f); lineTo(w * 0.74f, w * 0.5f)
            cubicTo(w * 0.74f, w * 0.66f, w * 0.64f, w * 0.76f, w * 0.5f, w * 0.81f)
            cubicTo(w * 0.36f, w * 0.76f, w * 0.26f, w * 0.66f, w * 0.26f, w * 0.5f); lineTo(w * 0.26f, w * 0.31f); close()
        }
        drawPath(p, Color.White)
        drawRoundRect(Color(0xFF0B6B5A), Offset(w * 0.455f, w * 0.34f), Size(w * 0.09f, w * 0.20f), CornerRadius(w * 0.045f))
        drawArc(Color(0xFF0B6B5A), 0f, 180f, false, Offset(w * 0.40f, w * 0.40f), Size(w * 0.20f, w * 0.17f), style = Stroke(w * 0.03f, cap = StrokeCap.Round))
        drawLine(Color(0xFF0B6B5A), Offset(w * 0.5f, w * 0.575f), Offset(w * 0.5f, w * 0.64f), w * 0.03f, StrokeCap.Round)
    }
}

/** Gradient header shared by all tabs: logo, assistant name, small offline/engine badge. */
@Composable
fun DosHeader(title: String, subtitle: String, badge: String) {
    val dos = LocalDos.current
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(dos.headerStart, dos.headerEnd)), RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DosLogo(46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xCCFFFFFF), maxLines = 1)
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dos.gold, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(badge, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
        }
    }
}

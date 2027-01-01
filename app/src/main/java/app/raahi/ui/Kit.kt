package app.raahi.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.raahi.R
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import app.raahi.core.Card
import app.raahi.core.Fix

/** Factory: an instrument cluster's near black, warm white and needle amber. */
object C {
    val Bg = Color(0xFF08090A)
    val Card = Color(0xFF101113)
    val Card2 = Color(0xFF1A1B1D)
    val Line = Color(0xFF26272A)
    val Teal = Color(0xFFFF9D1F)        // the accent; the name is historical
    val TealDeep = Color(0xFFA85F06)
    val Amber = Color(0xFFFFD166)
    val Red = Color(0xFFFF4D5E)
    val Text = Color(0xFFF2EFE6)
    val Dim = Color(0xFFA5A297)
    val Faint = Color(0xFF807D74)
}

val Cond = FontFamily(Font(R.font.barlowc_medium, FontWeight.Medium), Font(R.font.barlowc_semibold, FontWeight.SemiBold), Font(R.font.barlowc_bold, FontWeight.Bold))
val Speed = FontFamily(Font(R.font.barlowc_extrabolditalic, FontWeight.ExtraBold))

/** What a screen reader says for a control that shows only a symbol or a picture. Goes after the click in the chain, so the click is kept and the symbol's own name is dropped. */
fun Modifier.says(what: String): Modifier = clearAndSetSemantics { contentDescription = what; role = Role.Button }
/** For a mark that only decorates: a screen reader passes over it. */
fun Modifier.unsaid(): Modifier = clearAndSetSemantics { }

@Composable fun T(s: String, size: Int = 15, color: Color = C.Text, w: FontWeight = FontWeight.Normal, m: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null, lh: TextUnit = TextUnit.Unspecified) =
    Text(s, m, color, size.sp, fontWeight = w, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align, lineHeight = lh)

/** Condensed heading / number face. */
@Composable fun H(s: String, size: Int = 22, color: Color = C.Text, w: FontWeight = FontWeight.Bold, m: Modifier = Modifier, lines: Int = 1, spacing: Float = 0.01f) =
    Text(s, m, color, size.sp, fontFamily = Cond, fontWeight = w, maxLines = lines, overflow = TextOverflow.Ellipsis, letterSpacing = spacing.em, lineHeight = (size * 1.05f).sp)

@Composable fun Label(s: String, color: Color = C.Dim, m: Modifier = Modifier) =
    Text(s.uppercase(), m, color, 12.sp, fontFamily = Cond, fontWeight = FontWeight.SemiBold, letterSpacing = 0.14.em, maxLines = 1)

@Composable fun Big(s: String, size: Int, color: Color = C.Text, m: Modifier = Modifier) =
    Text(s, m, color, size.sp, fontFamily = Cond, fontWeight = FontWeight.Bold, maxLines = 1, letterSpacing = (-0.01f).em, lineHeight = size.sp)

@Composable fun Panel(m: Modifier = Modifier, color: Color = C.Card, radius: Dp = 16.dp, pad: Dp = 20.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed && onClick != null) 0.975f else 1f, label = "p")
    Column(m.scale(sc).clip(RoundedCornerShape(radius)).background(color)
        .then(if (onClick != null) Modifier.clickable(src, null, role = Role.Button, onClick = onClick) else Modifier).padding(pad), content = content)
}

@Composable fun Pill(text: String, color: Color = C.Teal, filled: Boolean = false, m: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(50)
    Box(m.clip(shape).then(if (filled) Modifier.background(color) else Modifier.background(color.copy(alpha = 0.12f)))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, color = if (filled) C.Bg else color, fontSize = 14.sp, fontFamily = Cond, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em, maxLines = 1)
    }
}

/** [says] is for a button whose face is a symbol: what a screen reader reads in its place. */
@Composable fun Btn(text: String, m: Modifier = Modifier, color: Color = C.Teal, ghost: Boolean = false, says: String? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.96f else 1f, label = "b")
    val shape = RoundedCornerShape(14.dp)
    Box(m.scale(sc).clip(shape).then(if (ghost) Modifier.border(1.5.dp, color.copy(alpha = 0.5f), shape) else Modifier.background(color))
        .clickable(src, null, role = Role.Button, onClick = onClick).then(if (says != null) Modifier.says(says) else Modifier).padding(horizontal = 22.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
        Text(text.uppercase(), color = if (ghost) color else C.Bg, fontSize = 17.sp, fontFamily = Cond, fontWeight = FontWeight.Bold, letterSpacing = 0.08.em, maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(unbounded = true))   // a narrow button eats into its own padding, never into the word
    }
}

@Composable fun Stat(label: String, value: String, unit: String = "", m: Modifier = Modifier, size: Int = 30, color: Color = C.Text) {
    Column(m) {
        Label(label)
        Row(verticalAlignment = Alignment.Bottom) {
            H(value, size, color)
            if (unit.isNotEmpty()) H(" $unit", (size * 0.5f).toInt(), C.Dim, FontWeight.SemiBold, Modifier.padding(bottom = (size * 0.12f).dp))
        }
    }
}

@Composable fun Field(value: String, onChange: (String) -> Unit, hint: String, m: Modifier = Modifier, onDone: (() -> Unit)? = null, size: Int = 17, number: Boolean = false) {
    Box(m.clip(RoundedCornerShape(12.dp)).background(C.Card2).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (value.isEmpty()) T(hint, size, C.Faint, lines = 1)
        BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(color = C.Text, fontSize = size.sp), cursorBrush = SolidColor(C.Teal),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done, keyboardType = if (number) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Text),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }))
    }
}

/** The speedometer: a tick every 5 km/h over three quarters of a circle, lit up to the speed. */
@Composable fun Dial(speed: Float, m: Modifier = Modifier, color: Color = C.Teal, content: @Composable () -> Unit) {
    Box(m, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = minOf(size.width / 2, size.height / 1.72f) - 4.dp.toPx(); val c = Offset(size.width / 2, r + 4.dp.toPx())
            for (k in 0..24) {
                val a = Math.toRadians(150.0 + k * 10); val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                val long = k % 4 == 0; val len = (if (long) 18 else 10).dp.toPx()
                drawLine(if (k * 5 <= speed && speed > 0) color else C.Line, Offset(c.x + dir.x * r, c.y + dir.y * r), Offset(c.x + dir.x * (r - len), c.y + dir.y * (r - len)), (if (long) 5 else 3).dp.toPx(), StrokeCap.Round)
            }
        }
        content()
    }
}

/** One fact per line: its name on the left, the number on the right. */
@Composable fun Line(label: String, value: String, size: Int = 30) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(label, C.Dim, Modifier.weight(1f)); H(value, size)
        }
    }
}

/** The ride drawn as a glowing line. No map tiles: the shape of the road is the picture. */
@Composable fun Trace(pts: List<Fix>, m: Modifier = Modifier, stroke: Dp = 3.dp, color: Color = C.Teal, dot: Boolean = true) {
    Canvas(m) {
        val xy = Card.project(pts, size.width, size.height, stroke.toPx() * 3)
        if (xy.size < 4) return@Canvas
        val p = Path().apply { moveTo(xy[0], xy[1]); var i = 2; while (i < xy.size) { lineTo(xy[i], xy[i + 1]); i += 2 } }
        drawPath(p, color.copy(alpha = 0.18f), style = Stroke(stroke.toPx() * 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, Brush.linearGradient(listOf(Color.White, color)), style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (dot) {
            drawCircle(Color.White, stroke.toPx() * 1.3f, Offset(xy[0], xy[1]))
            drawCircle(color, stroke.toPx() * 1.9f, Offset(xy[xy.size - 2], xy[xy.size - 1]))
        }
    }
}

@Composable fun Row2(m: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(m.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)
val Pad = PaddingValues(horizontal = 20.dp)

/** Small bar chart: one bar per day. */
@Composable fun Bars(data: List<Pair<String, Double>>, m: Modifier = Modifier) {
    val max = (data.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
    Row(m, Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        data.forEachIndexed { i, (d, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height((6 + 54 * (v / max)).dp).clip(RoundedCornerShape(7.dp)).background(if (v > 0) (if (i == data.size - 1) C.Teal else C.Teal.copy(alpha = 0.45f)) else C.Card2))
                Label(d, C.Faint, Modifier.padding(top = 6.dp))
            }
        }
    }
}

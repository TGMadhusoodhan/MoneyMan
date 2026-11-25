package moneyman.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Sea = Color(0xff00685e)
private val Mint = Color(0xff8ce8cd)
private val Ink = Color(0xff152f36)

internal val LedgerLight = lightColorScheme(
    primary = Sea, secondary = Color(0xff376576), background = Color(0xfff2f6f5),
    surface = Color.White, onBackground = Ink, onSurface = Ink,
    secondaryContainer = Color(0xffcceee4), onSecondaryContainer = Ink,
    outlineVariant = Color(0xffccdad6),
)
internal val LedgerDark = darkColorScheme(
    primary = Mint, secondary = Color(0xff9ccddd), background = Color(0xff101d20),
    surface = Color(0xff19292c), onSurface = Color(0xffe3efed),
    secondaryContainer = Color(0xff234943), onSecondaryContainer = Mint,
    outlineVariant = Color(0xff394c4e),
)

internal val LedgerType = Typography().let {
    it.copy(
        headlineLarge = it.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

internal enum class LedgerIcon(val outline: String) {
    Home("M3 10 L12 3 L21 10 V21 H15 V14 H9 V21 H3 Z"),
    Activity("M3 7 H20 L16 3 M21 17 H4 L8 21"),
    Spaces("M3 8 V5 H10 L12 8 H21 V20 H3 Z"),
    Budgets("M3 6 H21 V20 H3 Z M3 10 H21 M15 15 H18"),
    Insights("M4 20 V13 M11 20 V8 M18 20 V3"),
    Menu("M3 6 H21 M3 12 H21 M3 18 H21"),
    More("M4 12 H7 M10.5 12 H13.5 M17 12 H20"),
}

@Composable
internal fun LedgerGlyph(glyph: LedgerIcon, label: String? = null) {
    val vector = remember(glyph) {
        ImageVector.Builder(glyph.name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(PathParser().parsePathString(glyph.outline).toNodes(),
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
                strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round)
        }.build()
    }
    Icon(vector, label)
}

@Composable
internal fun MonthCard(month: String, expenses: String, income: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Ink, Color(0xff11564f)))).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(month, color = Mint, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        Text("Monthly spending", color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Text(expenses, color = Color.White, style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(9.dp))
        HorizontalDivider(color = Color.White.copy(alpha = .24f))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Income", color = Mint)
            Text(income, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun LedgerRow(title: String, detail: String, amount: String, edit: () -> Unit, remove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit transaction", onClick = edit).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(amount, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(max = 152.dp))
            Box {
                IconButton(onClick = { expanded = true }) { LedgerGlyph(LedgerIcon.More, "Actions for $title") }
                DropdownMenu(expanded, { expanded = false }) {
                    DropdownMenuItem({ Text("Edit") }, { expanded = false; edit() })
                    DropdownMenuItem({ Text("Delete") }, { expanded = false; remove() })
                }
            }
        }
    }
}

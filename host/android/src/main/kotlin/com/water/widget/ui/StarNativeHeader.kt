package com.water.widget.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun StarNativeHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: @Composable () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StarBackButton(onBack)
            Spacer(Modifier.weight(1f))
            action()
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = colors.onSurface)
            Canvas(Modifier.padding(start = 8.dp).size(46.dp, 34.dp)) {
                val tint = colors.primary
                val radius = 6.dp.toPx()
                drawCircle(tint.copy(alpha = .48f), radius, style = Stroke(1.dp.toPx()))
                rotate(-24f) {
                    drawOval(tint.copy(alpha = .36f),
                        topLeft = Offset(center.x - 18.dp.toPx(), center.y - 4.dp.toPx()),
                        size = Size(36.dp.toPx(), 8.dp.toPx()),
                        style = Stroke(1.dp.toPx()))
                }
                drawCircle(tint.copy(alpha = .7f), 1.6.dp.toPx(), Offset(size.width * .84f, size.height * .31f))
            }
        }
        if (!detail.isNullOrBlank()) Text(detail, color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider(Modifier.padding(top = 5.dp), color = colors.outlineVariant)
    }
}

@Composable
internal fun StarBackButton(onBack: () -> Unit) {
    FilledTonalIconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", modifier = Modifier.size(20.dp))
    }
}

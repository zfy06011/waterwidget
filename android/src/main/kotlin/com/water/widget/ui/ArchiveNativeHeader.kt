package com.water.widget.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.water.widget.BuildConfig

@Composable
internal fun ArchiveNativeHeader(
    title: String,
    onBack: () -> Unit,
    code: String = "CAMPUS SERVICES",
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: @Composable () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!BuildConfig.ARCHIVE_UI) {
                    Text(code, color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp, letterSpacing = 1.sp)
                }
            }
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Box(Modifier.align(Alignment.CenterEnd)) { action() }
        }
        HorizontalDivider(color = colors.outlineVariant, thickness = .6.dp)
        if (!detail.isNullOrBlank()) Text(detail, Modifier.padding(top = 8.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

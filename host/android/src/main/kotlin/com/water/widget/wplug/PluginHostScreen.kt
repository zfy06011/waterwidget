package com.water.widget.wplug

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.water.widget.ThemeSettings
import com.water.widget.ui.StarNativeHeader
import com.water.widget.ui.WaterTheme

/** Only host-owned screens. Signed plugin content keeps its own renderer. */
internal fun ComponentActivity.showPluginHostScreen(
    title: String,
    emptyMessage: String,
    choices: List<String> = emptyList(),
    select: (Int) -> Unit = {}
) {
    setContent {
        WaterTheme(mode = ThemeSettings.mode(this)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                LazyColumn(
                    modifier = Modifier.systemBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { StarNativeHeader(title, onBack = ::finish) }
                    if (choices.isEmpty()) {
                        item {
                            Surface(shape = MaterialTheme.shapes.large) {
                                Text(emptyMessage, Modifier.fillMaxWidth().padding(18.dp))
                            }
                        }
                    }
                    items(choices.size) { index ->
                        Card(onClick = { select(index) }, modifier = Modifier.fillMaxWidth()) {
                            Text(choices[index], Modifier.padding(18.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

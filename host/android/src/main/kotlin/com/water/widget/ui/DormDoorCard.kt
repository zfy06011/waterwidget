package com.water.widget.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.water.widget.ble.DoorBindingStore
import com.water.widget.ble.DoorUnlockCoordinator
import com.water.widget.ble.DormDoorAction
import com.water.widget.ble.DormDoorText
import com.water.widget.ble.DormDoorUiState
import com.water.widget.ble.UnlockSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * 首页「宿舍门锁」动作卡片。
 */
@Composable
fun DormDoorCard(
    state: DormDoorUiState,
    onUnlock: () -> Unit,
    onRequestPermission: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    showPermissionBeforeBinding: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val needsPermission = state.needsPermission || (showPermissionBeforeBinding && !state.permissionGranted)
    val processing = state.action == DormDoorAction.PROCESSING
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    val iconBackground = if (processing) colors.primary else colors.secondaryContainer
    val iconColor = if (motionEnabled) {
        animateColorAsState(iconBackground, label = "doorActionIcon").value
    } else {
        iconBackground
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = WaterShapeTokens.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(iconColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (processing && motionEnabled) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (processing) colors.onPrimary else colors.onSecondaryContainer
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        text = "宿舍门锁",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    )
                    Text(
                        text = state.label.ifBlank { "未绑定" },
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onUnlock,
                    enabled = state.canUnlock,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Text(state.action.label)
                }
            }

            Text(
                text = if (showPermissionBeforeBinding && !state.hasBinding) {
                    "请先登录校园账号并绑定门锁"
                } else {
                    DormDoorText.subtitle(state, compact = showPermissionBeforeBinding)
                },
                fontSize = 13.sp,
                color = colors.onSurfaceVariant
            )
            LastDoorOperationTime(state.lastOperationAtMillis)

            // 电量：只有开过门拿到过状态帧才有值。
            // 低电量用警示色 —— 门锁没电就彻底开不了门，值得显眼一点。
            if (state.batteryText.isNotBlank()) {
                Text(
                    text = state.batteryText,
                    fontSize = 12.sp,
                    color = if (state.batteryLow) colors.error else colors.onSurfaceVariant
                )
            }

            if (needsPermission || state.needsBluetooth) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (needsPermission) {
                        TextButton(onClick = onRequestPermission) {
                            Text("允许蓝牙权限", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (state.needsBluetooth) {
                        TextButton(onClick = onEnableBluetooth) {
                            Icon(
                                Icons.Default.Bluetooth,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("  打开蓝牙", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (showPermissionBeforeBinding || (!needsPermission && !state.needsBluetooth) || !state.hasBinding) {
                TextButton(onClick = onManage) {
                    Text(
                        if (state.hasBinding) "重新登录 / 换锁" else "登录并绑定门锁",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun observeDoorUnlockSnapshot(): UnlockSnapshot? {
    val context = LocalContext.current.applicationContext
    val bindings = remember(context) { DoorBindingStore(context) }
    val coordinator = remember(context) { DoorUnlockCoordinator.get(context) }
    val initialSnapshot = remember(bindings, coordinator) {
        bindings.selectedLockKey()?.let(coordinator::observe)
    }
    val updates = remember(context, bindings, coordinator) {
        doorUnlockSnapshots(context, bindings, coordinator)
    }
    return updates.collectAsStateWithLifecycle(initialSnapshot).value
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun doorUnlockSnapshots(
    context: Context,
    bindings: DoorBindingStore,
    coordinator: DoorUnlockCoordinator
) = callbackFlow {
    val preferences = context.getSharedPreferences(DoorBindingStore.PREFS, Context.MODE_PRIVATE)
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
    preferences.registerOnSharedPreferenceChangeListener(listener)
    trySend(Unit)
    awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
}.conflate()
    .map { bindings.selectedLockKey() }
    .distinctUntilChanged()
    .flatMapLatest { lockKey ->
        if (lockKey == null) flowOf(null)
        // Use change notifications only to re-read the coordinator's current snapshot.
        else coordinator.observeChanges(lockKey).map { coordinator.observe(lockKey) }
    }
    .flowOn(Dispatchers.IO)

private fun DoorBindingStore.selectedLockKey(): String? {
    val current = currentIdentity()
    val all = readAll()
    return (all.firstOrNull { it.identity.equals(current, ignoreCase = true) } ?: all.firstOrNull())?.identity
}

@Composable
private fun LastDoorOperationTime(operationAtMillis: Long?) {
    val relativeTime = if (operationAtMillis == null) "暂无记录" else key(operationAtMillis) {
        val updates = remember(operationAtMillis) { operationTimeLabels(operationAtMillis) }
        val label by updates.collectAsStateWithLifecycle(
            DormDoorText.relativeTime(operationAtMillis, System.currentTimeMillis())
        )
        label
    }
    Text(
        text = "上次操作时间 · $relativeTime",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// Refresh only the relative time label when it reaches the next minute.
private fun operationTimeLabels(operationAtMillis: Long) = flow {
    while (true) {
        val now = System.currentTimeMillis()
        emit(DormDoorText.relativeTime(operationAtMillis, now))
        val elapsed = (now - operationAtMillis).coerceAtLeast(0L)
        delay(60_000L - elapsed % 60_000L)
    }
}

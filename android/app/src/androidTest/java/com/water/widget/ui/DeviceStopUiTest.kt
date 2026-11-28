package com.water.widget.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import com.water.widget.AppThemeMode
import com.water.widget.WaterControlSession
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

class DeviceStopUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun deviceManagementKeepsDeviceActionsAndStopWithoutAnotherStartButton() {
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasAppToken = true, hasDevices = true,
            devices = listOf(
                DeviceUiState("device-1", "饮水机一", isControlCenterDevice = true),
                DeviceUiState("device-2", "饮水机二")
            )
        )
        var stopped: String? = null
        compose.setContent {
            WaterTheme {
                TestDeviceCard(
                    state, session = WaterControlSession(1, "account", "device-1", starting = false),
                    onStop = { stopped = it }, managementOnly = true
                )
            }
        }
        compose.onNodeWithText("默认设备").assertExists()
        compose.onNodeWithContentDescription("添加设备").assertExists()
        compose.onNodeWithText("开始取水").assertDoesNotExist()
        compose.onNodeWithText("停止取水").performClick()
        compose.runOnIdle { assertEquals("device-1", stopped) }
    }

    @Test fun dashboardKeepsStopVisibleOnShortScreenAndAcrossTabs() {
        var stopped: String? = null
        val state = DashboardUiState(
            summary = DashboardUiStateFactory.from(null, 0).copy(
                hasAccount = true,
                hasAppToken = true,
                hasDevices = true,
                devices = (1..8).map { DeviceUiState("device-$it", "饮水机 $it") }
            ),
            waterControl = WaterControlSession(1, "test", "device-8", starting = false)
        )
        compose.setContent {
            WaterTheme {
                DashboardScreen(
                    state = state,
                    onLogin = {},
                    onAccounts = {},
                    themeMode = AppThemeMode.LIGHT,
                    onThemeModeChange = {},
                    onRunTasks = {},
                    onScores = {},
                    onWallet = {},
                    onSelectAccount = {},
                    onFetchDevices = {},
                    onRefreshHome = {},
                    onAddDevice = {},
                    onEditDevice = { _, _, _ -> },
                    onRemoveDevice = {},
                    onSelectDevice = {},
                    onStartDevice = {},
                    modifier = Modifier.height(360.dp),
                    onStopDevice = { stopped = it }
                )
            }
        }
        compose.onNodeWithText("停止取水").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("插件").performClick()
        compose.onNodeWithText("插件功能尚未开放").assertIsDisplayed()
        compose.onNodeWithText("停止取水").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("device-8", stopped) }
    }

    @Test fun runningDeviceRemovalIsDisabledButBecomesAvailableAfterStopping() {
        var session by mutableStateOf<com.water.widget.WaterControlSession?>(
            com.water.widget.WaterControlSession(1, "test", "test-device"))
        var removed: String? = null
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasAppToken = true, hasDevices = true,
            devices = listOf(DeviceUiState("test-device", "测试饮水机")))
        compose.setContent {
            WaterTheme { TestDeviceCard(state, session = session, onRemove = { removed = it }) }
        }
        compose.onNodeWithContentDescription("管理设备").performClick()
        compose.onNodeWithText("移除").assertIsNotEnabled()
        compose.onNodeWithText("请先停止接水，再移除设备").assertExists()
        compose.runOnIdle { session = null }
        compose.onNodeWithText("移除").assertIsEnabled().performClick()
        compose.onNodeWithText("移除").performClick()
        compose.runOnIdle { assertEquals("test-device", removed) }
    }

    @Test fun stopIsDirectAndUsesOneButton() {
        var stopped: String? = null
        var stopping by mutableStateOf<String?>(null)
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasAppToken = true, hasDevices = true,
            devices = listOf(DeviceUiState("test-device", "测试饮水机")))
        compose.setContent {
            WaterTheme {
                TestDeviceCard(state, stopping = stopping, onStop = {
                    stopped = it
                    stopping = it
                }, session = com.water.widget.WaterControlSession(1, "test", "test-device", false))
            }
        }
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = compose.onRoot().captureToImage().asAndroidBitmap()
        File(instrumentation.targetContext.getExternalFilesDir(null), "device-stop-card.png").outputStream().use {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
        compose.onNodeWithText("开始取水").assertDoesNotExist()
        val boundsBeforeStop = compose.onNodeWithText("停止取水").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("停止取水").performClick()
        compose.onNodeWithText("确认停止").assertDoesNotExist()
        compose.runOnIdle { assertEquals("test-device", stopped) }
        compose.onNodeWithText("停止取水").assertIsNotEnabled()
        compose.onNodeWithText("停止中…").assertDoesNotExist()
        assertEquals(boundsBeforeStop, compose.onNodeWithText("停止取水").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("开始取水").assertDoesNotExist()
    }

    @Test fun stopRequiresDeviceLogin() {
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasDevices = true,
            devices = listOf(DeviceUiState("test-device", "测试饮水机")))
        compose.setContent {
            WaterTheme { TestDeviceCard(state) }
        }
        compose.onNodeWithText("开始取水").assertIsNotEnabled()
    }

    @Test fun buttonFollowsSessionAndFailureStaysInline() {
        var session by mutableStateOf<com.water.widget.WaterControlSession?>(null)
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasAppToken = true, hasDevices = true,
            devices = listOf(DeviceUiState("test-device", "测试饮水机")))
        compose.setContent {
            WaterTheme {
                TestDeviceCard(state, onStart = {
                    session = com.water.widget.WaterControlSession(1, "test", it)
                }, session = session, stopMessage = "网络连接失败，请重试")
            }
        }
        compose.onNodeWithText("开始取水").performClick()
        compose.onNodeWithText("开始取水").assertIsNotEnabled()
        compose.onNodeWithText("启动中…").assertDoesNotExist()
        compose.runOnIdle { session = session!!.copy(starting = false) }
        compose.onNodeWithText("停止取水").assertExists()
        compose.onNodeWithText("开始取水").assertDoesNotExist()
        compose.onNodeWithText("网络连接失败，请重试").assertExists()
        compose.onNodeWithText("知道了").assertDoesNotExist()
        compose.runOnIdle { session = null }
        compose.onNodeWithText("开始取水").assertExists()
        compose.onNodeWithText("停止取水").assertDoesNotExist()
    }

    @Test fun stoppingOneDeviceDoesNotDisableOtherButtons() {
        var stopping by mutableStateOf<String?>(null)
        val state = DashboardUiStateFactory.from(null, 0).copy(
            hasAccount = true, hasAppToken = true, hasDevices = true,
            devices = listOf(DeviceUiState("first", "正在使用"), DeviceUiState("second", "其他设备")))
        compose.setContent {
            WaterTheme {
                TestDeviceCard(state, stopping = stopping, onStop = { stopping = it },
                    session = com.water.widget.WaterControlSession(1, "test", "first", false))
            }
        }
        compose.onNodeWithText("开始取水").assertIsEnabled()
        val boundsBeforeStop = compose.onNodeWithText("停止取水").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("停止取水").performClick()
        compose.onNodeWithText("停止取水").assertIsNotEnabled()
        compose.onNodeWithText("停止中…").assertDoesNotExist()
        assertEquals(boundsBeforeStop, compose.onNodeWithText("停止取水").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("开始取水").assertIsEnabled()
    }
}

@Composable
private fun TestDeviceCard(
    state: DashboardSummaryUiState,
    session: com.water.widget.WaterControlSession? = null,
    stopping: String? = null,
    stopMessage: String? = null,
    onStart: (String) -> Unit = {},
    onStop: (String) -> Unit = {},
    onRemove: (String) -> Unit = {},
    managementOnly: Boolean = false
) {
    Column {
        val running = session?.takeUnless { it.starting }
        DeviceCard(
            state = state,
            syncing = false,
            onFetchDevices = {},
            onAddDevice = {},
            onEditDevice = { _, _, _ -> },
            onRemoveDevice = onRemove,
            onSelectDevice = {},
            onStartDevice = onStart,
            onOpenDeviceDetail = {},
            onTogglePin = {},
            stoppingDeviceId = stopping,
            waterControl = session,
            stopMessage = stopMessage.takeIf { running == null },
            managementOnly = managementOnly
        )
        if (running != null) {
            RunningWaterAction(
                stopping = stopping == running.deviceId,
                stopMessage = stopMessage,
                onStop = { onStop(running.deviceId) }
            )
        }
    }
}

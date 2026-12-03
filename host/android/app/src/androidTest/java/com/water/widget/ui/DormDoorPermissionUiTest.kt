package com.water.widget.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.water.widget.ble.DormDoorUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DormDoorPermissionUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun unboundDoorPageOffersPermissionAndBindingIndependently() {
        val state = mutableStateOf(DormDoorUiState())
        var permissionClicks = 0
        var bindingClicks = 0
        var unlockClicks = 0
        compose.setContent {
            WaterTheme {
                DormDoorCard(
                    state = state.value,
                    onUnlock = { unlockClicks++ },
                    onRequestPermission = { permissionClicks++ },
                    onEnableBluetooth = {},
                    onManage = { bindingClicks++ },
                    showPermissionBeforeBinding = true
                )
            }
        }

        compose.onNodeWithText("允许蓝牙权限").assertIsDisplayed().performClick()
        compose.onNodeWithText("登录并绑定门锁").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, permissionClicks)
            assertEquals(1, bindingClicks)
            assertEquals(0, unlockClicks)
            state.value = state.value.copy(permissionGranted = true)
        }
        compose.onNodeWithText("允许蓝牙权限").assertDoesNotExist()
        compose.onNodeWithText("登录并绑定门锁").assertIsDisplayed()
    }
}

package com.water.widget.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.water.widget.ConfigActivity
import com.water.widget.TaskRiskConsent
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class StarTaskRiskUiTest {
    @get:Rule val compose = createAndroidComposeRule<ConfigActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val consent get() = context.getSharedPreferences("task_risk_consent", Context.MODE_PRIVATE)
    private var previouslyConfirmed = false

    @Before fun setup() {
        previouslyConfirmed = TaskRiskConsent.isConfirmed(context)
        consent.edit().putBoolean("confirmed", false).commit()
    }

    @After fun restore() {
        consent.edit().putBoolean("confirmed", previouslyConfirmed).commit()
    }

    @Test fun firstStarTaskRequestShowsRiskDialogAndCancelDoesNotGrantConsent() {
        repeat(2) {
            compose.activityRule.scenario.onActivity { activity -> activity.starAction("tasks", null) }
            compose.onNodeWithText("积分任务风险提示").assertIsDisplayed()
            compose.onNodeWithText("已阅读，确认运行").assertIsDisplayed()
            compose.onNodeWithText("暂不运行").performClick()
            compose.onNodeWithText("积分任务风险提示").assertDoesNotExist()
            assertFalse(TaskRiskConsent.isConfirmed(context))
        }
    }
}

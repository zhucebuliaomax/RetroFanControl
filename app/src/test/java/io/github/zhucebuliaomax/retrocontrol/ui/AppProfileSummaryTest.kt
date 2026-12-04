package io.github.zhucebuliaomax.retrocontrol.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppProfileSummaryTest {
    @Test
    fun formatsFollowValueWhenNoOverrideIsSet() {
        assertEquals(
            "跟随配置：标准",
            appControlSummary(
                overrideValue = null,
                inheritedValue = "标准",
                formatFollow = { "跟随配置：$it" },
            ),
        )
        assertEquals(
            "跟随默认配置：游戏",
            appControlSummary(
                overrideValue = null,
                inheritedValue = "游戏",
                formatFollow = { "跟随默认配置：$it" },
            ),
        )
    }

    @Test
    fun returnsOverrideNameDirectlyWithoutFollowPrefix() {
        assertEquals(
            "静音",
            appControlSummary(
                overrideValue = "静音",
                inheritedValue = "标准",
                formatFollow = { "跟随配置：$it" },
            ),
        )
    }
}

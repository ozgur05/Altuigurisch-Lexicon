package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import com.example.data.model.ThemePreference
import com.example.data.model.UiLanguage
import com.example.ui.components.ScholarlyCharacterBar
import com.example.ui.components.isolateLtr
import com.example.ui.i18n.stringsFor
import com.example.ui.theme.OldUyghurDictionaryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `persian default RTL turkish LTR dark theme text scale and scholarly bar`() {
        val inserted = mutableListOf<String>()
        val fa = stringsFor(UiLanguage.PERSIAN)
        val tr = stringsFor(UiLanguage.TURKISH)

        assertTrue("Persian UI must be RTL", UiLanguage.PERSIAN.isRtl)
        assertFalse("Turkish UI must be LTR", UiLanguage.TURKISH.isRtl)
        assertEquals("جستجو", fa.navSearch)
        assertEquals("Ara", tr.navSearch)
        assertEquals("\u2066a- → ²ar-\u2069", isolateLtr("a- → ²ar-"))

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                OldUyghurDictionaryTheme(
                    themePreference = ThemePreference.DARK,
                    uiLanguage = UiLanguage.PERSIAN,
                    textScale = 1.15f
                ) {
                    Column {
                        Text(fa.appTitle, modifier = Modifier.testTag("title_fa"))
                        ScholarlyCharacterBar(onInsertChar = { inserted.add(it) })
                    }
                }
            }
        }

        composeRule.onNodeWithTag("title_fa").assertIsDisplayed().assertTextContains("اویغوری", substring = true)
        composeRule.onNodeWithTag("char_key_ä").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("char_key_ŋ").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("char_key_¹").performScrollTo().assertIsDisplayed().performClick()

        assertEquals(listOf("ä", "ŋ", "¹"), inserted)
    }
}

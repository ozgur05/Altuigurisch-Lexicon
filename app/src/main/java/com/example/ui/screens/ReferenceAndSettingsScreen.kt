package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.SearchMode
import com.example.data.model.ThemePreference
import com.example.data.model.UiLanguage
import com.example.data.prefs.UserSettings
import com.example.ui.components.LtrBlock
import com.example.ui.components.ScholarlyText
import com.example.ui.components.isolateLtr
import com.example.ui.i18n.AppStrings
import com.example.ui.viewmodel.ReferenceUiState
import kotlin.math.roundToInt

@Composable
fun ReferenceAndSettingsScreen(
    referenceState: ReferenceUiState,
    settings: UserSettings,
    strings: AppStrings,
    onSetLanguage: (UiLanguage) -> Unit,
    onSetTurkishFirst: (Boolean) -> Unit,
    onSetDefaultMode: (SearchMode) -> Unit,
    onSetTextScale: (Float) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var filterQuery by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 760.dp)
    ) {
        Text(
            text = strings.referenceTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )

        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(strings.abbreviationsTab) },
                modifier = Modifier.testTag("ref_tab_abbreviations")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(strings.symbolsTab) },
                modifier = Modifier.testTag("ref_tab_symbols")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text(strings.settingsTab) },
                modifier = Modifier.testTag("ref_tab_settings")
            )
            Tab(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                text = { Text(strings.attributionTab) },
                modifier = Modifier.testTag("ref_tab_attribution")
            )
        }

        when (selectedTab) {
            0 -> {
                val filtered = remember(referenceState.abbreviations, filterQuery) {
                    val q = filterQuery.trim().lowercase()
                    if (q.isEmpty()) referenceState.abbreviations
                    else referenceState.abbreviations.filter {
                        it.abbr.lowercase().contains(q) || it.expansion.lowercase().contains(q)
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        placeholder = { Text(strings.filterRefPlaceholder) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.id }) { a ->
                            RefRowCard(
                                keyText = a.abbr,
                                descText = a.expansion,
                                pageBadge = "Roman ${a.romanPage} · PDF ${a.pdfPage}"
                            )
                        }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(referenceState.symbols, key = { it.id }) { s ->
                        RefRowCard(
                            keyText = s.symbol,
                            descText = s.explanation,
                            pageBadge = "Roman ${s.romanPage} · PDF ${s.pdfPage}"
                        )
                    }
                }
            }

            2 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // UI Language (Persian default / Turkish)
                    item {
                        SettingCard(title = strings.languageSetting) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("language_selector")
                            ) {
                                val opts = listOf(UiLanguage.PERSIAN to strings.persianOption, UiLanguage.TURKISH to strings.turkishOption)
                                opts.forEachIndexed { idx, (lang, label) ->
                                    SegmentedButton(
                                        selected = settings.uiLanguage == lang,
                                        onClick = { onSetLanguage(lang) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, opts.size),
                                        modifier = Modifier.testTag("lang_btn_${lang.key}")
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.sourceNoticeNoPersianGloss,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Meaning order: Turkish first vs German first
                    item {
                        SettingCard(title = strings.meaningOrderSetting) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (settings.turkishFirst) strings.turkishFirstLabel else strings.germanFirstLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = settings.turkishFirst,
                                    onCheckedChange = onSetTurkishFirst,
                                    modifier = Modifier.testTag("turkish_first_switch")
                                )
                            }
                        }
                    }

                    // Default search mode
                    item {
                        SettingCard(title = strings.defaultSearchModeSetting) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val modes = listOf(SearchMode.RELAXED, SearchMode.STRICT)
                                modes.forEachIndexed { idx, mode ->
                                    SegmentedButton(
                                        selected = settings.defaultSearchMode == mode,
                                        onClick = { onSetDefaultMode(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size)
                                    ) {
                                        Text(strings.modeLabel(mode))
                                    }
                                }
                            }
                        }
                    }

                    // Text scale slider
                    item {
                        SettingCard(title = "${strings.textSizeSetting} (${(settings.textScale * 100).roundToInt()}%)") {
                            Slider(
                                value = settings.textScale,
                                onValueChange = onSetTextScale,
                                valueRange = 0.85f..1.45f,
                                steps = 5,
                                modifier = Modifier.testTag("text_scale_slider")
                            )
                        }
                    }

                    // Light / Dark / System theme
                    item {
                        SettingCard(title = strings.themeSetting) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("theme_selector")
                            ) {
                                val themes = listOf(
                                    ThemePreference.SYSTEM to strings.themeSystem,
                                    ThemePreference.LIGHT to strings.themeLight,
                                    ThemePreference.DARK to strings.themeDark
                                )
                                themes.forEachIndexed { idx, (pref, label) ->
                                    SegmentedButton(
                                        selected = settings.themePreference == pref,
                                        onClick = { onSetTheme(pref) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, themes.size),
                                        modifier = Modifier.testTag("theme_btn_${pref.key}")
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                        }
                    }

                    // Privacy & Clear History
                    item {
                        SettingCard(title = strings.offlinePrivacyNote) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = strings.ouScriptFutureSlot,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = onClearHistory) {
                                    Text(strings.clearHistory)
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                val meta = referenceState.metadata
                SelectionContainer {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            SettingCard(title = "Source & Attribution (CC BY-SA 4.0)") {
                                LtrBlock {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ScholarlyText(
                                            text = "Jens Wilkens, Handwörterbuch des Altuigurischen. Altuigurisch – Deutsch – Türkisch / Eski Uygurcanın El Sözlüğü. Eski Uygurca – Almanca – Türkçe.",
                                            fontSizeSp = 15f,
                                            fontWeight = FontWeight.Bold
                                        )
                                        ScholarlyText(
                                            text = "Edited by: Akademie der Wissenschaften zu Göttingen\nPublisher: Universitätsverlag Göttingen, 2021\nCopyright: ${meta?.copyrightHolder ?: "© 2021 Universitätsverlag Göttingen"}\nISBN: ${meta?.isbn ?: "978-3-86395-481-9"}\nDOI: ${meta?.doi ?: "https://doi.org/10.17875/gup2021-1590"}",
                                            fontSizeSp = 13.5f,
                                            useSerif = false
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            SettingCard(title = "Dictionary Data License") {
                                LtrBlock {
                                    ScholarlyText(
                                        text = "The source edition is licensed under Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0): https://creativecommons.org/licenses/by-sa/4.0/\n\nChanges made for this digital adaptation: structured text extraction from the official publisher PDF using span geometry, bold/italic/superscript/subscript classification, GID-to-Unicode decoding for embedded CJK fonts, entry/subentry reconstruction across column and page breaks, German/Turkish sense segmentation, cross-reference indexing, and SQLite/FTS4 search indexing. No translations, attestations, or etymologies were invented. The adapted dictionary dataset is distributed under CC BY-SA 4.0 without additional restrictions.\n\nThis independent offline reader is not affiliated with or officially endorsed by the author, the Akademie der Wissenschaften zu Göttingen, or Universitätsverlag Göttingen. Separately credited cover artwork and publisher logos are omitted.",
                                        fontSizeSp = 13f,
                                        useSerif = false
                                    )
                                }
                            }
                        }
                        item {
                            SettingCard(title = "Dataset Provenance & Software/Font Licenses") {
                                LtrBlock {
                                    ScholarlyText(
                                        text = "Dataset version: ${meta?.dataVersion ?: "2021.1.0"}\nVerified printed pages: ${meta?.verifiedPages ?: 929} (pp. 1–929 → PDF pp. 17–945)\nSource PDF SHA-256:\n${meta?.pdfSha256 ?: ""}\n\nBundled Fonts (SIL Open Font License 1.1):\n• Vazirmatn (Persian UI)\n• Gentium Plus (Scholarly Latin transcription)\n• Noto Sans (German/Turkish UI)\n\nAndroid Libraries (Apache License 2.0): Jetpack Compose, Material 3, Room, DataStore, Kotlin Coroutines.",
                                        fontSizeSp = 12.5f,
                                        useSerif = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RefRowCard(keyText: String, descText: String, pageBadge: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        LtrBlock(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScholarlyText(
                        text = keyText,
                        fontSizeSp = 16.5f,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = isolateLtr(pageBadge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ScholarlyText(text = descText, fontSizeSp = 14f, useSerif = false)
            }
        }
    }
}

@Composable
private fun SettingCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

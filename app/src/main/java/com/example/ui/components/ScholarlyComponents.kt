package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DictionaryEntrySummary
import com.example.data.model.MatchReason
import com.example.data.search.QueryNormalizer
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.GentiumPlusFamily
import com.example.ui.theme.LocalTextScale
import com.example.ui.theme.NotoSansFamily

/**
 * Explicitly isolates left-to-right scholarly Latin, German, Turkish, references,
 * numerals, and arrows inside a right-to-left Persian interface using Unicode LRI/PDI
 * and Compose LayoutDirection.Ltr + TextDirection.Ltr.
 */
fun isolateLtr(text: String): String = "\u2066$text\u2069"

@Composable
fun LtrBlock(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier = modifier) {
            content()
        }
    }
}

@Composable
fun ScholarlyText(
    text: String,
    modifier: Modifier = Modifier,
    fontSizeSp: Float = 17f,
    fontWeight: FontWeight = FontWeight.Normal,
    fontStyle: FontStyle = FontStyle.Normal,
    color: Color = MaterialTheme.colorScheme.onSurface,
    maxLines: Int = Int.MAX_VALUE,
    useSerif: Boolean = true
) {
    val scale = LocalTextScale.current
    val family = if (useSerif) GentiumPlusFamily else NotoSansFamily
    Text(
        text = isolateLtr(text),
        modifier = modifier,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontFamily = family,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontSize = (fontSizeSp * scale).sp,
            lineHeight = (fontSizeSp * 1.42f * scale).sp,
            textDirection = TextDirection.Ltr
        )
    )
}

@Composable
fun ScholarlyCharacterBar(
    onInsertChar: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QueryNormalizer.SCHOLARLY_KEYS.forEach { ch ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
                        .testTag("char_key_$ch")
                        .semantics { contentDescription = "Insert $ch" }
                        .clickable { onInsertChar(ch) }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ch,
                            style = TextStyle(
                                fontFamily = GentiumPlusFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                textDirection = TextDirection.Ltr
                            )
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntrySummaryCard(
    entry: DictionaryEntrySummary,
    strings: AppStrings,
    turkishFirst: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("entry_card_${entry.entryId}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top metadata row: page badge + match reason pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val reasonLabel = strings.matchReasonLabel(entry.matchReason)
                if (reasonLabel.isNotEmpty()) {
                    val isEtymOrNote = entry.matchReason == MatchReason.ETYMOLOGY || entry.matchReason == MatchReason.NOTE
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isEtymOrNote) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ) {
                        Text(
                            text = reasonLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isEtymOrNote) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                LtrBlock {
                    Text(
                        text = isolateLtr("p. ${entry.printedPageLabel} · PDF ${entry.pdfPageLabel}"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Headword + usage labels + parent badge (always LTR isolated)
            LtrBlock(modifier = Modifier.fillMaxWidth()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScholarlyText(
                        text = entry.displayForm,
                        fontSizeSp = if (entry.isSubentry) 17f else 19f,
                        fontWeight = if (entry.isSubentry) FontWeight.Medium else FontWeight.Bold,
                        fontStyle = if (entry.isSubentry) FontStyle.Italic else FontStyle.Normal,
                        color = MaterialTheme.colorScheme.primary
                    )
                    entry.usageLabels.forEach { lbl ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = isolateLtr(lbl),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Parent entry indicator for phrases / subentries
            if (entry.isSubentry && !entry.parentDisplayForm.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = strings.parentEntryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ScholarlyText(
                        text = entry.parentDisplayForm,
                        fontSizeSp = 13.5f,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Redirect summary or German/Turkish meanings (respecting Turkish-first setting)
            if (entry.isRedirect && !entry.redirectSummary.isNullOrBlank()) {
                LtrBlock(modifier = Modifier.fillMaxWidth()) {
                    ScholarlyText(
                        text = "→ ${entry.redirectSummary}",
                        fontSizeSp = 15f,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            } else {
                val firstIsTr = turkishFirst || entry.matchReason == MatchReason.TURKISH_SENSE
                val firstLang = if (firstIsTr) "TR" else "DE"
                val firstText = if (firstIsTr) entry.primaryTurkish else entry.primaryGerman
                val secondLang = if (firstIsTr) "DE" else "TR"
                val secondText = if (firstIsTr) entry.primaryGerman else entry.primaryTurkish

                if (firstText.isNotBlank()) {
                    LtrMeaningLine(langCode = firstLang, text = firstText, emphasized = true)
                }
                if (secondText.isNotBlank()) {
                    LtrMeaningLine(langCode = secondLang, text = secondText, emphasized = false)
                }
                if ((entry.matchReason == MatchReason.ETYMOLOGY || entry.matchReason == MatchReason.NOTE) &&
                    !entry.matchedText.isNullOrBlank()
                ) {
                    LtrBlock(modifier = Modifier.fillMaxWidth()) {
                        ScholarlyText(
                            text = entry.matchedText,
                            fontSizeSp = 13f,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 2,
                            useSerif = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LtrMeaningLine(
    langCode: String,
    text: String,
    emphasized: Boolean,
    maxLines: Int = 2
) {
    LtrBlock(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = if (langCode == "TR") {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                }
            ) {
                Text(
                    text = langCode,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (langCode == "TR") {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            ScholarlyText(
                text = text,
                fontSizeSp = if (emphasized) 14.5f else 13.5f,
                color = if (emphasized) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = maxLines,
                useSerif = false,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

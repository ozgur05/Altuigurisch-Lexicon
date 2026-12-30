package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AbbreviationRecord
import com.example.data.model.DictionaryEntryDetail
import com.example.data.model.SymbolRecord
import com.example.data.search.QueryNormalizer
import com.example.ui.components.EntrySummaryCard
import com.example.ui.components.LtrBlock
import com.example.ui.components.LtrMeaningLine
import com.example.ui.components.ScholarlyText
import com.example.ui.components.copyTextToClipboard
import com.example.ui.components.isolateLtr
import com.example.ui.i18n.AppStrings
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryDetailScreen(
    detail: DictionaryEntryDetail?,
    isLoading: Boolean,
    initialScrollIndex: Int,
    matchedSenseOrder: Int?,
    strings: AppStrings,
    turkishFirst: Boolean,
    isFavorite: Boolean,
    existingNoteText: String,
    abbreviations: List<AbbreviationRecord>,
    symbols: List<SymbolRecord>,
    onBack: () -> Unit,
    onSaveScrollIndex: (Int) -> Unit,
    onOpenEntry: (String) -> Unit,
    onToggleFavorite: (DictionaryEntryDetail, Boolean) -> Unit,
    onSaveNote: (DictionaryEntryDetail, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialScrollIndex)

    var showOriginalText by remember(detail?.entryId) { mutableStateOf(false) }
    var phraseFilter by remember(detail?.entryId) { mutableStateOf("") }
    var noteDraft by remember(detail?.entryId, existingNoteText) { mutableStateOf(existingNoteText) }
    var activeAbbrDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    BackHandler(onBack = onBack)

    DisposableEffect(detail?.entryId) {
        onDispose {
            onSaveScrollIndex(listState.firstVisibleItemIndex)
        }
    }

    LaunchedEffect(detail?.entryId, initialScrollIndex) {
        if (initialScrollIndex > 0) {
            listState.scrollToItem(initialScrollIndex)
        }
    }

    // Detect abbreviations & symbols occurring inside this entry for tappable offline help
    val detectedRefs = remember(detail?.entryId, abbreviations, symbols) {
        if (detail == null) emptyList()
        else {
            val txt = detail.originalText
            val found = mutableListOf<Pair<String, String>>()
            val seen = mutableSetOf<String>()
            for (s in symbols) {
                if (s.symbol.length <= 4 && txt.contains(s.symbol) && seen.add(s.symbol)) {
                    found.add(s.symbol to "${s.explanation} (Roman ${s.romanPage}, PDF ${s.pdfPage})")
                }
            }
            for (a in abbreviations) {
                if (a.abbr.length >= 2 && txt.contains(a.abbr) && seen.add(a.abbr)) {
                    found.add(a.abbr to "${a.expansion} (Roman ${a.romanPage}, PDF ${a.pdfPage})")
                }
            }
            found.take(16)
        }
    }

    val filteredSubentries = remember(detail?.entryId, detail?.subentries, phraseFilter) {
        val allSubs = detail?.subentries.orEmpty()
        val q = phraseFilter.trim()
        if (q.isEmpty()) allSubs
        else {
            val qStrict = QueryNormalizer.strictLowerOu(q)
            val qRelaxed = QueryNormalizer.foldRelaxedSingle(q)
            allSubs.filter { sub ->
                QueryNormalizer.strictLowerOu(sub.displayForm).contains(qStrict) ||
                    QueryNormalizer.foldRelaxedSingle(sub.displayForm).contains(qRelaxed) ||
                    QueryNormalizer.foldRelaxedSingle(sub.primaryGerman).contains(qRelaxed) ||
                    QueryNormalizer.foldRelaxedSingle(sub.primaryTurkish).contains(qRelaxed)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    if (detail != null) {
                        LtrBlock {
                            ScholarlyText(
                                text = detail.displayForm,
                                fontSizeSp = 19f,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = strings.back
                        )
                    }
                },
                actions = {
                    if (detail != null) {
                        IconButton(
                            onClick = { onToggleFavorite(detail, isFavorite) },
                            modifier = Modifier.testTag("favorite_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (isFavorite) strings.removeFavorite else strings.addFavorite,
                                tint = if (isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        if (isLoading || detail == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            SelectionContainer {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp)
                        .testTag("entry_detail_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Headword Hero Card
                    item(key = "header") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Printed & PDF page badges (plain text, copyable!)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${strings.printedPageShort(detail.printedPageLabel)} · ${strings.pdfPageShort(detail.pdfPageLabel)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.testTag("detail_page_badge")
                                    )
                                    LtrBlock {
                                        Text(
                                            text = isolateLtr("§ ${detail.section}"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                // Exact headword + homograph number
                                LtrBlock(modifier = Modifier.fillMaxWidth()) {
                                    ScholarlyText(
                                        text = detail.displayForm,
                                        fontSizeSp = 28f,
                                        fontWeight = FontWeight.Bold,
                                        fontStyle = if (detail.isSubentry) FontStyle.Italic else FontStyle.Normal,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("detail_headword")
                                    )
                                }

                                // Optional separately-sourced Old Uyghur script slot (only shown if populated)
                                if (!detail.ouScriptForm.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text(text = detail.ouScriptForm, style = MaterialTheme.typography.titleMedium)
                                            if (!detail.ouScriptProvenance.isNullOrBlank()) {
                                                Text(
                                                    text = detail.ouScriptProvenance,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }

                                // Usage labels (only where present; never infer Buddhist from absence!)
                                if (detail.usageLabels.isNotEmpty()) {
                                    LtrBlock {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            detail.usageLabels.forEach { lbl ->
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        text = isolateLtr(lbl),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Parent link if subentry/phrase
                                if (detail.isSubentry && detail.parentEntry != null) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("parent_entry_link")
                                            .clickable {
                                                onSaveScrollIndex(listState.firstVisibleItemIndex)
                                                onOpenEntry(detail.parentEntry.entryId)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.SubdirectoryArrowRight,
                                                contentDescription = strings.parentEntryLabel,
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = strings.parentEntryLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            ScholarlyText(
                                                text = "${detail.parentEntry.displayForm} (p. ${detail.parentEntry.printedPageLabel})",
                                                fontSizeSp = 15f,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }

                                // Action buttons: Copy Word, Copy Entry, Copy Citation
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            copyTextToClipboard(context, "Old Uyghur word", detail.displayForm)
                                            scope.launch { snackbarHostState.showSnackbar(strings.copiedFeedback) }
                                        },
                                        modifier = Modifier.testTag("copy_word_button")
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.copyWord, style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            copyTextToClipboard(
                                                context,
                                                "Old Uyghur entry",
                                                QueryNormalizer.formatCopyableEntry(detail)
                                            )
                                            scope.launch { snackbarHostState.showSnackbar(strings.copiedFeedback) }
                                        },
                                        modifier = Modifier.testTag("copy_entry_button")
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.copyEntry, style = MaterialTheme.typography.labelMedium)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            copyTextToClipboard(
                                                context,
                                                "Wilkens 2021 citation",
                                                QueryNormalizer.formatCitation(detail)
                                            )
                                            scope.launch { snackbarHostState.showSnackbar(strings.copiedFeedback) }
                                        },
                                        modifier = Modifier.testTag("copy_citation_button")
                                    ) {
                                        Icon(Icons.Outlined.FormatQuote, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.copyCitation, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }

                    // Review-flag transparency banner if flagged in extraction queue
                    if (detail.extractionStatus == "needs_review") {
                        item(key = "review_banner") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Text(
                                        text = strings.reviewFlagNotice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // 2. Variants (only if present)
                    if (detail.variants.isNotEmpty()) {
                        item(key = "variants") {
                            SectionBlock(title = strings.variantsHeading) {
                                LtrBlock {
                                    ScholarlyText(
                                        text = detail.variants.joinToString(" ~ ") { it.variantForm },
                                        fontSizeSp = 16.5f,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // 3. Etymology (only if present)
                    if (detail.etymology.isNotBlank()) {
                        item(key = "etymology") {
                            SectionBlock(title = strings.etymologyHeading) {
                                LtrBlock {
                                    ScholarlyText(
                                        text = detail.etymology,
                                        fontSizeSp = 15.5f,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // 4. Ordered German & Turkish Meanings (or Redirect-only notice)
                    item(key = "senses") {
                        if (detail.isRedirect && detail.senses.isEmpty()) {
                            SectionBlock(title = strings.referencesHeading) {
                                Text(
                                    text = strings.redirectOnlyNotice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else if (detail.senses.isNotEmpty()) {
                            SectionBlock(title = strings.meaningsHeading) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    detail.senses.forEach { sense ->
                                        val highlighted = (matchedSenseOrder == sense.senseOrder)
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (highlighted) {
                                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            },
                                            border = BorderStroke(
                                                width = if (highlighted) 1.25.dp else 0.6.dp,
                                                color = if (highlighted) {
                                                    MaterialTheme.colorScheme.secondary
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant
                                                }
                                            )
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (detail.senses.size > 1) {
                                                    LtrBlock {
                                                        Text(
                                                            text = isolateLtr("${sense.senseOrder}."),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.secondary
                                                        )
                                                    }
                                                }
                                                if (sense.germanText.isBlank() && sense.turkishText.isBlank()) {
                                                    // Uncertain boundary fallback: display untouched raw segment
                                                    LtrBlock {
                                                        ScholarlyText(
                                                            text = sense.rawSegment,
                                                            fontSizeSp = 15f
                                                        )
                                                    }
                                                } else {
                                                    if (turkishFirst) {
                                                        if (sense.turkishText.isNotBlank()) {
                                                            LtrMeaningLine("TR", sense.turkishText, emphasized = true, maxLines = Int.MAX_VALUE)
                                                        }
                                                        if (sense.germanText.isNotBlank()) {
                                                            LtrMeaningLine("DE", sense.germanText, emphasized = false, maxLines = Int.MAX_VALUE)
                                                        }
                                                    } else {
                                                        if (sense.germanText.isNotBlank()) {
                                                            LtrMeaningLine("DE", sense.germanText, emphasized = true, maxLines = Int.MAX_VALUE)
                                                        }
                                                        if (sense.turkishText.isNotBlank()) {
                                                            LtrMeaningLine("TR", sense.turkishText, emphasized = false, maxLines = Int.MAX_VALUE)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. Cross-references & Redirects (clickable, with ambiguous candidates & loop guard)
                    if (detail.references.isNotEmpty()) {
                        item(key = "references") {
                            SectionBlock(title = strings.referencesHeading) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    detail.references.forEachIndexed { idx, ref ->
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            LtrBlock {
                                                if (ref.resolvedEntryId != null && ref.resolutionStatus == "resolved") {
                                                    AssistChip(
                                                        onClick = {
                                                            onSaveScrollIndex(listState.firstVisibleItemIndex)
                                                            onOpenEntry(ref.resolvedEntryId)
                                                        },
                                                        label = {
                                                            ScholarlyText(
                                                                text = "→ ${ref.targetRaw}",
                                                                fontSizeSp = 15.5f,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        },
                                                        modifier = Modifier.testTag("ref_link_$idx")
                                                    )
                                                } else {
                                                    Surface(
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                                    ) {
                                                        Column(Modifier.padding(10.dp)) {
                                                            ScholarlyText(
                                                                text = "→ ${ref.targetRaw}",
                                                                fontSizeSp = 15f,
                                                                fontStyle = FontStyle.Italic
                                                            )
                                                            val statusText = when (ref.resolutionStatus) {
                                                                "ambiguous" -> strings.ambiguousRefLabel
                                                                "cyclic" -> strings.cyclicRefLabel
                                                                else -> strings.unresolvedRefLabel
                                                            }
                                                            Text(
                                                                text = statusText,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (ref.candidates.isNotEmpty()) {
                                                LtrBlock {
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        ref.candidates.forEach { cand ->
                                                            AssistChip(
                                                                onClick = {
                                                                    onSaveScrollIndex(listState.firstVisibleItemIndex)
                                                                    onOpenEntry(cand.entryId)
                                                                },
                                                                label = {
                                                                    ScholarlyText(
                                                                        text = "${cand.displayForm} (p. ${cand.printedPageStart})",
                                                                        fontSizeSp = 13.5f
                                                                    )
                                                                }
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
                    }

                    // 6. Comparative notes (only if present)
                    if (detail.notes.isNotBlank()) {
                        item(key = "notes") {
                            SectionBlock(title = strings.notesHeading) {
                                LtrBlock {
                                    ScholarlyText(
                                        text = detail.notes,
                                        fontSizeSp = 14.5f,
                                        useSerif = false
                                    )
                                }
                            }
                        }
                    }

                    // 7. Tappable abbreviations & symbols found in this entry
                    if (detectedRefs.isNotEmpty()) {
                        item(key = "abbreviations") {
                            SectionBlock(title = strings.abbreviationsInEntry) {
                                LtrBlock {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        detectedRefs.forEach { (key, exp) ->
                                            AssistChip(
                                                onClick = { activeAbbrDialog = key to exp },
                                                leadingIcon = {
                                                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                                                },
                                                label = {
                                                    ScholarlyText(text = key, fontSizeSp = 13.5f, useSerif = false)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 8. Original-text view toggle & multi-span source locations
                    item(key = "original_text") {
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.originalTextToggle,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = showOriginalText,
                                        onCheckedChange = { showOriginalText = it },
                                        modifier = Modifier.testTag("original_text_toggle")
                                    )
                                }
                                AnimatedVisibility(visible = showOriginalText) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        HorizontalDivider()
                                        LtrBlock {
                                            ScholarlyText(
                                                text = detail.originalText,
                                                fontSizeSp = 15.5f,
                                                modifier = Modifier.testTag("original_text_content")
                                            )
                                        }
                                        Text(
                                            text = strings.sourceSpansHeading,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        LtrBlock {
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                detail.sourceSpans.forEach { sp ->
                                                    Text(
                                                        text = isolateLtr(
                                                            "Span #${sp.textOrder}: Printed p. ${sp.printedPage} · PDF p. ${sp.pdfPage} · Col ${sp.colIndex + 1} · ID ${detail.entryId}"
                                                        ),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 9. Subentries / Phrases (with in-entry search filter for long entries like iki!)
                    if (detail.subentries.isNotEmpty()) {
                        item(key = "phrases_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = strings.phrasesHeading(detail.subentries.size),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (detail.subentries.size >= 5) {
                                    OutlinedTextField(
                                        value = phraseFilter,
                                        onValueChange = { phraseFilter = it },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("in_entry_phrase_filter"),
                                        placeholder = { Text(strings.filterPhrasesPlaceholder) },
                                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                }
                            }
                        }
                        items(filteredSubentries, key = { "sub_${it.entryId}" }) { sub ->
                            EntrySummaryCard(
                                entry = sub,
                                strings = strings,
                                turkishFirst = turkishFirst,
                                onClick = {
                                    onSaveScrollIndex(listState.firstVisibleItemIndex)
                                    onOpenEntry(sub.entryId)
                                }
                            )
                        }
                    }

                    // 10. Private Local Note (stored separately in user_data.db, never copied with source text!)
                    item(key = "personal_note") {
                        SectionBlock(title = strings.personalNoteHeading) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = noteDraft,
                                    onValueChange = { noteDraft = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("personal_note_input"),
                                    placeholder = { Text(strings.personalNotePlaceholder) },
                                    minLines = 2,
                                    maxLines = 5,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Text(
                                    text = strings.personalNotePrivacyHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(
                                    onClick = {
                                        onSaveNote(detail, noteDraft)
                                        scope.launch { snackbarHostState.showSnackbar(strings.noteSavedFeedback) }
                                    },
                                    modifier = Modifier.testTag("save_note_button")
                                ) {
                                    Text(strings.saveNote)
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    activeAbbrDialog?.let { (abbr, exp) ->
        AlertDialog(
            onDismissRequest = { activeAbbrDialog = null },
            title = {
                LtrBlock {
                    ScholarlyText(text = abbr, fontSizeSp = 20f, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                LtrBlock {
                    ScholarlyText(text = exp, fontSizeSp = 15.5f, useSerif = false)
                }
            },
            confirmButton = {
                TextButton(onClick = { activeAbbrDialog = null }) {
                    Text(strings.close)
                }
            }
        )
    }
}

@Composable
private fun SectionBlock(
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

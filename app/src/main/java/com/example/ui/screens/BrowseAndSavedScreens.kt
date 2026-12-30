package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.model.DictionaryEntrySummary
import com.example.data.user.FavoriteEntity
import com.example.data.user.NoteEntity
import com.example.ui.components.EntrySummaryCard
import com.example.ui.components.LtrBlock
import com.example.ui.components.ScholarlyText
import com.example.ui.components.isolateLtr
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.GentiumPlusFamily
import com.example.ui.viewmodel.BrowseUiState

@Composable
fun BrowseScreen(
    state: BrowseUiState,
    strings: AppStrings,
    turkishFirst: Boolean,
    onSelectSection: (String) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onEntryClick: (DictionaryEntrySummary) -> Unit,
    modifier: Modifier = Modifier
) {
    var pageText by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 760.dp)
    ) {
        Surface(tonalElevation = 1.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.browseTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                // Jump by printed page (1..929)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = pageText,
                        onValueChange = { s -> pageText = s.filter { it.isDigit() }.take(3) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("browse_page_input"),
                        placeholder = { Text(strings.pageInputHint) },
                        singleLine = true,
                        isError = state.pageError,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { pageText.toIntOrNull()?.let(onJumpToPage) }
                        ),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Button(
                        onClick = { onJumpToPage(pageText.toIntOrNull() ?: -1) },
                        modifier = Modifier.testTag("browse_page_go_button")
                    ) {
                        Text(strings.goButton)
                    }
                }
                if (state.pageError) {
                    Text(
                        text = strings.invalidPageRange,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Alphabet letters in Wilkens (2021) exact order
                Text(
                    text = strings.browseByLetter,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.sections.forEach { sec ->
                            val selected = (state.selectedPrintedPage == null && state.selectedSection == sec.letter)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSection(sec.letter) },
                                label = {
                                    Text(
                                        text = "${sec.letter} (${sec.firstPrintedPage})",
                                        fontFamily = GentiumPlusFamily,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier.testTag("letter_chip_${sec.letter}")
                            )
                        }
                    }
                }

                if (state.selectedPrintedPage != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "${strings.printedPageShort(state.selectedPrintedPage.toString())} · ${strings.pdfPageShort((state.selectedPdfPage ?: 0).toString())}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (state.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("browse_results_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.entries, key = { it.entryId }) { entry ->
                EntrySummaryCard(
                    entry = entry,
                    strings = strings,
                    turkishFirst = turkishFirst,
                    onClick = { onEntryClick(entry) }
                )
            }
            if (state.hasMore) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = onLoadMore) {
                            Text(strings.loadMore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SavedScreen(
    favorites: List<FavoriteEntity>,
    notes: List<NoteEntity>,
    strings: AppStrings,
    onOpenEntry: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var tabIdx by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 760.dp)
    ) {
        Text(
            text = strings.savedTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )

        SecondaryTabRow(selectedTabIndex = tabIdx) {
            Tab(
                selected = tabIdx == 0,
                onClick = { tabIdx = 0 },
                text = { Text("${strings.favoritesTab} (${favorites.size})") },
                modifier = Modifier.testTag("saved_tab_favorites")
            )
            Tab(
                selected = tabIdx == 1,
                onClick = { tabIdx = 1 },
                text = { Text("${strings.notesTab} (${notes.size})") },
                modifier = Modifier.testTag("saved_tab_notes")
            )
        }

        if (tabIdx == 0) {
            if (favorites.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(strings.noFavoritesYet, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.testTag("favorites_list")
                ) {
                    items(favorites, key = { it.entryId }) { fav ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenEntry(fav.entryId) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LtrBlock(modifier = Modifier.weight(1f)) {
                                    ScholarlyText(
                                        text = fav.displayForm,
                                        fontSizeSp = 18f,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = isolateLtr("p. ${fav.printedPage}"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (notes.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(strings.noNotesYet, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.testTag("notes_list")
                ) {
                    items(notes, key = { it.entryId }) { note ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenEntry(note.entryId) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LtrBlock {
                                    ScholarlyText(
                                        text = note.displayForm,
                                        fontSizeSp = 17f,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = note.noteText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

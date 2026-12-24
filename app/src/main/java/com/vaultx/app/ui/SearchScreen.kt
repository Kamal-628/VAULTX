package com.vaultx.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.SearchFilterState
import com.vaultx.app.data.DateFilter
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.SearchEngine
import com.vaultx.app.data.VaultRepository

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchDialog(
    filter: SearchFilterState,
    results: List<DocumentWithFiles>,
    recentSearches: List<String>,
    isGrid: Boolean,
    repository: VaultRepository,
    flagSecureEnabled: Boolean = false,
    onQueryChange: (String) -> Unit,
    onCategorySelect: (String?) -> Unit,
    onDateFilterSelect: (DateFilter) -> Unit,
    onClearFilters: () -> Unit,
    onCommitRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onToggleViewMode: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val resolvedAliases = remember(filter.query) {
        if (filter.query.isNotBlank()) SearchEngine.resolveAliasCategories(filter.query) else emptyList()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = VXColors.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                VaultLargeHeader(
                    title = "Search",
                    backLabel = "Done",
                    onBack = onDismiss,
                    trailing = {
                        ViewModeToggleButton(isGrid = isGrid, onToggle = onToggleViewMode)
                    }
                )
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                    VaultSearchField(
                        value = filter.query,
                        onValueChange = onQueryChange,
                        placeholder = "Aadhaar, PAN, DL, RC, notes...",
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (filter.query.isNotBlank()) onCommitRecent(filter.query)
                        }),
                        inputModifier = Modifier.focusRequester(focusRequester)
                    )
                }

                // Category filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter.category == null,
                        onClick = { onCategorySelect(null) },
                        label = { Text("All categories") }
                    )
                    DocumentCategories.ALL.forEach { cat ->
                        FilterChip(
                            selected = filter.category == cat,
                            onClick = { onCategorySelect(cat) },
                            label = { Text(DocumentCategories.displayLabel(cat)) }
                        )
                    }
                }

                // Date filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DateFilter.entries.forEach { df ->
                        FilterChip(
                            selected = filter.dateFilter == df,
                            onClick = { onDateFilterSelect(df) },
                            label = { Text(df.label) }
                        )
                    }
                }

                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(top = 4.dp))

                if (!filter.hasActiveFilter) {
                    // Empty search state: recent searches + quick alias suggestions
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        if (recentSearches.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Recent Searches", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    TextButton(onClick = onClearRecents) { Text("Clear all") }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    recentSearches.forEach { term ->
                                        InputChip(
                                            selected = false,
                                            onClick = {
                                                onQueryChange(term)
                                                onCommitRecent(term)
                                            },
                                            label = { Text(term) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.History,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Remove $term",
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clickable { onRemoveRecent(term) }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = CardDark,
                            border = BorderStroke(1.dp, OutlineSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Smart search tips",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AccentBlue
                                )
                                Text(
                                    text = "Search by name, category, notes, or shortcuts like Aadhar, DL, PAN Card, RC, EPIC, or Policy.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SearchEngine.suggestedQueries.forEach { tip ->
                                        Surface(
                                            shape = CircleShape,
                                            color = CardElevated,
                                            border = BorderStroke(1.dp, OutlineSubtle),
                                            modifier = Modifier.clickable {
                                                onQueryChange(tip)
                                                onCommitRecent(tip)
                                            }
                                        ) {
                                            Text(
                                                text = tip,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    DocumentCollectionList(
                        items = results,
                        repository = repository,
                        isGrid = isGrid,
                        contentPadding = PaddingValues(18.dp),
                        headerContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (results.size == 1) "1 result" else "${results.size} results",
                                        style = MaterialTheme.typography.labelLarge.tabular(),
                                        color = TextMuted
                                    )
                                    TextButton(onClick = onClearFilters) { Text("Clear filters") }
                                }
                                if (resolvedAliases.isNotEmpty() && filter.category == null && filter.query.isNotBlank()) {
                                    Text(
                                        text = "Matching: ${resolvedAliases.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentMint
                                    )
                                }
                            }
                        },
                        emptyContent = {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = CardDark,
                                border = BorderStroke(1.dp, OutlineSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SearchOff,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = "No matching documents",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Try a shorter word, a shortcut like DL or RC, or clear your active filters.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextMuted,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Button(onClick = onClearFilters) {
                                        Text("Clear filters")
                                    }
                                }
                            }
                        },
                        onOpenDocument = { id ->
                            if (filter.query.isNotBlank()) onCommitRecent(filter.query)
                            onOpenDocument(id)
                        },
                        onToggleFavorite = onToggleFavorite
                    )
                }
            }
        }
    }
}

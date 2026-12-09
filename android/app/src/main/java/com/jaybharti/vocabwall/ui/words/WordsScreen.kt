package com.jaybharti.vocabwall.ui.words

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip
import com.jaybharti.vocabwall.ui.components.Overline
import com.jaybharti.vocabwall.ui.components.PagePadding
import com.jaybharti.vocabwall.ui.components.SegmentedControl
import com.jaybharti.vocabwall.ui.isKnownLocally
import com.jaybharti.vocabwall.ui.theme.LocalVocabFonts
import com.jaybharti.vocabwall.ui.theme.LocalVocabTextStyles
import com.jaybharti.vocabwall.ui.theme.VocabColors

private const val KNOWN_ALPHA = 0.55f

@Composable
fun WordsScreen(
    onBack: () -> Unit,
    viewModel: WordsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filter by viewModel.currentFilter.collectAsStateWithLifecycle()
    val kind by viewModel.currentKind.collectAsStateWithLifecycle()
    WordsContent(
        state = state,
        filter = filter,
        kind = kind,
        onSelectKind = viewModel::setKind,
        query = viewModel.query,
        onQueryChange = viewModel::onQueryChange,
        onSelectFilter = viewModel::setFilter,
        onToggleKnown = viewModel::toggleKnown,
        onBack = onBack,
    )
}

/** Stateless Words list. Used by [WordsScreen] and by UI screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WordsContent(
    state: WordsUiState,
    filter: WordFilter,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (WordFilter) -> Unit,
    onToggleKnown: (WordEntity) -> Unit,
    onBack: () -> Unit,
    kind: WordKind = WordKind.Words,
    onSelectKind: (WordKind) -> Unit = {},
) {
    val isTips = kind == WordKind.Tips
    val focus = LocalFocusManager.current

    Scaffold(
        containerColor = VocabColors.Black,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.ui_words_title), style = MaterialTheme.typography.headlineMedium)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ui_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = VocabColors.Black,
                    scrolledContainerColor = VocabColors.Black,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            SegmentedControl(
                options = listOf(
                    stringResource(R.string.ui_filter_label, stringResource(R.string.ui_kind_words), state.wordsTotal),
                    stringResource(R.string.ui_filter_label, stringResource(R.string.ui_kind_tips), state.tipsTotal),
                ),
                selectedIndex = if (isTips) 1 else 0,
                onSelect = { onSelectKind(if (it == 1) WordKind.Tips else WordKind.Words) },
                modifier = Modifier.padding(horizontal = PagePadding),
            )
            Spacer(Modifier.height(12.dp))
            SearchField(
                value = query,
                placeholder = stringResource(if (isTips) R.string.ui_search_hint_tips else R.string.ui_search_hint),
                onValueChange = onQueryChange,
                onSearch = { focus.clearFocus() },
                modifier = Modifier.padding(horizontal = PagePadding),
            )
            Spacer(Modifier.height(12.dp))
            FilterRow(
                selected = filter,
                state = state,
                onSelect = onSelectFilter,
            )
            Spacer(Modifier.height(4.dp))

            when {
                !state.loaded -> Box(Modifier.fillMaxSize())
                state.items.isEmpty() -> {
                    val (title, body) = when {
                        state.allCount == 0 && isTips ->
                            stringResource(R.string.ui_tips_empty_title) to stringResource(R.string.ui_tips_empty_body)
                        state.allCount == 0 ->
                            stringResource(R.string.ui_words_empty_title) to stringResource(R.string.ui_words_empty_body)
                        query.isNotBlank() ->
                            stringResource(R.string.ui_words_no_match_title) to
                                stringResource(R.string.ui_words_no_match_body, query.trim())
                        filter == WordFilter.Known && isTips ->
                            stringResource(R.string.ui_tips_empty_title) to stringResource(R.string.ui_tips_none_known)
                        filter == WordFilter.Known ->
                            stringResource(R.string.ui_words_empty_title) to stringResource(R.string.ui_words_none_known)
                        isTips ->
                            stringResource(R.string.ui_words_no_match_title) to stringResource(R.string.ui_tips_none_learning)
                        else ->
                            stringResource(R.string.ui_words_no_match_title) to stringResource(R.string.ui_words_none_learning)
                    }
                    EmptyState(
                        title = title,
                        body = body,
                        modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = PagePadding,
                        end = PagePadding,
                        top = 4.dp,
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
                ) {
                    items(items = state.items, key = { it.id }) { word ->
                        if (word.isTip) {
                            TipRow(tip = word, onToggle = { onToggleKnown(word) })
                        } else {
                            WordRow(word = word, onToggle = { onToggleKnown(word) })
                        }
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = {
            Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        leadingIcon = {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.ui_clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = MaterialTheme.colorScheme.outline,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            cursorColor = VocabColors.White,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterRow(selected: WordFilter, state: WordsUiState, onSelect: (WordFilter) -> Unit) {
    val entries = listOf(
        Triple(WordFilter.All, R.string.ui_filter_all, state.allCount),
        Triple(WordFilter.Learning, R.string.ui_filter_learning, state.learningCount),
        Triple(WordFilter.Known, R.string.ui_filter_known, state.knownCount),
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items = entries, key = { it.first.name }) { (value, labelRes, count) ->
            val isSelected = value == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(value) },
                label = {
                    Text(
                        text = stringResource(R.string.ui_filter_label, stringResource(labelRes), count),
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
                shape = MaterialTheme.shapes.extraLarge,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = VocabColors.Black,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = VocabColors.White,
                    selectedLabelColor = VocabColors.Black,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = VocabColors.White,
                ),
            )
        }
    }
}

@Composable
private fun WordRow(word: WordEntity, onToggle: () -> Unit) {
    val known = word.isKnownLocally
    val styles = LocalVocabTextStyles.current
    val toggleLabel = stringResource(
        if (known) R.string.ui_mark_learning_cd else R.string.ui_mark_known_cd,
        word.word,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (known) KNOWN_ALPHA else 1f)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val pos = word.partOfSpeech?.takeIf { it.isNotBlank() }
            if (pos != null) {
                Overline(pos)
                Spacer(Modifier.height(2.dp))
            }
            Text(
                text = word.word,
                style = styles.listHeadword,
                color = VocabColors.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = word.definition,
                style = MaterialTheme.typography.bodyMedium,
                color = VocabColors.Definition,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onToggle) {
            Icon(
                imageVector = if (known) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = toggleLabel,
                tint = if (known) VocabColors.White else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** A tip: "TIP · TAG" overline, serif title, and a short body. Same known/learning toggle as a word. */
@Composable
private fun TipRow(tip: WordEntity, onToggle: () -> Unit) {
    val known = tip.isKnownLocally
    val styles = LocalVocabTextStyles.current
    val toggleLabel = stringResource(
        if (known) R.string.ui_mark_learning_cd else R.string.ui_mark_known_cd,
        tip.word,
    )
    val tag = tip.partOfSpeech?.takeIf { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (known) KNOWN_ALPHA else 1f)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Overline(
                if (tag != null) stringResource(R.string.ui_tip_overline_tag, tag) else stringResource(R.string.ui_tip_overline),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = tip.word,
                style = styles.listHeadword.copy(fontSize = 22.sp, lineHeight = 27.sp),
                color = VocabColors.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = tip.definition,
                style = MaterialTheme.typography.bodyMedium,
                color = VocabColors.Definition,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onToggle) {
            Icon(
                imageVector = if (known) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = toggleLabel,
                tint = if (known) VocabColors.White else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    val fonts = LocalVocabFonts.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Aa",
            fontFamily = fonts.serif,
            fontWeight = FontWeight.Medium,
            fontSize = 112.sp,
            lineHeight = 112.sp,
            color = VocabColors.Ghost,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(48.dp))
    }
}

package com.lolabible.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lolabible.app.data.ChapterRef
import com.lolabible.app.data.Translation
import com.lolabible.app.speech.Speaker
import com.lolabible.app.ui.theme.BibleTheme

@Composable
fun ReaderScreen(viewModel: ReaderViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val noVoiceMessage by rememberUpdatedState(state?.translation?.labels?.noVoice)

    LaunchedEffect(viewModel) {
        viewModel.speechEvents.collect { event ->
            when (event) {
                Speaker.Event.VoiceUnavailable -> noVoiceMessage?.let { snackbarHostState.showSnackbar(it) }
            }
        }
    }

    val current = state
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    ReaderContent(
        state = current,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onPrevious = viewModel::goToPrevious,
        onNext = viewModel::goToNext,
        onSmallerText = viewModel::makeTextSmaller,
        onLargerText = viewModel::makeTextLarger,
        onToggleReadAloud = viewModel::toggleReadAloud,
        onPauseOrResume = viewModel::pauseOrResumeReadAloud,
        onVerseTapped = viewModel::readFromVerse,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderContent(
    state: ReaderUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSmallerText: () -> Unit,
    onLargerText: () -> Unit,
    onToggleReadAloud: () -> Unit,
    onPauseOrResume: () -> Unit,
    onVerseTapped: (Int) -> Unit,
) {
    val labels = state.translation.labels
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = labels.back)
                    }
                },
                actions = {
                    IconButton(onClick = onSmallerText, enabled = state.canShrinkText) {
                        Icon(Icons.Filled.TextDecrease, contentDescription = labels.smallerText)
                    }
                    IconButton(onClick = onLargerText, enabled = state.canGrowText) {
                        Icon(Icons.Filled.TextIncrease, contentDescription = labels.largerText)
                    }
                    FilledTonalIconToggleButton(
                        checked = state.isReadAloudActive,
                        onCheckedChange = { onToggleReadAloud() },
                    ) {
                        Icon(
                            if (state.isReadAloudActive) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (state.isReadAloudActive) labels.stopReading else labels.readAloud,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(Modifier.navigationBarsPadding()) {
                    if (state.isReadAloudActive) {
                        ReadAloudControls(
                            isPaused = state.speech == Speaker.Status.Paused,
                            pauseLabel = labels.pauseReading,
                            resumeLabel = labels.resumeReading,
                            stopLabel = labels.stop,
                            hint = labels.tapVerseHint,
                            onPauseOrResume = onPauseOrResume,
                            onStop = onToggleReadAloud,
                        )
                    }
                    ChapterNavigation(
                        previousLabel = labels.previous,
                        nextLabel = labels.next,
                        hasPrevious = state.hasPrevious,
                        hasNext = state.hasNext,
                        onPrevious = onPrevious,
                        onNext = onNext,
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        // A fresh scroll position for every chapter, so a new chapter always starts at verse 1.
        key(state.ref, state.translation) {
            VerseList(
                verses = state.verses,
                textSize = state.textSize,
                spokenVerse = state.spokenVerse,
                // Verses can only be tapped while read-aloud is on, to pick where it reads from.
                onVerseTapped = onVerseTapped.takeIf { state.isReadAloudActive },
                contentPadding = padding,
            )
        }
    }
}

@Composable
private fun VerseList(
    verses: List<String>,
    textSize: Float,
    spokenVerse: Int?,
    onVerseTapped: ((Int) -> Unit)?,
    contentPadding: PaddingValues,
) {
    val listState = rememberLazyListState()

    // Follow the voice: bring the verse being read into view when it is off screen or cut off.
    LaunchedEffect(spokenVerse) {
        val index = spokenVerse ?: return@LaunchedEffect
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        val fullyVisible = item != null &&
            item.offset >= 0 &&
            item.offset + item.size <= layout.viewportEndOffset - layout.afterContentPadding
        if (!fullyVisible) listState.animateScrollToItem(index)
    }

    val spokenBackground = MaterialTheme.colorScheme.primaryContainer
    val verseStyle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = textSize.sp,
        lineHeight = (textSize * 1.55f).sp,
        color = MaterialTheme.colorScheme.onBackground,
    )
    val numberStyle = SpanStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = (textSize * 0.7f).sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(verses) { index, verse ->
            val isSpoken = index == spokenVerse
            Text(
                text = buildAnnotatedString {
                    withStyle(numberStyle) { append("${index + 1}  ") }
                    append(verse)
                },
                style = if (isSpoken) verseStyle.copy(color = MaterialTheme.colorScheme.onPrimaryContainer) else verseStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSpoken) spokenBackground else Color.Transparent)
                    .then(if (onVerseTapped != null) Modifier.clickable { onVerseTapped(index) } else Modifier)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/** Shown while a chapter is being read aloud: pause or continue, stop, and a hint about tapping verses. */
@Composable
private fun ReadAloudControls(
    isPaused: Boolean,
    pauseLabel: String,
    resumeLabel: String,
    stopLabel: String,
    hint: String,
    onPauseOrResume: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(
                onClick = onPauseOrResume,
                modifier = Modifier.weight(1f).heightIn(min = 60.dp),
            ) {
                Icon(
                    if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isPaused) resumeLabel else pauseLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onStop,
                modifier = Modifier.weight(1f).heightIn(min = 60.dp),
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(6.dp))
                Text(stopLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ChapterNavigation(
    previousLabel: String,
    nextLabel: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = hasPrevious,
            modifier = Modifier.weight(1f).heightIn(min = 60.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(previousLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(
            onClick = onNext,
            enabled = hasNext,
            modifier = Modifier.weight(1f).heightIn(min = 60.dp),
        ) {
            Text(nextLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(28.dp))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ReaderPreview() {
    BibleTheme {
        ReaderContent(
            state = ReaderUiState(
                ref = ChapterRef(19, 23),
                translation = Translation.KJV,
                textSize = 22f,
                verses = listOf(
                    "The LORD is my shepherd; I shall not want.",
                    "He maketh me to lie down in green pastures: he leadeth me beside the still waters.",
                ),
                speech = Speaker.Status.Speaking,
                spokenVerse = 1,
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {}, onPrevious = {}, onNext = {}, onSmallerText = {}, onLargerText = {}, onToggleReadAloud = {},
            onPauseOrResume = {}, onVerseTapped = {},
        )
    }
}

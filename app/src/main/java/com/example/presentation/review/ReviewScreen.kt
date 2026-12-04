package com.example.presentation.review

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ReviewRating
import com.example.domain.model.ReviewSyncState
import com.example.presentation.components.AccountBadge
import com.example.presentation.components.AccountFilterRow
import com.example.presentation.components.EmptyStateCard
import com.example.ui.theme.LocalFusionColors

@Composable
fun ReviewScreen(
    deckIdFilter: String? = null,
    onOpenProfiles: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val fusionColors = LocalFusionColors.current

    LaunchedEffect(deckIdFilter) {
        viewModel.applyDeckFilter(deckIdFilter)
    }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    val currentCard = state.currentCard

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (currentCard != null) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::openNewQuickNoteSheet,
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_quick_note)
                        )
                    },
                    text = { Text(stringResource(R.string.action_quick_note)) },
                    modifier = Modifier.testTag("quick_note_fab")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 700.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccountFilterRow(
                    selectedFilter = state.activeFilter,
                    onFilterSelected = viewModel::setAccountFilter
                )

                val total = state.totalInitialCount.coerceAtLeast(1)
                val progress = (state.reviewedInSession.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.queue.size} remaining · ${state.reviewedInSession} done",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("review_progress_text")
                    )
                    if (state.deckFilterId != null) {
                        Text(
                            text = "Deck Filter Active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { viewModel.applyDeckFilter(null) }
                                .padding(4.dp)
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(MaterialTheme.shapes.small)
                )

                if (currentCard == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.CheckCircle,
                            title = "Queue Complete!",
                            subtitle = "Every due card in this scope has been reviewed. You can sync AnkiDroid, import another deck, or replay local cards.",
                            actionLabel = "Replay Local Session",
                            onActionClick = viewModel::resetSessionQueue
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onOpenProfiles,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Manage Profiles & Imports")
                        }
                    }
                } else {
                    // Main Distraction-Free Flashcard Surface
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clickable { viewModel.toggleRevealBack() }
                            .testTag("flashcard_stage_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Metadata Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AccountBadge(accountSlot = currentCard.accountSlot)
                                    Text(
                                        text = currentCard.deckName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("review_deck_name")
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = when (currentCard.reviewSyncState) {
                                            ReviewSyncState.SYNCED -> "Due · Synced"
                                            ReviewSyncState.PENDING_ANKIDROID -> "Due · Pending AnkiDroid"
                                            ReviewSyncState.LOCAL_ONLY -> "Due · Local"
                                            ReviewSyncState.UNAVAILABLE_SOURCE -> "Source Unavailable"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // Preserved Anki Scheduling Metadata Row
                            Text(
                                text = "Anki Schedule · Ivl ${currentCard.originalAnkiIntervalDays}d · Ease ${currentCard.originalAnkiEaseFactor / 10}% · Reps ${currentCard.originalAnkiReps}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                            // Front Content
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "FRONT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = currentCard.frontContent,
                                    style = MaterialTheme.typography.headlineSmall,
                                    modifier = Modifier.testTag("flashcard_front_text")
                                )
                            }

                            if (currentCard.tags.isNotBlank()) {
                                Text(
                                    text = "#${currentCard.tags.replace(" ", " #")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            // Tap-to-Reveal Back Content + Quick Notes
                            AnimatedVisibility(
                                visible = state.isBackRevealed,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    Text(
                                        text = "BACK",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = currentCard.backContent,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.testTag("flashcard_back_text")
                                    )

                                    if (currentCard.quickNotes.isNotEmpty()) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                        Text(
                                            text = "QUICK NOTES (${currentCard.quickNotes.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        currentCard.quickNotes.forEach { note ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                                                shape = MaterialTheme.shapes.medium,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("quick_note_item_${note.noteId}")
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(12.dp),
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = note.content,
                                                            style = MaterialTheme.typography.bodyMedium
                                                        )
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text(
                                                            text = "Status: ${note.ankiSyncStatus.name.replace('_', ' ')}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            viewModel.openEditQuickNoteSheet(note.noteId, note.content)
                                                        },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Edit,
                                                            contentDescription = "Edit quick note"
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { viewModel.deleteQuickNote(note.noteId) },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Delete quick note"
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (!state.isBackRevealed) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Tap card or press Show Answer to reveal back",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Rating Bar or Show Answer CTA (leaves space for FAB)
                    if (!state.isBackRevealed) {
                        Button(
                            onClick = viewModel::revealBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 72.dp)
                                .height(52.dp)
                                .testTag("show_answer_button")
                        ) {
                            Icon(Icons.Rounded.Visibility, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_show_answer))
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 64.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RatingActionButton(
                                label = stringResource(R.string.rating_again),
                                containerColor = fusionColors.ratingAgain,
                                enabled = !state.isSubmittingReview,
                                onClick = { viewModel.submitRating(ReviewRating.AGAIN) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rating_again_button")
                            )
                            RatingActionButton(
                                label = stringResource(R.string.rating_hard),
                                containerColor = fusionColors.ratingHard,
                                enabled = !state.isSubmittingReview,
                                onClick = { viewModel.submitRating(ReviewRating.HARD) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rating_hard_button")
                            )
                            RatingActionButton(
                                label = stringResource(R.string.rating_good),
                                containerColor = fusionColors.ratingGood,
                                enabled = !state.isSubmittingReview,
                                onClick = { viewModel.submitRating(ReviewRating.GOOD) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rating_good_button")
                            )
                            RatingActionButton(
                                label = stringResource(R.string.rating_easy),
                                containerColor = fusionColors.ratingEasy,
                                enabled = !state.isSubmittingReview,
                                onClick = { viewModel.submitRating(ReviewRating.EASY) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rating_easy_button")
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.isQuickNoteSheetOpen && currentCard != null) {
        QuickNoteBottomSheet(
            initialText = state.editingNoteText,
            isEditing = state.editingNoteId != null,
            cardFrontPreview = currentCard.frontContent,
            onDismiss = viewModel::closeQuickNoteSheet,
            onSave = viewModel::saveQuickNote
        )
    }
}

@Composable
private fun RatingActionButton(
    label: String,
    containerColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color.White
        ),
        shape = MaterialTheme.shapes.small,
        modifier = modifier.height(50.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

package com.example.presentation.home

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.AccountSlot
import com.example.domain.model.UiState
import com.example.presentation.components.AccountBadge
import com.example.presentation.components.AccountFilterRow
import com.example.presentation.components.EmptyStateCard
import com.example.presentation.components.SyncStatusBanner
import com.example.ui.theme.LocalFusionColors

@Composable
fun HomeScreen(
    onStartReview: () -> Unit,
    onOpenProfiles: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    when (val ui = state) {
        is UiState.Loading -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
            }
        }
        is UiState.Error -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStateCard(
                    icon = Icons.Rounded.Style,
                    title = "Dashboard Unavailable",
                    subtitle = ui.message
                )
            }
        }
        is UiState.Success -> {
            val data = ui.data
            val fusionColors = LocalFusionColors.current
            val totalGoal = (data.stats.totalDueCount + data.stats.reviewedTodayCount).coerceAtLeast(1)
            val progressFraction = (data.stats.reviewedTodayCount.toFloat() / totalGoal.toFloat()).coerceIn(0f, 1f)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Unified Study Queue",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Account A & Account B merged into one focused session",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Hero Summary & Quick Start Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${data.stats.totalDueCount}",
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("home_total_due_count")
                                    )
                                    Text(
                                        text = "Total Due Cards",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${data.stats.reviewedTodayCount}",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.testTag("home_reviewed_today_count")
                                    )
                                    Text(
                                        text = "Reviewed Today",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(MaterialTheme.shapes.small)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = fusionColors.accountAContainer.copy(alpha = 0.7f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        AccountBadge(accountSlot = AccountSlot.ACCOUNT_A)
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "${data.stats.accountADueCount} due",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = fusionColors.accountA,
                                            modifier = Modifier.testTag("home_account_a_due")
                                        )
                                    }
                                }

                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = fusionColors.accountBContainer.copy(alpha = 0.7f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        AccountBadge(accountSlot = AccountSlot.ACCOUNT_B)
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "${data.stats.accountBDueCount} due",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = fusionColors.accountB,
                                            modifier = Modifier.testTag("home_account_b_due")
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    if (data.stats.totalDueCount > 0) onStartReview() else onOpenProfiles()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("quick_start_review_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (data.stats.totalDueCount > 0) {
                                        stringResource(R.string.action_quick_start)
                                    } else {
                                        "Connect Profiles or Import Cards"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                // Queue filter
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Active Queue Scope",
                            style = MaterialTheme.typography.titleMedium
                        )
                        AccountFilterRow(
                            selectedFilter = data.activeFilter,
                            onFilterSelected = viewModel::setFilter
                        )
                    }
                }

                // Sync status banner
                item {
                    SyncStatusBanner(
                        pendingCount = data.stats.pendingSyncOperations,
                        isSyncing = data.isSyncing,
                        lastSyncMessage = data.lastSyncMessage,
                        onSyncClick = viewModel::triggerManualSync
                    )
                }

                // Recent activity
                item {
                    Text(
                        text = "Recent Reviews",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                if (data.recentReviews.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.AutoStories,
                            title = "No reviews recorded today",
                            subtitle = "Tap Quick Start Review or import an .apkg / .csv deck in Profiles to begin.",
                            actionLabel = "Go to Profiles",
                            onActionClick = onOpenProfiles
                        )
                    }
                } else {
                    items(data.recentReviews, key = { it.reviewId }) { review ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AccountBadge(accountSlot = AccountSlot.fromId(review.accountId))
                                    Column {
                                        Text(
                                            text = "Rated ${review.rating.label}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (review.isSyncedToAnkiDroid) "Synced with AnkiDroid" else "Local Companion Review",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = "${review.timeTakenMs / 1000}s",
                                    style = MaterialTheme.typography.labelMedium,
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

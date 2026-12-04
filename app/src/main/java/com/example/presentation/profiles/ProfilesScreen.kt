package com.example.presentation.profiles

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.anki.AnkiDroidProvider
import com.example.domain.model.AccountSlot
import com.example.domain.model.AnkiProfile
import com.example.domain.model.UiState
import com.example.presentation.components.AccountBadge
import com.example.presentation.components.EmptyStateCard

@Composable
fun ProfilesScreen(
    viewModel: ProfilesViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingFileSlot by remember { mutableStateOf<AccountSlot?>(null) }
    var pendingAnkiSyncSlot by remember { mutableStateOf<AccountSlot?>(null) }
    var renameTarget by remember { mutableStateOf<AnkiProfile?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val slot = pendingFileSlot
        pendingFileSlot = null
        if (uri != null && slot != null) {
            viewModel.importFileForAccount(slot, uri)
        }
    }

    val ankiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val slot = pendingAnkiSyncSlot
        pendingAnkiSyncSlot = null
        viewModel.refreshAnkiDroidStatus()
        if (granted && slot != null) {
            viewModel.syncFromAnkiDroid(slot)
        }
    }

    LaunchedEffect(state) {
        val success = state as? UiState.Success ?: return@LaunchedEffect
        val msg = success.data.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when (val ui = state) {
            is UiState.Loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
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
                        .padding(innerPadding)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Rounded.Info,
                        title = "Profiles Error",
                        subtitle = ui.message
                    )
                }
            }
            is UiState.Success -> {
                val data = ui.data
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .widthIn(max = 720.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Anki Profiles",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                text = "Connect Account A & Account B independently via AnkiDroid or .apkg/.csv files.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Explicit AnkiDroid ContentProvider capability & limitation notice
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = if (data.isAnkiDroidInstalled) {
                                            "AnkiDroid Detected · API ${if (data.hasAnkiDroidPermission) "Granted" else "Permission Required"}"
                                        } else {
                                            "AnkiDroid Not Installed (Offline Import Ready)"
                                        },
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "AnkiDroid's ContentProvider (content://com.ichi2.anki.flashcards) serves one active profile at a time and requires granting READ_WRITE_DATABASE at runtime plus enabling AnkiDroid API access. Use .apkg or .csv import for your second independent profile.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    items(data.profiles, key = { it.accountId }) { profile ->
                        val slot = AccountSlot.fromId(profile.accountId)
                        val isBusy = data.isImportingAccount == slot

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_card_${slot.id.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AccountBadge(accountSlot = slot)
                                        Text(
                                            text = profile.displayName,
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                    }
                                    IconButton(
                                        onClick = { renameTarget = profile },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Rename ${profile.displayName}"
                                        )
                                    }
                                }

                                Text(
                                    text = "Source: ${profile.sourceType.name} · ${profile.totalCardsImported} cards cached" +
                                        (profile.ankiDroidProfileTag?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            if (data.hasAnkiDroidPermission) {
                                                viewModel.syncFromAnkiDroid(slot)
                                            } else {
                                                pendingAnkiSyncSlot = slot
                                                ankiPermissionLauncher.launch(AnkiDroidProvider.PERMISSION_READ_WRITE_DATABASE)
                                            }
                                        },
                                        enabled = !isBusy && data.isAnkiDroidInstalled,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("sync_ankidroid_${slot.id.lowercase()}")
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("AnkiDroid")
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            pendingFileSlot = slot
                                            filePickerLauncher.launch(arrayOf("*/*"))
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("import_file_${slot.id.lowercase()}")
                                    ) {
                                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(".apkg / .csv")
                                    }
                                }

                                // Explicit consent toggle before uploading entire Anki collection to Firestore
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Cloud Collection Backup Consent",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = "Allow syncing full card content for this profile to your private Firestore vault",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Switch(
                                        checked = profile.collectionUploadConsent,
                                        onCheckedChange = { checked ->
                                            viewModel.updateProfile(slot, profile.displayName, checked)
                                        },
                                        modifier = Modifier.testTag("consent_switch_${slot.id.lowercase()}")
                                    )
                                }

                                if (profile.isConnected) {
                                    TextButton(
                                        onClick = { viewModel.disconnectAccount(slot) },
                                        modifier = Modifier
                                            .align(Alignment.End)
                                            .testTag("disconnect_${slot.id.lowercase()}")
                                    ) {
                                        Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Clear Profile Slot")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var nameDraft by remember(target.accountId) { mutableStateOf(target.displayName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${AccountSlot.fromId(target.accountId).defaultLabel}") },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { if (it.length <= 48) nameDraft = it },
                    label = { Text("Profile Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateProfile(
                            AccountSlot.fromId(target.accountId),
                            nameDraft,
                            target.collectionUploadConsent
                        )
                        renameTarget = null
                    },
                    enabled = nameDraft.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

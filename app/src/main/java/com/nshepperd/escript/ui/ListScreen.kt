package com.nshepperd.escript.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.nshepperd.escript.data.Bucket
import com.nshepperd.escript.data.Script
import com.nshepperd.escript.data.ScriptStatus
import com.nshepperd.escript.data.bucket
import com.nshepperd.escript.sms.SmsReader

private val TABS = listOf(
    Bucket.ACTIVE to "Active",
    Bucket.ARCHIVED to "Archived",
    Bucket.COMPLETED to "Completed",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    vm: ScriptsViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenScript: (String) -> Unit,
    onOpenImport: () -> Unit,
) {
    val context = LocalContext.current
    val scripts by vm.scripts.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var fabExpanded by remember { mutableStateOf(false) }

    val byBucket = scripts.groupBy { it.status.bucket() }
    val bucket = TABS[tab].first
    val visible = byBucket[bucket].orEmpty()
    val selectionMode = selected.isNotEmpty()

    // Remove the selections that are not visible (tab change, archive, delete).
    LaunchedEffect(visible) {
        selected = selected.intersect(visible.map { it.token }.toSet())
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) vm.importFromSms(explicit = true)
    }

    // Import from SMS on open, if the permission is granted.
    LaunchedEffect(Unit) {
        if (SmsReader.hasPermission(context)) vm.importFromSms(explicit = false)
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { vm.importText(it, source = "qr") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("${selected.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            val urls = visible.filter { it.token in selected }
                                .joinToString("\n") { it.url }
                            shareText(context, urls)
                            selected = emptySet()
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share selected")
                        }
                        if (bucket == Bucket.ARCHIVED) {
                            IconButton(onClick = {
                                vm.setStatus(selected, ScriptStatus.ACTIVE)
                                selected = emptySet()
                            }) {
                                Icon(Icons.Default.Unarchive, contentDescription = "Unarchive selected")
                            }
                        } else {
                            IconButton(onClick = {
                                vm.setStatus(selected, ScriptStatus.ARCHIVED)
                                selected = emptySet()
                            }) {
                                Icon(Icons.Default.Archive, contentDescription = "Archive selected")
                            }
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("eScripts") },
                    actions = {
                        if (vm.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(16.dp))
                        }
                        IconButton(onClick = {
                            if (SmsReader.hasPermission(context)) {
                                vm.importFromSms(explicit = true)
                            } else {
                                smsPermissionLauncher.launch(Manifest.permission.READ_SMS)
                            }
                        }) {
                            Icon(Icons.Default.Sms, contentDescription = "Import from SMS")
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (fabExpanded) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            fabExpanded = false
                            scanLauncher.launch(scanOptions())
                        },
                        icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                        text = { Text("Scan QR code") },
                    )
                    Spacer(Modifier.height(12.dp))
                    ExtendedFloatingActionButton(
                        onClick = {
                            fabExpanded = false
                            onOpenImport()
                        },
                        icon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                        text = { Text("Paste links or tokens") },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                FloatingActionButton(onClick = { fabExpanded = !fabExpanded }) {
                    Icon(
                        if (fabExpanded) Icons.Default.Close else Icons.Default.Add,
                        contentDescription = "Add script",
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            PrimaryTabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { i, (b, title) ->
                    Tab(
                        selected = tab == i,
                        onClick = {
                            tab = i
                            selected = emptySet()
                        },
                        text = { Text("$title (${byBucket[b].orEmpty().size})") },
                    )
                }
            }
            if (visible.isEmpty()) {
                EmptyState(bucket)
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visible, key = { it.token }) { script ->
                        ScriptCard(
                            script = script,
                            selected = script.token in selected,
                            onClick = {
                                if (selectionMode) {
                                    selected = toggle(selected, script.token)
                                } else {
                                    onOpenScript(script.token)
                                }
                            },
                            onLongClick = { selected = toggle(selected, script.token) },
                        )
                    }
                }
            }
        }
    }
}

private fun toggle(set: Set<String>, token: String): Set<String> =
    if (token in set) set - token else set + token

private fun scanOptions(): ScanOptions = ScanOptions().apply {
    setDesiredBarcodeFormats(ScanOptions.QR_CODE, ScanOptions.CODE_128)
    setPrompt("Scan an eScript QR code or barcode")
    setBeepEnabled(false)
    setOrientationLocked(false)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScriptCard(
    script: Script,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = if (selected) {
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            )
        } else {
            CardDefaults.elevatedCardColors()
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    script.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = listOfNotNull(
                    script.genericName.takeIf { script.brandName != null },
                    script.strength,
                    script.form,
                    script.quantity?.let { "×$it" },
                ).joinToString(" · ")
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "Added ${formatDate(script.addedAt)} · ${script.source}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            StatusChip(script.status)
        }
    }
}

@Composable
private fun EmptyState(bucket: Bucket) {
    val text = when (bucket) {
        Bucket.ACTIVE ->
            "No active scripts.\n\nImport from SMS with the message icon above, " +
                "or use + to scan a QR code or paste eScript links."
        Bucket.ARCHIVED -> "Nothing archived.\n\nLong-press a script to select and archive it."
        Bucket.COMPLETED ->
            "Nothing completed yet.\n\nScripts move here automatically once they are " +
                "dispensed, expired or cancelled."
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(32.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

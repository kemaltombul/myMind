package com.mymind.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mymind.app.core.BulkPasteMode
import com.mymind.app.core.Category
import com.mymind.app.core.DefaultCategory
import com.mymind.app.core.Entry
import com.mymind.app.core.SyncStatus

private sealed interface MainDialogState {
    data object AddEntry : MainDialogState
    data class EditEntry(val entry: Entry) : MainDialogState
    data object NewCategory : MainDialogState
    data class RenameCategory(val category: Category) : MainDialogState
    data class DeleteCategory(val category: Category) : MainDialogState
}

private fun isBuiltInCategory(category: Category): Boolean {
    return category.isDefault || category.id in DefaultCategory.allIds
}

@Composable
fun MainScreen(
    uiState: MyMindUiState,
    onOpenSettings: () -> Unit,
    onSetWallpaper: () -> Unit,
    onNextWallpaper: () -> Unit,
    onSyncNow: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAddEntry: (text: String, categoryId: String, onSuccess: () -> Unit) -> Unit,
    onAddBulk: (rawText: String, mode: BulkPasteMode, categoryId: String, onComplete: (Int) -> Unit) -> Unit,
    onUpdateEntry: (id: String, text: String, categoryId: String, onSuccess: () -> Unit) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onUndoDelete: () -> Unit,
    onClearUndo: () -> Unit,
    onAddCategory: (name: String, onSuccess: (Category) -> Unit) -> Unit,
    onRenameCategory: (id: String, name: String, onSuccess: () -> Unit) -> Unit,
    onDeleteCategory: (id: String, onSuccess: () -> Unit) -> Unit,
    onDismissError: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var activeDialog by remember { mutableStateOf<MainDialogState?>(null) }
    val latestUndoEntryId by rememberUpdatedState(uiState.undoDeletedEntry?.id)

    LaunchedEffect(uiState.undoDeletedEntry?.id) {
        val deleted = uiState.undoDeletedEntry ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        val result = snackbarHostState.showSnackbar(
            message = "Entry deleted",
            actionLabel = "Undo",
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) {
            onUndoDelete()
        } else if (latestUndoEntryId == deleted.id) {
            onClearUndo()
        }
    }

    Scaffold(
        containerColor = MyMindColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        ),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.ime.exclude(WindowInsets.navigationBars)
                )
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MyMindColors.SurfaceElevated,
                    contentColor = MyMindColors.PrimaryText,
                    actionColor = MyMindColors.Accent
                )
            }
        },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MyMindColors.Background)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                        )
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "myMind",
                        style = MaterialTheme.typography.titleLarge,
                        color = MyMindColors.PrimaryText,
                        modifier = Modifier.weight(1f)
                    )

                    SyncStatusPill(
                        status = uiState.syncStatus,
                        onClick = {
                            when (uiState.syncStatus) {
                                SyncStatus.NotConfigured, is SyncStatus.Error -> onOpenSettings()
                                is SyncStatus.Idle, SyncStatus.OfflineSavedLocally -> onSyncNow()
                                SyncStatus.Syncing -> Unit
                            }
                        }
                    )

                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Settings",
                            tint = MyMindColors.PrimaryText
                        )
                    }
                }
                HorizontalDivider(color = MyMindColors.BorderSubtle)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { activeDialog = MainDialogState.AddEntry },
                containerColor = MyMindColors.PrimaryText,
                contentColor = MyMindColors.OnAccent
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Add entry"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            WallpaperStatusBanner(
                isActive = uiState.isWallpaperActive,
                currentEntry = uiState.currentWallpaperEntry,
                onSetWallpaper = onSetWallpaper,
                onNextWallpaper = onNextWallpaper,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            val bannerError = uiState.errorMessage?.takeIf { it.isNotBlank() }
                ?: (uiState.syncStatus as? SyncStatus.Error)?.message?.takeIf { it.isNotBlank() }

            if (bannerError != null) {
                Spacer(modifier = Modifier.height(10.dp))
                ErrorBanner(
                    message = bannerError,
                    isLocalError = !uiState.errorMessage.isNullOrBlank(),
                    onOpenSettings = onOpenSettings,
                    onDismiss = onDismissError,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            CategoryFilterBar(
                categories = uiState.categories,
                selectedCategoryId = uiState.selectedCategoryId,
                counts = uiState.categoryCounts,
                onSelectCategory = onSelectCategory,
                onAddCategory = { activeDialog = MainDialogState.NewCategory },
                onRenameCategory = { category ->
                    activeDialog = MainDialogState.RenameCategory(category)
                },
                onDeleteCategory = { category ->
                    activeDialog = MainDialogState.DeleteCategory(category)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            SearchBarField(
                query = uiState.searchQuery,
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MyMindColors.BorderSubtle)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    uiState.entries.isEmpty() -> {
                        EmptyCollectionState(modifier = Modifier.align(Alignment.Center))
                    }

                    uiState.filteredEntries.isEmpty() -> {
                        FilteredEmptyState(
                            searchQuery = uiState.searchQuery,
                            selectedCategoryName = uiState.selectedCategoryId?.let {
                                uiState.categoryName(it)
                            },
                            onClearSearch = { onSearchQueryChange("") },
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 12.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = uiState.filteredEntries,
                                key = { it.id }
                            ) { entry ->
                                EntryCard(
                                    entry = entry,
                                    categoryName = uiState.categoryName(entry.categoryId),
                                    onClick = { activeDialog = MainDialogState.EditEntry(entry) },
                                    onDelete = { onDeleteEntry(entry.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    when (val dialog = activeDialog) {
        MainDialogState.AddEntry -> {
            val defaultCatId = uiState.selectedCategoryId
                ?: DefaultCategory.SENTENCES_ID
            AddEntryDialog(
                categories = uiState.categories,
                initialCategoryId = defaultCatId,
                onDismiss = { activeDialog = null },
                onAddSingle = { text, categoryId ->
                    onAddEntry(text, categoryId) {
                        activeDialog = null
                    }
                },
                onAddBulk = { rawText, mode, categoryId ->
                    onAddBulk(rawText, mode, categoryId) { count ->
                        if (count > 0) {
                            activeDialog = null
                        }
                    }
                }
            )
        }

        is MainDialogState.EditEntry -> {
            EditEntryDialog(
                entry = dialog.entry,
                categories = uiState.categories,
                onDismiss = { activeDialog = null },
                onSave = { text, categoryId ->
                    onUpdateEntry(dialog.entry.id, text, categoryId) {
                        activeDialog = null
                    }
                }
            )
        }

        MainDialogState.NewCategory -> {
            CategoryNameDialog(
                title = "New Category",
                confirmLabel = "Create",
                initialName = "",
                onDismiss = { activeDialog = null },
                onConfirm = { name ->
                    onAddCategory(name) { created ->
                        onSelectCategory(created.id)
                        activeDialog = null
                    }
                }
            )
        }

        is MainDialogState.RenameCategory -> {
            CategoryNameDialog(
                title = "Rename Category",
                confirmLabel = "Save",
                initialName = dialog.category.name,
                onDismiss = { activeDialog = null },
                onConfirm = { name ->
                    onRenameCategory(dialog.category.id, name) {
                        activeDialog = null
                    }
                }
            )
        }

        is MainDialogState.DeleteCategory -> {
            DeleteCategoryDialog(
                category = dialog.category,
                onDismiss = { activeDialog = null },
                onConfirmDelete = {
                    onDeleteCategory(dialog.category.id) {
                        activeDialog = null
                    }
                }
            )
        }

        null -> Unit
    }
}

@Composable
private fun WallpaperStatusBanner(
    isActive: Boolean,
    currentEntry: Entry?,
    onSetWallpaper: () -> Unit,
    onNextWallpaper: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MyMindColors.SurfaceCard,
        border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
    ) {
        if (isActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(MyMindColors.Success, CircleShape)
                        )
                        Text(
                            text = "Wallpaper Active",
                            style = MaterialTheme.typography.titleSmall,
                            color = MyMindColors.PrimaryText
                        )
                    }

                    Text(
                        text = currentEntry?.text ?: "Add lines to show them on your wallpaper.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MyMindColors.SecondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onNextWallpaper,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MyMindColors.PrimaryText
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Next",
                        color = MyMindColors.PrimaryText
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Live Wallpaper Inactive",
                        style = MaterialTheme.typography.titleSmall,
                        color = MyMindColors.PrimaryText
                    )
                    Text(
                        text = "Set myMind as your wallpaper to rotate lines each time your screen turns off.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MyMindColors.SecondaryText
                    )
                }

                Button(
                    onClick = onSetWallpaper,
                    colors = primaryButtonColors(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Wallpaper,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Set as Wallpaper")
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    isLocalError: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MyMindColors.Danger.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MyMindColors.Danger.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MyMindColors.Danger,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MyMindColors.PrimaryText,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isLocalError) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Dismiss error",
                        tint = MyMindColors.SecondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                TextButton(
                    onClick = onOpenSettings,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MyMindColors.Accent
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterBar(
    categories: List<Category>,
    selectedCategoryId: String?,
    counts: Map<String?, Int>,
    onSelectCategory: (String?) -> Unit,
    onAddCategory: () -> Unit,
    onRenameCategory: (Category) -> Unit,
    onDeleteCategory: (Category) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "all") {
            CategoryChip(
                title = "All",
                count = counts[null] ?: 0,
                selected = selectedCategoryId == null,
                isCustom = false,
                onClick = { onSelectCategory(null) },
                onRename = {},
                onDelete = {}
            )
        }

        items(
            items = categories,
            key = { it.id }
        ) { category ->
            val isCustom = !isBuiltInCategory(category)
            CategoryChip(
                title = category.name,
                count = counts[category.id] ?: 0,
                selected = selectedCategoryId == category.id,
                isCustom = isCustom,
                onClick = { onSelectCategory(category.id) },
                onRename = { onRenameCategory(category) },
                onDelete = { onDeleteCategory(category) }
            )
        }

        item(key = "add-category") {
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onAddCategory),
                shape = RoundedCornerShape(999.dp),
                color = MyMindColors.SurfaceCard,
                border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MyMindColors.SecondaryText
                    )
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelMedium,
                        color = MyMindColors.SecondaryText
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryChip(
    title: String,
    count: Int,
    selected: Boolean,
    isCustom: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (isCustom) {
                        { menuExpanded = true }
                    } else {
                        null
                    }
                ),
            shape = RoundedCornerShape(999.dp),
            color = if (selected) MyMindColors.SurfaceElevated else MyMindColors.SurfaceCard,
            border = BorderStroke(
                width = 1.dp,
                color = if (selected) MyMindColors.Accent.copy(alpha = 0.65f) else MyMindColors.BorderSubtle
            )
        ) {
            Row(
                modifier = Modifier.padding(
                    start = 12.dp,
                    end = if (isCustom && selected) 6.dp else 12.dp,
                    top = 7.dp,
                    bottom = 7.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MyMindColors.PrimaryText else MyMindColors.SecondaryText,
                    maxLines = 1
                )
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MyMindColors.PrimaryText.copy(alpha = 0.85f) else MyMindColors.MutedText
                )
                if (isCustom && selected) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Manage $title",
                            modifier = Modifier.size(14.dp),
                            tint = MyMindColors.PrimaryText
                        )
                    }
                }
            }
        }

        if (isCustom) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MyMindColors.SurfaceElevated
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Rename Category",
                            color = MyMindColors.PrimaryText
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Delete Category",
                            color = MyMindColors.Danger
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun SearchBarField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(
                text = "Search entries…",
                color = MyMindColors.MutedText
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MyMindColors.MutedText,
                modifier = Modifier.size(18.dp)
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = MyMindColors.SecondaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        colors = myMindTextFieldColors(),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun EntryCard(
    entry: Entry,
    categoryName: String,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MyMindColors.SurfaceCard,
        border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MyMindColors.PrimaryText,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MyMindColors.SurfaceElevated
                ) {
                    Text(
                        text = categoryName,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MyMindColors.SecondaryText,
                        maxLines = 1
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete entry",
                    tint = MyMindColors.MutedText,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyCollectionState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.FormatQuote,
            contentDescription = null,
            tint = MyMindColors.MutedText,
            modifier = Modifier.size(30.dp)
        )
        Text(
            text = "No sentences yet. Tap + to add your first line.",
            style = MaterialTheme.typography.bodyMedium,
            color = MyMindColors.SecondaryText,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FilteredEmptyState(
    searchQuery: String,
    selectedCategoryName: String?,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trimmedQuery = searchQuery.trim()
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (trimmedQuery.isNotEmpty()) {
                "No entries matching \"$trimmedQuery\"."
            } else {
                "No entries in ${selectedCategoryName ?: "this category"} yet."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MyMindColors.SecondaryText,
            textAlign = TextAlign.Center
        )

        if (trimmedQuery.isNotEmpty()) {
            OutlinedButton(
                onClick = onClearSearch,
                border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                shape = RoundedCornerShape(9.dp)
            ) {
                Text("Clear Search", color = MyMindColors.PrimaryText)
            }
        }
    }
}

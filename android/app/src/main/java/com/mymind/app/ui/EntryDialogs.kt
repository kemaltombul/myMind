package com.mymind.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mymind.app.core.BulkPasteMode
import com.mymind.app.core.BulkPasteParser
import com.mymind.app.core.Category
import com.mymind.app.core.DefaultCategory
import com.mymind.app.core.Entry

private enum class AddEntryTab {
    SINGLE,
    BULK_PASTE
}

@Composable
fun AddEntryDialog(
    categories: List<Category>,
    initialCategoryId: String,
    onDismiss: () -> Unit,
    onAddSingle: (text: String, categoryId: String) -> Unit,
    onAddBulk: (rawText: String, mode: BulkPasteMode, categoryId: String) -> Unit
) {
    val resolvedInitialCategory = remember(categories, initialCategoryId) {
        if (categories.any { it.id == initialCategoryId }) {
            initialCategoryId
        } else {
            categories.firstOrNull { it.id == DefaultCategory.SENTENCES_ID }?.id
                ?: categories.firstOrNull()?.id
                ?: DefaultCategory.SENTENCES_ID
        }
    }

    var activeTab by rememberSaveable { mutableStateOf(AddEntryTab.SINGLE) }
    var selectedCategoryId by rememberSaveable(resolvedInitialCategory) {
        mutableStateOf(resolvedInitialCategory)
    }
    var singleText by rememberSaveable { mutableStateOf("") }
    var bulkText by rememberSaveable { mutableStateOf("") }
    var bulkMode by rememberSaveable { mutableStateOf(BulkPasteMode.BY_LINE) }

    val canSubmitSingle = singleText.trim().isNotEmpty()
    val parsedBulkItems = remember(bulkText, bulkMode) {
        BulkPasteParser.parse(bulkText, bulkMode)
    }
    val parsedBulkCount = parsedBulkItems.size

    ModalCardDialog(
        title = "Add Entry",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AddTabSwitcher(
                activeTab = activeTab,
                onSelect = { activeTab = it }
            )

            Text(
                text = "Category",
                style = MaterialTheme.typography.labelMedium,
                color = MyMindColors.SecondaryText
            )
            CategorySelectorRow(
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                onSelect = { selectedCategoryId = it }
            )

            when (activeTab) {
                AddEntryTab.SINGLE -> {
                    OutlinedTextField(
                        value = singleText,
                        onValueChange = { singleText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                text = "Write a sentence, idiom, or lyric…",
                                color = MyMindColors.MutedText
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        colors = myMindTextFieldColors(),
                        shape = RoundedCornerShape(10.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", color = MyMindColors.SecondaryText)
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Button(
                            onClick = {
                                if (canSubmitSingle) {
                                    onAddSingle(singleText, selectedCategoryId)
                                }
                            },
                            enabled = canSubmitSingle,
                            colors = primaryButtonColors()
                        ) {
                            Text("Add")
                        }
                    }
                }

                AddEntryTab.BULK_PASTE -> {
                    Text(
                        text = "Split Mode",
                        style = MaterialTheme.typography.labelMedium,
                        color = MyMindColors.SecondaryText
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BulkModeOptionRow(
                            title = "One per line",
                            selected = bulkMode == BulkPasteMode.BY_LINE,
                            onClick = { bulkMode = BulkPasteMode.BY_LINE }
                        )
                        BulkModeOptionRow(
                            title = "Separated by blank lines (lyrics)",
                            selected = bulkMode == BulkPasteMode.BY_BLANK_LINE,
                            onClick = { bulkMode = BulkPasteMode.BY_BLANK_LINE }
                        )
                    }

                    OutlinedTextField(
                        value = bulkText,
                        onValueChange = { bulkText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                text = if (bulkMode == BulkPasteMode.BY_LINE) {
                                    "Paste lines here — each non-empty line becomes an entry…"
                                } else {
                                    "Paste multi-line lyrics here — separate entries with a blank line…"
                                },
                                color = MyMindColors.MutedText
                            )
                        },
                        minLines = 4,
                        maxLines = 8,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        colors = myMindTextFieldColors(),
                        shape = RoundedCornerShape(10.dp)
                    )

                    Text(
                        text = if (parsedBulkCount == 1) {
                            "1 entry ready to add"
                        } else {
                            "$parsedBulkCount entries ready to add"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (parsedBulkCount > 0) MyMindColors.SecondaryText else MyMindColors.MutedText
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", color = MyMindColors.SecondaryText)
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        Button(
                            onClick = {
                                if (parsedBulkCount > 0) {
                                    onAddBulk(bulkText, bulkMode, selectedCategoryId)
                                }
                            },
                            enabled = parsedBulkCount > 0,
                            colors = primaryButtonColors()
                        ) {
                            Text(if (parsedBulkCount > 0) "Add $parsedBulkCount" else "Add Entries")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditEntryDialog(
    entry: Entry,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSave: (text: String, categoryId: String) -> Unit
) {
    val resolvedInitialCategory = remember(categories, entry.categoryId) {
        if (categories.any { it.id == entry.categoryId }) {
            entry.categoryId
        } else {
            categories.firstOrNull { it.id == DefaultCategory.SENTENCES_ID }?.id
                ?: categories.firstOrNull()?.id
                ?: DefaultCategory.SENTENCES_ID
        }
    }

    var text by rememberSaveable(entry.id) { mutableStateOf(entry.text) }
    var selectedCategoryId by rememberSaveable(entry.id) { mutableStateOf(resolvedInitialCategory) }
    val canSave = text.trim().isNotEmpty()

    ModalCardDialog(
        title = "Edit Entry",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Category",
                style = MaterialTheme.typography.labelMedium,
                color = MyMindColors.SecondaryText
            )
            CategorySelectorRow(
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                onSelect = { selectedCategoryId = it }
            )

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 7,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences
                ),
                colors = myMindTextFieldColors(),
                shape = RoundedCornerShape(10.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = MyMindColors.SecondaryText)
                }
                Spacer(modifier = Modifier.size(8.dp))
                Button(
                    onClick = {
                        if (canSave) {
                            onSave(text, selectedCategoryId)
                        }
                    },
                    enabled = canSave,
                    colors = primaryButtonColors()
                ) {
                    Text("Save")
                }
            }
        }
    }
}

@Composable
fun CategoryNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    onDismiss: () -> Unit,
    onConfirm: (name: String) -> Unit
) {
    var name by rememberSaveable(title, initialName) { mutableStateOf(initialName) }
    val canConfirm = name.trim().isNotEmpty()

    ModalCardDialog(
        title = title,
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text("Category name", color = MyMindColors.MutedText)
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (canConfirm) {
                            onConfirm(name)
                        }
                    }
                ),
                colors = myMindTextFieldColors(),
                shape = RoundedCornerShape(10.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = MyMindColors.SecondaryText)
                }
                Spacer(modifier = Modifier.size(8.dp))
                Button(
                    onClick = {
                        if (canConfirm) {
                            onConfirm(name)
                        }
                    },
                    enabled = canConfirm,
                    colors = primaryButtonColors()
                ) {
                    Text(confirmLabel)
                }
            }
        }
    }
}

@Composable
fun DeleteCategoryDialog(
    category: Category,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MyMindColors.SurfaceCard,
        titleContentColor = MyMindColors.PrimaryText,
        textContentColor = MyMindColors.SecondaryText,
        title = {
            Text(
                text = "Delete Category?",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = "Delete \"${category.name}\"? Its entries will move to Sentences.",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MyMindColors.SecondaryText)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MyMindColors.Danger,
                    contentColor = Color.White
                )
            ) {
                Text("Delete Category")
            }
        }
    )
}

@Composable
private fun ModalCardDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MyMindColors.SurfaceCard,
                border = BorderStroke(1.dp, MyMindColors.BorderStrong)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 640.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MyMindColors.PrimaryText
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    content()
                }
            }
        }
    }
}

@Composable
private fun AddTabSwitcher(
    activeTab: AddEntryTab,
    onSelect: (AddEntryTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MyMindColors.Background,
        border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AddTabPill(
                label = "Single Entry",
                selected = activeTab == AddEntryTab.SINGLE,
                onClick = { onSelect(AddEntryTab.SINGLE) },
                modifier = Modifier.weight(1f)
            )
            AddTabPill(
                label = "Bulk Paste",
                selected = activeTab == AddEntryTab.BULK_PASTE,
                onClick = { onSelect(AddEntryTab.BULK_PASTE) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun AddTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) MyMindColors.SurfaceElevated else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MyMindColors.PrimaryText else MyMindColors.SecondaryText
        )
    }
}

@Composable
private fun CategorySelectorRow(
    categories: List<Category>,
    selectedCategoryId: String,
    onSelect: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(categories, key = { it.id }) { category ->
            val selected = category.id == selectedCategoryId
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { onSelect(category.id) },
                shape = RoundedCornerShape(999.dp),
                color = if (selected) MyMindColors.SurfaceElevated else MyMindColors.Background,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) MyMindColors.Accent.copy(alpha = 0.7f) else MyMindColors.BorderSubtle
                )
            ) {
                Text(
                    text = category.name,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MyMindColors.PrimaryText else MyMindColors.SecondaryText,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BulkModeOptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MyMindColors.SurfaceElevated else MyMindColors.Background,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MyMindColors.Accent.copy(alpha = 0.5f) else MyMindColors.BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (selected) {
                    Icons.Outlined.RadioButtonChecked
                } else {
                    Icons.Outlined.RadioButtonUnchecked
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (selected) MyMindColors.Accent else MyMindColors.MutedText
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MyMindColors.PrimaryText else MyMindColors.SecondaryText
            )
        }
    }
}

@Composable
fun myMindTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MyMindColors.PrimaryText,
    unfocusedTextColor = MyMindColors.PrimaryText,
    focusedContainerColor = MyMindColors.SurfaceElevated,
    unfocusedContainerColor = MyMindColors.SurfaceElevated,
    focusedBorderColor = MyMindColors.Accent.copy(alpha = 0.65f),
    unfocusedBorderColor = MyMindColors.BorderSubtle,
    cursorColor = MyMindColors.Accent
)

@Composable
fun primaryButtonColors() = ButtonDefaults.buttonColors(
    containerColor = MyMindColors.PrimaryText,
    contentColor = MyMindColors.OnAccent,
    disabledContainerColor = MyMindColors.SurfaceElevated,
    disabledContentColor = MyMindColors.MutedText
)

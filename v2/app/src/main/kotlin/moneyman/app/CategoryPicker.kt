package moneyman.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun CategoryPicker(
    selected: String?,
    categories: List<Pair<String, String>>,
    emptyLabel: String,
    choose: (String?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = categories.firstOrNull { it.first == selected }?.second ?: emptyLabel
    OutlinedButton(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Category", style = MaterialTheme.typography.labelSmall)
            Text(selectedLabel, style = MaterialTheme.typography.bodyLarge)
        }
        Text("▾")
    }

    if (open) {
        var query by rememberSaveable { mutableStateOf("") }
        val matches = remember(categories, query) {
            categories.filter { (_, name) -> name.contains(query.trim(), ignoreCase = true) }
                .sortedBy { (_, name) -> name.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Choose category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search categories") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = if (query.isNotEmpty()) {
                            { TextButton(onClick = { query = "" }) { Text("Clear") } }
                        } else null,
                    )
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp).selectableGroup()) {
                        if (query.isBlank()) {
                            item {
                                CategoryOption(emptyLabel, selected == null) {
                                    choose(null)
                                    open = false
                                }
                            }
                        }
                        items(matches, key = { it.first }) { (id, name) ->
                            CategoryOption(name, selected == id) {
                                choose(id)
                                open = false
                            }
                        }
                        if (matches.isEmpty()) {
                            item {
                                Text(
                                    if (query.isBlank()) "No categories available." else "No matching categories.",
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CategoryOption(name: String, selected: Boolean, pick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = pick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

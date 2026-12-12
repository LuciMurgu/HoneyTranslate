package com.honeytranslate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.People

/**
 * "Whose messages?": the people the app may read, by the name the phone shows for them
 * or their number. Recently ignored senders can be added with one tap. Everyone else's
 * messages are ignored the moment they arrive.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeoplePicker(state: UiState, viewModel: SummaryViewModel, showEveryone: Boolean = true) {
    var typed by rememberSaveable { mutableStateOf("") }
    val add = { viewModel.addPerson(typed); typed = "" }
    Column(Modifier.fillMaxWidth()) {
        if (!state.everyone) {
            if (state.people.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.people.sorted().forEach { name ->
                        InputChip(
                            selected = true,
                            onClick = { viewModel.removePerson(name) },
                            label = { Text(name) },
                            trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove $name", modifier = Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { if (it.length <= 60) typed = it },
                    singleLine = true,
                    label = { Text("Name or number") },
                    placeholder = { Text("As it shows in WhatsApp") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = add, enabled = typed.isNotBlank(), modifier = Modifier.padding(start = 4.dp)) { Text("Add") }
            }
            val recent = state.recentSenders.filterNot { People.matches(it, state.people) }
            if (recent.isNotEmpty()) {
                Text(
                    "Recently wrote to you",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    recent.forEach { name -> AssistChip(onClick = { viewModel.addPerson(name) }, label = { Text("+ $name") }) }
                }
            }
        }
        if (showEveryone) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).switchRow(checked = state.everyone, onChange = viewModel::setEveryone)) {
                Column(Modifier.weight(1f)) {
                    Text("Everyone", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Any one-to-one chat. Group chats are always skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = state.everyone, onCheckedChange = null)
            }
        }
    }
}

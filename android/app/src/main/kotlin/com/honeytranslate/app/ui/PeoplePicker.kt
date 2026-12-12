package com.honeytranslate.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.honeytranslate.app.SummaryViewModel
import com.honeytranslate.app.UiState
import com.honeytranslate.app.auto.People

/**
 * "Whose messages?": the people the app may read, by the name the phone shows for them
 * or their number. Three ways to add someone, none of which needs the Contacts permission:
 * - a dropdown of names that WhatsApp (or another picked app) showed in its notifications,
 *   noted on this phone only (WhatsApp has no way to hand over its contact list);
 * - Android's own contact picker, which returns only the one contact the user taps, and
 *   from it only the display name is read (WhatsApp shows saved contacts by that name);
 * - typing a name or number.
 * Everyone else's messages are ignored the moment they arrive.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeoplePicker(state: UiState, viewModel: SummaryViewModel, showEveryone: Boolean = true) {
    val context = LocalContext.current
    var typed by rememberSaveable { mutableStateOf("") }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    // Opened by typing: the list must not take focus, so typing carries on while it filters.
    // Opened with the arrow: it takes focus, so TalkBack and the keyboard can reach it.
    var fromTyping by rememberSaveable { mutableStateOf(false) }
    val add = { viewModel.addPerson(typed); typed = ""; menuOpen = false }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val name = uri?.let { contactName(context, it) }
        if (name != null) viewModel.addPerson(name)
        else if (uri != null) Toast.makeText(context, "Couldn't read that contact's name. Type it instead.", Toast.LENGTH_LONG).show()
    }
    val openContacts = {
        menuOpen = false
        try {
            pickContact.launch(null)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No contacts app on this phone. Type the name instead.", Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(Unit) { viewModel.refreshSenders() }
    val seen = state.recentSenders.filterNot { People.matches(it, state.people) }
    val q = typed.trim()
    val suggestions = if (q.isEmpty()) seen else seen.filter { it.contains(q, ignoreCase = true) }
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
            Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = {
                            if (it.length <= 60) {
                                typed = it
                                menuOpen = it.isNotBlank() && seen.any { n -> n.contains(it.trim(), ignoreCase = true) }
                                fromTyping = true
                            }
                        },
                        singleLine = true,
                        label = { Text("Name or number") },
                        placeholder = { Text("As it shows in WhatsApp") },
                        trailingIcon = {
                            IconButton(onClick = { fromTyping = false; menuOpen = !menuOpen }) {
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = "Show people to choose from")
                            }
                        },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = add, enabled = typed.isNotBlank(), modifier = Modifier.padding(start = 4.dp)) { Text("Add") }
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    properties = PopupProperties(focusable = !fromTyping),
                ) {
                    if (suggestions.isEmpty()) {
                        DropdownMenuItem(
                            enabled = false,
                            onClick = {},
                            text = {
                                Text(
                                    if (seen.isEmpty()) "No WhatsApp names yet. They appear here once someone writes to you."
                                    else "No WhatsApp name matches \"$q\".",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    } else {
                        DropdownMenuItem(enabled = false, onClick = {}, text = { Text("Wrote to you on WhatsApp", style = MaterialTheme.typography.labelSmall) })
                        suggestions.forEach { name ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                onClick = { viewModel.addPerson(name); typed = ""; menuOpen = false },
                            )
                        }
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Choose from phone contacts") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        onClick = openContacts,
                    )
                }
            }
            OutlinedButton(onClick = openContacts, modifier = Modifier.padding(top = 6.dp)) {
                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Choose from phone contacts", modifier = Modifier.padding(start = 8.dp))
            }
            val recent = seen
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

/**
 * The display name of the one contact picked in Android's contact picker. The picker
 * grants read access to that contact only, so no Contacts permission is needed. Only the
 * name is read; nothing else about the contact, and no other contact.
 */
private fun contactName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
    }
}.getOrNull()

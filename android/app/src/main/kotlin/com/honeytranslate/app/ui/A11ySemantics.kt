package com.honeytranslate.app.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/**
 * Makes a whole settings row the switch: one tap target the size of the row, and screen
 * readers read the row's text as the switch's label. The Switch inside gets
 * onCheckedChange = null so it is drawn only.
 */
fun Modifier.switchRow(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit): Modifier =
    this.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)

/** The same for a checkbox with a text label beside it. */
fun Modifier.checkboxRow(checked: Boolean, onChange: (Boolean) -> Unit): Modifier =
    this.toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)

package dev.pumpkinlabs.pulp.core.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import kotlinx.coroutines.delay

/**
 * Search text field that keeps keystrokes local and commits the query after a short idle delay.
 * This isolates IME input from expensive list filtering/grid recomposition on low-end devices, so
 * characters appear instantly even with a large library or study database.
 */
@Composable
fun PulpSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    debounceMs: Long = 120L,
    maxLength: Int = 160,
    imeAction: ImeAction = ImeAction.Search,
    focusRequester: FocusRequester? = null,
    onSubmit: ((String) -> Unit)? = null,
) {
    var text by remember { mutableStateOf(value) }
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnSubmit by rememberUpdatedState(onSubmit)

    // External resets (e.g. Clear filters / opening a collection / changing tab) sync into the field.
    LaunchedEffect(value) {
        if (value != text) text = value
    }
    LaunchedEffect(text) {
        if (text != latestValue) {
            if (debounceMs > 0L) delay(debounceMs)
            if (text != latestValue) latestOnValueChange(text)
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { raw -> text = raw.take(maxLength) },
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = if (text.isNotEmpty()) ({
            IconButton(onClick = {
                text = ""
                latestOnValueChange("")
            }) { Icon(Icons.Outlined.Close, contentDescription = str("Clear")) }
        }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onSearch = {
                val submitted = text
                latestOnValueChange(submitted)
                latestOnSubmit?.invoke(submitted)
            },
        ),
        shape = RoundedCornerShape(16.dp),
    )
}

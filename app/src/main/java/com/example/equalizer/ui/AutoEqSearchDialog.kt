package com.example.equalizer.ui

import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.equalizer.R
import com.example.equalizer.data.AutoEqCatalog
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "AutoEqSearch"

/** Searches the AutoEQ headphone list and downloads the chosen correction. */
@Composable
internal fun AutoEqSearchDialog(onDismiss: () -> Unit, onLoaded: (name: String, text: String) -> Unit) {
    val context = LocalContext.current
    val catalog = remember { AutoEqCatalog(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<AutoEqCatalog.Entry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf<AutoEqCatalog.Entry?>(null) }
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(attempt) {
        failed = false
        entries = withContext(Dispatchers.IO) {
            try {
                catalog.entries()
            } catch (e: IOException) {
                Log.w(TAG, "List download failed", e)
                null
            }
        }
        failed = entries == null
    }

    fun choose(entry: AutoEqCatalog.Entry) {
        downloading = entry
        failed = false
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    catalog.download(entry)
                } catch (e: IOException) {
                    Log.w(TAG, "Profile download failed", e)
                    null
                }
            }
            downloading = null
            if (text == null) failed = true else onLoaded(entry.displayName, text)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autoeq_search)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.autoeq_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val list = entries
                val results = remember(list, query) { list?.let { AutoEqCatalog.search(it, query) }.orEmpty() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .padding(top = 8.dp),
                ) {
                    when {
                        list == null && !failed || downloading != null ->
                            CircularProgressIndicator(Modifier.align(Alignment.Center))

                        list != null && query.isNotBlank() && results.isEmpty() ->
                            Hint(stringResource(R.string.autoeq_no_results))

                        list != null && query.isBlank() ->
                            Hint(stringResource(R.string.autoeq_count, list.size))

                        else -> LazyColumn {
                            items(results) { entry ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { choose(entry) }
                                        .padding(vertical = 8.dp),
                                ) {
                                    Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = entry.source,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (failed) {
                    Text(
                        text = stringResource(R.string.autoeq_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = stringResource(R.string.autoeq_credit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            if (failed && entries == null) {
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.autoeq_retry)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

package com.example.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.HttpInspectorEntry
import com.example.network.InspectorHeader
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class InspectorFilter {
  ALL,
  ERRORS,
}

private fun formatSingleEntryDiagnostic(
  entry: HttpInspectorEntry,
  compactHtmlBody: Boolean,
  timeFormatter: SimpleDateFormat,
): String = buildString {
  appendLine("==================================================")
  appendLine(
    "#${entry.sequence} [${timeFormatter.format(Date(entry.timestampMs))}] ${entry.method} ${entry.url}"
  )
  appendLine(
    "Status: ${entry.statusCode ?: "NETWORK_ERR"} ${entry.statusMessage} (${entry.durationMs}ms)"
  )
  if (!entry.errorMessage.isNullOrBlank()) {
    appendLine("Error: ${entry.errorMessage}")
  }
  if (entry.requestHeaders.isNotEmpty()) {
    appendLine("--- Request Headers (${entry.requestHeaders.size}) ---")
    entry.requestHeaders.forEach { header ->
      appendLine("  ${header.name}: ${header.value}")
    }
  }
  if (!entry.requestBody.isNullOrBlank()) {
    appendLine("--- Request Body ---")
    appendLine(entry.requestBody)
  }
  if (entry.responseHeaders.isNotEmpty()) {
    appendLine("--- Response Headers (${entry.responseHeaders.size}) ---")
    entry.responseHeaders.forEach { header ->
      appendLine("  ${header.name}: ${header.value}")
    }
  }
  appendLine("--- Response Body ---")
  val body = entry.responseBody
  if (body.isNullOrBlank()) {
    appendLine("(empty)")
  } else if (
    compactHtmlBody &&
      body.length > 600 &&
      (body.trimStart().startsWith("<!DOCTYPE", ignoreCase = true) ||
        body.trimStart().startsWith("<html", ignoreCase = true))
  ) {
    appendLine("<HTML response (${body.length} chars) — first 300 chars:>")
    appendLine(body.take(300) + "...")
  } else {
    appendLine(body)
  }
}

private fun formatBatchDiagnosticLog(
  entries: List<HttpInspectorEntry>,
  label: String,
  timeFormatter: SimpleDateFormat,
): String = buildString {
  appendLine("MUSE AUTH DIAGNOSTIC LOG ($label) • ${entries.size} entries")
  appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
  // Export chronologically (#1 -> #N) so issue diagnosis reads top-to-bottom
  entries.sortedBy { it.sequence }.forEach { entry ->
    append(formatSingleEntryDiagnostic(entry, compactHtmlBody = true, timeFormatter = timeFormatter))
  }
}

@Composable
fun LiveApiInspectorPane(
  entries: List<HttpInspectorEntry>,
  onClearLogs: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val clipboard = LocalClipboardManager.current
  val context = LocalContext.current
  val timeFormatter = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

  var filter by rememberSaveable { mutableStateOf(InspectorFilter.ALL) }
  val errorEntries = remember(entries) { entries.filter { it.isError } }
  val filteredEntries =
    remember(entries, filter) {
      when (filter) {
        InspectorFilter.ALL -> entries
        InspectorFilter.ERRORS -> errorEntries
      }
    }

  var showExportDialog by rememberSaveable { mutableStateOf(false) }

  if (showExportDialog) {
    val fullDump =
      formatBatchDiagnosticLog(
        entries = entries,
        label = "FULL DIAGNOSTIC REPORT",
        timeFormatter = timeFormatter,
      )
    androidx.compose.material3.AlertDialog(
      onDismissRequest = { showExportDialog = false },
      title = { Text("Diagnostic Logs Report", style = MaterialTheme.typography.titleMedium) },
      text = {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = LocalMuseExtendedColors.current.codeSurface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().height(350.dp),
        ) {
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .horizontalScroll(rememberScrollState())
                .padding(10.dp)
          ) {
            SelectionContainer {
              LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                  Text(
                    text = fullDump,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        androidx.compose.material3.Button(
          onClick = {
            clipboard.setText(AnnotatedString(fullDump))
            Toast.makeText(context, "Copied full diagnostic report to clipboard", Toast.LENGTH_SHORT).show()
          }
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Copy Report")
        }
      },
      dismissButton = {
        TextButton(onClick = { showExportDialog = false }) {
          Text("Close")
        }
      }
    )
  }

  Column(modifier = modifier.fillMaxSize()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.inspector_title),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = "OkHttp3 NetworkInterceptor • Real wire traffic",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        FilledTonalButton(
          onClick = { showExportDialog = true },
          enabled = entries.isNotEmpty(),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
          modifier = Modifier.testTag("inspector_full_report_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(text = "Full Report", style = MaterialTheme.typography.labelMedium)
        }

        FilledTonalButton(
          onClick = {
            val dump =
              formatBatchDiagnosticLog(
                entries = filteredEntries,
                label = if (filter == InspectorFilter.ERRORS) "ERRORS ONLY" else "ALL TRAFFIC",
                timeFormatter = timeFormatter,
              )
            clipboard.setText(AnnotatedString(dump))
            Toast.makeText(
                context,
                "Copied ${filteredEntries.size} full log entries",
                Toast.LENGTH_SHORT,
              )
              .show()
          },
          enabled = filteredEntries.isNotEmpty(),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
          modifier = Modifier.testTag("inspector_copy_all_button"),
        ) {
          Text(
            text =
              if (filter == InspectorFilter.ERRORS) "Copy Errors"
              else "Copy Filtered",
            style = MaterialTheme.typography.labelMedium,
          )
        }

        IconButton(
          onClick = onClearLogs,
          enabled = entries.isNotEmpty(),
          modifier = Modifier.testTag("inspector_clear_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.DeleteSweep,
            contentDescription = stringResource(R.string.cd_clear_logs),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      FilterChip(
        selected = filter == InspectorFilter.ALL,
        onClick = { filter = InspectorFilter.ALL },
        label = { Text("${stringResource(R.string.inspector_all)} (${entries.size})") },
        modifier = Modifier.testTag("inspector_filter_all"),
      )
      FilterChip(
        selected = filter == InspectorFilter.ERRORS,
        onClick = { filter = InspectorFilter.ERRORS },
        label = { Text("${stringResource(R.string.inspector_errors)} (${errorEntries.size})") },
        modifier = Modifier.testTag("inspector_filter_errors"),
      )
    }

    Spacer(modifier = Modifier.height(8.dp))

    if (filteredEntries.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(64.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Http,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
              )
            }
          }
          Text(
            text = stringResource(R.string.inspector_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("inspector_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(items = filteredEntries, key = { it.id }) { entry ->
          HttpExchangeCard(entry = entry)
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HttpExchangeCard(entry: HttpInspectorEntry) {
  val extendedColors = LocalMuseExtendedColors.current
  val clipboard = LocalClipboardManager.current
  val context = LocalContext.current
  var expanded by rememberSaveable(entry.id) { mutableStateOf(entry.sequence == 1 || entry.isError) }
  var selectedTab by rememberSaveable(entry.id) { mutableIntStateOf(0) }

  val statusColor =
    when {
      entry.isError -> extendedColors.httpError
      entry.isRedirect -> extendedColors.httpRedirect
      else -> extendedColors.httpSuccess
    }

  val timeFormatter = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border =
      BorderStroke(
        1.dp,
        if (entry.isError) statusColor.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.outlineVariant,
      ),
    modifier = Modifier.fillMaxWidth().testTag("inspector_card_${entry.sequence}"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "#${entry.sequence}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = entry.method,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = statusColor.copy(alpha = 0.16f),
            ) {
              Text(
                text =
                  if (entry.statusCode != null) "${entry.statusCode} ${entry.statusMessage}"
                  else entry.statusMessage,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
            Text(
              text = "${entry.durationMs}ms",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Text(
            text = entry.url,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (expanded) 4 else 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
          imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      AnimatedVisibility(visible = expanded) {
        Column(modifier = Modifier.fillMaxWidth()) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "${entry.host} • ${timeFormatter.format(Date(entry.timestampMs))}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(1f),
            )
            TextButton(
              onClick = {
                val dump =
                  formatSingleEntryDiagnostic(
                    entry = entry,
                    compactHtmlBody = false,
                    timeFormatter = timeFormatter,
                  )
                clipboard.setText(AnnotatedString(dump))
                Toast.makeText(
                    context,
                    "Copied #${entry.sequence} with headers & bodies",
                    Toast.LENGTH_SHORT,
                  )
                  .show()
              },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              modifier = Modifier.testTag("copy_entry_${entry.sequence}"),
            ) {
              Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.cd_copy_value),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(5.dp))
              Text(
                text = stringResource(R.string.btn_copy_full_entry),
                style = MaterialTheme.typography.labelSmall,
              )
            }
          }

          @Suppress("DEPRECATION")
          SecondaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Tab(
              selected = selectedTab == 0,
              onClick = { selectedTab = 0 },
              text = { Text("Payloads", style = MaterialTheme.typography.labelSmall) },
            )
            Tab(
              selected = selectedTab == 1,
              onClick = { selectedTab = 1 },
              text = {
                Text("Req (${entry.requestHeaders.size})", style = MaterialTheme.typography.labelSmall)
              },
            )
            Tab(
              selected = selectedTab == 2,
              onClick = { selectedTab = 2 },
              text = {
                Text("Res (${entry.responseHeaders.size})", style = MaterialTheme.typography.labelSmall)
              },
            )
          }

          Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            when (selectedTab) {
              0 -> {
                if (!entry.errorMessage.isNullOrBlank() && entry.statusCode == null) {
                  CodeBlock(
                    title = stringResource(R.string.inspector_error_label),
                    content = entry.errorMessage,
                    accentColor = extendedColors.httpError,
                  )
                }
                if (!entry.requestBody.isNullOrBlank()) {
                  CodeBlock(
                    title = stringResource(R.string.inspector_request_body),
                    content = entry.requestBody,
                    accentColor = MaterialTheme.colorScheme.secondary,
                  )
                }
                CodeBlock(
                  title = stringResource(R.string.inspector_response_body),
                  content = entry.responseBody ?: "(empty response body)",
                  accentColor = statusColor,
                )
              }
              1 -> HeaderListBlock(entry.requestHeaders)
              2 -> HeaderListBlock(entry.responseHeaders)
            }
          }
        }
      }
    }
  }
}

@Composable
fun CodeBlock(
  title: String,
  content: String,
  accentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelSmall,
      color = accentColor,
      fontWeight = FontWeight.SemiBold,
    )
    Surface(
      shape = MaterialTheme.shapes.small,
      color = LocalMuseExtendedColors.current.codeSurface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(10.dp)
      ) {
        SelectionContainer {
          Text(
            text = content,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}

@Composable
private fun HeaderListBlock(headers: List<InspectorHeader>) {
  if (headers.isEmpty()) {
    Text(
      text = "(no headers)",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    return
  }

  Surface(
    shape = MaterialTheme.shapes.small,
    color = LocalMuseExtendedColors.current.codeSurface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    SelectionContainer {
      Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        headers.forEachIndexed { idx, header ->
          Column {
            Text(
              text = header.name,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = header.value,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = JetBrainsMonoFontFamily,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          if (idx < headers.lastIndex) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
          }
        }
      }
    }
  }
}

package com.example.ui.workspace

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.network.workspace.FeedUnitItem
import com.example.network.workspace.GoalItem
import com.example.network.workspace.IdeaCardItem
import com.example.network.workspace.ScheduledTaskItem
import com.example.network.workspace.SpaceItem
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun FeedTabContent(
  items: List<FeedUnitItem>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  onRegenerate: () -> Unit,
  onReact: (unitId: String, reaction: String) -> Unit,
  onDiscussInChat: (FeedUnitItem) -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    TabHeaderRow(
      title = "Daily Feed",
      subtitle = "Personalized updates from GET /api/feed",
      isLoading = isLoading,
      onRefresh = onRefresh,
      extraAction = {
        OutlinedButton(
          onClick = onRegenerate,
          enabled = !isLoading,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          Text("Regenerate", style = MaterialTheme.typography.labelMedium)
        }
      },
    )

    if (isLoading && items.isEmpty()) {
      CenteredLoading("Loading your Muse feed…")
    } else if (items.isEmpty()) {
      CenteredEmpty("No feed editions returned by your VM yet.", onRetry = onRefresh)
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        items(items, key = { it.unitId }) { unit ->
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Surface(
                  shape = RoundedCornerShape(999.dp),
                  color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                  Text(
                    text = unit.sourceLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  )
                }
                if (unit.localDate.isNotBlank()) {
                  Text(
                    text = unit.localDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Text(
                text = unit.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (unit.summary.isNotBlank()) {
                Text(
                  text = unit.summary,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                  IconButton(onClick = { onReact(unit.unitId, "like") }) {
                    Icon(
                      imageVector = Icons.Rounded.ThumbUp,
                      contentDescription = "Like",
                      tint =
                        if (unit.userReaction == "like") MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  IconButton(onClick = { onReact(unit.unitId, "love") }) {
                    Icon(
                      imageVector = Icons.Rounded.Favorite,
                      contentDescription = "Love",
                      tint =
                        if (unit.userReaction == "love") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  IconButton(onClick = { onReact(unit.unitId, "dislike") }) {
                    Icon(
                      imageVector = Icons.Rounded.ThumbDown,
                      contentDescription = "Dislike",
                      tint =
                        if (unit.userReaction == "dislike") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
                FilledTonalButton(
                  onClick = { onDiscussInChat(unit) },
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                  Text("Ask Muse", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun IdeasTabContent(
  items: List<IdeaCardItem>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  onRunIdea: (IdeaCardItem) -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    TabHeaderRow(
      title = "Ideas",
      subtitle = "Suggested automations from GET /api/idea-cards",
      isLoading = isLoading,
      onRefresh = onRefresh,
    )
    if (isLoading && items.isEmpty()) {
      CenteredLoading("Loading idea cards…")
    } else if (items.isEmpty()) {
      CenteredEmpty("No idea cards returned by your VM.", onRetry = onRefresh)
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        items(items, key = { it.ideaId }) { idea ->
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Lightbulb,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = idea.category,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Text(
                text = idea.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (idea.description.isNotBlank()) {
                Text(
                  text = idea.description,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                  onClick = { onRunIdea(idea) },
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                  Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Run Idea", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun GoalsTabContent(
  items: List<GoalItem>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  onDeleteGoal: (String) -> Unit,
) {
  val extended = LocalMuseExtendedColors.current
  Column(modifier = Modifier.fillMaxSize()) {
    TabHeaderRow(
      title = "Goals",
      subtitle = "Active & tracked goals from GET /goals",
      isLoading = isLoading,
      onRefresh = onRefresh,
    )
    if (isLoading && items.isEmpty()) {
      CenteredLoading("Loading goals…")
    } else if (items.isEmpty()) {
      CenteredEmpty("No goals tracked on this account yet.", onRetry = onRefresh)
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(items, key = { it.goalId }) { goal ->
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = extended.httpSuccess,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = goal.status.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = extended.httpSuccess,
                  )
                }
                Text(
                  text = goal.title,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                if (goal.subtitle.isNotBlank()) {
                  Text(
                    text = goal.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              IconButton(onClick = { onDeleteGoal(goal.goalId) }) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = "Delete goal",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun SpacesTabContent(
  items: List<SpaceItem>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    TabHeaderRow(
      title = "Spaces Library",
      subtitle = "Interactive apps & workspaces from GET /spaces/v2",
      isLoading = isLoading,
      onRefresh = onRefresh,
    )
    if (isLoading && items.isEmpty()) {
      CenteredLoading("Loading spaces…")
    } else if (items.isEmpty()) {
      CenteredEmpty("No Spaces created on your Muse VM yet.", onRetry = onRefresh)
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(items, key = { it.spaceId }) { space ->
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.AutoAwesomeMosaic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = space.name,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = buildString {
                    append("/").append(space.slug)
                    if (space.runtime.isNotBlank()) append(" • ").append(space.runtime)
                    if (space.isShared) append(" • Shared")
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun TasksTabContent(
  uiState: MuseWorkspaceUiState,
  onRefresh: () -> Unit,
  onToggleTask: (ScheduledTaskItem) -> Unit,
  onRunTask: (ScheduledTaskItem) -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    TabHeaderRow(
      title = "SOUL, MEMORY & Tasks",
      subtitle = "Synced from VM over Noise XX (/soul, /memory, /tasks, /activity)",
      isLoading = uiState.isLoadingTasks,
      onRefresh = onRefresh,
    )
    if (
      uiState.isLoadingTasks &&
        uiState.taskItems.isEmpty() &&
        uiState.activityItems.isEmpty() &&
        uiState.soulMemory.soulText.isBlank() &&
        uiState.soulMemory.memoryEntries.isEmpty()
    ) {
      CenteredLoading("Loading SOUL, MEMORY, tasks, and activity…")
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (uiState.soulMemory.soulText.isNotBlank()) {
          item(key = "soul_card") {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                  text = "SOUL",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = uiState.soulMemory.soulText,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }

        if (uiState.soulMemory.memoryEntries.isNotEmpty() || uiState.soulMemory.memoryText.isNotBlank()) {
          item(key = "memory_card") {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                  text = "MEMORY (${uiState.soulMemory.memoryEntries.size.takeIf { it > 0 } ?: 1})",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.primary,
                )
                if (uiState.soulMemory.memoryEntries.isNotEmpty()) {
                  uiState.soulMemory.memoryEntries.take(20).forEach { entry ->
                    Text(
                      text = "• $entry",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                } else {
                  Text(
                    text = uiState.soulMemory.memoryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
        }

        item {
          Text(
            text = "Scheduled tasks (${uiState.taskItems.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        if (uiState.taskItems.isEmpty()) {
          item {
            Text(
              text = "No scheduled tasks configured.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          items(uiState.taskItems, key = { "task_${it.jobId}" }) { task ->
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = task.title,
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "${task.cadence} • ${if (task.enabled) "Active" else "Paused"}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  if (task.pausable) {
                    Switch(
                      checked = task.enabled,
                      onCheckedChange = { onToggleTask(task) },
                    )
                  }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                  FilledTonalButton(
                    onClick = { onRunTask(task) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                  ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run Now", style = MaterialTheme.typography.labelMedium)
                  }
                }
              }
            }
          }
        }

        if (uiState.approvalItems.isNotEmpty()) {
          item {
            Spacer(Modifier.height(6.dp))
            Text(
              text = "Pending approvals (${uiState.approvalItems.size})",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.error,
            )
          }
          items(uiState.approvalItems, key = { "app_${it.approvalId}" }) { app ->
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(app.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (app.summary.isNotBlank()) {
                  Text(app.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
            }
          }
        }

        item {
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Recent activity (${uiState.activityItems.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        if (uiState.activityItems.isEmpty()) {
          item {
            Text(
              text = "No recent VM activity recorded.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          items(uiState.activityItems, key = { "act_${it.id}" }) { act ->
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Schedule,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(act.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                  Text(
                    text = listOf(act.date, act.status).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TabHeaderRow(
  title: String,
  subtitle: String,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  extraAction: (@Composable () -> Unit)? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      extraAction?.invoke()
      IconButton(onClick = onRefresh, enabled = !isLoading) {
        if (isLoading) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
          Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.primary)
        }
      }
    }
  }
}

@Composable
private fun CenteredLoading(label: String) {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
      CircularProgressIndicator()
      Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun CenteredEmpty(message: String, onRetry: () -> Unit) {
  Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      OutlinedButton(onClick = onRetry) {
        Text("Retry")
      }
    }
  }
}

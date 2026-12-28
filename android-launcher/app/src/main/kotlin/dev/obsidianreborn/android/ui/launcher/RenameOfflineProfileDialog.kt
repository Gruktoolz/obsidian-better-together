package dev.obsidianreborn.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.obsidianreborn.android.OfflineNameProblem
import dev.obsidianreborn.android.OfflineProfileStore
import dev.obsidianreborn.android.OfflineProfiles
import dev.obsidianreborn.android.R
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianDialog
import dev.obsidian.uikit.ObsidianTextButton
import dev.obsidian.uikit.ObsidianTextField

/**
 * Edits the selected offline name. The error under the field says what is wrong (length,
 * characters, a name already in the list) before anything is saved.
 *
 * [onRename] gets the old and the new name and returns whether it was saved.
 */
@Composable
internal fun RenameOfflineProfileDialog(
  profiles: OfflineProfiles,
  onRename: (old: String, new: String) -> Boolean,
  onDismiss: () -> Unit,
) {
  val old = profiles.selected
  var name by remember(old) { mutableStateOf(old) }
  var problem by remember(old) { mutableStateOf<OfflineNameProblem?>(null) }
  var saveFailed by remember(old) { mutableStateOf(false) }

  ObsidianDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.profiles_rename_nick_dialog_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.profiles_rename_nick_dialog_desc, old))
        ObsidianTextField(
          value = name,
          onValueChange = {
            name = it
            problem = null
            saveFailed = false
          },
          placeholder = { Text(stringResource(R.string.profiles_nick_placeholder)) },
          modifier = Modifier.fillMaxWidth(),
          singleLine = true,
          isError = problem != null || saveFailed,
        )
        val message = when (problem) {
          OfflineNameProblem.LENGTH -> stringResource(R.string.profiles_nick_error_length)
          OfflineNameProblem.CHARACTERS -> stringResource(R.string.profiles_nick_error_characters)
          OfflineNameProblem.DUPLICATE -> stringResource(R.string.profiles_nick_error_duplicate, name.trim())
          OfflineNameProblem.UNKNOWN_PROFILE, null ->
            if (problem != null || saveFailed) stringResource(R.string.toast_profile_save_failed) else null
        }
        if (message != null) {
          Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        } else {
          Text(
            stringResource(R.string.profiles_nick_rules),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      ObsidianButton(
        onClick = {
          val found = OfflineProfileStore.renameProblem(profiles, old, name)
          when {
            found != null -> problem = found
            name.trim() == old -> onDismiss()
            onRename(old, name.trim()) -> onDismiss()
            else -> saveFailed = true
          }
        },
        enabled = name.isNotBlank(),
      ) { Text(stringResource(R.string.action_save)) }
    },
    dismissButton = {
      ObsidianTextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
    },
  )
}

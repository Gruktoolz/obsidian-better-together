package dev.obsidianreborn.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.LauncherLanguageManager
import dev.obsidian.uikit.R as ObsidianKitR
import dev.obsidian.uikit.ObsidianColors
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianButtonStyle
import dev.obsidian.uikit.ObsidianCard
import dev.obsidian.uikit.ObsidianDialog
import dev.obsidian.uikit.ObsidianRadioButton
import dev.obsidian.uikit.ObsidianTextButton

/** Below this width the settings stack in one column. */
private val TWO_COLUMN_MIN_WIDTH = 600.dp

@Composable
internal fun SettingsPage(
  accountName: String? = null,
  microsoftSessionAvailable: Boolean = false,
  onSignIn: () -> Unit = {},
  onSignOut: () -> Unit = {},
  launcherLanguage: String = LauncherLanguageManager.LANGUAGE_SYSTEM,
  onLauncherLanguageChange: (String) -> Unit = {},
  detailedRecording: Boolean,
  queueStatus: dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager.QueueStatus,
  onConfigureConsent: () -> Unit,
  onRetryPendingReports: () -> Unit,
  uploadingReports: Boolean,
  onClearLocalReports: () -> Unit,
  updateStatus: String,
  updateAvailable: Boolean,
  checkingUpdate: Boolean,
  downloadingUpdate: Boolean,
  updateProgress: Int,
  onCheckUpdates: () -> Unit,
  onInstallUpdate: () -> Unit,
  onOpenFiles: () -> Unit,
  onOpenDiscord: () -> Unit,
  onOpenGitHub: () -> Unit,
  resourcesInstalled: Boolean = false,
  resourceStatus: String? = null,
  storageReady: Boolean = true,
  storageError: String? = null,
  importing: Boolean = false,
  remoteResourceProgress: Int = 0,
  onDownloadResources: () -> Unit = {},
  onImportResources: () -> Unit = {},
  onRetryStorage: () -> Unit = {},
) {
  var showLanguageDialog by remember { mutableStateOf(false) }
  val configuration = LocalConfiguration.current
  val context = LocalContext.current
  val prefs = remember { context.getSharedPreferences("launcher", 0) }
  var optimizeBeforeStart by remember { mutableStateOf(dev.obsidianreborn.android.GamePrewarm.enabled(context)) }
  // obsidian:hook precarga
  // obsidian:hook precarga - the switch waits (grey, spinner) until the hidden game is ready
  var prewarmState by remember { mutableStateOf(dev.obsidianreborn.android.GamePrewarm.state(context)) }
  LaunchedEffect(Unit) {
    while (true) {
      prewarmState = dev.obsidianreborn.android.GamePrewarm.state(context)
      delay(500)
    }
  }
  val prewarmLoading = optimizeBeforeStart && prewarmState == dev.obsidianreborn.android.GamePrewarm.State.LOADING

  val langLabel = when (launcherLanguage) {
    LauncherLanguageManager.LANGUAGE_ENGLISH -> stringResource(R.string.lang_english)
    LauncherLanguageManager.LANGUAGE_SPANISH -> stringResource(R.string.lang_spanish)
    else -> stringResource(R.string.lang_system_default)
  }

  // Microsoft account: sign in / out lives here; Perfiles only follows the session (premium when there is one).
  val microsoftAccountCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            if (microsoftSessionAvailable && !accountName.isNullOrBlank()) accountName else stringResource(R.string.profiles_microsoft_title),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
          )
          Text(
            stringResource(if (microsoftSessionAvailable) R.string.profiles_microsoft_connected_desc else R.string.profiles_microsoft_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (microsoftSessionAvailable) {
          ObsidianTextButton(onClick = onSignOut, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.profiles_sign_out), color = MaterialTheme.colorScheme.error)
          }
        } else {
          ObsidianButton(onClick = onSignIn, style = ObsidianButtonStyle.Secondary, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.profiles_sign_in))
          }
        }
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 1. RECURSOS DEL JUEGO (Motor Minecraft Java 26.3) - Prioridad Jerárquica Alta
  // ---------------------------------------------------------------------------
  val gameResourcesCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Image(
              painter = painterResource(ObsidianKitR.drawable.obsidian_sil_ruins),
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Text(
              stringResource(R.string.settings_game_resources_section),
              fontWeight = FontWeight.SemiBold,
              style = MaterialTheme.typography.titleSmall,
            )
          }
          if (importing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianColors.Action)
          } else if (resourcesInstalled && storageReady) {
            Image(
              painter = painterResource(ObsidianKitR.drawable.obsidian_06_icons_normal_check),
              contentDescription = stringResource(R.string.action_ready),
              modifier = Modifier.size(16.dp),
              colorFilter = ColorFilter.tint(ObsidianColors.Action),
            )
          } else {
            Image(
              painter = painterResource(ObsidianKitR.drawable.obsidian_06_icons_normal_warning),
              contentDescription = stringResource(R.string.action_pending),
              modifier = Modifier.size(16.dp),
              colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.error),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(R.string.play_game_title), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            val resText = if (resourcesInstalled && storageReady) {
              resourceStatus ?: stringResource(R.string.settings_resources_installed_verified)
            } else if (!storageReady) {
              storageError ?: stringResource(R.string.settings_resources_preparing_storage)
            } else if (importing) {
              resourceStatus ?: stringResource(R.string.settings_resources_downloading_progress, remoteResourceProgress)
            } else {
              resourceStatus ?: stringResource(R.string.settings_resources_missing)
            }
            Text(resText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }

        if (importing && remoteResourceProgress > 0) {
          LinearProgressIndicator(
            progress = { (remoteResourceProgress / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
            color = ObsidianColors.Action,
            trackColor = MaterialTheme.colorScheme.surface,
          )
        }

        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (!storageReady && storageError != null) {
            ObsidianButton(
              onClick = onRetryStorage,
              style = ObsidianButtonStyle.Secondary,
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(stringResource(R.string.settings_retry_storage))
            }
          } else {
            ObsidianButton(
              onClick = onDownloadResources,
              enabled = !importing && storageReady,
              style = ObsidianButtonStyle.Secondary,
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                if (resourcesInstalled) stringResource(R.string.settings_check_repair_resources) else stringResource(R.string.settings_download_resources),
              )
            }
            ObsidianButton(
              onClick = onImportResources,
              enabled = !importing && storageReady,
              style = ObsidianButtonStyle.Secondary,
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(stringResource(R.string.settings_import_zip))
            }
          }
        }
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 2. DIAGNÓSTICOS Y SOPORTE TÉCNICO - Rendimiento y Reporte
  // ---------------------------------------------------------------------------
  val diagnosticsCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            stringResource(R.string.settings_support_diagnostics_section),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleSmall,
          )
          Text(
            stringResource(R.string.settings_testers_active_badge),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        val consentDesc = when (queueStatus.consentState) {
          dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager.ConsentState.GRANTED -> stringResource(R.string.settings_consent_authorized)
          dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager.ConsentState.DENIED -> stringResource(R.string.settings_consent_local_only)
          dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager.ConsentState.UNSET -> stringResource(R.string.settings_consent_unset)
        }
        val queueDesc = stringResource(R.string.settings_queue_desc, queueStatus.pendingCount, queueStatus.sentCount)
        Text(
          "${stringResource(R.string.settings_continuous_recording)} • $consentDesc • $queueDesc",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ObsidianButton(
            onClick = onConfigureConsent,
            style = ObsidianButtonStyle.Compact,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.action_configure))
          }

          if (queueStatus.pendingCount > 0 || queueStatus.failedCount > 0) {
            ObsidianButton(
              onClick = onRetryPendingReports,
              enabled = !uploadingReports,
              style = ObsidianButtonStyle.Compact,
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              if (uploadingReports) {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.settings_sending_reports))
              } else {
                Text(stringResource(R.string.settings_send_pending_now))
              }
            }
          }

          ObsidianButton(
            onClick = onClearLocalReports,
            style = ObsidianButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.settings_local_reports))
          }
        }
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 3. SISTEMA, ACTUALIZACIONES E IDIOMA
  // ---------------------------------------------------------------------------
  val updatesAndSystemCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text("Obsidian", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)

        Text(
          stringResource(R.string.settings_about_app_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
          fontSize = 13.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = stringResource(R.string.play_optimize_before_start),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = ObsidianColors.Text,
              )
              if (prewarmLoading) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = ObsidianColors.Action,
                  trackColor = ObsidianColors.Outline,
                )
              }
            }
            Text(
              text = stringResource(R.string.play_optimize_short_desc),
              fontSize = 13.sp,
              color = ObsidianColors.Muted,
            )
          }
          Switch(
            checked = optimizeBeforeStart,
            enabled = !prewarmLoading,
            colors = SwitchDefaults.colors(
              checkedThumbColor = ObsidianColors.ActionText,
              checkedTrackColor = ObsidianColors.Action,
              checkedBorderColor = ObsidianColors.Action,
              uncheckedThumbColor = ObsidianColors.Muted,
              uncheckedTrackColor = ObsidianColors.Raised,
              uncheckedBorderColor = ObsidianColors.Outline,
              disabledCheckedThumbColor = ObsidianColors.Muted,
              disabledCheckedTrackColor = ObsidianColors.Raised,
              disabledCheckedBorderColor = ObsidianColors.Outline,
            ),
            onCheckedChange = {
              optimizeBeforeStart = it
              prefs.edit().putBoolean(dev.obsidianreborn.android.GamePrewarm.PREFERENCE, it).apply()
            },
          )
        }

        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ObsidianButton(
            onClick = { showLanguageDialog = true },
            style = ObsidianButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text("${stringResource(R.string.settings_language_section)}: $langLabel")
          }
        }
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 4. COMUNIDAD Y CÓDIGO ABIERTO
  // ---------------------------------------------------------------------------
  val communityCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          stringResource(R.string.settings_help_community_section),
          fontWeight = FontWeight.SemiBold,
          style = MaterialTheme.typography.titleSmall,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text("Discord", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.settings_discord_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          ObsidianButton(
            onClick = onOpenDiscord,
            style = ObsidianButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.action_open))
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(R.string.settings_github_title), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.settings_github_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          ObsidianButton(
            onClick = onOpenGitHub,
            style = ObsidianButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.action_open))
          }
        }
      }
    }
  }

  // ---------------------------------------------------------------------------
  // obsidian:hook controles-perfiles - the profile controls' editor (the prototype's, same files as the game).
  // ---------------------------------------------------------------------------
  val controlsContext = androidx.compose.ui.platform.LocalContext.current
  val controlsCard = @Composable {
    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, ObsidianColors.OutlineSubtle),
      colors = CardDefaults.cardColors(containerColor = ObsidianColors.Panel),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          stringResource(R.string.settings_controls_section),
          fontWeight = FontWeight.SemiBold,
          style = MaterialTheme.typography.titleSmall,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(R.string.settings_controls_title), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.settings_controls_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          ObsidianButton(
            onClick = {
              val home = dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(controlsContext)
              controlsContext.startActivity(
                android.content.Intent(controlsContext, dev.obsidianreborn.controles.MainActivity::class.java)
                  .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                  .putExtra("carpeta", java.io.File(home, "obsidian-controles").absolutePath)
                  .putExtra("espanol", configuration.locales[0].language == "es"),
              )
            },
            style = ObsidianButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.settings_controls_open))
          }
        }
      }
    }
  }

  // Two columns only when the width allows them (a tablet, a phone in landscape); one otherwise.
  // Both scroll, so no card is cut off at the bottom of a short landscape screen.
  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    if (maxWidth >= TWO_COLUMN_MIN_WIDTH) {
      Row(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          microsoftAccountCard()
          gameResourcesCard()
          diagnosticsCard()
          controlsCard()
        }
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          updatesAndSystemCard()
          communityCard()
        }
      }
    } else {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        microsoftAccountCard()
        gameResourcesCard()
        updatesAndSystemCard()
        diagnosticsCard()
        controlsCard()
        communityCard()
      }
    }
  }

  if (showLanguageDialog) {
    ObsidianDialog(
      onDismissRequest = { showLanguageDialog = false },
      title = { Text(stringResource(R.string.settings_language_dialog_title)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            LauncherLanguageManager.LANGUAGE_SYSTEM to stringResource(R.string.lang_system_default),
            LauncherLanguageManager.LANGUAGE_ENGLISH to stringResource(R.string.lang_english),
            LauncherLanguageManager.LANGUAGE_SPANISH to stringResource(R.string.lang_spanish),
          ).forEach { (code, label) ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  onLauncherLanguageChange(code)
                  showLanguageDialog = false
                }
                .padding(vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              ObsidianRadioButton(
                selected = launcherLanguage == code,
                onClick = {
                  onLauncherLanguageChange(code)
                  showLanguageDialog = false
                },
              )
              Spacer(Modifier.width(8.dp))
              Text(label, style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
      },
      confirmButton = {
        ObsidianTextButton(onClick = { showLanguageDialog = false }) {
          Text(stringResource(R.string.action_close))
        }
      },
    )
  }
}

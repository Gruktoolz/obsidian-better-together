package dev.obsidianreborn.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import dev.obsidian.uikit.ObsidianColors
import dev.obsidian.uikit.ObsidianType
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.LauncherLanguageManager
import dev.obsidianreborn.android.OfflineProfiles
import dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager
import dev.obsidianreborn.android.storage.GameInstances
import dev.obsidianreborn.android.storage.SkinManager
import dev.obsidianreborn.android.ui.launcher.Minecraft3DPlayer
import dev.obsidianreborn.android.ui.launcher.Player3DAnimation
import dev.obsidianreborn.android.R
import dev.obsidian.uikit.*
import dev.obsidian.uikit.R as ObsidianKitR

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun VersionAndProfilePage(
  menuOnRight: Boolean = false,
  accountName: String?,
  microsoftSessionAvailable: Boolean,
  offlineProfiles: OfflineProfiles,
  gameInstances: GameInstances,
  useMicrosoftAccount: Boolean,
  skinUpdateTrigger: Int = 0,
  onSignIn: () -> Unit = {},
  onSignOut: () -> Unit,
  onOfflineProfileAdd: (String) -> Unit,
  onOfflineProfileSelect: (String) -> Unit,
  onOfflineProfileRemove: () -> Unit,
  onOfflineProfileRename: (old: String, new: String) -> Boolean = { _, _ -> false },
  onGameInstanceCreate: (String) -> Boolean,
  onGameInstanceSelect: (String) -> Unit,
  onGameInstanceDelete: (String) -> Unit,
  onUseMicrosoftAccountChange: (Boolean) -> Unit,
  onSelectSkin: () -> Unit = {},
  onResetSkin: () -> Unit = {},
  launcherLanguage: String = LauncherLanguageManager.LANGUAGE_SYSTEM,
  onLauncherLanguageChange: (String) -> Unit = {},
  queueStatus: DiagnosticQueueManager.QueueStatus? = null,
  onConfigureConsent: () -> Unit = {},
  onRetryPendingReports: () -> Unit = {},
  uploadingReports: Boolean = false,
  onClearLocalReports: () -> Unit = {},
  updateStatus: String = "",
  updateAvailable: Boolean = false,
  checkingUpdate: Boolean = false,
  downloadingUpdate: Boolean = false,
  updateProgress: Int = 0,
  onCheckUpdates: () -> Unit = {},
  onInstallUpdate: () -> Unit = {},
  onOpenDiscord: () -> Unit = {},
  onOpenGitHub: () -> Unit = {},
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
  val context = LocalContext.current
  val resources = LocalResources.current
  val configuration = LocalConfiguration.current
  val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  var showLanguageDialog by remember { mutableStateOf(false) }

  var instanceMenuExpanded by remember { mutableStateOf(false) }
  var showCreateInstanceDialog by remember { mutableStateOf(false) }
  var newInstanceName by remember { mutableStateOf("") }
  var instanceError by remember { mutableStateOf<String?>(null) }
  var showInstanceDeleteConfirmation by remember { mutableStateOf(false) }

  var profileMenuExpanded by remember { mutableStateOf(false) }
  var showAddProfileDialog by remember { mutableStateOf(false) }
  var showRenameProfileDialog by remember { mutableStateOf(false) }
  var newProfileName by remember { mutableStateOf("") }
  var profileError by remember { mutableStateOf<String?>(null) }
  var showDeleteConfirmation by remember { mutableStateOf(false) }
  var showBodyPreviewDialog by remember { mutableStateOf(false) }

  // Automático: con sesión Microsoft se juega como premium; sin sesión, con el nick. Iniciar o cerrar sesión está en Opciones.
  val isPremiumSelected = microsoftSessionAvailable && !accountName.isNullOrBlank()
  LaunchedEffect(isPremiumSelected) {
    if (useMicrosoftAccount != isPremiumSelected) onUseMicrosoftAccountChange(isPremiumSelected)
  }
  // obsidian:hook skin-cuenta - the skin the pictures of this page show: the account's own when it is the one in use.
  val shownSkin = if (isPremiumSelected && !accountName.isNullOrBlank() &&
    SkinManager.hasCustomSkin(context, dev.obsidianreborn.android.storage.AccountSkin.key(accountName))) {
    dev.obsidianreborn.android.storage.AccountSkin.key(accountName)
  } else offlineProfiles.selected

  var activeSlot by remember(offlineProfiles.selected, skinUpdateTrigger) {
    mutableStateOf(SkinManager.getActiveSlot(context, offlineProfiles.selected))
  }
  val hasCustomSkin = remember(offlineProfiles.selected, skinUpdateTrigger, activeSlot) {
    SkinManager.hasCustomSkin(context, offlineProfiles.selected)
  }
  val skinInfo = remember(offlineProfiles.selected, skinUpdateTrigger, activeSlot) {
    SkinManager.getSkinInfo(context, offlineProfiles.selected)
  }
  val faceAvatar = remember(shownSkin, skinUpdateTrigger, activeSlot) {
    val bmp = SkinManager.loadSkinOrDefault(context, shownSkin)
    runCatching { SkinManager.renderFaceAvatar(bmp, 128) }.getOrNull()
  }

  // Secciones reutilizables
  val instanceSection = @Composable {
    // Una sola fila: «Instancia: <nombre> ▾». Toca para cambiar, crear o borrar (borrar pide confirmación).
    Box {
      HeaderActionButton(
        label = "${stringResource(R.string.profiles_instance_section_title)}: ${gameInstances.selected.name} ▾",
        accent = false,
        onClick = { instanceMenuExpanded = true },
      )
          DropdownMenu(
            expanded = instanceMenuExpanded,
            onDismissRequest = { instanceMenuExpanded = false },
            modifier = Modifier.heightIn(max = 240.dp),
          ) {
            gameInstances.items.forEach { instance ->
              DropdownMenuItem(
                text = {
                  Column {
                    Text(
                      instance.name,
                      fontWeight = if (instance.id == gameInstances.selectedId) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(
                      if (instance.isDefault) stringResource(R.string.profiles_instance_default) else stringResource(R.string.profiles_instance_custom),
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                },
                leadingIcon = {
                  ObsidianRadioButton(
                    selected = instance.id == gameInstances.selectedId,
                    onClick = {
                      onGameInstanceSelect(instance.id)
                      instanceMenuExpanded = false
                    },
                  )
                },
                onClick = {
                  onGameInstanceSelect(instance.id)
                  instanceMenuExpanded = false
                },
              )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))

            DropdownMenuItem(
              text = { Text(stringResource(R.string.profiles_instance_create), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) },
              onClick = {
                instanceMenuExpanded = false
                showCreateInstanceDialog = true
              },
            )

            if (!gameInstances.selected.isDefault) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.profiles_instance_delete), color = MaterialTheme.colorScheme.error) },
                onClick = {
                  instanceMenuExpanded = false
                  showInstanceDeleteConfirmation = true
                },
              )
            }
          }
    }
  }

  val nonPremiumNickSelector = @Composable {
    // Fichas en fila con «+». Tocar elige; mantener pulsado abre renombrar / borrar (el borrado pide confirmación).
    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      offlineProfiles.names.forEach { name ->
        val active = name == offlineProfiles.selected
        Box {
          Column(
            modifier = Modifier
              .heightIn(min = 48.dp)
              .combinedClickable(
                onClick = { onOfflineProfileSelect(name) },
                onLongClick = {
                  onOfflineProfileSelect(name)
                  profileMenuExpanded = true
                },
              )
              .padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Text(
              name,
              fontFamily = ObsidianType.Display,
              fontSize = 14.sp,
              fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
              color = if (active) Color.White else ObsidianColors.Muted,
              maxLines = 1,
            )
            Box(Modifier.padding(top = 3.dp).width(if (active) 28.dp else 0.dp).height(2.5.dp).background(Color.White))
          }
          if (active) {
            DropdownMenu(expanded = profileMenuExpanded, onDismissRequest = { profileMenuExpanded = false }) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.profiles_rename_nick)) },
                onClick = { profileMenuExpanded = false; showRenameProfileDialog = true },
              )
              if (offlineProfiles.names.size > 1) {
                DropdownMenuItem(
                  text = { Text(stringResource(R.string.profiles_delete_nick_action, offlineProfiles.selected), color = MaterialTheme.colorScheme.error) },
                  onClick = { profileMenuExpanded = false; showDeleteConfirmation = true },
                )
              }
            }
          }
        }
      }
    }
  }

  val skinManagementContent = @Composable {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
              BorderStroke(1.dp, if (hasCustomSkin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
              RoundedCornerShape(10.dp)
            )
            .clickable {
              if (hasCustomSkin) {
                showBodyPreviewDialog = true
              } else {
                onSelectSkin()
              }
            },
          contentAlignment = Alignment.Center,
        ) {
          if (faceAvatar != null) {
            Image(
              bitmap = faceAvatar.asImageBitmap(),
              contentDescription = stringResource(R.string.profiles_skin_section_title),
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            Image(
              painter = painterResource(ObsidianKitR.drawable.obsidian_decor_avatar_bust),
              contentDescription = null,
              modifier = Modifier.size(34.dp),
            )
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            stringResource(R.string.profiles_skin_section_title),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall,
          )
          Spacer(Modifier.height(3.dp))
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (hasCustomSkin) {
              CompatibilityBadge(stringResource(R.string.profiles_skin_custom_badge))
              CompatibilityBadge(
                if (skinInfo?.isLegacy == true) stringResource(R.string.profiles_skin_legacy_badge)
                else stringResource(R.string.profiles_skin_modern_badge)
              )
            } else {
              CompatibilityBadge(stringResource(R.string.profiles_skin_default_badge))
            }
          }
          Spacer(Modifier.height(3.dp))
          Text(
            stringResource(R.string.profiles_skin_specs_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        ObsidianButton(
          onClick = onSelectSkin,
          style = ObsidianButtonStyle.Compact,
        ) {
          Text(stringResource(R.string.profiles_skin_change))
        }
        if (hasCustomSkin) {
          ObsidianTextButton(onClick = onResetSkin) {
            Text(
              stringResource(R.string.profiles_skin_reset),
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.labelSmall
            )
          }
        }
      }

      var currentIsSlim by remember(offlineProfiles.selected, skinUpdateTrigger) {
        mutableStateOf(SkinManager.getPreferredModel(context, offlineProfiles.selected))
      }

      Spacer(Modifier.height(4.dp))
      Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
      Spacer(Modifier.height(4.dp))

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          stringResource(R.string.profiles_skin_model_section),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
        )
        Text(
          stringResource(R.string.profiles_skin_model_desc),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          // Steve (Classic 4px)
          Surface(
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
              1.dp,
              if (!currentIsSlim) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            color = if (!currentIsSlim) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            modifier = Modifier
              .weight(1f)
              .clickable {
                SkinManager.setPreferredModel(context, offlineProfiles.selected, false)
                currentIsSlim = false
              },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              ObsidianRadioButton(
                selected = !currentIsSlim,
                onClick = {
                  SkinManager.setPreferredModel(context, offlineProfiles.selected, false)
                  currentIsSlim = false
                },
              )
              Text(
                stringResource(R.string.profiles_skin_model_steve),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (!currentIsSlim) FontWeight.Bold else FontWeight.Normal,
              )
            }
          }

          // Alex (Slim 3px)
          Surface(
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
              1.dp,
              if (currentIsSlim) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            color = if (currentIsSlim) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            modifier = Modifier
              .weight(1f)
              .clickable {
                SkinManager.setPreferredModel(context, offlineProfiles.selected, true)
                currentIsSlim = true
              },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              ObsidianRadioButton(
                selected = currentIsSlim,
                onClick = {
                  SkinManager.setPreferredModel(context, offlineProfiles.selected, true)
                  currentIsSlim = true
                },
              )
              Text(
                stringResource(R.string.profiles_skin_model_alex),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (currentIsSlim) FontWeight.Bold else FontWeight.Normal,
              )
            }
          }
        }
      }
    }
  }

  val premiumProfileSection = @Composable {
    if (microsoftSessionAvailable && !accountName.isNullOrBlank()) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val accountFace = faceAvatar
        if (accountFace != null && shownSkin != offlineProfiles.selected) {
          Image(
            bitmap = accountFace.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(28.dp).clip(RoundedCornerShape(2.dp)),
          )
        } else {
          Image(
            painter = painterResource(ObsidianKitR.drawable.obsidian_decor_star_badge),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
          )
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            accountName,
            fontFamily = ObsidianType.Display,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
          )
        }
      }
    }
  }

  var currentIsSlim by remember(offlineProfiles.selected, skinUpdateTrigger, activeSlot) {
    mutableStateOf(SkinManager.getPreferredModel(context, offlineProfiles.selected, activeSlot))
  }
  // obsidian:hook skin-cuenta - with the account selected, the big preview is the account's skin.
  val currentSkinBmp = remember(shownSkin, offlineProfiles.selected, skinUpdateTrigger, currentIsSlim, activeSlot) {
    val accountModel = if (shownSkin != offlineProfiles.selected) SkinManager.getPreferredModel(context, shownSkin) else currentIsSlim
    SkinManager.loadSkinOrDefault(context, shownSkin, accountModel)
  }
  var showSkinActionsDialog by remember { mutableStateOf(false) }
  val lookAtSelected = remember { dev.obsidianreborn.android.ui.launcher.PlayerLookTarget() }
  var lastTapSlot by remember { mutableStateOf(-1) }
  var lastTapAt by remember { mutableStateOf(0L) }
  val blankSkin = remember {
    android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
  }

  if (isLandscape) {
    // -------------------------------------------------------------------------
    // HORIZONTAL: arriba una fila (nicks · instancia · sesión), abajo los personajes centrados.
    // Sin cápsulas ni morados; la fila deja libre la esquina del botón ≡.
    // -------------------------------------------------------------------------
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(
              start = if (menuOnRight) 50.dp else 0.dp,
              end = if (!menuOnRight) 50.dp else 0.dp,
            ),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(modifier = Modifier.weight(1f)) {
            if (isPremiumSelected) premiumProfileSection() else nonPremiumNickSelector()
          }
          instanceSection()
          if (!microsoftSessionAvailable) {
            HeaderActionButton(label = stringResource(R.string.profiles_sign_in), accent = false, onClick = onSignIn)
          }
          if (!isPremiumSelected) {
            HeaderActionButton(label = "+ " + stringResource(R.string.profiles_add_nick).trimEnd('…'), accent = true, onClick = { showAddProfileDialog = true })
          }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(ObsidianColors.OutlineSubtle))
      }

      // Personajes: abajo, alineados al centro de la pantalla.
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
      ) {
          for (slotIndex in 0 until SkinManager.MAX_SLOTS) {
            val isSelected = (slotIndex == activeSlot)
            val hasCustom = remember(offlineProfiles.selected, skinUpdateTrigger, slotIndex) {
              SkinManager.hasCustomSkinInSlot(context, offlineProfiles.selected, slotIndex)
            }
            val slotIsSlim = if (isSelected) currentIsSlim else remember(offlineProfiles.selected, skinUpdateTrigger, slotIndex) {
              SkinManager.getPreferredModel(context, offlineProfiles.selected, slotIndex)
            }
            // obsidian:hook skin-cuenta - the account's synced skin is the selected slot's (once, not duplicated);
            // a slot with no skin is a pale translucent silhouette with a cross, not Steve.
            val hasSkin = hasCustom || (isSelected && shownSkin != offlineProfiles.selected)
            val slotBmp = remember(offlineProfiles.selected, skinUpdateTrigger, slotIndex, slotIsSlim, isSelected, currentSkinBmp, hasSkin) {
              if (!hasSkin) {
                null
              } else if (isSelected) {
                currentSkinBmp
              } else {
                SkinManager.loadSlotSkinBitmap(context, offlineProfiles.selected, slotIndex)
                  ?: SkinManager.loadSkinOrDefault(context, offlineProfiles.selected, slotIsSlim)
              }
            }

            // A tap only selects the slot (or the silhouette); the menu / skin picker opens from the
            // cross of an empty slot or with a double tap, so a stray touch changes nothing else.
            val selectOnly = {
              if (!isSelected) {
                SkinManager.setActiveSlot(context, offlineProfiles.selected, slotIndex)
                activeSlot = slotIndex
                currentIsSlim = SkinManager.getPreferredModel(context, offlineProfiles.selected, slotIndex)
              }
            }
            val openMenu = {
              selectOnly()
              if (!hasSkin) onSelectSkin() else showSkinActionsDialog = true
            }
            val tapped = {
              val now = android.os.SystemClock.uptimeMillis()
              // The card and the 3D character both report one touch: only a second tap 90–350 ms later is a double tap.
              if (lastTapSlot == slotIndex && now - lastTapAt in 90..350) {
                lastTapSlot = -1
                openMenu()
              } else {
                if (lastTapSlot != slotIndex || now - lastTapAt >= 90) {
                  lastTapSlot = slotIndex
                  lastTapAt = now
                }
                selectOnly()
              }
            }

            // Distinta profundidad y jerarquía: activa más grande y nítida, inactivas más contenidas
            Box(
              modifier = Modifier
                .width(if (isSelected) 150.dp else 112.dp)
                .fillMaxHeight(if (isSelected) 1f else 0.8f)
                .onGloballyPositioned { c ->
                  if (isSelected) {
                    val p = c.positionInRoot()
                    // The point the other characters look at: the selected one's face.
                    lookAtSelected.rootPosition = androidx.compose.ui.geometry.Offset(p.x + c.size.width / 2f, p.y + c.size.height * 0.28f)
                  }
                }
                .clickable { tapped() },
              contentAlignment = Alignment.Center,
            ) {
              // The others turn their heads, naturally, towards the selected one.
              val look = if (isSelected) null else lookAtSelected
              if (slotBmp != null) {
                Minecraft3DPlayer(
                  skinBitmap = slotBmp,
                  isSlim = slotIsSlim,
                  activeAnimation = Player3DAnimation.IDLE,
                  lookTarget = look,
                  modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (isSelected) 18.dp else 0.dp),
                  onCharacterTapped = { tapped() },
                )
              } else {
                // No skin: the same character in flat pale white at low opacity, with a cross to add one.
                Minecraft3DPlayer(
                  skinBitmap = blankSkin,
                  isSlim = slotIsSlim,
                  activeAnimation = Player3DAnimation.IDLE,
                  lookTarget = look,
                  modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (isSelected) 18.dp else 0.dp)
                    .alpha(0.35f),
                  onCharacterTapped = { tapped() },
                )
                // The cross is the button: only its box opens the skin picker.
                Box(
                  modifier = Modifier
                    .size(if (isSelected) 64.dp else 56.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .clickable { openMenu() },
                  contentAlignment = Alignment.Center,
                ) {
                  Text(
                    text = "+",
                    fontSize = if (isSelected) 36.sp else 30.sp,
                    color = Color(0xEEFFFFFF),
                    fontWeight = FontWeight.Light,
                  )
                }
              }

              // El activo se marca con una raya bajo los pies (sin cápsula).
              if (isSelected) {
                Box(
                  modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(44.dp)
                    .height(3.dp)
                    .background(ObsidianColors.Action),
                )
              }
            }
          }
      }

      // Steve / Alex en texto plano subrayado, centrado bajo los personajes.
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        HeaderActionButton(label = stringResource(R.string.profiles_skin_change).trimEnd('…'), accent = true, onClick = onSelectSkin)
        listOf(false to R.string.profiles_skin_model_steve, true to R.string.profiles_skin_model_alex).forEach { (slim, label) ->
          val on = currentIsSlim == slim
          Column(
            modifier = Modifier
              .heightIn(min = 48.dp)
              .clickable {
                SkinManager.setPreferredModel(context, offlineProfiles.selected, slim, activeSlot)
                currentIsSlim = slim
              }
              .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Text(
              text = stringResource(label),
              fontSize = 14.sp,
              fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
              color = if (on) Color.White else ObsidianColors.Muted,
            )
            Box(Modifier.padding(top = 3.dp).width(if (on) 24.dp else 0.dp).height(2.dp).background(Color.White))
          }
        }
        if (hasCustomSkin) {
          HeaderActionButton(label = stringResource(R.string.profiles_skin_reset), accent = false, onClick = onResetSkin)
        }
      }
    }
  } else {
    // -------------------------------------------------------------------------
    // MODO VERTICAL: Layout lineal tradicional
    // -------------------------------------------------------------------------
    // Sin banner ni títulos de sección: la pestaña ya dice dónde estás y la lista gana ese espacio.
    instanceSection()
    Spacer(Modifier.height(8.dp))

    ObsidianCard(
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(ObsidianMeasures.stroke, MaterialTheme.colorScheme.outline),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp),
      ) {
        Spacer(Modifier.height(14.dp))

        if (!isPremiumSelected) {
          nonPremiumNickSelector()
          Spacer(Modifier.height(8.dp))
          HeaderActionButton(label = "+ " + stringResource(R.string.profiles_add_nick).trimEnd('…'), accent = true, onClick = { showAddProfileDialog = true })
          Spacer(Modifier.height(12.dp))
          Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
          Spacer(Modifier.height(12.dp))
          skinManagementContent()
        } else {
          premiumProfileSection()
        }
      }
    }
  }

  // Diálogo: Crear instancia
  if (showCreateInstanceDialog) {
    ObsidianDialog(
      onDismissRequest = {
        showCreateInstanceDialog = false
        newInstanceName = ""
        instanceError = null
      },
      title = { Text(stringResource(R.string.profiles_create_instance_dialog_title)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(stringResource(R.string.profiles_create_instance_dialog_desc))
          ObsidianTextField(
            value = newInstanceName,
            onValueChange = {
              newInstanceName = it
              instanceError = null
            },
            placeholder = { Text(stringResource(R.string.profiles_instance_name_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
          )
          instanceError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        ObsidianButton(
          onClick = {
            val trimmed = newInstanceName.trim()
            if (trimmed.isBlank()) {
              instanceError = resources.getString(R.string.profiles_instance_name_empty_error)
            } else if (onGameInstanceCreate(trimmed)) {
              showCreateInstanceDialog = false
              newInstanceName = ""
              instanceError = null
            } else {
              instanceError = resources.getString(R.string.profiles_instance_create_error)
            }
          },
          enabled = newInstanceName.isNotBlank(),
        ) { Text(stringResource(R.string.action_add)) }
      },
      dismissButton = {
        ObsidianTextButton(
          onClick = {
            showCreateInstanceDialog = false
            newInstanceName = ""
            instanceError = null
          },
        ) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }

  // Diálogo: Eliminar instancia
  if (showInstanceDeleteConfirmation) {
    val selected = gameInstances.selected
    ObsidianDialog(
      onDismissRequest = { showInstanceDeleteConfirmation = false },
      title = { Text(stringResource(R.string.profiles_delete_instance_dialog_title)) },
      text = {
        Text(stringResource(R.string.profiles_delete_instance_dialog_desc, selected.name))
      },
      confirmButton = {
        ObsidianButton(
          onClick = {
            onGameInstanceDelete(selected.id)
            showInstanceDeleteConfirmation = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text(stringResource(R.string.action_delete)) }
      },
      dismissButton = { ObsidianTextButton(onClick = { showInstanceDeleteConfirmation = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
  }

  // Diálogo: Añadir nick
  if (showAddProfileDialog) {
    ObsidianDialog(
      onDismissRequest = {
        showAddProfileDialog = false
        newProfileName = ""
        profileError = null
      },
      title = { Text(stringResource(R.string.profiles_add_nick_dialog_title)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(stringResource(R.string.profiles_add_nick_dialog_desc))
          ObsidianTextField(
            value = newProfileName,
            onValueChange = {
              newProfileName = it
              profileError = null
            },
            placeholder = { Text(stringResource(R.string.profiles_nick_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
          )
          profileError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        ObsidianButton(
          onClick = {
            val trimmed = newProfileName.trim()
            if (trimmed.length < 3) {
              profileError = resources.getString(R.string.profiles_nick_length_error)
            } else {
              onOfflineProfileAdd(trimmed)
              showAddProfileDialog = false
              newProfileName = ""
              profileError = null
            }
          },
          enabled = newProfileName.isNotBlank(),
        ) { Text(stringResource(R.string.action_add)) }
      },
      dismissButton = {
        ObsidianTextButton(
          onClick = {
            showAddProfileDialog = false
            newProfileName = ""
            profileError = null
          },
        ) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }

  // Diálogo: Editar nombre
  if (showRenameProfileDialog) {
    RenameOfflineProfileDialog(
      profiles = offlineProfiles,
      onRename = onOfflineProfileRename,
      onDismiss = { showRenameProfileDialog = false },
    )
  }

  // Diálogo: Eliminar nick
  if (showDeleteConfirmation) {
    ObsidianDialog(
      onDismissRequest = { showDeleteConfirmation = false },
      title = { Text(stringResource(R.string.profiles_delete_nick_dialog_title)) },
      text = { Text(stringResource(R.string.profiles_delete_nick_dialog_desc, offlineProfiles.selected)) },
      confirmButton = {
        ObsidianButton(
          onClick = {
            onOfflineProfileRemove()
            showDeleteConfirmation = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text(stringResource(R.string.action_delete))
        }
      },
      dismissButton = {
        ObsidianTextButton(onClick = { showDeleteConfirmation = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  // Diálogo: Vista previa completa de skin (cuerpo 2D liviano)
  if (showBodyPreviewDialog) {
    val bodyPreview = remember(shownSkin, skinUpdateTrigger) {
      val bmp = SkinManager.loadSkinOrDefault(context, shownSkin)
      runCatching { SkinManager.renderBodyPreview(bmp, 128, 256) }.getOrNull()
    }
    val skinInfo = remember(offlineProfiles.selected, skinUpdateTrigger) {
      SkinManager.getSkinInfo(context, offlineProfiles.selected)
    }
    ObsidianDialog(
      onDismissRequest = { showBodyPreviewDialog = false },
      title = { Text(stringResource(R.string.profiles_skin_preview_title)) },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (bodyPreview != null) {
            Box(
              modifier = Modifier
                .size(136.dp, 264.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(12.dp))
                .padding(4.dp),
              contentAlignment = Alignment.Center,
            ) {
              Image(
                bitmap = bodyPreview.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(128.dp, 256.dp),
              )
            }
          }
          Text(
            offlineProfiles.selected,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
          )
          if (skinInfo != null) {
            Text(
              stringResource(
                R.string.profiles_skin_details,
                skinInfo.width,
                skinInfo.height,
                (skinInfo.fileSize + 1023) / 1024,
              ),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      },
      confirmButton = {
        ObsidianButton(onClick = { showBodyPreviewDialog = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  // Diálogo: Opciones al tocar la skin (contextual e interactivo)
  if (showSkinActionsDialog) {
    val activeHasCustom = remember(offlineProfiles.selected, skinUpdateTrigger, activeSlot) {
      SkinManager.hasCustomSkinInSlot(context, offlineProfiles.selected, activeSlot)
    }
    ObsidianDialog(
      onDismissRequest = { showSkinActionsDialog = false },
      title = { Text(stringResource(R.string.profiles_skin_section_title)) },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ObsidianButton(
            onClick = {
              showSkinActionsDialog = false
              onSelectSkin()
            },
            modifier = Modifier.fillMaxWidth(),
            style = ObsidianButtonStyle.Compact,
          ) {
            Text(stringResource(R.string.profiles_skin_choose_new))
          }

          if (activeHasCustom) {
            ObsidianButton(
              onClick = {
                showSkinActionsDialog = false
                onResetSkin()
              },
              modifier = Modifier.fillMaxWidth(),
              style = ObsidianButtonStyle.Compact,
              colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
              Text(stringResource(R.string.profiles_skin_reset), color = MaterialTheme.colorScheme.error)
            }
          }

          ObsidianButton(
            onClick = {
              showSkinActionsDialog = false
              showBodyPreviewDialog = true
            },
            modifier = Modifier.fillMaxWidth(),
            style = ObsidianButtonStyle.Secondary,
          ) {
            Text(stringResource(R.string.profiles_skin_view_body))
          }
        }
      },
      confirmButton = {
        ObsidianTextButton(onClick = { showSkinActionsDialog = false }) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }
}

@Composable
internal fun CompatibilityBadge(label: String) {
  val bgColor: Color
  val textColor: Color
  when (label) {
    "COMPATIBLE VERIFICADO", "VERIFIED COMPATIBLE", "INSTALADO", "INSTALLED" -> {
      bgColor = ObsidianColors.Action
      textColor = Color(0xFF110C1A)
    }
    "COMPATIBILIDAD PENDIENTE", "PENDING COMPATIBILITY" -> {
      bgColor = ObsidianColors.Warning
      textColor = Color(0xFF110C1A)
    }
    "EXPERIMENTAL" -> {
      bgColor = ObsidianColors.Brand
      textColor = ObsidianColors.Text
    }
    "INCOMPATIBLE" -> {
      bgColor = MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
      textColor = MaterialTheme.colorScheme.error
    }
    else -> {
      bgColor = MaterialTheme.colorScheme.surfaceVariant
      textColor = MaterialTheme.colorScheme.onSurfaceVariant
    }
  }
  Box(
    modifier = Modifier
      .background(bgColor, RoundedCornerShape(4.dp))
      .padding(horizontal = 6.dp, vertical = 2.dp),
  ) {
    Text(
      label,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Bold,
      color = textColor,
    )
  }
}

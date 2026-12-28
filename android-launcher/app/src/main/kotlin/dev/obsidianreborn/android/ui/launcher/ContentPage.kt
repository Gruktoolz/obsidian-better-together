package dev.obsidianreborn.android.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import dev.obsidian.uikit.obsidianFieldTouch
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianButtonStyle
import dev.obsidian.uikit.ObsidianColors
import dev.obsidian.uikit.ObsidianContentThumbnail
import dev.obsidian.uikit.ObsidianDialog
import dev.obsidian.uikit.ObsidianOutlinedButton
import dev.obsidian.uikit.ObsidianSwitch
import dev.obsidian.uikit.ObsidianTextButton
import dev.obsidian.uikit.ObsidianType
import dev.obsidian.uikit.R as ObsidianKitR
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.ObsidianModInfo
import dev.obsidianreborn.android.storage.ModrinthContent
import dev.obsidianreborn.android.storage.RegistryContent
import dev.obsidianreborn.android.storage.ResourcePackInfo
import dev.obsidianreborn.android.storage.ShaderCompatibilityLevel
import dev.obsidianreborn.android.storage.ShaderPackInfo
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun ContentPage(
  resourcePacks: List<ResourcePackInfo>,
  resourcePackStatus: String?,
  importingResourcePack: Boolean,
  obsidianMods: List<ObsidianModInfo>,
  registryContent: List<RegistryContent>,
  registryStatus: String?,
  registryLoading: Boolean,
  registryInstallingId: String?,
  onLoadRegistry: () -> Unit,
  onInstallRegistryContent: (RegistryContent) -> Unit,
  modrinthContent: List<ModrinthContent>,
  modrinthLoading: Boolean,
  modrinthStatus: String?,
  modrinthInstallingId: String?,
  onSearchModrinth: (String, String, String) -> Unit,
  onInstallModrinthContent: (ModrinthContent) -> Unit,
  onImportResourcePack: () -> Unit,
  onToggleResourcePack: (String, Boolean) -> Unit,
  onDeleteResourcePack: (String) -> Unit,
  onImportMod: () -> Unit,
  onToggleMod: (String, Boolean) -> Unit,
  onDeleteMod: (String, String) -> Unit,
  shaderPacks: List<ShaderPackInfo> = emptyList(),
  onImportShaderPack: () -> Unit = {},
  onToggleShaderPack: (String, Boolean) -> Unit = { _, _ -> },
  onDeleteShaderPack: (String) -> Unit = {},
  onSaveShaderOption: (String, String, String) -> Unit = { _, _, _ -> },
  onResetShaderOptions: (String) -> Unit = {},
  onSetShaderProfile: (String, String) -> Unit = { _, _ -> },
  onReorderResourcePack: (String, Boolean) -> Unit = { _, _ -> },
  onAdoptContent: (String, String) -> Unit = { _, _ -> },
  selectedInstance: GameInstance = GameInstance(GameInstance.DEFAULT_ID, GameInstance.DEFAULT_NAME),
  menuOnRight: Boolean = false,
  onOpenFiles: () -> Unit,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val configuration = LocalConfiguration.current
  val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  // 0: Texturas · 1: Shaders · 2: Mods · 3: Explorar
  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  var selectedInstalledKey by remember { mutableStateOf<String?>(null) }

  var pendingModActivation by remember { mutableStateOf<ObsidianModInfo?>(null) }
  var detailItem by remember { mutableStateOf<Any?>(null) }
  var configuringShader by remember { mutableStateOf<ShaderPackInfo?>(null) }

  // Estados de Explorar minimalistas: mezcla automática Obsidian + Modrinth, orden popular fijo, solo selector flotante de tipo
  var selectedCategory by rememberSaveable { mutableStateOf("resourcepack") } // "resourcepack", "shader", "mod"
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var categoryMenuExpanded by remember { mutableStateOf(false) }
  var lastSearchSignature by remember { mutableStateOf("") }

  LaunchedEffect(selectedTab) {
    if (selectedTab == 3) {
      if (registryContent.isEmpty() && !registryLoading) {
        onLoadRegistry()
      }
      val sig = "$selectedCategory|$searchQuery"
      if (modrinthContent.isEmpty() && !modrinthLoading && lastSearchSignature != sig) {
        lastSearchSignature = sig
        onSearchModrinth(selectedCategory, searchQuery, "downloads")
      }
    }
  }

  LaunchedEffect(selectedTab, searchQuery) {
    if (selectedTab == 3) {
      val sig = "$selectedCategory|$searchQuery"
      if (sig != lastSearchSignature && searchQuery.isNotBlank()) {
        delay(380)
        lastSearchSignature = sig
        onSearchModrinth(selectedCategory, searchQuery, "downloads")
      }
    }
  }

  fun isItemInstalled(item: Any): Boolean = when (item) {
    is RegistryContent -> when (item.kind) {
      "resourcepack" -> resourcePacks.any { it.title.equals(item.name, true) || it.fileName.startsWith(item.id, true) }
      "shader" -> shaderPacks.any { it.name.equals(item.name, true) || it.fileName.startsWith(item.id, true) }
      "mod" -> obsidianMods.any { it.id.equals(item.id, true) || it.name.equals(item.name, true) }
      else -> false
    }
    is ModrinthContent -> when (item.kind) {
      "resourcepack" -> resourcePacks.any {
        it.title.equals(item.name, true) ||
          it.fileName.startsWith(item.slug, true) ||
          (item.isCurated && it.fileName.contains(item.slug, true))
      }
      "shader" -> shaderPacks.any {
        it.name.equals(item.name, true) || it.fileName.startsWith(item.slug, true)
      }
      "mod" -> obsidianMods.any {
        it.id.equals(item.slug, true) || it.name.equals(item.name, true)
      }
      else -> false
    }
    else -> false
  }

  fun isItemVerified(item: Any): Boolean = when (item) {
    is RegistryContent -> true
    is ModrinthContent -> item.isCurated && item.kind == "resourcepack"
    else -> false
  }

  fun getItemDownloads(item: Any): Long = when (item) {
    is ModrinthContent -> item.downloads
    is RegistryContent -> 50_000L
    else -> 0L
  }

  fun getItemRecency(item: Any): String = when (item) {
    is ModrinthContent -> item.dateCreated?.ifBlank { null } ?: item.dateModified?.ifBlank { null } ?: ""
    else -> ""
  }

  fun matchesSearch(item: Any, query: String): Boolean {
    if (query.isBlank()) return true
    val q = query.trim()
    return when (item) {
      is RegistryContent -> item.name.contains(q, true) || item.summary.contains(q, true) || item.authors.contains(q, true)
      is ModrinthContent -> item.name.contains(q, true) || item.summary.contains(q, true) || item.author.contains(q, true)
      else -> false
    }
  }

  val rawExplore = remember(registryContent, modrinthContent) {
    registryContent + modrinthContent
  }

  val filteredList = remember(
    rawExplore,
    selectedCategory,
    searchQuery,
    resourcePacks,
    shaderPacks,
    obsidianMods,
  ) {
    rawExplore.asSequence()
      .filter { item ->
        when (item) {
          is RegistryContent -> item.kind == selectedCategory
          is ModrinthContent -> item.kind == selectedCategory
          else -> false
        }
      }
      .filter { matchesSearch(it, searchQuery) }
      .toList()
      .sortedByDescending { getItemDownloads(it) }
      .sortedBy { if (isItemInstalled(it)) 1 else 0 }
  }

  val activePacks = remember(resourcePacks) { resourcePacks.filter { it.isActive } }

  val categoryLabel = when (selectedCategory) {
    "shader" -> stringResource(R.string.content_category_shaders)
    "mod" -> stringResource(R.string.content_category_mods)
    else -> stringResource(R.string.content_category_resources)
  }

  val exploreSearchBox: @Composable (Modifier) -> Unit = { boxMod ->
    Box(
      modifier = boxMod
        .height(34.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(ObsidianColors.Panel)
        .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
        .padding(start = 10.dp, end = 4.dp),
      contentAlignment = Alignment.CenterStart,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (searchQuery.isEmpty()) {
            Text(
              text = stringResource(R.string.content_search_in_category, categoryLabel),
              fontFamily = ObsidianType.Ui,
              fontSize = 12.sp,
              color = ObsidianColors.Muted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            textStyle = TextStyle(
              fontFamily = ObsidianType.Ui,
              fontSize = 12.sp,
              color = ObsidianColors.Text,
            ),
            cursorBrush = SolidColor(ObsidianColors.Action),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
              onSearch = {
                lastSearchSignature = "$selectedCategory|$searchQuery"
                onSearchModrinth(selectedCategory, searchQuery, "downloads")
              },
            ),
            // obsidian:hook precarga
            // obsidian:hook precarga - the hidden game must leave the window focus to the keyboard.
            modifier = Modifier.fillMaxWidth().obsidianFieldTouch().onFocusChanged { dev.obsidian.uikit.ObsidianInput.onFieldFocus(it.isFocused) },
          )
        }
        if (registryLoading || modrinthLoading) {
          CircularProgressIndicator(
            modifier = Modifier.size(13.dp),
            strokeWidth = 1.8.dp,
            color = ObsidianColors.Action,
          )
        }
        if (searchQuery.isNotEmpty()) {
          Text(
            text = "✕",
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            color = ObsidianColors.Muted,
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .clickable {
                searchQuery = ""
                lastSearchSignature = "$selectedCategory|"
                onSearchModrinth(selectedCategory, "", "downloads")
              }
              .padding(horizontal = 5.dp, vertical = 3.dp),
          )
        }
        // Único icono pequeño de ajuste dentro del buscador -> abre ventanita flotante de tipo
        Box {
          Box(
            modifier = Modifier
              .size(26.dp)
              .clip(RoundedCornerShape(4.dp))
              .clickable { categoryMenuExpanded = true },
            contentAlignment = Alignment.Center,
          ) {
            Canvas(modifier = Modifier.size(15.dp)) {
              val w = size.width
              val h = size.height
              val stroke = 1.6.dp.toPx()
              val r = 2.dp.toPx()
              val y1 = h * 0.25f
              val y2 = h * 0.50f
              val y3 = h * 0.75f
              drawLine(ObsidianColors.Text, Offset(0f, y1), Offset(w, y1), stroke, StrokeCap.Round)
              drawCircle(ObsidianColors.Action, r, Offset(w * 0.68f, y1))
              drawLine(ObsidianColors.Text, Offset(0f, y2), Offset(w, y2), stroke, StrokeCap.Round)
              drawCircle(ObsidianColors.Action, r, Offset(w * 0.32f, y2))
              drawLine(ObsidianColors.Text, Offset(0f, y3), Offset(w, y3), stroke, StrokeCap.Round)
              drawCircle(ObsidianColors.Action, r, Offset(w * 0.75f, y3))
            }
          }
          DropdownMenu(
            expanded = categoryMenuExpanded,
            onDismissRequest = { categoryMenuExpanded = false },
            modifier = Modifier.background(ObsidianColors.Raised),
          ) {
            listOf(
              "resourcepack" to stringResource(R.string.content_category_resources),
              "shader" to stringResource(R.string.content_category_shaders),
              "mod" to stringResource(R.string.content_category_mods),
            ).forEach { (catKey, catName) ->
              val isSel = selectedCategory == catKey
              DropdownMenuItem(
                text = {
                  Text(
                    text = if (isSel) "✓  $catName" else "   $catName",
                    fontFamily = ObsidianType.Ui,
                    fontSize = 13.sp,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSel) ObsidianColors.Action else ObsidianColors.Text,
                  )
                },
                onClick = {
                  selectedCategory = catKey
                  categoryMenuExpanded = false
                  lastSearchSignature = "$catKey|$searchQuery"
                  onSearchModrinth(catKey, searchQuery, "downloads")
                },
              )
            }
          }
        }
      }
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianColors.Background)
      .padding(horizontal = 12.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    // Barra única superior: [ Texturas · Shaders · Mods · Explorar ] + buscador (en Explorar) o + Importar (en instalados)
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(
            start = if (isLandscape && menuOnRight) 50.dp else 0.dp,
            end = if (isLandscape && !menuOnRight) 50.dp else 0.dp,
          ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier
            .weight(1f, fill = !isLandscape || selectedTab != 3)
            .horizontalScroll(rememberScrollState()),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          val tabs = listOf(
            "${stringResource(R.string.content_category_resources)} (${resourcePacks.size})",
            "${stringResource(R.string.content_category_shaders)} (${shaderPacks.size})",
            "${stringResource(R.string.content_category_mods)} (${obsidianMods.size})",
            stringResource(R.string.content_tab_explore),
          )
          tabs.forEachIndexed { idx, label ->
            val active = selectedTab == idx
            Column(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable {
                  selectedTab = idx
                  selectedInstalledKey = null
                  when (idx) {
                    0 -> selectedCategory = "resourcepack"
                    1 -> selectedCategory = "shader"
                    2 -> selectedCategory = "mod"
                  }
                }
                .padding(horizontal = 4.dp, vertical = 4.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = label,
                fontFamily = ObsidianType.Display,
                fontSize = 14.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) Color.White else ObsidianColors.Muted,
                maxLines = 1,
                softWrap = false,
              )
              Box(
                modifier = Modifier
                  .width(if (active) 28.dp else 0.dp)
                  .height(2.5.dp)
                  .background(if (active) Color.White else Color.Transparent, RoundedCornerShape(1.5.dp)),
              )
            }
          }
        }

        if (selectedTab != 3) {
          ContentHeaderButton(
            label = stringResource(R.string.content_import_short),
            accent = true,
            enabled = selectedTab != 0 || !importingResourcePack,
            onClick = {
              when (selectedTab) {
                1 -> onImportShaderPack()
                2 -> onImportMod()
                else -> onImportResourcePack()
              }
            },
          )
        } else if (isLandscape) {
          exploreSearchBox(Modifier.weight(0.95f))
        }
      }
      ContentDivider()
    }

    if (!isLandscape && selectedTab == 3) {
      exploreSearchBox(Modifier.fillMaxWidth())
    }

    // 3. Cuerpo de la pestaña activa
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f),
    ) {
      when (selectedTab) {
        0 -> {
          // TEXTURAS
          Column(modifier = Modifier.fillMaxSize()) {
            if (!resourcePackStatus.isNullOrBlank()) {
              Text(
                text = resourcePackStatus,
                fontFamily = ObsidianType.Ui,
                fontSize = 12.sp,
                color = ObsidianColors.Action,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
              )
              ContentDivider()
            }

            if (resourcePacks.isEmpty()) {
              ConsoleEmptySection(
                title = stringResource(R.string.content_packs_empty_title),
                message = stringResource(R.string.content_packs_empty_desc),
                importLabel = stringResource(R.string.content_import_short),
                exploreLabel = stringResource(R.string.content_explore_category_CTA),
                onImport = onImportResourcePack,
                onExplore = {
                  selectedCategory = "resourcepack"
                  selectedTab = 3
                },
              )
            } else {
              LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(resourcePacks, key = { _, p -> "pack-${p.fileName}" }) { _, pack ->
                  val key = "pack:${pack.fileName}"
                  val selected = selectedInstalledKey == key
                  val activeIndex = activePacks.indexOfFirst { it.fileName == pack.fileName }
                  val priorityText = when {
                    !pack.isActive -> null
                    pack.priority == 1 -> stringResource(R.string.content_pack_priority_highest)
                    pack.priority > 1 -> stringResource(R.string.content_pack_priority, pack.priority)
                    else -> null
                  }
                  InstalledConsoleRow(
                    title = pack.title,
                    subtitleTag = pack.formatLabel,
                    description = pack.description,
                    iconUrl = pack.iconPath,
                    fallbackRes = ObsidianKitR.drawable.obsidian_category_resources,
                    isActive = pack.isActive,
                    switchEnabled = true,
                    selected = selected,
                    metaParts = buildList {
                      add(
                        ContentMetaPart(
                          text = stringResource(if (pack.isActive) R.string.content_status_active else R.string.content_status_inactive),
                          color = if (pack.isActive) ObsidianColors.Action else ObsidianColors.Muted,
                          bold = pack.isActive,
                        ),
                      )
                      priorityText?.let { add(ContentMetaPart(it, ObsidianColors.Muted)) }
                      add(ContentMetaPart("${maxOf(1L, pack.sizeBytes / 1024)} KB", ObsidianColors.Muted))
                      if (pack.compatibilityStatus.isNotBlank()) {
                        add(ContentMetaPart(pack.compatibilityStatus, ObsidianColors.Muted))
                      }
                      if (!pack.managed) {
                        add(ContentMetaPart(stringResource(R.string.content_external_file_hint), ObsidianColors.Warning))
                      }
                    },
                    onSelect = { selectedInstalledKey = if (selected) null else key },
                    onToggle = { onToggleResourcePack(pack.fileName, it) },
                    extraActions = {
                      if (selected) {
                        if (pack.isActive && activePacks.size > 1) {
                          ContentIconMoveButton(
                            label = "↑",
                            enabled = activeIndex > 0,
                            onClick = { onReorderResourcePack(pack.fileName, true) },
                          )
                          ContentIconMoveButton(
                            label = "↓",
                            enabled = activeIndex in 0 until activePacks.lastIndex,
                            onClick = { onReorderResourcePack(pack.fileName, false) },
                          )
                        }
                        if (pack.managed) {
                          ContentDangerTextButton(
                            label = stringResource(R.string.action_delete),
                            onClick = { onDeleteResourcePack(pack.fileName) },
                          )
                        } else {
                          ContentSecondaryRowButton(
                            label = stringResource(R.string.content_action_integrate),
                            onClick = { onAdoptContent("resourcepack", pack.fileName) },
                          )
                        }
                      }
                    },
                  )
                  ContentDivider()
                }
              }
            }
          }
        }

        1 -> {
          // SHADERS
          if (shaderPacks.isEmpty()) {
            ConsoleEmptySection(
              title = stringResource(R.string.content_shaders_empty_title),
              message = stringResource(R.string.content_shaders_empty_desc),
              importLabel = stringResource(R.string.content_import_short),
              exploreLabel = stringResource(R.string.content_explore_category_CTA),
              onImport = onImportShaderPack,
              onExplore = {
                selectedCategory = "shader"
                selectedTab = 3
              },
            )
          } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
              items(shaderPacks, key = { "shader-${it.fileName}" }) { shader ->
                val key = "shader:${shader.fileName}"
                val selected = selectedInstalledKey == key
                val canActivate = shader.compatibilityLevel != ShaderCompatibilityLevel.INCOMPATIBLE
                val compatColor = when (shader.compatibilityLevel) {
                  ShaderCompatibilityLevel.VERIFIED -> ObsidianColors.Action
                  ShaderCompatibilityLevel.EXPERIMENTAL -> ObsidianColors.Warning
                  ShaderCompatibilityLevel.INCOMPATIBLE -> ObsidianColors.Danger
                }
                val compatLabel = when (shader.compatibilityLevel) {
                  ShaderCompatibilityLevel.VERIFIED -> stringResource(R.string.content_compat_ok)
                  ShaderCompatibilityLevel.EXPERIMENTAL -> stringResource(R.string.content_compat_badge_experimental)
                  ShaderCompatibilityLevel.INCOMPATIBLE -> stringResource(R.string.content_shader_badge_incompatible)
                }
                val descriptionLine = if (!canActivate) {
                  shader.compatibilityReason.ifEmpty { stringResource(R.string.content_shader_incompatible_notice) }
                } else {
                  shader.description
                }

                InstalledConsoleRow(
                  title = shader.name,
                  subtitleTag = if (shader.isNative) "WGSL (.hshader)" else "GLSL",
                  description = descriptionLine,
                  descriptionColor = if (!canActivate) ObsidianColors.Danger else ObsidianColors.Text.copy(alpha = 0.78f),
                  iconUrl = shader.iconPath,
                  fallbackRes = ObsidianKitR.drawable.obsidian_category_shaders,
                  isActive = shader.isActive && canActivate,
                  switchEnabled = canActivate,
                  selected = selected,
                  metaParts = buildList {
                    val activeNow = shader.isActive && canActivate
                    add(
                      ContentMetaPart(
                        text = stringResource(if (activeNow) R.string.content_status_active else R.string.content_status_inactive),
                        color = if (activeNow) ObsidianColors.Action else ObsidianColors.Muted,
                        bold = activeNow,
                      ),
                    )
                    add(ContentMetaPart(compatLabel, compatColor, bold = true))
                    add(ContentMetaPart("${maxOf(1L, shader.sizeBytes / 1024)} KB", ObsidianColors.Muted))
                    if (!shader.managed) {
                      add(ContentMetaPart(stringResource(R.string.content_external_file_hint), ObsidianColors.Warning))
                    }
                  },
                  onSelect = { selectedInstalledKey = if (selected) null else key },
                  onToggle = { onToggleShaderPack(shader.fileName, it) },
                  extraActions = {
                    if (selected) {
                      if (shader.managed) {
                        ContentDangerTextButton(
                          label = stringResource(R.string.action_delete),
                          onClick = { onDeleteShaderPack(shader.fileName) },
                        )
                      } else {
                        ContentSecondaryRowButton(
                          label = stringResource(R.string.content_action_integrate),
                          onClick = { onAdoptContent("shader", shader.fileName) },
                        )
                      }
                    }
                    if (canActivate) {
                      ContentSecondaryRowButton(
                        label = stringResource(R.string.content_shader_settings_short),
                        onClick = { configuringShader = shader },
                      )
                    }
                  },
                )
                ContentDivider()
              }
            }
          }
        }

        2 -> {
          // MODS
          Column(modifier = Modifier.fillMaxSize()) {
            Text(
              text = stringResource(R.string.content_in_testing_note),
              fontFamily = ObsidianType.Ui,
              fontSize = 12.sp,
              color = ObsidianColors.Muted,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            ContentDivider()

            if (obsidianMods.isEmpty()) {
              ConsoleEmptySection(
                title = stringResource(R.string.content_mods_empty_title),
                message = stringResource(R.string.content_mods_empty_desc),
                importLabel = stringResource(R.string.content_import_short),
                exploreLabel = stringResource(R.string.content_explore_category_CTA),
                onImport = onImportMod,
                onExplore = {
                  selectedCategory = "mod"
                  selectedTab = 3
                },
              )
            } else {
              LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(obsidianMods, key = { "mod-${it.id}-${it.fileName}" }) { mod ->
                  val key = "mod:${mod.id}:${mod.fileName}"
                  val selected = selectedInstalledKey == key
                  InstalledConsoleRow(
                    title = mod.name,
                    subtitleTag = "v${mod.version}",
                    description = mod.description,
                    iconUrl = mod.iconPath,
                    fallbackRes = ObsidianKitR.drawable.obsidian_category_mods,
                    isActive = mod.isActive,
                    switchEnabled = true,
                    selected = selected,
                    metaParts = buildList {
                      add(
                        ContentMetaPart(
                          text = stringResource(if (mod.isActive) R.string.content_status_active else R.string.content_status_inactive),
                          color = if (mod.isActive) ObsidianColors.Action else ObsidianColors.Muted,
                          bold = mod.isActive,
                        ),
                      )
                      add(ContentMetaPart("${mod.api} · ${mod.side}", ObsidianColors.Muted))
                      if (mod.compatibilityStatus.isNotBlank()) {
                        add(ContentMetaPart(mod.compatibilityStatus, ObsidianColors.Muted))
                      }
                      add(ContentMetaPart(stringResource(R.string.content_in_testing), ObsidianColors.Warning))
                      add(ContentMetaPart("${maxOf(1L, mod.sizeBytes / 1024)} KB", ObsidianColors.Muted))
                      if (!mod.managed) {
                        add(ContentMetaPart(stringResource(R.string.content_external_file_hint), ObsidianColors.Warning))
                      }
                    },
                    onSelect = { selectedInstalledKey = if (selected) null else key },
                    onToggle = { enable ->
                      if (enable && mod.capabilities.isNotEmpty()) pendingModActivation = mod
                      else onToggleMod(mod.id, enable)
                    },
                    extraActions = {
                      if (selected) {
                        if (mod.managed) {
                          ContentDangerTextButton(
                            label = stringResource(R.string.action_delete),
                            onClick = { onDeleteMod(mod.id, mod.fileName) },
                          )
                        } else {
                          ContentSecondaryRowButton(
                            label = stringResource(R.string.content_action_integrate),
                            onClick = {
                              val isJava = mod.fileName.startsWith("java:")
                              onAdoptContent(if (isJava) "javacarry" else "mod", if (isJava) mod.id else mod.fileName)
                            },
                          )
                        }
                      }
                    },
                  )
                  ContentDivider()
                }
              }
            }
          }
        }

        else -> {
          // EXPLORAR: sin barras extra arriba; toda la altura va directo a la lista de resultados
          Column(
            modifier = Modifier.fillMaxSize(),
          ) {
            val registryFailed = !registryLoading && registryContent.isEmpty() && !registryStatus.isNullOrBlank()
            val modrinthFailed = !modrinthLoading && modrinthContent.isEmpty() && !modrinthStatus.isNullOrBlank()
            val errorMessage = listOfNotNull(
              registryStatus?.takeIf { registryFailed },
              modrinthStatus?.takeIf { modrinthFailed },
            ).joinToString(" · ")
            if (errorMessage.isNotBlank()) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = errorMessage,
                  fontFamily = ObsidianType.Ui,
                  fontSize = 12.sp,
                  color = ObsidianColors.Warning,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                ContentSecondaryRowButton(
                  label = stringResource(R.string.content_action_retry),
                  onClick = {
                    onLoadRegistry()
                    lastSearchSignature = "$selectedCategory|$searchQuery"
                    onSearchModrinth(selectedCategory, searchQuery, "downloads")
                  },
                )
              }
              ContentDivider()
            }

            if ((registryLoading || modrinthLoading) && filteredList.isEmpty()) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.Center,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = ObsidianColors.Action,
                  )
                  Text(
                    text = stringResource(R.string.content_loading_catalog),
                    fontFamily = ObsidianType.Ui,
                    fontSize = 13.sp,
                    color = ObsidianColors.Muted,
                  )
                }
              }
            } else if (filteredList.isEmpty()) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.CenterStart,
              ) {
                Column(
                  modifier = Modifier.padding(horizontal = 8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Text(
                    text = stringResource(R.string.content_no_results_title),
                    fontFamily = ObsidianType.Display,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianColors.Text,
                  )
                  Text(
                    text = stringResource(R.string.content_no_results_desc),
                    fontFamily = ObsidianType.Ui,
                    fontSize = 13.sp,
                    color = ObsidianColors.Muted,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (searchQuery.isNotBlank()) {
                      ContentSecondaryRowButton(
                        label = stringResource(R.string.action_reset_filters),
                        onClick = {
                          searchQuery = ""
                          lastSearchSignature = "$selectedCategory|"
                          onSearchModrinth(selectedCategory, "", "downloads")
                        },
                      )
                    }
                    ContentSecondaryRowButton(
                      label = stringResource(R.string.content_action_retry),
                      onClick = {
                        onLoadRegistry()
                        lastSearchSignature = "$selectedCategory|$searchQuery"
                        onSearchModrinth(selectedCategory, searchQuery, "downloads")
                      },
                    )
                  }
                }
              }
            } else {
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
              ) {
                if (selectedCategory == "mod") {
                  item(key = "explore-mods-testing-note") {
                    Text(
                      text = stringResource(R.string.content_in_testing_note),
                      fontFamily = ObsidianType.Ui,
                      fontSize = 12.sp,
                      color = ObsidianColors.Muted,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                    ContentDivider()
                  }
                }
                items(
                  items = filteredList,
                  key = { item ->
                    when (item) {
                      is RegistryContent -> "reg-${item.id}"
                      is ModrinthContent -> "modrinth-${item.id}"
                      else -> item.hashCode().toString()
                    }
                  },
                ) { item ->
                  ExploreConsoleRow(
                    item = item,
                    isInstalled = isItemInstalled(item),
                    registryInstallingId = registryInstallingId,
                    modrinthInstallingId = modrinthInstallingId,
                    onInstallRegistry = onInstallRegistryContent,
                    onInstallModrinth = onInstallModrinthContent,
                    onViewDetails = { detailItem = it },
                    onNavigateInstalled = { kind ->
                      selectedTab = when (kind) {
                        "shader" -> 1
                        "mod" -> 2
                        else -> 0
                      }
                    },
                  )
                  ContentDivider()
                }
              }
            }
          }
        }
      }
    }
  }

  // Diálogo de detalle completo (al tocar un resultado de Explorar)
  detailItem?.let { item ->
    when (item) {
      is RegistryContent -> {
        ObsidianDialog(
          onDismissRequest = { detailItem = null },
          title = { Text(item.name) },
          text = {
            Column(
              modifier = Modifier
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(stringResource(R.string.content_item_origin_obsidian), color = ObsidianColors.Action, fontWeight = FontWeight.SemiBold)
              Text(stringResource(R.string.content_item_type, item.kind.uppercase()), color = ObsidianColors.Muted)
              if (item.kind == "mod") {
                Text(stringResource(R.string.content_in_testing_note), color = ObsidianColors.Warning, style = MaterialTheme.typography.bodySmall)
              }
              Text("${stringResource(R.string.content_item_version, item.version)} · ${stringResource(R.string.content_item_size, item.sizeBytes / 1024)}", color = ObsidianColors.Muted)
              if (item.authors.isNotBlank()) Text(item.authors, color = ObsidianColors.Muted)
              // obsidian:hook contenido-catalogo - the whole description, not the one-line summary.
              Text(item.description.ifBlank { item.summary }, color = ObsidianColors.Text)
              if (item.tags.isNotBlank()) Text(item.tags, color = ObsidianColors.Muted, style = MaterialTheme.typography.bodySmall)
              Text(stringResource(R.string.content_item_compatibility_verified), color = ObsidianColors.Action, style = MaterialTheme.typography.bodySmall)
            }
          },
          dismissButton = {
            ObsidianOutlinedButton(
              onClick = { detailItem = null },
              modifier = Modifier.padding(end = 8.dp),
            ) {
              Text(stringResource(R.string.action_close))
            }
          },
          confirmButton = {
            if (isItemInstalled(item)) {
              ObsidianButton(
                onClick = {
                  detailItem = null
                  selectedTab = when (item.kind) {
                    "shader" -> 1
                    "mod" -> 2
                    else -> 0
                  }
                },
                style = ObsidianButtonStyle.Secondary,
              ) {
                Text(stringResource(R.string.content_action_view_installed))
              }
            } else {
              ObsidianButton(
                onClick = {
                  detailItem = null
                  onInstallRegistryContent(item)
                },
                enabled = registryInstallingId == null,
                style = ObsidianButtonStyle.Action,
              ) {
                Text(stringResource(R.string.action_install))
              }
            }
          },
        )
      }
      is ModrinthContent -> {
        ObsidianDialog(
          onDismissRequest = { detailItem = null },
          title = { Text(item.name) },
          text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(stringResource(R.string.content_item_origin_modrinth), fontWeight = FontWeight.SemiBold, color = ObsidianColors.Text)
              Text("${stringResource(R.string.content_item_author, item.author)} · ${stringResource(R.string.content_item_type, item.kind.uppercase())}", color = ObsidianColors.Muted)
              Text(stringResource(R.string.content_downloads_count, item.downloads), color = ObsidianColors.Muted)
              Text(item.summary, color = ObsidianColors.Text)
              if (item.kind != "shader" && item.kind != "resourcepack") {
                Text(
                  text = stringResource(R.string.content_external_install_blocked),
                  style = MaterialTheme.typography.bodySmall,
                  color = ObsidianColors.Warning,
                )
              }
            }
          },
          dismissButton = {
            ObsidianOutlinedButton(
              onClick = { detailItem = null },
              modifier = Modifier.padding(end = 8.dp),
            ) {
              Text(stringResource(R.string.action_close))
            }
          },
          confirmButton = {
            if (item.kind == "shader" || item.kind == "resourcepack") {
              ObsidianButton(
                onClick = {
                  detailItem = null
                  onInstallModrinthContent(item)
                },
                enabled = modrinthInstallingId == null,
                style = ObsidianButtonStyle.Action,
              ) {
                Text(stringResource(R.string.action_install))
              }
            } else {
              ObsidianButton(
                onClick = {
                  val webUrl = item.page.ifBlank { "https://modrinth.com/${item.kind}/${item.slug}" }
                  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))) }
                },
                style = ObsidianButtonStyle.Secondary,
              ) {
                Text(stringResource(R.string.content_open_original_page))
              }
            }
          },
        )
      }
    }
  }

  // Diálogo de confirmación de capacidades del mod
  pendingModActivation?.let { mod ->
    val permissionLabels = mod.capabilities.map { capability ->
      when (capability) {
        "game-read" -> resources.getString(R.string.content_perm_read_game)
        "chat" -> resources.getString(R.string.content_perm_chat)
        "hud" -> resources.getString(R.string.content_perm_hud)
        "storage" -> resources.getString(R.string.content_perm_storage)
        "command" -> resources.getString(R.string.content_perm_commands)
        "registries" -> resources.getString(R.string.content_perm_blocks_items)
        "ui" -> resources.getString(R.string.content_perm_screens)
        "render" -> resources.getString(R.string.content_perm_camera)
        "input" -> resources.getString(R.string.content_perm_input)
        "players" -> resources.getString(R.string.content_perm_players)
        "world" -> resources.getString(R.string.content_perm_world)
        "recipes" -> resources.getString(R.string.content_perm_recipes)
        else -> capability
      }
    }
    ObsidianDialog(
      onDismissRequest = { pendingModActivation = null },
      title = { Text(stringResource(R.string.content_activate_mod_dialog_title, mod.name)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (mod.source == "Modrinth") {
            Text(stringResource(R.string.content_analysis_result, mod.supportLabel))
            Text(mod.supportSummary.ifBlank { stringResource(R.string.content_port_notice) })
            if (mod.capabilities.isNotEmpty()) {
              Text(stringResource(R.string.content_omitted_capabilities, mod.capabilities.joinToString()))
            }
          } else {
            Text(stringResource(R.string.content_mod_api_request, mod.api, mod.side))
            Text(stringResource(R.string.content_mod_permissions, permissionLabels.ifEmpty { listOf(stringResource(R.string.content_perm_none_declared)) }.joinToString()))
            Text(stringResource(R.string.content_trust_notice))
          }
        }
      },
      dismissButton = {
        ObsidianOutlinedButton(
          onClick = { pendingModActivation = null },
          modifier = Modifier.padding(end = 8.dp),
        ) {
          Text(stringResource(R.string.action_cancel))
        }
      },
      confirmButton = {
        ObsidianButton(
          onClick = {
            onToggleMod(mod.id, true)
            pendingModActivation = null
          },
        ) {
          Text(stringResource(R.string.action_add))
        }
      },
    )
  }

  configuringShader?.let { shader ->
    ShaderSettingsDialog(
      shader = shader,
      onDismiss = { configuringShader = null },
      onSaveOption = { key, value -> onSaveShaderOption(shader.fileName, key, value) },
      onSetProfile = { profile -> onSetShaderProfile(shader.fileName, profile) },
      onResetAll = { onResetShaderOptions(shader.fileName) },
    )
  }
}

private data class ContentMetaPart(
  val text: String,
  val color: Color,
  val bold: Boolean = false,
)

@Composable
private fun InstalledConsoleRow(
  title: String,
  subtitleTag: String,
  description: String,
  descriptionColor: Color = ObsidianColors.Text.copy(alpha = 0.78f),
  iconUrl: String?,
  fallbackRes: Int,
  isActive: Boolean,
  switchEnabled: Boolean,
  selected: Boolean,
  metaParts: List<ContentMetaPart>,
  onSelect: () -> Unit,
  onToggle: (Boolean) -> Unit,
  extraActions: @Composable RowScope.() -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(if (selected) ObsidianColors.Panel.copy(alpha = 0.72f) else Color.Transparent)
      .clickable(onClick = onSelect)
      .padding(horizontal = 6.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (selected) {
      Box(
        modifier = Modifier
          .width(3.dp)
          .height(34.dp)
          .background(ObsidianColors.Action, RoundedCornerShape(2.dp)),
      )
    } else {
      Spacer(Modifier.width(3.dp))
    }

    ObsidianContentThumbnail(
      url = iconUrl,
      localFallbackRes = fallbackRes,
      contentDescription = title,
      modifier = Modifier
        .size(42.dp)
        .clip(RoundedCornerShape(6.dp)),
    )

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = title,
          fontFamily = ObsidianType.Display,
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
          color = ObsidianColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (subtitleTag.isNotBlank()) {
          Text(
            text = "·  $subtitleTag",
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            color = ObsidianColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (description.isNotBlank()) {
        Text(
          text = description,
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          color = descriptionColor,
          maxLines = if (selected) 2 else 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        metaParts.forEachIndexed { idx, part ->
          if (idx > 0) {
            Text(
              text = "·",
              fontFamily = ObsidianType.Ui,
              fontSize = 11.sp,
              color = ObsidianColors.Muted.copy(alpha = 0.65f),
            )
          }
          Text(
            text = part.text,
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            fontWeight = if (part.bold) FontWeight.SemiBold else FontWeight.Normal,
            color = part.color,
            softWrap = false,
          )
        }
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      extraActions()
      ObsidianSwitch(
        checked = isActive,
        enabled = switchEnabled,
        onCheckedChange = onToggle,
      )
    }
  }
}

@Composable
private fun ExploreConsoleRow(
  item: Any,
  isInstalled: Boolean,
  registryInstallingId: String?,
  modrinthInstallingId: String?,
  onInstallRegistry: (RegistryContent) -> Unit,
  onInstallModrinth: (ModrinthContent) -> Unit,
  onViewDetails: (Any) -> Unit,
  onNavigateInstalled: (String) -> Unit,
) {
  when (item) {
    is RegistryContent -> {
      val fallbackRes = when (item.kind) {
        "shader" -> ObsidianKitR.drawable.obsidian_category_shaders
        "resourcepack" -> ObsidianKitR.drawable.obsidian_category_resources
        else -> ObsidianKitR.drawable.obsidian_category_mods
      }
      val isInstalling = registryInstallingId == item.id
      val kindLabel = when (item.kind) {
        "shader" -> stringResource(R.string.content_category_shaders)
        "resourcepack" -> stringResource(R.string.content_category_resources)
        else -> stringResource(R.string.content_category_mods)
      }

      // obsidian:hook contenido-catalogo - one clear row: what it is, what it does, whether it fits.
      ExploreConsoleRowLayout(
        title = item.name,
        author = item.authors,
        summary = item.summary,
        iconUrl = item.iconUrl,
        fallbackRes = fallbackRes,
        metaParts = buildList {
          add(ContentMetaPart(stringResource(R.string.content_provider_obsidian), ObsidianColors.Action, bold = true))
          add(ContentMetaPart(kindLabel, ObsidianColors.Muted))
          add(ContentMetaPart("v${item.version} · ${maxOf(1L, item.sizeBytes / 1024)} KB", ObsidianColors.Muted))
          add(ContentMetaPart("${stringResource(R.string.content_compat_ok)} ✓", ObsidianColors.Action, bold = true))
          if (item.kind == "mod") {
            add(ContentMetaPart(stringResource(R.string.content_in_testing), ObsidianColors.Warning))
          }
        },
        onClick = { onViewDetails(item) },
        actionContent = {
          if (isInstalled) {
            ContentInstalledStatusButton { onNavigateInstalled(item.kind) }
          } else {
            ContentPrimaryRowButton(
              label = if (isInstalling) stringResource(R.string.content_installing) else stringResource(R.string.action_install),
              loading = isInstalling,
              enabled = registryInstallingId == null,
              onClick = { onInstallRegistry(item) },
            )
          }
        },
      )
    }

    is ModrinthContent -> {
      val isCompatible = item.kind == "resourcepack" && item.isCurated
      val fallbackRes = when (item.kind) {
        "shader" -> ObsidianKitR.drawable.obsidian_category_shaders
        "resourcepack" -> ObsidianKitR.drawable.obsidian_category_resources
        else -> ObsidianKitR.drawable.obsidian_category_mods
      }
      val isInstalling = modrinthInstallingId == item.id
      val canDirectInstall = item.kind == "shader" || item.kind == "resourcepack"

      ExploreConsoleRowLayout(
        title = item.name,
        author = item.author,
        summary = item.summary,
        iconUrl = item.iconUrl,
        fallbackRes = fallbackRes,
        metaParts = buildList {
          add(ContentMetaPart(stringResource(R.string.content_provider_modrinth), ObsidianColors.Text, bold = true))
          add(ContentMetaPart(stringResource(R.string.content_downloads_compact, formatCompactDownloads(item.downloads)), ObsidianColors.Muted))
          add(
            ContentMetaPart(
              text = when {
                isInstalled -> "${stringResource(R.string.content_status_installed)} ✓"
                isCompatible -> "${stringResource(R.string.content_filter_ready)} ✓"
                else -> stringResource(R.string.content_compat_badge_experimental)
              },
              color = if (isCompatible || isInstalled) ObsidianColors.Action else ObsidianColors.Muted,
              bold = isCompatible || isInstalled,
            ),
          )
        },
        onClick = { onViewDetails(item) },
        actionContent = {
          when {
            isInstalled -> ContentInstalledStatusButton { onNavigateInstalled(item.kind) }
            canDirectInstall -> ContentPrimaryRowButton(
              label = if (isInstalling) stringResource(R.string.content_installing) else stringResource(R.string.action_install),
              loading = isInstalling,
              enabled = modrinthInstallingId == null,
              onClick = { onInstallModrinth(item) },
            )
            else -> ContentSecondaryRowButton(
              label = stringResource(R.string.content_action_view),
              onClick = { onViewDetails(item) },
            )
          }
        },
      )
    }
  }
}

@Composable
private fun ExploreConsoleRowLayout(
  title: String,
  author: String,
  summary: String,
  iconUrl: String?,
  fallbackRes: Int,
  metaParts: List<ContentMetaPart>,
  onClick: () -> Unit,
  actionContent: @Composable () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 6.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    ObsidianContentThumbnail(
      url = iconUrl,
      localFallbackRes = fallbackRes,
      contentDescription = title,
      modifier = Modifier
        .size(44.dp)
        .clip(RoundedCornerShape(6.dp)),
    )

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = title,
          fontFamily = ObsidianType.Display,
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
          color = ObsidianColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (author.isNotBlank()) {
          Text(
            text = "·  $author",
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            color = ObsidianColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (summary.isNotBlank()) {
        Text(
          text = summary,
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          color = ObsidianColors.Text.copy(alpha = 0.78f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        metaParts.forEachIndexed { idx, part ->
          if (idx > 0) {
            Text(
              text = "·",
              fontFamily = ObsidianType.Ui,
              fontSize = 11.sp,
              color = ObsidianColors.Muted.copy(alpha = 0.65f),
            )
          }
          Text(
            text = part.text,
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            fontWeight = if (part.bold) FontWeight.SemiBold else FontWeight.Normal,
            color = part.color,
            softWrap = false,
          )
        }
      }
    }

    actionContent()
  }
}

private fun formatCompactDownloads(count: Long): String = when {
  count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
  count >= 1_000L -> "${count / 1_000L}K"
  else -> count.toString()
}

@Composable
private fun ConsoleEmptySection(
  title: String,
  message: String,
  importLabel: String,
  exploreLabel: String,
  onImport: () -> Unit,
  onExplore: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 8.dp, vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = title,
      fontFamily = ObsidianType.Display,
      fontSize = 16.sp,
      fontWeight = FontWeight.SemiBold,
      color = ObsidianColors.Text,
    )
    Text(
      text = message,
      fontFamily = ObsidianType.Ui,
      fontSize = 13.sp,
      color = ObsidianColors.Muted,
    )
    Spacer(Modifier.height(2.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ContentPrimaryRowButton(label = importLabel, loading = false, enabled = true, onClick = onImport)
      ContentSecondaryRowButton(label = exploreLabel, onClick = onExplore)
    }
  }
}

@Composable
private fun ContentDivider() {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(ObsidianColors.OutlineSubtle),
  )
}

@Composable
private fun ContentHeaderButton(
  label: String,
  accent: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(32.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (accent) ObsidianColors.Raised else ObsidianColors.Panel)
      .border(
        width = 1.dp,
        color = if (accent) ObsidianColors.Action.copy(alpha = 0.65f) else ObsidianColors.OutlineSubtle,
        shape = RoundedCornerShape(6.dp),
      )
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = if (enabled) ObsidianColors.Text else ObsidianColors.Muted,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun ContentToolbarButton(
  label: String,
  active: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(40.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (active) ObsidianColors.Raised else ObsidianColors.Panel)
      .border(
        width = 1.dp,
        color = if (active) Color.White.copy(alpha = 0.55f) else ObsidianColors.OutlineSubtle,
        shape = RoundedCornerShape(6.dp),
      )
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
      color = if (active) Color.White else ObsidianColors.Text,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun ContentFilterGroupLabel(text: String) {
  Text(
    text = text,
    fontFamily = ObsidianType.Ui,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    color = ObsidianColors.Muted,
    maxLines = 1,
    softWrap = false,
  )
}

@Composable
private fun ContentFilterDivider() {
  Spacer(
    modifier = Modifier
      .width(1.dp)
      .height(16.dp)
      .background(ObsidianColors.OutlineSubtle),
  )
}

@Composable
private fun ContentFlatFilterOption(
  label: String,
  selected: Boolean,
  accentGreen: Boolean = false,
  onClick: () -> Unit,
) {
  Column(
    modifier = Modifier
      .clip(RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 6.dp, vertical = 3.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      color = when {
        selected && accentGreen -> ObsidianColors.Action
        selected -> Color.White
        else -> ObsidianColors.Muted
      },
      maxLines = 1,
      softWrap = false,
    )
    if (selected && !accentGreen) {
      Box(
        modifier = Modifier
          .width(18.dp)
          .height(2.dp)
          .background(Color.White, RoundedCornerShape(1.dp)),
      )
    } else {
      Spacer(Modifier.height(2.dp))
    }
  }
}

@Composable
private fun ContentIconMoveButton(
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .width(32.dp)
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (enabled) ObsidianColors.Panel else ObsidianColors.Panel.copy(alpha = 0.35f))
      .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
      .clickable(enabled = enabled, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 13.sp,
      fontWeight = FontWeight.Bold,
      color = if (enabled) ObsidianColors.Text else ObsidianColors.Muted.copy(alpha = 0.45f),
    )
  }
}

@Composable
private fun ContentSecondaryRowButton(
  label: String,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(ObsidianColors.Raised)
      .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 11.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = ObsidianColors.Text,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun ContentDangerTextButton(
  label: String,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(ObsidianColors.Panel)
      .border(1.dp, ObsidianColors.Danger.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = ObsidianColors.Danger,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun ContentInstalledStatusButton(onClick: () -> Unit) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(ObsidianColors.Raised)
      .border(1.dp, ObsidianColors.Action.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 11.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = stringResource(R.string.content_status_installed),
      fontFamily = ObsidianType.Ui,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      color = ObsidianColors.Action,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun ContentPrimaryRowButton(
  label: String,
  loading: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (enabled) ObsidianColors.Action else ObsidianColors.Panel)
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (loading) {
        CircularProgressIndicator(
          modifier = Modifier.size(12.dp),
          strokeWidth = 2.dp,
          color = ObsidianColors.ActionText,
        )
      }
      Text(
        text = label,
        fontFamily = ObsidianType.Display,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = if (enabled) ObsidianColors.ActionText else ObsidianColors.Muted,
        maxLines = 1,
        softWrap = false,
      )
    }
  }
}

@Composable
private fun ShaderSettingsDialog(
  shader: ShaderPackInfo,
  onDismiss: () -> Unit,
  onSaveOption: (key: String, value: String) -> Unit,
  onSetProfile: (profile: String) -> Unit,
  onResetAll: () -> Unit,
) {
  val optionValues = remember(shader) {
    mutableStateMapOf<String, String>().apply {
      shader.options.forEach { put(it.id, it.currentValue) }
    }
  }
  var selectedProfile by remember(shader) {
    mutableStateOf(
      shader.currentProfile ?: shader.profiles.firstOrNull { p ->
        val pVals = shader.profileValues[p] ?: emptyMap()
        pVals.isNotEmpty() && pVals.all { (k, v) -> optionValues[k] == v }
      },
    )
  }

  val compatColor = when (shader.compatibilityLevel) {
    ShaderCompatibilityLevel.VERIFIED -> ObsidianColors.Action
    ShaderCompatibilityLevel.EXPERIMENTAL -> ObsidianColors.Warning
    ShaderCompatibilityLevel.INCOMPATIBLE -> ObsidianColors.Danger
  }
  val compatText = when (shader.compatibilityLevel) {
    ShaderCompatibilityLevel.VERIFIED -> stringResource(R.string.content_compat_ok)
    ShaderCompatibilityLevel.EXPERIMENTAL -> stringResource(R.string.content_compat_badge_experimental)
    ShaderCompatibilityLevel.INCOMPATIBLE -> stringResource(R.string.content_shader_badge_incompatible)
  }

  ObsidianDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = shader.name,
          fontFamily = ObsidianType.Display,
          fontSize = 18.sp,
          fontWeight = FontWeight.Bold,
          color = ObsidianColors.Text,
        )
        Text(
          text = "${stringResource(R.string.content_shader_settings_title)} · $compatText",
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
          color = compatColor,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (shader.profiles.isNotEmpty()) {
          Text(
            text = stringResource(R.string.content_shader_profile),
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ObsidianColors.Muted,
          )
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            shader.profiles.forEach { profile ->
              val isSelected = selectedProfile == profile
              Box(
                modifier = Modifier
                  .height(34.dp)
                  .clip(RoundedCornerShape(6.dp))
                  .background(if (isSelected) ObsidianColors.Action else ObsidianColors.Raised)
                  .border(
                    1.dp,
                    if (isSelected) ObsidianColors.Action else ObsidianColors.OutlineSubtle,
                    RoundedCornerShape(6.dp),
                  )
                  .clickable {
                    selectedProfile = profile
                    val pVals = shader.profileValues[profile] ?: emptyMap()
                    pVals.forEach { (k, v) -> optionValues[k] = v }
                    onSetProfile(profile)
                  }
                  .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = shader.profileLabels[profile] ?: profile,
                  fontFamily = ObsidianType.Ui,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = if (isSelected) ObsidianColors.ActionText else ObsidianColors.Text,
                  maxLines = 1,
                )
              }
            }
          }
          ContentDivider()
        }

        if (shader.options.isEmpty()) {
          Text(
            text = stringResource(R.string.content_shader_no_options),
            fontFamily = ObsidianType.Ui,
            fontSize = 13.sp,
            color = ObsidianColors.Muted,
            modifier = Modifier.padding(vertical = 8.dp),
          )
        } else {
          shader.options.forEach { opt ->
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = opt.name,
                    fontFamily = ObsidianType.Ui,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianColors.Text,
                  )
                  if (opt.description.isNotBlank()) {
                    Text(
                      text = opt.description,
                      fontFamily = ObsidianType.Ui,
                      fontSize = 12.sp,
                      color = ObsidianColors.Muted,
                    )
                  }
                }
                ObsidianTextButton(
                  onClick = {
                    selectedProfile = null
                    optionValues[opt.id] = opt.defaultValue
                  },
                ) {
                  Text(
                    text = stringResource(R.string.content_shader_reset_option),
                    fontSize = 11.sp,
                  )
                }
              }

              when (opt.kind) {
                "switch" -> {
                  val curBool = optionValues[opt.id]?.let { it.equals("true", true) || it == "ON" } ?: false
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text = if (curBool) "ON" else "OFF",
                      fontFamily = ObsidianType.Ui,
                      fontSize = 12.sp,
                      fontWeight = FontWeight.Bold,
                      color = if (curBool) ObsidianColors.Action else ObsidianColors.Muted,
                    )
                    ObsidianSwitch(
                      checked = curBool,
                      onCheckedChange = { checked ->
                        selectedProfile = null
                        optionValues[opt.id] = if (checked) "true" else "false"
                      },
                    )
                  }
                }
                "slider" -> {
                  val curFloat = optionValues[opt.id]?.toFloatOrNull() ?: opt.min
                  val safeMax = maxOf(opt.min + 0.01f, opt.max)
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    Slider(
                      value = curFloat.coerceIn(opt.min, safeMax),
                      onValueChange = { newVal ->
                        selectedProfile = null
                        optionValues[opt.id] = String.format(Locale.US, "%.2f", newVal)
                      },
                      valueRange = opt.min..safeMax,
                      colors = SliderDefaults.colors(
                        thumbColor = ObsidianColors.Action,
                        activeTrackColor = ObsidianColors.Action,
                        inactiveTrackColor = ObsidianColors.OutlineSubtle,
                      ),
                      modifier = Modifier.weight(1f),
                    )
                    Text(
                      text = optionValues[opt.id] ?: String.format(Locale.US, "%.2f", curFloat),
                      fontFamily = ObsidianType.Ui,
                      fontSize = 12.sp,
                      fontWeight = FontWeight.Bold,
                      color = ObsidianColors.Text,
                    )
                  }
                }
                else -> {
                  if (opt.choices.isNotEmpty()) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      opt.choices.forEach { choice ->
                        val isSelected = optionValues[opt.id] == choice
                        Box(
                          modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) ObsidianColors.Action else ObsidianColors.Raised)
                            .border(
                              1.dp,
                              if (isSelected) ObsidianColors.Action else ObsidianColors.OutlineSubtle,
                              RoundedCornerShape(6.dp),
                            )
                            .clickable {
                              selectedProfile = null
                              optionValues[opt.id] = choice
                            }
                            .padding(horizontal = 10.dp),
                          contentAlignment = Alignment.Center,
                        ) {
                          Text(
                            text = choice,
                            fontFamily = ObsidianType.Ui,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) ObsidianColors.ActionText else ObsidianColors.Text,
                            maxLines = 1,
                          )
                        }
                      }
                    }
                  } else {
                    Text(
                      text = optionValues[opt.id] ?: opt.defaultValue,
                      fontFamily = ObsidianType.Ui,
                      fontSize = 12.sp,
                      color = ObsidianColors.Muted,
                    )
                  }
                }
              }
            }
            ContentDivider()
          }
        }
      }
    },
    dismissButton = {
      ObsidianOutlinedButton(
        onClick = {
          onResetAll()
          selectedProfile = null
          shader.options.forEach { optionValues[it.id] = it.defaultValue }
          onDismiss()
        },
        modifier = Modifier.padding(end = 8.dp),
      ) {
        Text(stringResource(R.string.content_shader_reset_all), color = ObsidianColors.Danger)
      }
    },
    confirmButton = {
      ObsidianButton(
        onClick = {
          shader.options.forEach { opt ->
            val cur = optionValues[opt.id]
            if (cur != null && cur != opt.currentValue) {
              onSaveOption(opt.id, cur)
            }
          }
          onDismiss()
        },
        style = ObsidianButtonStyle.Primary,
        shape = RoundedCornerShape(6.dp),
      ) {
        Text(stringResource(R.string.content_shader_save_apply))
      }
    },
  )
}

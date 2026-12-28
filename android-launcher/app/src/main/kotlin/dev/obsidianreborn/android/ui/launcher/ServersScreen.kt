package dev.obsidianreborn.android.ui

import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import dev.obsidian.uikit.obsidianFieldTouch
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.obsidian.uikit.*
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.servers.ServerList
import dev.obsidianreborn.android.servers.ServerPing
import dev.obsidianreborn.android.servers.ServerStatus
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.GameInstanceStore
import dev.obsidianreborn.android.storage.MojangStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/**
 * Known server entry. `premium`: requires an official Microsoft/Minecraft account when true,
 * false for non-premium, null when unknown.
 */
private data class Known(val name: String, val address: String, val premium: Boolean?, val lang: String)

private val KNOWN = listOf(
  // Spanish
  Known("Universocraft", "mc.universocraft.com", false, "es"),
  Known("Gamster", "mc.gamster.org", false, "es"),
  // English
  Known("Hypixel", "mc.hypixel.net", true, "en"),
  Known("CubeCraft", "play.cubecraft.net", true, "en"),
  Known("Minehut", "minehut.com", true, "en"),
  Known("Wynncraft", "play.wynncraft.com", true, "en"),
  Known("ManaCube", "play.manacube.com", true, "en"),
  Known("Complex Gaming", "hub.mc-complex.com", true, "en"),
  Known("MCCentral", "mccentral.org", true, "en"),
  Known("Hoplite", "hoplite.gg", true, "en"),
  Known("Minemen Club NA", "na.minemen.club", true, "en"),
  Known("Minemen Club EU", "eu.minemen.club", true, "en"),
  Known("PvP Legacy", "pvplegacy.net", true, "en"),
  Known("Lemon Cloud", "play.lemoncloud.net", true, "en"),
  Known("OPBlocks", "play.opblocks.com", true, "en"),
  Known("Purple Prison", "purpleprison.net", true, "en"),
  Known("Cosmic PvP", "play.cosmicpvp.com", true, "en"),
  Known("Skyblock.net", "skyblock.net", true, "en"),
  Known("Origin Realms", "play.originrealms.com", true, "en"),
  Known("EarthMC", "play.earthmc.net", true, "en"),
  Known("Bedwars Practice", "bedwarspractice.club", true, "en"),
  Known("2b2t", "2b2t.org", true, "en"),
  Known("Advancius", "mc.advancius.net", null, "en"),
  Known("OneBlock MC", "play.oneblockmc.com", null, "en"),
  Known("CraftersMC", "play.craftersmc.net", null, "en"),
  Known("Minewind", "minewind.com", null, "en"),
  Known("PikaNetwork", "play.pika-network.net", false, "en"),
  Known("Jartex Network", "play.jartexnetwork.com", false, "en"),
  Known("BlocksMC", "blocksmc.com", false, "en"),
  Known("MineSuperior", "mc.minesuperior.com", false, "en"),
  Known("Loverfella", "mc.loverfella.com", false, "en"),
  Known("Herobrine.org", "mc.herobrine.org", false, "en"),
  Known("Mineberry", "mineberry.org", false, "en"),
  Known("ExtremeCraft", "play.extremecraft.net", false, "en"),
  // Portuguese
  Known("MushMC", "mush.com.br", false, "pt"),
  Known("Rede Sky", "redesky.com", false, "pt"),
  Known("Hylex", "jogar.hylex.net", false, "pt"),
  // German
  Known("GommeHD", "gommehd.net", true, "de"),
  Known("GrieferGames", "griefergames.net", true, "de"),
  Known("Rewinside", "rewinside.tv", true, "de"),
  Known("HGLabor", "hglabor.de", true, "de"),
  Known("Cytooxien", "cytooxien.de", true, "de"),
)

private val KNOWN_BY_IP = KNOWN.associateBy { it.address.lowercase() }
private val LANGS = listOf("es", "en", "pt", "de")

private data class Probe(val status: ServerStatus?, val accepts263: Boolean, val accepts189: Boolean)

private data class ServerItem(
  val name: String,
  val address: String,
  val premium: Boolean?,
  val lang: String,
  val savedIconBase64: String? = null,
)

private enum class Engine { ALL, V26_3, V1_8 }
private enum class Account { ALL, PREMIUM, NON_PREMIUM }
private enum class Sort { PLAYERS, PING, NAME }

private sealed interface EditDialogState {
  data class Add(val initialAddress: String = "") : EditDialogState
  data class Edit(val oldIp: String, val initialName: String, val initialAddress: String) : EditDialogState
}

@Composable
internal fun ServersScreen(onDismiss: () -> Unit) {
  Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    ServersPage(
      modifier = Modifier.fillMaxSize(),
      showCloseButton = true,
      onClose = onDismiss,
    )
  }
}

@Composable
internal fun ServersPage(
  modifier: Modifier = Modifier,
  selectedInstance: GameInstance = GameInstance(GameInstance.DEFAULT_ID, GameInstance.DEFAULT_NAME),
  useMicrosoftAccount: Boolean = false,
  accountName: String? = null,
  launchingGame: Boolean = false,
  menuOnRight: Boolean = false,
  showCloseButton: Boolean = false,
  onClose: () -> Unit = {},
  onJoinServer: (String) -> Unit = {},
  onNavigateToProfiles: () -> Unit = {},
) {
  val context = LocalContext.current
  val configuration = LocalConfiguration.current
  val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  val instanceHome = remember(selectedInstance.id) { GameInstanceStore.home(context, selectedInstance.id) }
  var revision by remember(selectedInstance.id) { mutableIntStateOf(0) }
  val list263 = remember(selectedInstance.id, revision) { ServerList(File(instanceHome, "servers.dat")) }
  val list189 = remember(revision) { ServerList(File(MojangStore.root(context), "servers.dat")) }
  val isMicrosoftActive = useMicrosoftAccount && !accountName.isNullOrBlank()

  var query by remember { mutableStateOf("") }
  var selectedIp by remember { mutableStateOf<String?>(null) }
  val probes = remember { mutableStateMapOf<String, Probe>() }
  val started = remember { mutableSetOf<String>() }
  var pingGeneration by remember { mutableIntStateOf(0) }

  var engine by remember { mutableStateOf(Engine.ALL) }
  var account by remember { mutableStateOf(Account.ALL) }
  var lang by remember { mutableStateOf<String?>(null) }
  var sort by remember { mutableStateOf(Sort.PLAYERS) }
  var hideOffline by remember { mutableStateOf(true) }
  var showFilters by remember { mutableStateOf(false) }
  var showSortMenu by remember { mutableStateOf(false) }

  var editDialog by remember { mutableStateOf<EditDialogState?>(null) }
  var pendingPremiumServer by remember { mutableStateOf<ServerItem?>(null) }

  val savedAll = remember(selectedInstance.id, revision) {
    list263.entries.map { entry ->
      val knownMeta = KNOWN_BY_IP[entry.ip.lowercase()]
      ServerItem(
        name = entry.name.ifBlank { entry.ip },
        address = entry.ip,
        premium = knownMeta?.premium,
        lang = knownMeta?.lang.orEmpty(),
        savedIconBase64 = entry.icon,
      )
    }
  }

  val savedFiltered = remember(savedAll, query) {
    val q = query.trim()
    if (q.isEmpty()) savedAll
    else savedAll.filter { it.name.contains(q, true) || it.address.contains(q, true) }
  }

  val probeSnapshot = probes.toMap()
  val publicFiltered = remember(selectedInstance.id, revision, query, engine, account, lang, hideOffline, sort, probeSnapshot) {
    val q = query.trim()
    KNOWN.asSequence()
      .filter { !list263.contains(it.address) }
      .filter { s ->
        val p = probeSnapshot[s.address.lowercase()]
        (q.isEmpty() || s.name.contains(q, true) || s.address.contains(q, true)) &&
          (!hideOffline || p == null || p.status != null) &&
          when (engine) {
            Engine.ALL -> true
            Engine.V26_3 -> p == null || p.accepts263
            Engine.V1_8 -> p == null || p.accepts189
          } &&
          when (account) {
            Account.ALL -> true
            Account.PREMIUM -> s.premium == true
            Account.NON_PREMIUM -> s.premium == false
          } &&
          (lang == null || s.lang == lang)
      }
      .map { ServerItem(it.name, it.address, it.premium, it.lang) }
      .toList()
      .let { list ->
        when (sort) {
          Sort.PLAYERS -> list.sortedByDescending { probeSnapshot[it.address.lowercase()]?.status?.online ?: -1 }
          Sort.PING -> list.sortedBy { probeSnapshot[it.address.lowercase()]?.status?.latencyMs ?: Long.MAX_VALUE }
          Sort.NAME -> list.sortedBy { it.name.lowercase() }
        }
      }
  }

  val pingTargets = remember(savedAll) {
    (savedAll.map { it.address } + KNOWN.map { it.address })
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinctBy { it.lowercase() }
  }

  val scope = rememberCoroutineScope()
  val limit = remember { Semaphore(12) }
  LaunchedEffect(pingTargets, pingGeneration) {
    for (address in pingTargets) {
      val key = address.lowercase()
      if (!started.add(key)) continue
      scope.launch(Dispatchers.IO) {
        limit.withPermit {
          val modern = ServerPing.ping(address, ServerPing.PROTOCOL_26_3)
          val legacy = ServerPing.ping(address, ServerPing.PROTOCOL_1_8)
          val answer = modern ?: legacy
          probes[key] = Probe(
            status = answer,
            accepts263 = modern?.protocol == ServerPing.PROTOCOL_26_3,
            accepts189 = legacy?.protocol == ServerPing.PROTOCOL_1_8,
          )
          val icon = answer?.favicon?.substringAfter("base64,", "")?.takeIf { it.isNotBlank() }
          if (icon != null && list263.contains(address)) {
            list263.updateIconIfMissing(address, icon)
          }
        }
      }
    }
  }

  val activeFilterCount = remember(engine, account, lang, hideOffline) {
    var count = 0
    if (engine != Engine.ALL) count++
    if (account != Account.ALL) count++
    if (lang != null) count++
    if (!hideOffline) count++
    count
  }

  val totalOnline = remember(probeSnapshot) {
    probeSnapshot.values.sumOf { it.status?.online ?: 0 }
  }

  fun requestJoin(item: ServerItem) {
    if (item.premium == true && !isMicrosoftActive) {
      pendingPremiumServer = item
    } else {
      onJoinServer(item.address)
    }
  }

  // Cada pieza de la barra se usa en horizontal (una sola fila con la cabecera) y en vertical (fila propia).
  @Composable fun SearchPiece(m: Modifier) {
    SmartServerSearchBar(
      query = query,
      alreadySaved = { list263.contains(it) },
      onQueryChange = { query = it },
      onQuickAdd = { addr -> editDialog = EditDialogState.Add(initialAddress = addr) },
      modifier = m,
    )

  }
  @Composable fun SortPiece() {
    Box {
      val sortLabel = when (sort) {
        Sort.PLAYERS -> stringResource(R.string.servers_sort_players)
        Sort.PING -> stringResource(R.string.servers_sort_ping)
        Sort.NAME -> stringResource(R.string.servers_sort_name)
      }
      CompactToolbarButton(
        label = stringResource(R.string.servers_sort_button, sortLabel),
        active = false,
        onClick = { showSortMenu = true },
      )
      DropdownMenu(
        expanded = showSortMenu,
        onDismissRequest = { showSortMenu = false },
        modifier = Modifier.background(ObsidianColors.Raised),
      ) {
        listOf(
          Sort.PLAYERS to stringResource(R.string.servers_sort_players),
          Sort.PING to stringResource(R.string.servers_sort_ping),
          Sort.NAME to stringResource(R.string.servers_sort_name),
        ).forEach { (option, title) ->
          DropdownMenuItem(
            text = {
              Text(
                text = if (sort == option) "✓  $title" else title,
                fontFamily = ObsidianType.Ui,
                fontSize = 13.sp,
                fontWeight = if (sort == option) FontWeight.SemiBold else FontWeight.Normal,
                color = if (sort == option) ObsidianColors.Action else ObsidianColors.Text,
              )
            },
            onClick = {
              sort = option
              showSortMenu = false
            },
          )
        }
      }
    }

  }
  @Composable fun FiltersPiece() {
    CompactToolbarButton(
      label = if (activeFilterCount > 0) {
        stringResource(R.string.servers_filters_button_count, activeFilterCount)
      } else {
        stringResource(R.string.servers_filters_button)
      },
      active = showFilters || activeFilterCount > 0,
      onClick = { showFilters = !showFilters },
    )
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(ObsidianColors.Background)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // 1. Cabecera: se aparta únicamente de la esquina donde cae el botón ≡
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(
          start = if (isLandscape && menuOnRight && !showCloseButton) 52.dp else 0.dp,
          end = if (isLandscape && !menuOnRight && !showCloseButton) 52.dp else 0.dp,
        ),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (isLandscape) {
        SearchPiece(Modifier.weight(1f))
        SortPiece()
        FiltersPiece()
      } else {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
          Text(
            text = stringResource(R.string.servers_title),
            fontFamily = ObsidianType.Display,
            color = ObsidianColors.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
          )
          val summary = buildString {
            append(stringResource(R.string.servers_header_summary, savedAll.size, totalOnline))
            if (!selectedInstance.isDefault) {
              append(" · ")
              append(stringResource(R.string.servers_instance_tag, selectedInstance.name))
            }
          }
          Text(
            text = summary,
            fontFamily = ObsidianType.Ui,
            color = ObsidianColors.Muted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      HeaderActionButton(
        label = stringResource(R.string.servers_refresh),
        accent = false,
        onClick = {
          probes.clear()
          started.clear()
          pingGeneration++
        },
      )
      HeaderActionButton(
        label = stringResource(R.string.servers_add_new),
        accent = true,
        onClick = { editDialog = EditDialogState.Add() },
      )
      if (showCloseButton) {
        HeaderActionButton(
          label = stringResource(R.string.servers_close),
          accent = false,
          onClick = onClose,
        )
      }
    }

    // 2. En vertical la búsqueda va en su propia fila; en horizontal ya está en la cabecera (más espacio para la lista)
    if (!isLandscape) Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SearchPiece(Modifier.weight(1f))
      SortPiece()
      FiltersPiece()
    }

    // 3. Panel plegable de filtros en texto plano estilo consola (sin cápsulas)
    AnimatedVisibility(visible = showFilters) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(ObsidianColors.Panel, RoundedCornerShape(6.dp))
          .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        val allLabel = stringResource(R.string.servers_filter_all)

        FilterGroupLabel(stringResource(R.string.servers_filter_version_label))
        FlatFilterOption(allLabel, engine == Engine.ALL) { engine = Engine.ALL }
        FlatFilterOption("26.3", engine == Engine.V26_3) { engine = Engine.V26_3 }
        FlatFilterOption("1.8", engine == Engine.V1_8) { engine = Engine.V1_8 }

        FilterDivider()

        FilterGroupLabel(stringResource(R.string.servers_filter_account_label))
        FlatFilterOption(allLabel, account == Account.ALL) { account = Account.ALL }
        FlatFilterOption(stringResource(R.string.servers_non_premium), account == Account.NON_PREMIUM) { account = Account.NON_PREMIUM }
        FlatFilterOption(stringResource(R.string.servers_premium), account == Account.PREMIUM) { account = Account.PREMIUM }

        FilterDivider()

        FilterGroupLabel(stringResource(R.string.servers_filter_lang_label))
        FlatFilterOption(allLabel, lang == null) { lang = null }
        for (l in LANGS) {
          FlatFilterOption(l.uppercase(), lang == l) { lang = l }
        }

        FilterDivider()

        FlatFilterOption(
          label = "${if (hideOffline) "✓ " else ""}${stringResource(R.string.servers_hide_offline)}",
          selected = hideOffline,
          accentGreen = true,
          onClick = { hideOffline = !hideOffline },
        )

        if (activeFilterCount > 0) {
          FilterDivider()
          Text(
            text = stringResource(R.string.servers_filter_reset),
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = ObsidianColors.Warning,
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .clickable {
                engine = Engine.ALL
                account = Account.ALL
                lang = null
                hideOffline = true
              }
              .padding(horizontal = 6.dp, vertical = 3.dp),
          )
        }
      }
    }

    // 4. Lista estilo consola dividida en dos secciones reales: Guardados + Explorar públicos
    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f),
    ) {
      item(key = "header-saved") {
        SectionHeading(stringResource(R.string.servers_section_saved, savedFiltered.size))
      }

      if (savedFiltered.isEmpty()) {
        item(key = "empty-saved") {
          Text(
            text = stringResource(R.string.servers_saved_empty),
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            color = ObsidianColors.Muted,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 6.dp, vertical = 10.dp),
          )
          ThinSectionDivider()
        }
      } else {
        itemsIndexed(savedFiltered, key = { _, it -> "saved-${it.address.lowercase()}" }) { index, item ->
          ConsoleServerRow(
            item = item,
            probe = probeSnapshot[item.address.lowercase()],
            isSavedSection = true,
            selected = selectedIp.equals(item.address, ignoreCase = true),
            canMoveUp = index > 0,
            canMoveDown = index < savedFiltered.lastIndex,
            isMicrosoftActive = isMicrosoftActive,
            launchingGame = launchingGame,
            onSelect = {
              selectedIp = if (selectedIp.equals(item.address, ignoreCase = true)) null else item.address
            },
            onJoin = { requestJoin(item) },
            onSave = {},
            onRemove = {
              list263.remove(item.address)
              list189.remove(item.address)
              if (selectedIp.equals(item.address, ignoreCase = true)) selectedIp = null
              revision++
            },
            onEdit = {
              editDialog = EditDialogState.Edit(
                oldIp = item.address,
                initialName = item.name,
                initialAddress = item.address,
              )
            },
            onMoveUp = {
              list263.move(item.address, -1)
              revision++
            },
            onMoveDown = {
              list263.move(item.address, +1)
              revision++
            },
          )
          ThinSectionDivider()
        }
      }

      item(key = "header-public") {
        SectionHeading(
          title = stringResource(R.string.servers_section_public, publicFiltered.size),
          modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
        )
      }

      if (publicFiltered.isEmpty()) {
        item(key = "empty-public") {
          Text(
            text = stringResource(R.string.servers_public_empty),
            fontFamily = ObsidianType.Ui,
            fontSize = 12.sp,
            color = ObsidianColors.Muted,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 6.dp, vertical = 12.dp),
          )
        }
      } else {
        itemsIndexed(publicFiltered, key = { _, it -> "public-${it.address.lowercase()}" }) { _, item ->
          ConsoleServerRow(
            item = item,
            probe = probeSnapshot[item.address.lowercase()],
            isSavedSection = false,
            selected = selectedIp.equals(item.address, ignoreCase = true),
            canMoveUp = false,
            canMoveDown = false,
            isMicrosoftActive = isMicrosoftActive,
            launchingGame = launchingGame,
            onSelect = {
              selectedIp = if (selectedIp.equals(item.address, ignoreCase = true)) null else item.address
            },
            onJoin = { requestJoin(item) },
            onSave = { icon ->
              val p = probeSnapshot[item.address.lowercase()]
              list263.add(item.name, item.address, icon)
              if (p == null || p.accepts189) {
                list189.add(item.name, item.address, icon)
              }
              revision++
            },
            onRemove = {},
            onEdit = {},
            onMoveUp = {},
            onMoveDown = {},
          )
          ThinSectionDivider()
        }
      }
    }
  }

  // Diálogo Agregar o Editar Servidor (nombre personalizado + IP)
  val dialogState = editDialog
  if (dialogState != null) {
    ServerEditDialog(
      state = dialogState,
      onDismiss = { editDialog = null },
      onSave = { customName, cleanAddress ->
        val icon = probeSnapshot[cleanAddress.lowercase()]?.status?.favicon
          ?.substringAfter("base64,", "")
          ?.takeIf { it.isNotBlank() }
        when (dialogState) {
          is EditDialogState.Add -> {
            list263.update(cleanAddress, customName, cleanAddress, icon)
            if (probeSnapshot[cleanAddress.lowercase()]?.accepts189 == true) {
              list189.update(cleanAddress, customName, cleanAddress, icon)
            }
          }
          is EditDialogState.Edit -> {
            list263.update(dialogState.oldIp, customName, cleanAddress, icon)
            if (list189.contains(dialogState.oldIp)) {
              list189.update(dialogState.oldIp, customName, cleanAddress, icon)
            }
          }
        }
        selectedIp = cleanAddress
        revision++
        editDialog = null
      },
    )
  }

  // Aviso claro cuando un servidor requiere Microsoft y está activo un perfil local
  val premiumTarget = pendingPremiumServer
  if (premiumTarget != null) {
    PremiumAccountWarningDialog(
      serverName = premiumTarget.name,
      onDismiss = { pendingPremiumServer = null },
      onGoProfiles = {
        pendingPremiumServer = null
        onNavigateToProfiles()
      },
      onJoinAnyway = {
        val addr = premiumTarget.address
        pendingPremiumServer = null
        onJoinServer(addr)
      },
    )
  }
}

private fun looksLikeServerAddress(raw: String): Boolean {
  val trimmed = raw.trim()
  if (trimmed.length < 4 || trimmed.any(Char::isWhitespace)) return false
  val hostPart = trimmed.substringBefore(':')
  return ('.' in hostPart && !hostPart.startsWith('.') && !hostPart.endsWith('.')) ||
    trimmed.startsWith("localhost", ignoreCase = true)
}

@Composable
internal fun HeaderActionButton(
  label: String,
  accent: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(36.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (accent) ObsidianColors.Raised else ObsidianColors.Panel)
      .border(
        width = 1.dp,
        color = if (accent) ObsidianColors.Action.copy(alpha = 0.65f) else ObsidianColors.OutlineSubtle,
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
      fontWeight = FontWeight.SemiBold,
      color = ObsidianColors.Text,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun SmartServerSearchBar(
  query: String,
  alreadySaved: (String) -> Boolean,
  onQueryChange: (String) -> Unit,
  onQuickAdd: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val clean = query.trim()
  val canQuickAdd = looksLikeServerAddress(clean) && !alreadySaved(clean)

  Row(
    modifier = modifier
      .height(40.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(ObsidianColors.Panel)
      .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
      .padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
      if (query.isEmpty()) {
        Text(
          text = stringResource(R.string.servers_search_hint),
          fontFamily = ObsidianType.Ui,
          fontSize = 13.sp,
          color = ObsidianColors.Muted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(
          fontFamily = ObsidianType.Ui,
          fontSize = 13.sp,
          color = ObsidianColors.Text,
        ),
        cursorBrush = SolidColor(ObsidianColors.Action),
        // obsidian:hook precarga
        // obsidian:hook precarga - the hidden game must leave the window focus to the keyboard.
        modifier = Modifier.fillMaxWidth().obsidianFieldTouch().onFocusChanged { dev.obsidian.uikit.ObsidianInput.onFieldFocus(it.isFocused) },
      )
    }

    if (canQuickAdd) {
      Box(
        modifier = Modifier
          .height(28.dp)
          .clip(RoundedCornerShape(5.dp))
          .background(ObsidianColors.Action)
          .clickable { onQuickAdd(clean) }
          .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(R.string.servers_quick_add_ip, clean),
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = ObsidianColors.ActionText,
          maxLines = 1,
          softWrap = false,
        )
      }
    }

    if (query.isNotEmpty()) {
      Text(
        text = "✕",
        fontFamily = ObsidianType.Ui,
        fontSize = 13.sp,
        color = ObsidianColors.Muted,
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .clickable { onQueryChange("") }
          .padding(horizontal = 6.dp, vertical = 4.dp),
      )
    }
  }
}

@Composable
private fun CompactToolbarButton(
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
private fun FilterGroupLabel(text: String) {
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
private fun FilterDivider() {
  Spacer(
    modifier = Modifier
      .width(1.dp)
      .height(16.dp)
      .background(ObsidianColors.OutlineSubtle),
  )
}

@Composable
private fun FlatFilterOption(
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
internal fun SectionHeading(title: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier.fillMaxWidth()) {
    Text(
      text = title,
      fontFamily = ObsidianType.Ui,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      letterSpacing = 0.8.sp,
      color = ObsidianColors.Muted,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
    )
    ThinSectionDivider()
  }
}

@Composable
private fun ThinSectionDivider() {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(ObsidianColors.OutlineSubtle),
  )
}

@Composable
private fun ConsoleServerRow(
  item: ServerItem,
  probe: Probe?,
  isSavedSection: Boolean,
  selected: Boolean,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  isMicrosoftActive: Boolean,
  launchingGame: Boolean,
  onSelect: () -> Unit,
  onJoin: () -> Unit,
  onSave: (String?) -> Unit,
  onRemove: () -> Unit,
  onEdit: () -> Unit,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
) {
  val status = probe?.status
  val liveIconBase64 = status?.favicon?.substringAfter("base64,", "")?.takeIf { it.isNotBlank() }
  val iconBase64 = liveIconBase64 ?: item.savedIconBase64?.takeIf { it.isNotBlank() }
  val iconBitmap = remember(iconBase64) {
    iconBase64?.let {
      runCatching {
        val bytes = Base64.decode(it, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
      }.getOrNull()
    }
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(if (selected) ObsidianColors.Panel.copy(alpha = 0.72f) else Color.Transparent)
      .clickable(onClick = onSelect)
      .padding(horizontal = 6.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Acento lateral verde solo cuando está seleccionada la fila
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

    // Icono real del servidor (64px) o inicial limpia
    Box(
      modifier = Modifier
        .size(42.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(ObsidianColors.Raised),
      contentAlignment = Alignment.Center,
    ) {
      if (iconBitmap != null) {
        Image(
          bitmap = iconBitmap,
          contentDescription = null,
          modifier = Modifier.fillMaxSize(),
          filterQuality = FilterQuality.None,
        )
      } else {
        Text(
          text = item.name.firstOrNull()?.uppercase() ?: "S",
          fontFamily = ObsidianType.Display,
          fontSize = 16.sp,
          fontWeight = FontWeight.Bold,
          color = ObsidianColors.Muted,
        )
      }
    }

    // Bloque central: Nombre · IP, MOTD en vivo, y datos separados por puntos medios
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = item.name,
          fontFamily = ObsidianType.Display,
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
          color = ObsidianColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "·  ${item.address}",
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          color = ObsidianColors.Muted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      val motdLine = when {
        probe == null -> stringResource(R.string.servers_checking)
        status == null -> stringResource(R.string.servers_offline)
        else -> status.motd.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
          ?: stringResource(R.string.servers_offline)
      }
      Text(
        text = motdLine,
        fontFamily = ObsidianType.Ui,
        fontSize = 12.sp,
        color = if (status != null) ObsidianColors.Text.copy(alpha = 0.78f) else ObsidianColors.Muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      // Línea de datos reales en texto limpio unidos por puntos medios (" · ")
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (status != null && probe != null) {
          Text(
            text = stringResource(R.string.servers_players, status.online, status.max),
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            color = ObsidianColors.Muted,
            softWrap = false,
          )
          MetaDot()
          Text(
            text = stringResource(R.string.servers_ping, status.latencyMs),
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            color = if (status.latencyMs <= 110) ObsidianColors.Action else ObsidianColors.Muted,
            softWrap = false,
          )
          MetaDot()
          Text(
            text = "26.3 ${if (probe.accepts263) "✓" else "✗"}",
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            color = if (probe.accepts263) ObsidianColors.Action else ObsidianColors.Muted,
            softWrap = false,
          )
          MetaDot()
          Text(
            text = "1.8 ${if (probe.accepts189) "✓" else "✗"}",
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            color = if (probe.accepts189) ObsidianColors.Action else ObsidianColors.Muted,
            softWrap = false,
          )
        }

        if (item.premium != null) {
          if (status != null) MetaDot()
          val needsMicrosoftWarning = item.premium && !isMicrosoftActive
          Text(
            text = when {
              !item.premium -> stringResource(R.string.servers_non_premium)
              needsMicrosoftWarning -> stringResource(R.string.servers_premium_warning_tag)
              else -> stringResource(R.string.servers_premium)
            },
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            fontWeight = if (needsMicrosoftWarning || !item.premium) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
              !item.premium -> ObsidianColors.Action
              needsMicrosoftWarning -> ObsidianColors.Warning
              else -> ObsidianColors.Muted
            },
            softWrap = false,
          )
        }

        if (item.lang.isNotEmpty()) {
          if (status != null || item.premium != null) MetaDot()
          Text(
            text = item.lang.uppercase(),
            fontFamily = ObsidianType.Ui,
            fontSize = 11.sp,
            color = ObsidianColors.Muted,
            softWrap = false,
          )
        }
      }
    }

    // Botones de acción rectangulares limpios
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (isSavedSection) {
        if (selected && (canMoveUp || canMoveDown)) {
          RowActionIconButton(label = "↑", enabled = canMoveUp, onClick = onMoveUp)
          RowActionIconButton(label = "↓", enabled = canMoveDown, onClick = onMoveDown)
        }
        RowSecondaryButton(label = stringResource(R.string.servers_edit), onClick = onEdit)
        RowSecondaryButton(label = stringResource(R.string.servers_remove), onClick = onRemove)
      } else {
        RowSecondaryButton(
          label = stringResource(R.string.servers_save),
          enabled = probe == null || status == null || probe.accepts263 || probe.accepts189,
          onClick = { onSave(liveIconBase64) },
        )
      }

      RowPrimaryButton(
        label = stringResource(R.string.servers_join),
        enabled = !launchingGame,
        onClick = onJoin,
      )
    }
  }
}

@Composable
private fun MetaDot() {
  Text(
    text = "·",
    fontFamily = ObsidianType.Ui,
    fontSize = 11.sp,
    color = ObsidianColors.Muted.copy(alpha = 0.65f),
  )
}

@Composable
private fun RowActionIconButton(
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
private fun RowSecondaryButton(
  label: String,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (enabled) ObsidianColors.Raised else ObsidianColors.Panel.copy(alpha = 0.45f))
      .border(1.dp, ObsidianColors.OutlineSubtle, RoundedCornerShape(6.dp))
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 11.dp),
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
private fun RowPrimaryButton(
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .height(34.dp)
      .clip(RoundedCornerShape(6.dp))
      .background(if (enabled) ObsidianColors.Action else ObsidianColors.Panel)
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
  ) {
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

@Composable
private fun ServerEditDialog(
  state: EditDialogState,
  onDismiss: () -> Unit,
  onSave: (name: String, address: String) -> Unit,
) {
  var name by remember(state) {
    mutableStateOf(
      when (state) {
        is EditDialogState.Add -> ""
        is EditDialogState.Edit -> state.initialName
      },
    )
  }
  var address by remember(state) {
    mutableStateOf(
      when (state) {
        is EditDialogState.Add -> state.initialAddress
        is EditDialogState.Edit -> state.initialAddress
      },
    )
  }

  val cleanIp = address.trim()
  val ipValid = cleanIp.isNotEmpty() && cleanIp.none(Char::isWhitespace)

  ObsidianDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(
          if (state is EditDialogState.Add) R.string.servers_dialog_add_title else R.string.servers_dialog_edit_title,
        ),
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ObsidianTextField(
          value = name,
          onValueChange = { name = it },
          singleLine = true,
          label = { Text(stringResource(R.string.servers_field_name_label)) },
          placeholder = { Text(stringResource(R.string.servers_field_name_hint)) },
          modifier = Modifier.fillMaxWidth(),
        )
        ObsidianTextField(
          value = address,
          onValueChange = { address = it.trim() },
          singleLine = true,
          label = { Text(stringResource(R.string.servers_field_ip_label)) },
          placeholder = { Text(stringResource(R.string.servers_field_ip_hint)) },
          isError = address.isNotEmpty() && !ipValid,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    dismissButton = {
      ObsidianOutlinedButton(
        onClick = onDismiss,
        modifier = Modifier.padding(end = 8.dp),
      ) {
        Text(stringResource(R.string.action_cancel))
      }
    },
    confirmButton = {
      ObsidianButton(
        onClick = { onSave(name.trim().ifEmpty { cleanIp }, cleanIp) },
        enabled = ipValid,
      ) {
        Text(stringResource(R.string.action_save))
      }
    },
  )
}

@Composable
private fun PremiumAccountWarningDialog(
  serverName: String,
  onDismiss: () -> Unit,
  onGoProfiles: () -> Unit,
  onJoinAnyway: () -> Unit,
) {
  ObsidianDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.servers_premium_dialog_title)) },
    text = {
      Text(
        text = stringResource(R.string.servers_premium_dialog_desc, serverName),
        fontFamily = ObsidianType.Ui,
        fontSize = 14.sp,
        color = ObsidianColors.Text,
      )
    },
    dismissButton = {
      ObsidianOutlinedButton(
        onClick = onJoinAnyway,
        modifier = Modifier.padding(end = 8.dp),
      ) {
        Text(stringResource(R.string.servers_premium_try_anyway))
      }
    },
    confirmButton = {
      ObsidianButton(onClick = onGoProfiles) {
        Text(stringResource(R.string.servers_premium_go_profiles))
      }
    },
  )
}

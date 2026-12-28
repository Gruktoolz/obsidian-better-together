package dev.obsidian.uikit

import android.content.Context
import android.graphics.BitmapFactory
import android.view.SoundEffectConstants
import androidx.collection.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.obsidian.uikit.R
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SliceInsets(val left: Int, val top: Int, val right: Int, val bottom: Int)

private fun sliceInsets(resourceId: Int): SliceInsets = when (resourceId) {
  R.drawable.obsidian_03_buttons_primary_normal,
  R.drawable.obsidian_03_buttons_primary_focused,
  R.drawable.obsidian_03_buttons_primary_pressed,
  R.drawable.obsidian_03_buttons_primary_disabled -> SliceInsets(32, 32, 32, 32)
  R.drawable.obsidian_03_buttons_secondary_normal,
  R.drawable.obsidian_03_buttons_secondary_focused,
  R.drawable.obsidian_03_buttons_secondary_pressed,
  R.drawable.obsidian_03_buttons_secondary_disabled -> SliceInsets(60, 55, 60, 55)
  R.drawable.obsidian_03_buttons_compact_normal,
  R.drawable.obsidian_03_buttons_compact_focused,
  R.drawable.obsidian_03_buttons_compact_pressed,
  R.drawable.obsidian_03_buttons_compact_disabled -> SliceInsets(24, 24, 24, 24)
  R.drawable.obsidian_04_cards_card_normal,
  R.drawable.obsidian_04_cards_card_focused,
  R.drawable.obsidian_04_cards_card_pressed,
  R.drawable.obsidian_04_cards_card_disabled -> SliceInsets(44, 42, 44, 42)
  R.drawable.obsidian_04_cards_panel_normal,
  R.drawable.obsidian_04_cards_panel_focused -> SliceInsets(32, 30, 32, 30)
  R.drawable.obsidian_04_cards_modal_background -> SliceInsets(40, 40, 40, 40)
  R.drawable.obsidian_05_navigation_tab_normal,
  R.drawable.obsidian_05_navigation_tab_selected,
  R.drawable.obsidian_05_navigation_tab_pressed,
  R.drawable.obsidian_05_navigation_tab_disabled -> SliceInsets(27, 25, 27, 25)
  R.drawable.obsidian_05_navigation_bottom_bar_840x152 -> SliceInsets(24, 18, 24, 18)
  R.drawable.obsidian_07_controls_text_input_normal,
  R.drawable.obsidian_07_controls_text_input_focused -> SliceInsets(18, 18, 18, 18)
  R.drawable.obsidian_07_controls_progress_track,
  R.drawable.obsidian_07_controls_progress_fill -> SliceInsets(16, 10, 16, 10)
  else -> SliceInsets(16, 16, 16, 16)
}

@Composable
fun ObsidianNineSlice(resourceId: Int, modifier: Modifier = Modifier) {
  val bitmap = ImageBitmap.imageResource(id = resourceId)
  val insets = sliceInsets(resourceId)
  val density = LocalDensity.current.density
  // The kit assets are drawn at 4x (xxxhdpi) in Figma. Scale their slice insets
  // down by 1/4 so they occupy the intended dp across screen densities.
  val assetScale = density / 4f
  Canvas(modifier = modifier) {
    drawNineSlice(bitmap, insets, assetScale)
  }
}

private fun DrawScope.drawNineSlice(bitmap: ImageBitmap, insets: SliceInsets, assetScale: Float) {
  val sourceW = bitmap.width
  val sourceH = bitmap.height
  val left = insets.left.coerceIn(0, sourceW / 2)
  val right = insets.right.coerceIn(0, sourceW / 2)
  val top = insets.top.coerceIn(0, sourceH / 2)
  val bottom = insets.bottom.coerceIn(0, sourceH / 2)
  val dstLeft = (left * assetScale).roundToInt().coerceAtMost((size.width / 2f).roundToInt())
  val dstRight = (right * assetScale).roundToInt().coerceAtMost((size.width / 2f).roundToInt())
  val dstTop = (top * assetScale).roundToInt().coerceAtMost((size.height / 2f).roundToInt())
  val dstBottom = (bottom * assetScale).roundToInt().coerceAtMost((size.height / 2f).roundToInt())
  val dx = intArrayOf(0, dstLeft, size.width.roundToInt() - dstRight, size.width.roundToInt())
  val dy = intArrayOf(0, dstTop, size.height.roundToInt() - dstBottom, size.height.roundToInt())
  val sx = intArrayOf(0, left, sourceW - right, sourceW)
  val sy = intArrayOf(0, top, sourceH - bottom, sourceH)
  for (row in 0..2) for (column in 0..2) {
    val width = sx[column + 1] - sx[column]
    val height = sy[row + 1] - sy[row]
    val destWidth = dx[column + 1] - dx[column]
    val destHeight = dy[row + 1] - dy[row]
    if (width <= 0 || height <= 0 || destWidth <= 0 || destHeight <= 0) continue
    drawImage(
      image = bitmap,
      srcOffset = IntOffset(sx[column], sy[row]),
      srcSize = IntSize(width, height),
      dstOffset = IntOffset(dx[column], dy[row]),
      dstSize = IntSize(destWidth, destHeight),
      filterQuality = FilterQuality.None,
    )
  }
}

enum class ObsidianButtonStyle { Primary, Secondary, Compact, Action }

@Composable
private fun usesDarkKitSurface(): Boolean = MaterialTheme.colorScheme.background == ObsidianColors.Background

@Composable
fun ObsidianButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  style: ObsidianButtonStyle = ObsidianButtonStyle.Primary,
  selected: Boolean = false,
  shape: Shape? = null,
  colors: ButtonColors? = null,
  border: BorderStroke? = null,
  contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
  content: @Composable RowScope.() -> Unit,
) {
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val focused by interaction.collectIsFocusedAsState()
  val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(if (pressed) 90 else 130), label = "obsidian-button-scale")
  val view = LocalView.current
  val buttonShape = shape ?: when (style) {
    ObsidianButtonStyle.Compact -> RoundedCornerShape(8.dp)
    ObsidianButtonStyle.Action -> RoundedCornerShape(12.dp)
    else -> RoundedCornerShape(10.dp)
  }

  // Green x Purple directional styling:
  // Primary & Action buttons use green #63C94B container with dark text #110C1A
  // Secondary uses raised panel with outline border
  // Compact uses subtle pill style, green when selected
  val container = when (style) {
    ObsidianButtonStyle.Primary, ObsidianButtonStyle.Action -> when {
      !enabled -> ObsidianColors.Panel
      pressed -> ObsidianColors.ActionPressed
      focused || selected -> ObsidianColors.ActionActive
      else -> ObsidianColors.Action
    }
    ObsidianButtonStyle.Secondary -> when {
      !enabled -> ObsidianColors.Panel.copy(alpha = 0.5f)
      pressed -> ObsidianColors.Raised
      focused || selected -> ObsidianColors.Raised
      else -> ObsidianColors.Panel
    }
    ObsidianButtonStyle.Compact -> when {
      !enabled -> ObsidianColors.Panel
      selected -> ObsidianColors.Action
      pressed -> ObsidianColors.Raised
      else -> ObsidianColors.Raised
    }
  }

  val resolvedBorder = border ?: when (style) {
    ObsidianButtonStyle.Primary, ObsidianButtonStyle.Action -> BorderStroke(
      ObsidianMeasures.strokeSubtle,
      if (enabled) ObsidianColors.ActionDark else ObsidianColors.OutlineSubtle
    )
    ObsidianButtonStyle.Secondary -> BorderStroke(
      ObsidianMeasures.strokeSubtle,
      if (focused || selected) ObsidianColors.Action else ObsidianColors.Outline
    )
    ObsidianButtonStyle.Compact -> BorderStroke(
      ObsidianMeasures.strokeSubtle,
      if (selected) ObsidianColors.ActionActive else ObsidianColors.OutlineSubtle
    )
  }

  val textColor = when (style) {
    ObsidianButtonStyle.Primary, ObsidianButtonStyle.Action -> if (enabled) ObsidianColors.ActionText else ObsidianColors.Muted
    ObsidianButtonStyle.Compact -> if (selected) ObsidianColors.ActionText else if (enabled) ObsidianColors.Text else ObsidianColors.Muted
    ObsidianButtonStyle.Secondary -> if (enabled) ObsidianColors.Text else ObsidianColors.Muted
  }

  Box(
    modifier = modifier
      .defaultMinSize(minWidth = 48.dp, minHeight = if (style == ObsidianButtonStyle.Compact) 36.dp else 48.dp)
      .graphicsLayer { scaleX = scale; scaleY = scale }
      .background(container, buttonShape)
      .border(resolvedBorder, buttonShape)
      .obsidianFocusRing(buttonShape)
      .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        onClick()
      },
    contentAlignment = Alignment.Center,
  ) {
    ProvideTextStyle(MaterialTheme.typography.labelLarge) {
      CompositionLocalProvider(LocalContentColor provides textColor) {
        Row(
          modifier = Modifier.padding(contentPadding),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
          content = content,
        )
      }
    }
  }
}

@Composable
fun ObsidianTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
  ObsidianButton(onClick, modifier, enabled, ObsidianButtonStyle.Compact, content = content)

@Composable
fun ObsidianOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
  ObsidianButton(onClick, modifier, enabled, ObsidianButtonStyle.Secondary, content = content)

@Composable
fun ObsidianCard(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(14.dp),
  border: BorderStroke? = null,
  colors: CardColors? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val darkKit = usesDarkKitSurface()
  val cardShape = shape
  val cardBorder = border ?: BorderStroke(ObsidianMeasures.strokeSubtle, ObsidianColors.Outline)
  val cardBg = colors?.containerColor ?: ObsidianColors.Panel

  Box(
    modifier = modifier
      .clip(cardShape)
      .background(cardBg, cardShape)
      .border(cardBorder, cardShape)
  ) {
    Column(content = content)
  }
}

@Composable
fun ObsidianSwitch(
  checked: Boolean,
  onCheckedChange: ((Boolean) -> Unit)?,
  modifier: Modifier = Modifier,
  enabled: Boolean = true
) {
  val view = LocalView.current
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(100), label = "switch_scale")
  val thumbOffset by animateDpAsState(
    targetValue = if (checked) 24.dp else 4.dp,
    animationSpec = tween(durationMillis = 180),
    label = "switch_thumb"
  )
  val trackColor by animateColorAsState(
    targetValue = when {
      !enabled -> ObsidianColors.Panel
      checked -> ObsidianColors.Action
      else -> ObsidianColors.Raised
    },
    animationSpec = tween(durationMillis = 180),
    label = "switch_track"
  )
  val borderColor = when {
    !enabled -> ObsidianColors.OutlineSubtle
    checked -> ObsidianColors.ActionActive
    else -> ObsidianColors.Outline
  }
  val thumbColor = when {
    !enabled -> ObsidianColors.Muted.copy(alpha = 0.5f)
    checked -> ObsidianColors.Background
    else -> ObsidianColors.Text
  }

  Box(
    modifier = modifier
      .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
      .graphicsLayer { scaleX = scale; scaleY = scale }
      .obsidianFocusRing(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
      .then(if (onCheckedChange == null) Modifier else Modifier.toggleable(
        value = checked,
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        role = Role.Switch,
      ) {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        onCheckedChange(!checked)
      })
      .semantics { stateDescription = if (checked) "Activado" else "Desactivado" },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .size(width = 50.dp, height = 28.dp)
        .background(trackColor, RoundedCornerShape(14.dp))
        .border(1.5.dp, borderColor, RoundedCornerShape(14.dp)),
      contentAlignment = Alignment.CenterStart
    ) {
      Box(
        modifier = Modifier
          .padding(start = thumbOffset)
          .size(20.dp)
          .background(thumbColor, RoundedCornerShape(10.dp))
      )
    }
  }
}

@Composable
fun ObsidianRadioButton(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
  val color = if (selected) ObsidianColors.Action else MaterialTheme.colorScheme.outline
  val view = LocalView.current
  Box(
    modifier = modifier.size(48.dp).obsidianFocusRing(androidx.compose.foundation.shape.CircleShape).then(if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.RadioButton) {
      view.playSoundEffect(SoundEffectConstants.CLICK)
      onClick()
    })
      .semantics { this.selected = selected },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(Modifier.size(22.dp)) {
      drawCircle(color, style = Stroke(width = 2.dp.toPx()))
      if (selected) drawCircle(color, radius = size.minDimension * 0.27f)
    }
  }
}

@Composable
fun ObsidianTextField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  label: @Composable (() -> Unit)? = null,
  placeholder: @Composable (() -> Unit)? = null,
  singleLine: Boolean = false,
  minLines: Int = 1,
  supportingText: (@Composable () -> Unit)? = null,
  isError: Boolean = false,
) {
  var focused by remember { mutableStateOf(false) }
  val fieldShape = RoundedCornerShape(8.dp)
  Column(modifier) {
    if (label != null) {
      ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) { label() }
      Spacer(Modifier.height(5.dp))
    }
    Box(Modifier.fillMaxWidth().heightIn(min = if (singleLine) 48.dp else 88.dp)) {
      Box(
        Modifier
          .matchParentSize()
          .background(ObsidianColors.Raised, fieldShape)
          .border(
            1.5.dp,
            if (isError) ObsidianColors.Danger else if (focused) ObsidianFocusGreen else ObsidianColors.Outline,
            fieldShape
          )
      )
      BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines.coerceAtLeast(1),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(ObsidianColors.Action),
        modifier = Modifier.fillMaxWidth().obsidianFieldTouch().padding(horizontal = 14.dp, vertical = 12.dp).onFocusChanged {
          focused = it.isFocused
          // obsidian:hook precarga
          ObsidianInput.onFieldFocus(it.isFocused) // obsidian:hook precarga
        },
        decorationBox = { inner ->
          if (value.isEmpty() && placeholder != null) {
            Box(contentAlignment = Alignment.CenterStart) {
              ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))) {
                placeholder()
              }
              inner()
            }
          } else {
            inner()
          }
        },
      )
    }
    if (supportingText != null) {
      Spacer(Modifier.height(4.dp))
      ProvideTextStyle(MaterialTheme.typography.bodySmall.copy(color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)) { supportingText() }
    }
  }
}

@Composable
fun ObsidianFilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier) {
  ObsidianButton(onClick, modifier, style = ObsidianButtonStyle.Compact, selected = selected, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
    label()
  }
}

@Composable
fun ObsidianNavigationBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
  Box(
    modifier
      .fillMaxWidth()
      .height(72.dp)
      .background(ObsidianColors.Panel)
      .border(BorderStroke(1.dp, ObsidianColors.OutlineSubtle))
  ) {
    Row(Modifier.fillMaxWidth(), content = content)
  }
}

@Composable
fun RowScope.ObsidianNavigationItem(
  selected: Boolean,
  onClick: () -> Unit,
  icon: @Composable () -> Unit,
  label: @Composable () -> Unit,
) {
  val view = LocalView.current
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(if (pressed) 90 else 130), label = "obsidian-nav-scale")

  Box(
    modifier = Modifier
      .weight(1f)
      .heightIn(min = 72.dp)
      .graphicsLayer { scaleX = scale; scaleY = scale }
      .background(if (selected) ObsidianColors.Raised else Color.Transparent)
      .obsidianFocusRing(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
      .clickable(interactionSource = interaction, indication = null, role = Role.Tab) {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        onClick()
      }
      .semantics { this.selected = selected },
  ) {
    if (selected) {
      Box(
        Modifier
          .fillMaxWidth()
          .height(3.dp)
          .align(Alignment.TopCenter)
          .background(ObsidianColors.Action)
      )
    }
    Column(
      Modifier.fillMaxSize(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center
    ) {
      Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(
          LocalContentColor provides if (selected) ObsidianColors.Action else ObsidianColors.Muted
        ) {
          icon()
        }
      }
      ProvideTextStyle(
        MaterialTheme.typography.labelSmall.copy(
          color = if (selected) ObsidianColors.Action else ObsidianColors.Muted,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
      ) {
        label()
      }
      Spacer(Modifier.height(7.dp))
    }
  }
}

@Composable
fun ObsidianNavigationRail(
  modifier: Modifier = Modifier,
  content: @Composable ColumnScope.() -> Unit,
) {
  Box(
    modifier
      .fillMaxHeight()
      .width(76.dp)
      .background(ObsidianColors.Panel)
      .border(BorderStroke(1.dp, ObsidianColors.OutlineSubtle))
  ) {
    Column(
      modifier = Modifier.fillMaxHeight(),
      verticalArrangement = Arrangement.SpaceEvenly,
      horizontalAlignment = Alignment.CenterHorizontally,
      content = content,
    )
  }
}

@Composable
fun ColumnScope.ObsidianNavigationRailItem(
  selected: Boolean,
  onClick: () -> Unit,
  icon: @Composable () -> Unit,
  label: @Composable () -> Unit,
) {
  val view = LocalView.current
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val scale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(if (pressed) 90 else 130), label = "obsidian-nav-rail-scale")

  Box(
    modifier = Modifier
      .weight(1f)
      .fillMaxWidth()
      .graphicsLayer { scaleX = scale; scaleY = scale }
      .background(if (selected) ObsidianColors.Raised else Color.Transparent)
      .obsidianFocusRing(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
      .clickable(interactionSource = interaction, indication = null, role = Role.Tab) {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        onClick()
      }
      .semantics { this.selected = selected },
    contentAlignment = Alignment.Center,
  ) {
    if (selected) {
      Box(
        Modifier
          .width(3.dp)
          .fillMaxHeight()
          .align(Alignment.CenterStart)
          .background(ObsidianColors.Action)
      )
    }
    Column(
      Modifier.fillMaxSize(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(
          LocalContentColor provides if (selected) ObsidianColors.Action else ObsidianColors.Muted
        ) {
          icon()
        }
      }
      ProvideTextStyle(
        MaterialTheme.typography.labelSmall.copy(
          color = if (selected) ObsidianColors.Action else ObsidianColors.Muted,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
      ) {
        label()
      }
      Spacer(Modifier.height(6.dp))
    }
  }
}

@Composable
fun ObsidianTabRow(selectedTabIndex: Int, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
  Row(modifier.fillMaxWidth().heightIn(min = 48.dp), content = content)
}

@Composable
fun RowScope.ObsidianTab(selected: Boolean, onClick: () -> Unit, text: @Composable () -> Unit) {
  ObsidianButton(
    onClick,
    Modifier.weight(1f),
    style = ObsidianButtonStyle.Compact,
    selected = selected,
    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
  ) {
    ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(textAlign = TextAlign.Center)) { text() }
  }
}

@Composable
fun ObsidianDialog(
  onDismissRequest: () -> Unit,
  title: @Composable (() -> Unit)? = null,
  text: @Composable (() -> Unit)? = null,
  confirmButton: @Composable () -> Unit,
  dismissButton: @Composable (() -> Unit)? = null,
  properties: DialogProperties = DialogProperties(),
) {
  var visible by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(Unit) { visible = true }
  Dialog(
    onDismissRequest = {
      scope.launch {
        visible = false
        delay(220)
        onDismissRequest()
      }
    },
    properties = properties,
  ) {
    AnimatedVisibility(
      visible = visible,
      enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 18 },
      exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 24 },
    ) {
      Box(
        Modifier
          .fillMaxWidth()
          .widthIn(min = 280.dp, max = 560.dp)
          .heightIn(max = 560.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(ObsidianColors.Panel)
          .border(ObsidianMeasures.stroke, ObsidianColors.Outline, RoundedCornerShape(14.dp))
      ) {
        Column(
          Modifier
            .fillMaxWidth()
            .padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
          if (title != null) ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { title() }
          if (text != null) {
            Box(
              Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
            ) {
              ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)) { text() }
            }
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (dismissButton != null) dismissButton()
            confirmButton()
          }
        }
      }
    }
  }
}

@Composable
fun ObsidianBrandBackground(modifier: Modifier = Modifier) {
  Box(modifier.fillMaxSize().background(ObsidianColors.Background))
}

@Composable
fun ObsidianBrandWordmark(modifier: Modifier = Modifier) {
  Image(
    painter = painterResource(R.drawable.obsidian_01_branding_obsidian_wordmark_white),
    contentDescription = "Obsidian",
    contentScale = ContentScale.Fit,
    modifier = modifier,
  )
}

@Composable
fun ObsidianAccordion(
  title: String,
  subtitle: String? = null,
  icon: (@Composable () -> Unit)? = null,
  expanded: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable ColumnScope.() -> Unit,
) {
  val rotation by animateFloatAsState(
    targetValue = if (expanded) -90f else 90f,
    animationSpec = tween(durationMillis = 200),
    label = "accordion_chevron",
  )

  ObsidianCard(
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(ObsidianMeasures.stroke, if (expanded) ObsidianColors.Action.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    modifier = modifier.fillMaxWidth().animateContentSize(animationSpec = tween(200)),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .obsidianFocusRing(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onToggle,
        )
        .padding(horizontal = 16.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (icon != null) {
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
          icon()
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
        if (!subtitle.isNullOrBlank()) {
          Spacer(Modifier.height(2.dp))
          Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Image(
        painter = painterResource(R.drawable.obsidian_06_icons_normal_chevron_right),
        contentDescription = if (expanded) "Contraer" else "Expandir",
        modifier = Modifier.size(16.dp).rotate(rotation),
      )
    }

    AnimatedVisibility(
      visible = expanded,
      enter = fadeIn(tween(180)),
      exit = fadeOut(tween(140)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        content = content,
      )
    }
  }
}

// =========================================================================
// NUEVOS COMPONENTES VISUALES OBSIDIAN (BETTER TOGETHER)
// =========================================================================

/**
 * Gestor de caché asíncrono para miniaturas remotas del catálogo.
 */
object ObsidianImageCache {
  private val memoryCache = LruCache<String, ImageBitmap>(60)

  suspend fun load(context: Context, url: String): ImageBitmap? {
    memoryCache[url]?.let { return it }

    // Handle local files (path or file://)
    if (url.startsWith("/") || url.startsWith("file://")) {
      val filePath = if (url.startsWith("file://")) url.substring(7) else url
      val file = File(filePath)
      if (file.exists() && file.isFile) {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        if (bitmap != null) {
          val img = bitmap.asImageBitmap()
          memoryCache.put(url, img)
          return img
        }
      }
      return null
    }

    val cacheDir = File(context.cacheDir, "obsidian_cache")
    if (cacheDir.exists() && !cacheDir.isDirectory) {
      cacheDir.delete()
    }
    if (!cacheDir.exists()) {
      cacheDir.mkdirs()
    }
    val diskKey = url.replace(Regex("[^a-zA-Z0-9_-]"), "_").takeLast(64) + ".img"
    val diskFile = File(cacheDir, diskKey)
    if (diskFile.exists() && diskFile.length() > 0) {
      val bitmap = BitmapFactory.decodeFile(diskFile.absolutePath)
      if (bitmap != null) {
        val img = bitmap.asImageBitmap()
        memoryCache.put(url, img)
        return img
      }
    }
    return withContext(Dispatchers.IO) {
      try {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Obsidian-Android/1.0")
        if (conn.responseCode in 200..299) {
          val bytes = conn.inputStream.use { it.readBytes() }
          if (bytes.isNotEmpty()) {
            diskFile.writeBytes(bytes)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            val img = bitmap?.asImageBitmap()
            if (img != null) {
              memoryCache.put(url, img)
            }
            img
          } else null
        } else null
      } catch (_: Exception) {
        null
      }
    }
  }
}

/**
 * Hero Banner principal para cabeceras con ilustración voxel panorámica.
 */
@Composable
fun ObsidianHeroBanner(
  imageRes: Int,
  modifier: Modifier = Modifier,
  height: Dp = 165.dp,
  badgeText: String? = null,
  overlayContent: (@Composable BoxScope.() -> Unit)? = null,
) {
  var visible by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { visible = true }
  val alphaAnim by animateFloatAsState(if (visible) 1f else 0f, tween(250), label = "hero_fade")

  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(height)
      .graphicsLayer { alpha = alphaAnim }
      .clip(RoundedCornerShape(14.dp))
      .border(ObsidianMeasures.strokeSubtle, ObsidianColors.Outline, RoundedCornerShape(14.dp))
  ) {
    Image(
      painter = painterResource(imageRes),
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize()
    )
    // Gradiente sutil inferior para proteger contraste y legibilidad
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(
              Color.Transparent,
              Color.Transparent,
              ObsidianColors.Background.copy(alpha = 0.70f)
            )
          )
        )
    )
    if (!badgeText.isNullOrBlank()) {
      Box(
        modifier = Modifier
          .align(Alignment.BottomStart)
          .padding(12.dp)
          .background(ObsidianColors.Panel.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
          .border(1.dp, ObsidianColors.Action.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
          .padding(horizontal = 8.dp, vertical = 4.dp)
      ) {
        Text(
          text = badgeText,
          style = MaterialTheme.typography.labelSmall,
          color = ObsidianColors.Action,
          fontWeight = FontWeight.Bold
        )
      }
    }
    if (overlayContent != null) {
      overlayContent()
    }
  }
}

/**
 * Banner contextual para categorías (Recursos, Mods, Shaders, Obsidian).
 */
@Composable
fun ObsidianCategoryBanner(
  imageRes: Int,
  title: String,
  subtitle: String? = null,
  modifier: Modifier = Modifier,
  height: Dp = 80.dp,
  onClick: (() -> Unit)? = null
) {
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(height)
      .clip(RoundedCornerShape(10.dp))
      .border(1.dp, ObsidianColors.Outline, RoundedCornerShape(10.dp))
      .then(if (onClick != null) Modifier.obsidianFocusRing(RoundedCornerShape(10.dp)).clickable(onClick = onClick) else Modifier)
  ) {
    Image(
      painter = painterResource(imageRes),
      contentDescription = title,
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize()
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.horizontalGradient(
            colors = listOf(
              ObsidianColors.Background.copy(alpha = 0.88f),
              ObsidianColors.Background.copy(alpha = 0.40f),
              Color.Transparent
            )
          )
        )
    )
    Column(
      modifier = Modifier
        .align(Alignment.CenterStart)
        .padding(horizontal = 14.dp)
    ) {
      Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = ObsidianColors.Text
      )
      if (!subtitle.isNullOrBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(
          subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = ObsidianColors.Muted
        )
      }
    }
  }
}

/**
 * Miniatura para elementos del catálogo o biblioteca, con soporte de caché y fallback local.
 */
@Composable
fun ObsidianContentThumbnail(
  url: String? = null,
  localFallbackRes: Int = R.drawable.obsidian_category_resources,
  contentDescription: String? = null,
  modifier: Modifier = Modifier.size(52.dp)
) {
  val context = LocalContext.current
  var loadedBitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
  var isLoading by remember(url) { mutableStateOf(!url.isNullOrBlank()) }

  LaunchedEffect(url) {
    if (!url.isNullOrBlank()) {
      isLoading = true
      loadedBitmap = ObsidianImageCache.load(context, url)
      isLoading = false
    } else {
      loadedBitmap = null
      isLoading = false
    }
  }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .background(ObsidianColors.Raised)
      .border(1.dp, ObsidianColors.Outline, RoundedCornerShape(8.dp)),
    contentAlignment = Alignment.Center
  ) {
    if (loadedBitmap != null) {
      Image(
        bitmap = loadedBitmap!!,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
      )
    } else {
      Image(
        painter = painterResource(localFallbackRes),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
      )
    }
    if (isLoading) {
      CircularProgressIndicator(
        modifier = Modifier.size(16.dp),
        strokeWidth = 2.dp,
        color = ObsidianColors.Action
      )
    }
  }
}

/**
 * Estado vacío ilustrado con arte temático voxel y botón de acción verde.
 */
@Composable
fun ObsidianIllustratedEmptyState(
  illustrationRes: Int,
  title: String,
  message: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(vertical = 16.dp, horizontal = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
  ) {
    Image(
      painter = painterResource(illustrationRes),
      contentDescription = null,
      modifier = Modifier.size(width = 120.dp, height = 96.dp),
      contentScale = ContentScale.Fit
    )
    Spacer(Modifier.height(10.dp))
    Text(
      title,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Bold,
      color = ObsidianColors.Text,
      textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(4.dp))
    Text(
      message,
      style = MaterialTheme.typography.bodySmall,
      color = ObsidianColors.Muted,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(horizontal = 16.dp)
    )
    if (actionLabel != null && onAction != null) {
      Spacer(Modifier.height(12.dp))
      ObsidianButton(
        onClick = onAction,
        style = ObsidianButtonStyle.Action,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
      ) {
        Text(actionLabel)
      }
    }
  }
}

/**
 * Tarjeta con cabecera ilustrada.
 */
@Composable
fun ObsidianImageCard(
  imageRes: Int,
  title: String,
  subtitle: String? = null,
  modifier: Modifier = Modifier,
  badge: (@Composable () -> Unit)? = null,
  onClick: (() -> Unit)? = null,
  content: (@Composable ColumnScope.() -> Unit)? = null
) {
  ObsidianCard(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(ObsidianMeasures.stroke, ObsidianColors.Outline),
    colors = CardDefaults.cardColors(containerColor = ObsidianColors.Raised)
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(90.dp)
    ) {
      Image(
        painter = painterResource(imageRes),
        contentDescription = title,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
      )
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(
            Brush.verticalGradient(
              listOf(Color.Transparent, ObsidianColors.Raised)
            )
          )
      )
      if (badge != null) {
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
          badge()
        }
      }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      if (!subtitle.isNullOrBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ObsidianColors.Muted)
      }
      if (content != null) {
        Spacer(Modifier.height(8.dp))
        content()
      }
    }
  }
}

/**
 * Capa decorativa con silueta voxel sutil.
 */
@Composable
fun ObsidianDecorativeOverlay(
  silhouetteRes: Int,
  modifier: Modifier = Modifier,
  alpha: Float = 0.22f,
  alignment: Alignment = Alignment.BottomCenter
) {
  Box(modifier = modifier.fillMaxSize()) {
    Image(
      painter = painterResource(silhouetteRes),
      contentDescription = null,
      contentScale = ContentScale.FillWidth,
      alpha = alpha,
      modifier = Modifier
        .fillMaxWidth()
        .align(alignment)
    )
  }
}

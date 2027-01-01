package dev.echodesktop.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.ICON_FORMATS
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.canUseOwnIcon
import dev.echodesktop.app.platform.chooseIcon
import dev.echodesktop.app.platform.chooseOwnIcon
import dev.echodesktop.app.platform.iconChoice
import dev.echodesktop.app.platform.ownIcon
import dev.echodesktop.app.platform.pickFile
import dev.echodesktop.app.ui.ThemeSettings
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Labeled
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.components.VinylArt
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.FlowerColours
import dev.echodesktop.app.ui.m3.IconChoice
import dev.echodesktop.app.ui.m3.IconShade
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Springs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Icon of the application: the one of the look (computer only), a shade of the flower, or a picture of the user. */
@Composable
internal fun IconSetting(container: AppContainer) {
    val changes by container.settings.app.changes.collectAsState()
    val chosen = remember(changes) { iconChoice(container) }
    val summary = if (IS_DESKTOP) "The first one follows the style and the colors of Echo" else "The home screen may take a moment to show it"
    Labeled(tr("App icon"), tr(summary)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = if (IS_DESKTOP) 6 else 5) {
            if (IS_DESKTOP) Tile(chosen == IconChoice.AUTO, "1", { chooseIcon(container, IconChoice.AUTO) }) { LookIcon() }
            IconShade.entries.forEachIndexed { i, shade ->
                Tile(chosen == shade.key, "${i + if (IS_DESKTOP) 2 else 1}", { chooseIcon(container, shade.key) }) {
                    if (IS_DESKTOP) FlowerArt.Draw(Modifier.fillMaxSize(), shade.flower, 0f) else PhoneIcon(shade)
                }
            }
        }
    }
    if (!canUseOwnIcon) return
    val own = remember(changes) { ownIcon(container) }
    Labeled(tr("Your own image"), if (IS_DESKTOP) null else tr("Android keeps the icon above in the list of apps: your image is added to the home screen as a shortcut to Echo")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
            if (own != null) Tile(chosen == IconChoice.OWN, tr("Your own image"), { chooseIcon(container, IconChoice.OWN) }) { Image(own, null, Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) }
            SecondaryButton(onClick = {
                pickFile(tr("Choose an image"), ICON_FORMATS) { file ->
                    container.scope.launch(Dispatchers.IO) { runCatching { chooseOwnIcon(container, file) }.onFailure { container.events.errors.emit(it) } }
                }
            }) { Text(tr("Choose an image")) }
        }
    }
}

/** The icon that follows the player, as it is now. */
@Composable
private fun LookIcon() {
    val colors = MaterialTheme.colorScheme
    if (Look.material3) FlowerArt.Draw(Modifier.fillMaxSize(), FlowerColours(colors.primaryContainer, colors.onPrimaryContainer), 0f)
    else VinylArt.Draw(Modifier.fillMaxSize(), 0f, ThemeSettings.DEFAULT_ACCENT)
}

@Composable
private fun PhoneIcon(shade: IconShade) = Box(
    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(shade.top, shade.bottom))).padding(4.dp),
) { FlowerArt.Draw(Modifier.fillMaxSize(), FlowerColours(Color.White, shade.ink), 0f) }

@Composable
private fun Tile(selected: Boolean, name: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val edge by animateColorAsState(if (selected) colors.primary else colors.primary.copy(alpha = 0f), Springs.effects())
    val label = tr("App icon") + " " + name
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.size(56.dp).clip(shape).border(2.5.dp, edge, shape).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }.padding(7.dp),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

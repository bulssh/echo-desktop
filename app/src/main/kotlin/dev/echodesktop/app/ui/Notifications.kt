package dev.echodesktop.app.ui

import androidx.compose.runtime.DisposableEffect
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.copyText
import androidx.compose.material3.IconButton
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.LineIcons
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** One entry of the notification centre (top right). Errors keep their full detail. */
data class Notice(
    val id: Long,
    val time: LocalTime,
    val error: Boolean,
    val title: String,
    val detail: String,
    val action: Pair<String, () -> Unit>? = null,
    /** Leads to the page that it is about. */
    val open: (() -> Unit)? = null,
)

/** Errors and messages: a short toast at the top right, then kept in the bell's list. */
object NotificationCenter {
    private const val MAX = 100
    private var next = 0L
    val items = mutableStateListOf<Notice>()
    var unread by mutableIntStateOf(0)
    var toast by mutableStateOf<Notice?>(null)

    /** The list of notifications is on screen: it already shows what the brief message says. */
    var listed by mutableStateOf(false)

    /** A report without a page, touched while it was brief: the list opens on its details. */
    var detailed by mutableStateOf<Long?>(null)

    /** Closes what covers the bell. */
    var uncover: () -> Unit = {}

    fun post(error: Boolean, title: String, detail: String, action: Pair<String, () -> Unit>? = null, open: (() -> Unit)? = null) {
        val notice = Notice(next++, LocalTime.now(), error, title, detail, action, open)
        items.add(0, notice)
        while (items.size > MAX) items.removeAt(items.lastIndex)
        unread++
        if (!listed) toast = notice
        Telemetry.event("ui.notification") { this["title"] = title; this["error"] = error; this["detail"] = detail.ifEmpty { null } }
    }

    /** Full technical detail of an error: message and cause chain, without stack frames. */
    fun describe(e: Throwable): String = generateSequence(e) { it.cause }.take(6)
        .joinToString("\n") { "${it.javaClass.simpleName}: ${it.message ?: "-"}" }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

/** Bell of the top bar, with the unread count and the list of past notifications. */
@Composable
fun NotificationBell() {
    var open by remember { mutableStateOf(false) }
    DisposableEffect(open) {
        NotificationCenter.listed = open
        onDispose { NotificationCenter.listed = false }
    }
    LaunchedEffect(NotificationCenter.detailed) { if (NotificationCenter.detailed != null) { open = true; NotificationCenter.unread = 0 } }
    LaunchedEffect(open) { if (!open && NotificationCenter.detailed != null) NotificationCenter.detailed = null }
    val colors = MaterialTheme.colorScheme
    Box {
        Box {
            RoundButton(LineIcons.Bell, tr("Notifications"), size = if (IS_DESKTOP) 36.dp else 48.dp, iconSize = if (IS_DESKTOP) 20.dp else 24.dp) { open = !open; NotificationCenter.unread = 0; NotificationCenter.toast = null }
            if (NotificationCenter.unread > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).then(if (IS_DESKTOP) Modifier.offset((-4).dp, 4.dp) else Modifier.offset((-12).dp, 12.dp)).size(8.dp).clip(CircleShape)
                        .background(if (NotificationCenter.items.firstOrNull()?.error == true) colors.error else colors.primary),
                )
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.width(420.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Notifications"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (NotificationCenter.items.isNotEmpty()) TextButton(onClick = { NotificationCenter.items.clear() }) { Text(tr("Clear all")) }
            }
            if (NotificationCenter.items.isEmpty()) {
                Text(tr("No notifications"), color = colors.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            } else {
                LazyColumn(Modifier.heightIn(max = 460.dp).width(420.dp)) {
                    items(NotificationCenter.items, key = { it.id }) { NoticeRow(it) { open = false } }
                }
            }
        }
    }
}

@Composable
private fun NoticeRow(n: Notice, onLeave: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(n.id == NotificationCenter.detailed) }
    val card = if (Look.material3) Modifier.padding(horizontal = 12.dp, vertical = 4.dp).clip(Corners.Card).background(colors.surfaceContainerHighest) else Modifier
    Column(card.fillMaxWidth().clickable { if (n.open != null) { onLeave(); n.open.invoke() } else expanded = !expanded }.padding(horizontal = 14.dp, vertical = if (Look.material3) 12.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (Look.material3) 12.dp else 8.dp)) {
            if (Look.material3) Box(
                Modifier.size(36.dp).clip(Shapes3.Cookie9).background(if (n.error) colors.errorContainer else colors.primaryContainer), contentAlignment = Alignment.Center,
            ) {
                Icon(if (n.error) LineIcons.Alert else LineIcons.Check, null, Modifier.size(20.dp), tint = if (n.error) colors.onErrorContainer else colors.onPrimaryContainer)
            } else Icon(if (n.error) LineIcons.Alert else LineIcons.Check, null, Modifier.size(15.dp), tint = if (n.error) colors.error else colors.tertiary)
            Text(n.title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = if (IS_DESKTOP) 1 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(n.time.format(clock), fontSize = TextSize.Small, color = colors.onSurfaceVariant)
            if (n.open != null) Icon(LineIcons.Right, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        if (n.detail.isNotBlank()) {
            // Text that can be selected keeps the touches for itself: here they lead to the page.
            Selectable(n.open == null || expanded) {
                Text(
                    n.detail, fontSize = TextSize.Detail, color = colors.onSurfaceVariant, fontFamily = if (expanded) FontFamily.Monospace else null,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (Look.material3) 48.dp else 23.dp, top = 3.dp),
                )
            }
        }
        // The touch leads to the page: the details have their own button.
        if (n.open != null && !expanded && n.detail.isNotBlank()) TextButton(onClick = { expanded = true }, Modifier.padding(start = 36.dp)) { Text(tr("Show details")) }
        if (expanded) {
            Row(Modifier.padding(start = 15.dp)) {
                TextButton(onClick = { copyText("${n.time.format(clock)} ${n.title}\n${n.detail}") }) { Text(tr("Copy")) }
                n.action?.let { (label, run) -> TextButton(onClick = run) { Text(label) } }
            }
        }
    }
}

@Composable
private fun Selectable(enabled: Boolean, content: @Composable () -> Unit) = if (enabled) SelectionContainer(content = content) else content()

/** Brief message: on a light bar over the pages of a computer, in the greys of the theme on a phone, where white dazzles. */
@Composable
private fun ExpressiveToast(n: Notice) {
    val colors = MaterialTheme.colorScheme
    val back = if (IS_DESKTOP) colors.inverseSurface else colors.surfaceContainerHighest
    val ink = if (IS_DESKTOP) colors.inverseOnSurface else colors.onSurface
    val touch: (() -> Unit)? = when {
        IS_DESKTOP -> null
        n.open != null -> ({ NotificationCenter.toast = null; n.open.invoke() })
        n.detail.isNotBlank() -> ({ NotificationCenter.toast = null; NotificationCenter.uncover(); NotificationCenter.detailed = n.id })
        else -> null
    }
    Row(
        Modifier.width(380.dp).shadow(8.dp, Corners.Item).clip(Corners.Item).background(back).then(if (touch == null) Modifier else Modifier.clickable(onClick = touch)).padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (n.error) Icon(LineIcons.Alert, null, Modifier.size(20.dp), tint = ink)
        Column(Modifier.weight(1f)) {
            Text(n.title, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = if (IS_DESKTOP) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (n.detail.isNotBlank()) {
                Text(n.detail.lineSequence().first(), style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        n.action?.let { (label, run) ->
            TextButton(onClick = { run(); NotificationCenter.toast = null }) { Text(label, color = if (IS_DESKTOP) colors.inversePrimary else colors.primary) }
        }
        IconButton(onClick = { NotificationCenter.toast = null }, Modifier.size(36.dp)) { Icon(LineIcons.Close, tr("Close"), Modifier.size(20.dp), tint = ink) }
    }
}

/** Short toast at the top right, under the top bar; the bell keeps the full detail. */
@Composable
fun NotificationToast(modifier: Modifier = Modifier) {
    val toast = NotificationCenter.toast
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(if (toast.error) 6000 else 3500)
            if (NotificationCenter.toast == toast) NotificationCenter.toast = null
        }
    }
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(toast != null, modifier, enter = slideInHorizontally { it / 3 } + fadeIn(), exit = fadeOut()) {
        val n = toast ?: return@AnimatedVisibility
        if (Look.material3) return@AnimatedVisibility ExpressiveToast(n)
        Row(
            Modifier.width(360.dp).shadow(12.dp, Corners.Pane).clip(Corners.Pane)
                .background(colors.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (n.error) colors.error else colors.tertiary))
            Column(Modifier.weight(1f)) {
                Text(n.title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (n.detail.isNotBlank()) {
                    Text(n.detail.lineSequence().first(), fontSize = TextSize.Detail, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            n.action?.let { (label, run) -> TextButton(onClick = { run(); NotificationCenter.toast = null }) { Text(label) } }
            Icon(LineIcons.Close, tr("Close"), Modifier.size(16.dp).clip(CircleShape).clickable { NotificationCenter.toast = null }, tint = colors.onSurfaceVariant)
        }
    }
}


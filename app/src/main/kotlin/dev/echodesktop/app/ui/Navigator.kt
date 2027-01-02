package dev.echodesktop.app.ui

import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Shelf

/** Destinations of the main area. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Downloads : Screen
    data object Offline : Screen
    data object History : Screen
    data object Extensions : Screen
    data object Settings : Screen
    /** Local telemetry: what was recorded, and its exports. */
    data object Diagnostics : Screen
    data class Media(val extensionId: String, val item: EchoMediaItem) : Screen
    data class FeedPage(val extensionId: String, val title: String, val feed: Feed<Shelf>) : Screen
    data class ExtensionDetails(val type: dev.brahmkshatriya.echo.common.models.ExtensionType, val id: String) : Screen
    data class Login(val type: dev.brahmkshatriya.echo.common.models.ExtensionType, val id: String) : Screen
}

/** What a page holds while others are opened over it, so that going back finds it as it was left. */
class PageMemory {
    private class Kept(val key: Any, val value: Any)
    private val slots = HashMap<String, Kept>()

    /** What [slot] holds for [key] if it is still [good], else a new one made by [make]. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> keep(slot: String, key: Any, good: (T) -> Boolean = { true }, make: () -> T): T =
        (slots[slot]?.takeIf { it.key == key }?.value as T?)?.takeIf(good) ?: make().also { slots[slot] = Kept(key, it) }
}

/** That of the page being drawn. */
val LocalPageMemory = androidx.compose.runtime.compositionLocalOf { PageMemory() }

/** Simple back stack. Top-level destinations reset the stack. */
class Navigator {
    private val stack = mutableStateListOf<Screen>(Screen.Home)
    private val memories = ArrayList(listOf(PageMemory()))
    private val forwardStack = mutableStateListOf<Screen>()
    var current by mutableStateOf<Screen>(Screen.Home)
        private set

    /** The memory of [screen], the last of the stack that is equal to it; an empty one for a page that is leaving. */
    fun memoryOf(screen: Screen): PageMemory = memories.getOrNull(stack.lastIndexOf(screen)) ?: PageMemory()

    /** Counts the refresh requests (F5): feed pages load again when it changes. */
    var refreshes by mutableStateOf(0)
        private set

    fun refresh() { refreshes++ }

    val canGoBack: Boolean get() = stack.size > 1

    /** Depth of the current page in the back stack; used to animate forward / back transitions. */
    val depth: Int get() = stack.size

    /** Top-level destination the current page belongs to. */
    val top: Screen get() = stack.first()

    private val log = org.slf4j.LoggerFactory.getLogger(Navigator::class.java)

    /** Page name for the logs: the destination type only, never titles or ids. */
    private fun Screen.logName() = this::class.simpleName ?: "Screen"

    private var enteredAt = System.nanoTime()

    private fun show(screen: Screen, how: String) {
        val from = current
        current = screen
        Telemetry.state.screen = screen.logName()
        Telemetry.event("ui.screen") {
            this["screen"] = screen.logName()
            this["from"] = from.logName()
            this["how"] = how
            this["depth"] = stack.size
            this["previous_ms"] = (System.nanoTime() - enteredAt) / 1_000_000
            when (screen) {
                is Screen.Media -> {
                    this["item_type"] = screen.item::class.simpleName
                    this["item_title"] = screen.item.title
                    this["source"] = screen.extensionId
                }
                is Screen.FeedPage -> { this["item_title"] = screen.title; this["source"] = screen.extensionId }
                is Screen.ExtensionDetails -> this["source"] = screen.id
                is Screen.Login -> this["source"] = screen.id
                else -> Unit
            }
        }
        enteredAt = System.nanoTime()
    }

    fun open(screen: Screen) {
        if (screen == current) return
        log.debug("Navigate: open {} (depth {})", screen.logName(), stack.size + 1)
        forwardStack.clear()
        stack += screen
        memories += PageMemory()
        show(screen, "open")
    }

    fun root(screen: Screen) {
        log.debug("Navigate: root {}", screen.logName())
        forwardStack.clear()
        // The page that is already there goes on with its memory.
        if (stack.size > 1 || stack.first() != screen) {
            memories.clear()
            memories += PageMemory()
        }
        stack.clear()
        stack += screen
        show(screen, "root")
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        log.debug("Navigate: back from {}", current.logName())
        forwardStack += stack.removeAt(stack.lastIndex)
        memories.removeAt(memories.lastIndex)
        show(stack.last(), "back")
        return true
    }

    fun forward(): Boolean {
        val next = forwardStack.removeLastOrNull() ?: return false
        stack += next
        memories += PageMemory()
        show(next, "forward")
        return true
    }
}

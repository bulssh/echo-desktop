package dev.echodesktop.app.ui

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
    data object Extensions : Screen
    data object Settings : Screen
    data class Media(val extensionId: String, val item: EchoMediaItem) : Screen
    data class FeedPage(val extensionId: String, val title: String, val feed: Feed<Shelf>) : Screen
    data class ExtensionDetails(val type: dev.brahmkshatriya.echo.common.models.ExtensionType, val id: String) : Screen
    data class Login(val type: dev.brahmkshatriya.echo.common.models.ExtensionType, val id: String) : Screen
}

/** Simple back stack. Top-level destinations reset the stack. */
class Navigator {
    private val stack = mutableStateListOf<Screen>(Screen.Home)
    private val forwardStack = mutableStateListOf<Screen>()
    var current by mutableStateOf<Screen>(Screen.Home)
        private set

    val canGoBack: Boolean get() = stack.size > 1

    /** Depth of the current page in the back stack; used to animate forward / back transitions. */
    val depth: Int get() = stack.size

    /** Top-level destination the current page belongs to. */
    val top: Screen get() = stack.first()

    fun open(screen: Screen) {
        if (screen == current) return
        forwardStack.clear()
        stack += screen
        current = screen
    }

    fun root(screen: Screen) {
        forwardStack.clear()
        stack.clear()
        stack += screen
        current = screen
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        forwardStack += stack.removeAt(stack.lastIndex)
        current = stack.last()
        return true
    }

    fun forward(): Boolean {
        val next = forwardStack.removeLastOrNull() ?: return false
        stack += next
        current = next
        return true
    }
}

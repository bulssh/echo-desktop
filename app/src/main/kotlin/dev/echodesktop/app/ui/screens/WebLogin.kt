package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.helpers.WebViewRequest
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.User
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Web login: opens the extension's sign-in page in the embedded browser (JCEF). */
@Composable
fun WebLogin(container: AppContainer, ext: Extension<*>, type: ExtensionType, onUsers: (List<User>) -> Unit) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(running) {
        while (running) { status = container.web.status; delay(300) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("{} signs in through its website.", ext.name), style = MaterialTheme.typography.bodyMedium)
        if (IS_DESKTOP) Text(tr("The first time, the embedded browser (about 100 MB) is downloaded. Your password is typed on the service's own page and never stored by Echo."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(enabled = !running, onClick = {
            running = true
            scope.launch {
                // No call timeout here: the user may take several minutes to sign in.
                val result = ext.getAs<LoginClient.WebView, WebViewRequest<List<User>>> { webViewRequest }.mapCatching { request ->
                    container.web.run(tr("Sign in to {}", ext.name), show = true, request = request)
                }
                result.onSuccess { users ->
                    if (users.isNullOrEmpty()) container.events.messages.emit(Message("Sign-in cancelled"))
                    else {
                        container.users.saveUsers(type, ext.id, users)
                        container.users.setCurrent(type, ext.id, users.first().id)
                        onUsers(container.users.users(type, ext.id))
                        container.events.messages.emit(Message(tr("Logged in to {}", ext.name)))
                    }
                }.onFailure { container.events.errors.emit(it) }
                running = false
            }
        }) { Text(if (running) tr("Waiting for sign-in…") + " $status" else tr("Open sign-in window")) }
    }
}

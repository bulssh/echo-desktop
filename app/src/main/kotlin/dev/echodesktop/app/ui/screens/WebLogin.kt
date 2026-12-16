package dev.echodesktop.app.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.User
import dev.echodesktop.app.AppContainer

/** Web (browser-based) login. The embedded Chromium integration is tracked in docs/PROGRESS.md. */
@Composable
fun WebLogin(container: AppContainer, ext: Extension<*>, type: ExtensionType, onUsers: (List<User>) -> Unit) {
    Text(
        "${ext.name} uses a web login page. The embedded browser is not available in this build yet.",
        color = MaterialTheme.colorScheme.error,
    )
}

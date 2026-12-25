package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.Pane
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.EchoSwitch
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.components.readableWidth
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.clients.SettingsChangeListenerClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.ErrorBox
import dev.echodesktop.app.ui.components.SettingsForm
import dev.echodesktop.core.extensions.ExtensionCalls.get
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import kotlinx.coroutines.launch

@Composable
fun ExtensionsScreen(container: AppContainer, navigator: Navigator) {
    var type by remember { mutableStateOf(ExtensionType.MUSIC) }
    val list by container.extensions.flowOf(type).collectAsState()
    val errors by container.extensions.loadErrors.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Sources"), style = MaterialTheme.typography.headlineMedium)
        Text(tr("Where your music comes from. Everything is built in: there is nothing to install."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ExtensionType.entries.forEach { t -> ChoiceChip(selected = t == type, onClick = { type = t }, label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
        }
        if (list.isEmpty()) Text(tr("No source of this kind."))
        list.forEachIndexed { i, ext ->
            Pane(Modifier.fillMaxWidth()) {
                val identity: @Composable (Modifier) -> Unit = { modifier ->
                    Cover(ext.metadata.icon, 48.dp, circle = true)
                    Column(modifier) {
                        Text(ext.name, fontWeight = FontWeight.SemiBold)
                        Text("${ext.version} · ${ext.metadata.author}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                val controls: @Composable () -> Unit = {
                    RoundButton(Icons.Default.KeyboardArrowUp, tr("Higher priority"), enabled = i > 0) {
                        val ids = list.map { it.id }.toMutableList().apply { add(i - 1, removeAt(i)) }
                        container.extensions.setPriority(type, ids)
                    }
                    RoundButton(Icons.Default.KeyboardArrowDown, tr("Lower priority"), enabled = i < list.lastIndex) {
                        val ids = list.map { it.id }.toMutableList().apply { add(i + 1, removeAt(i)) }
                        container.extensions.setPriority(type, ids)
                    }
                    TextButton(onClick = { navigator.open(Screen.ExtensionDetails(type, ext.id)) }) { Text(tr("Settings")) }
                    EchoSwitch(ext.isEnabled, onCheckedChange = { container.extensions.setEnabled(type, ext.id, it) })
                }
                // In a narrow window the buttons go under the name instead of squeezing it.
                BoxWithConstraints(Modifier.padding(12.dp)) {
                    val narrow = maxWidth < 480.dp
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            identity(Modifier.weight(1f))
                            if (!narrow) controls()
                        }
                        if (narrow) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { controls() }
                    }
                }
            }
        }
        if (errors.isNotEmpty()) {
            Text(tr("Sources that could not be loaded"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            errors.forEach { ErrorBox(it, onRetry = null) }
        }
    }
}

@Composable
fun ExtensionDetailsScreen(container: AppContainer, navigator: Navigator, type: ExtensionType, id: String) {
    val scope = rememberCoroutineScope()
    val list by container.extensions.flowOf(type).collectAsState()
    val ext = list.find { it.id == id } ?: run { Text(tr("Source not found"), Modifier.padding(16.dp)); return }
    var items by remember(id) { mutableStateOf<List<Setting>?>(null) }
    var error by remember(id) { mutableStateOf<Throwable?>(null) }
    var isLogin by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        ext.get { getSettingItems() }.onSuccess { items = it }.onFailure { error = it }
        isLogin = ext.get { this is LoginClient }.getOrDefault(false)
    }
    val store = container.settings.forExtension(type.name, id)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Cover(ext.metadata.icon, 64.dp, circle = true)
            Column {
                Text(ext.name, style = MaterialTheme.typography.headlineMedium)
                Text(tr("{} by {}", ext.version, ext.metadata.author))
                Text(tr(ext.metadata.description), style = MaterialTheme.typography.bodySmall)
                ext.metadata.repoUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isLogin) Button(onClick = { navigator.open(Screen.Login(type, id)) }) { Text(tr("Accounts")) }
        }
        error?.let { ErrorBox(it, onRetry = null) }
        items?.let { settingItems ->
            if (settingItems.isEmpty()) Text(tr("This source has no settings."))
            SettingsForm(settingItems, store, onChanged = { key ->
                scope.launch { ext.get { (this as? SettingsChangeListenerClient)?.onSettingsChanged(store, key) } }
            }, onError = { scope.launch { container.events.errors.emit(it) } })
        }
    }
}

/** Account management: custom-input login forms, account switching and logout. */
@Composable
fun LoginScreen(container: AppContainer, type: ExtensionType, id: String) {
    val scope = rememberCoroutineScope()
    val list by container.extensions.flowOf(type).collectAsState()
    val ext: Extension<*> = list.find { it.id == id } ?: return
    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    val current by container.users.currentUsers.collectAsState()
    var client by remember { mutableStateOf<ExtensionClient?>(null) }
    LaunchedEffect(id) {
        users = container.users.users(type, id)
        client = ext.instance.value().getOrNull()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Accounts for {}", ext.name), style = MaterialTheme.typography.headlineMedium)
        val currentId = current[type to id]
        users.forEach { user ->
            Pane(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(user.cover, 40.dp, circle = true)
                    Text(user.name + if (user.id == currentId) "  " + tr("(current)") else "", Modifier.weight(1f))
                    TextButton(onClick = { scope.launch { container.users.setCurrent(type, id, user.id) } }) { Text(tr("Use")) }
                    TextButton(onClick = { scope.launch { container.users.remove(type, id, user.id); users = container.users.users(type, id) } }) { Text(tr("Log out")) }
                }
            }
        }
        SecondaryButton(onClick = { scope.launch { container.users.setCurrent(type, id, null) } }) { Text(tr("Continue without account (incognito)")) }
        // An extension can offer several ways to log in (Spotify: website and cookie): show them all.
        val c = client
        if (c is LoginClient.WebView) WebLogin(container, ext, type) { users = it }
        if (c is LoginClient.CustomInput) c.forms.forEach { form ->
            LoginForm(form) { values ->
                scope.launch {
                    ext.getAs<LoginClient.CustomInput, List<User>> { onLogin(form.key, values) }
                        .onSuccess { newUsers ->
                            container.users.saveUsers(type, id, newUsers)
                            newUsers.firstOrNull()?.let { container.users.setCurrent(type, id, it.id) }
                            users = container.users.users(type, id)
                            container.events.messages.emit(Message(tr("Logged in to {}", ext.name)))
                        }
                        .onFailure { container.events.errors.emit(it) }
                }
            }
        }
    }
}

@Composable
private fun LoginForm(form: LoginClient.Form, onSubmit: (Map<String, String?>) -> Unit) {
    val states = remember(form.key) { form.inputFields.associate { it.key to TextFieldState() } }
    Pane(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(form.label, style = MaterialTheme.typography.titleMedium)
            var invalid by remember { mutableStateOf<String?>(null) }
            form.inputFields.forEach { field ->
                val state = states.getValue(field.key)
                val labelText = field.label + if (field.isRequired) " *" else ""
                if (field.type == LoginClient.InputField.Type.Password) {
                    EchoField(state, { Text(labelText) }, MAX_INPUT, Modifier.fillMaxWidth(), secret = true)
                } else {
                    EchoField(state, { Text(labelText) }, MAX_INPUT, Modifier.fillMaxWidth())
                }
            }
            invalid?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                val values = states.mapValues { it.value.text.toString() }
                val problem = form.inputFields.firstNotNullOfOrNull { f ->
                    val v = values[f.key].orEmpty()
                    val regex = f.regex
                    when {
                        f.isRequired && v.isBlank() -> tr("{} is required", f.label)
                        v.isNotEmpty() && regex != null && !regex.matches(v) -> tr("{} is not valid", f.label)
                        else -> null
                    }
                }
                invalid = problem
                if (problem == null) onSubmit(values.mapValues { it.value.ifEmpty { null } })
            }) { Text(tr("Log in")) }
        }
    }
}

private const val MAX_INPUT = 4096

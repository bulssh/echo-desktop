package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.platform.IS_DESKTOP
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.offset
import dev.echodesktop.app.ui.FormMargin
import dev.echodesktop.app.ui.pageRoom
import dev.echodesktop.app.platform.pickFile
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.ui.m3.ServiceBadge
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.ErrorBox
import dev.echodesktop.app.ui.components.SettingsForm
import dev.echodesktop.core.extensions.ExtensionCalls.get
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ExtensionsScreen(container: AppContainer, navigator: Navigator, actions: AppActions) {
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf(ExtensionType.MUSIC) }
    val list by container.extensions.flowOf(type).collectAsState()
    val errors by container.extensions.loadErrors.collectAsState()
    var installing by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf<List<dev.echodesktop.extensions.update.RepoEntry>?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val checking by container.extensionUpdates.checking.collectAsState()
    val updates by container.extensionUpdates.available.collectAsState()

    fun install(file: File) = scope.launch {
        installing = true
        actions.installExtension(file)
        installing = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageRoom().padding(horizontal = FormMargin, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Extensions"), style = MaterialTheme.typography.headlineMedium)
        Text(tr("Echo hosts no content. Extensions are third-party code that you install at your own risk: only install files you trust."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        dev.echodesktop.app.ui.components.WrappingRow {
            Button(enabled = !installing, onClick = {
                pickFile("Install an extension (.eapk)", setOf("eapk", "apk")) { install(it) }
            }) { Text(tr(if (installing) "Installing…" else "Install from file")) }
            SecondaryButton(onClick = { scope.launch { container.extensions.refresh() } }) { Text(tr("Reload")) }
            SecondaryButton(enabled = !checking, onClick = { scope.launch { container.extensionUpdates.checkAll() } }) {
                Text(tr(if (checking) "Checking…" else "Check for updates"))
            }
        }
        dev.echodesktop.app.ui.components.AdaptiveHeader(breakpoint = 640.dp, lead = { _ ->
            EchoField(link, { if (it.length <= 2048) link = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(tr("Repository code (e.g. extension), GitHub link or .eapk link"), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) })
        }) {
            Button(enabled = link.isNotBlank() && !installing, onClick = {
                installing = true
                scope.launch {
                    val input = link.trim()
                    if (!input.startsWith("https://", true) && !input.startsWith("http://", true)) {
                        // A repository code (e.g. "extension"): show the list to choose from, like Echo for Android.
                        runCatching { container.extensionUpdates.repository(input) }
                            .onSuccess { repo = it; selected = if (it.size <= 3) it.map { e -> e.id }.toSet() else emptySet() }
                            .onFailure { container.events.errors.emit(it) }
                    } else {
                        runCatching { container.extensionUpdates.installFromLink(input, actions::confirmInstall) }
                            .onSuccess { if (it) link = "" }
                            .onFailure { container.events.errors.emit(it) }
                    }
                    installing = false
                }
            }) { Text(tr("Add")) }
            SecondaryButton(enabled = link.isNotBlank() && !installing, onClick = {
                installing = true
                scope.launch {
                    runCatching { container.extensionUpdates.repository(link.trim()) }
                        .onSuccess { repo = it; selected = emptySet() }
                        .onFailure { container.events.errors.emit(it) }
                    installing = false
                }
            }) { Text(tr("Open repository")) }
        }
        repo?.let { entries ->
            // Extension repository (JSON list): pick the extensions to install; installed ones are marked.
            val installedIds = container.extensions.all.collectAsState().value.map { it.id }.toSet()
            Pane(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Repository") + " (${entries.size})", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { selected = entries.filter { it.id !in installedIds }.map { it.id }.toSet() }) { Text(tr("Select all")) }
                        TextButton(onClick = { repo = null }) { Text(tr("Close")) }
                    }
                    if (entries.isEmpty()) Text(tr("This repository lists no extension."))
                    entries.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.Checkbox(e.id in selected, onCheckedChange = { on -> selected = if (on) selected + e.id else selected - e.id })
                            Column(Modifier.weight(1f)) {
                                Text(e.name, fontWeight = FontWeight.Medium)
                                e.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                            if (e.id in installedIds) Text(tr("Installed"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Button(enabled = selected.isNotEmpty() && !installing, onClick = {
                        installing = true
                        scope.launch {
                            entries.filter { it.id in selected }.forEach { e ->
                                runCatching { container.extensionUpdates.installFromLink(e.updateUrl) }
                                    .onFailure { container.events.errors.emit(IllegalStateException("${e.name}: ${it.message}", it)) }
                            }
                            selected = emptySet()
                            installing = false
                        }
                    }) { Text(tr("Install selected") + " (${selected.size})") }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ExtensionType.entries.forEach { t -> ChoiceChip(selected = t == type, onClick = { type = t }, label = { Text(tr(t.name.lowercase().replaceFirstChar { it.uppercase() })) }) }
        }
        if (list.isEmpty()) Text(tr("No extension of this type installed."))
        list.forEachIndexed { i, ext ->
            Pane(Modifier.fillMaxWidth()) {
                val identity: @Composable (Modifier) -> Unit = { modifier ->
                    ExtensionPicture(ext, 48.dp)
                    Column(modifier) {
                        Text(ext.name, fontWeight = FontWeight.SemiBold)
                        Text("${ext.version} · ${ext.metadata.author} · ${origin(ext)}", style = MaterialTheme.typography.bodySmall)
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
                    updates[ext.id]?.let { u ->
                        Button(onClick = { scope.launch { runCatching { container.extensionUpdates.update(ext.id) }.onFailure { container.events.errors.emit(it) } } }) {
                            Text(tr("Update to {}", u.version))
                        }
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
            Text(tr("Extensions that could not be loaded"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            errors.forEach { ErrorBox(it, onRetry = null) }
        }
    }
}

/** The badge of a source, as in the menu; another kind of extension has its own picture, or its first letter. */
@Composable
private fun ExtensionPicture(ext: Extension<*>, size: Dp) =
    if (ext.type == ExtensionType.MUSIC || ext.metadata.icon == null) ServiceBadge(ext.name, ext.id, size) else Cover(ext.metadata.icon, size, circle = true)

private fun origin(ext: Extension<*>): String = tr(if (ext.metadata.importType == ImportType.BuiltIn) "Built-in" else "Installed")

@Composable
fun ExtensionDetailsScreen(container: AppContainer, navigator: Navigator, actions: AppActions, type: ExtensionType, id: String) {
    val scope = rememberCoroutineScope()
    val list by container.extensions.flowOf(type).collectAsState()
    val ext = list.find { it.id == id } ?: run { Text(tr("Extension not found"), Modifier.padding(16.dp)); return }
    var items by remember(id) { mutableStateOf<List<Setting>?>(null) }
    var error by remember(id) { mutableStateOf<Throwable?>(null) }
    var isLogin by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        ext.get { getSettingItems() }.onSuccess { items = it }.onFailure { error = it }
        isLogin = ext.get { this is LoginClient }.getOrDefault(false)
    }
    val store = container.settings.forExtension(type.name, id)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageRoom().padding(horizontal = FormMargin, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExtensionPicture(ext, 64.dp)
            Column {
                Text(ext.name, style = MaterialTheme.typography.headlineMedium)
                Text(tr("{} by {}", ext.version, ext.metadata.author))
                Text(tr(ext.metadata.description), style = MaterialTheme.typography.bodySmall)
                ext.metadata.repoUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isLogin) Button(onClick = { navigator.open(Screen.Login(type, id)) }) { Text(tr("Accounts")) }
            if (ext.metadata.importType == ImportType.File) {
                SecondaryButton(onClick = {
                    actions.dialog.value = dev.echodesktop.app.ui.DialogRequest.Confirm(
                        tr("Uninstall {}?", ext.name), tr("Its files and its cache are deleted from this computer. Your music files stay."),
                    ) {
                        container.scope.launch {
                            runCatching { container.fileExtensions.uninstall(id, deleteData = true) }
                                .onSuccess { if (navigator.current == Screen.ExtensionDetails(type, id)) navigator.back() }
                                .onFailure { container.events.errors.emit(it) }
                        }
                    }
                }) { Text(tr("Uninstall")) }
            }
        }
        error?.let { ErrorBox(it, onRetry = null) }
        items?.let { settingItems ->
            if (settingItems.isEmpty()) Text(tr("This extension has no settings."))
            SettingsForm(settingItems, store, onChanged = { key ->
                scope.launch { ext.get { (this as? SettingsChangeListenerClient)?.onSettingsChanged(store, key) } }
            }, onError = { scope.launch { container.events.errors.emit(it) } },
                foldersKey = OfflineExtension.KEY_FOLDERS.takeIf { IS_DESKTOP && id == OfflineExtension.ID })
        }
    }
}

/** Account management: custom-input login forms, account switching and logout. */
@Composable
fun LoginScreen(container: AppContainer, navigator: Navigator, type: ExtensionType, id: String) {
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageRoom().padding(horizontal = FormMargin, vertical = 24.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Accounts for {}", ext.name), style = MaterialTheme.typography.headlineMedium)
        val currentId = current[type to id]
        users.forEach { user ->
            Pane(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(user.cover, 40.dp, circle = true)
                    val name = user.name + if (user.id == currentId) "  " + tr("(current)") else ""
                    if (IS_DESKTOP) Text(name, Modifier.weight(1f))
                    else Column(Modifier.weight(1f)) {
                        Text(name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.offset(x = (-12).dp)) {
                            if (user.id != currentId) TextButton(onClick = { scope.launch { container.users.setCurrent(type, id, user.id) } }) { Text(tr("Use")) }
                            TextButton(onClick = { scope.launch { container.users.remove(type, id, user.id); users = container.users.users(type, id) } }) { Text(tr("Log out")) }
                        }
                    }
                    if (!IS_DESKTOP) return@Row
                    TextButton(onClick = { scope.launch { container.users.setCurrent(type, id, user.id) } }) { Text(tr("Use")) }
                    TextButton(onClick = { scope.launch { container.users.remove(type, id, user.id); users = container.users.users(type, id) } }) { Text(tr("Log out")) }
                }
            }
        }
        if (currentId != null) SecondaryButton(onClick = { scope.launch { container.users.setCurrent(type, id, null) } }) { Text(tr("Continue without account (incognito)")) }
        // An extension can offer several ways to log in (Spotify: website and cookie): show them all.
        val c = client
        // Unified and the music of this computer have no account of their own: those of the services are one click away.
        if (c != null && c !is LoginClient) ServiceAccounts(container, navigator)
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
private fun ServiceAccounts(container: AppContainer, navigator: Navigator) {
    val music by container.extensions.music.collectAsState()
    val current by container.users.currentUsers.collectAsState()
    val services by produceState(emptyList<Pair<Extension<*>, String?>>(), music, current) {
        value = music.filter { it.isEnabled && it.instance.value().getOrNull() is LoginClient }.map { service ->
            val id = current[service.type to service.id]
            service to container.users.users(service.type, service.id).find { it.id == id }?.name
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        services.forEachIndexed { i, (service, user) ->
            Step(service.name, service.id, if (user == null) service.name else "${service.name} · $user", first = i == 0, last = i == services.lastIndex) {
                SecondaryButton(onClick = { navigator.open(Screen.Login(service.type, service.id)) }) { Text(tr(if (user == null) "Log in" else "Open"), maxLines = 1) }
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

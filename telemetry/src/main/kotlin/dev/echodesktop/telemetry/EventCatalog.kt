package dev.echodesktop.telemetry

/** One kind of event. [version] goes up when the meaning of a property changes; adding an optional one does not count. */
internal data class EventType(val name: String, val version: Int, val description: String, val properties: List<String>) {
    val category: String get() = name.substringBefore('.')
}

/** Every event the application may record. docs/TELEMETRIE.md and [DevConsole.checkSchema] are based on it. */
internal object EventCatalog {
    val types: List<EventType> = listOf(
        type("app.start", "Lancement", "launch_number", "source", "arguments", "windows_uptime_s", "previous_version", "previous_end"),
        type("app.startup_step", "Étape du démarrage ; duration_ms compte depuis le lancement du processus", "step"),
        type("app.window", "Fenêtre au premier plan, en arrière-plan, réduite ou cachée", "from", "to", "previous_state_ms"),
        type("app.window_size", "Fenêtre redimensionnée, déplacée ou agrandie", "width", "height", "x", "y", "placement"),
        type("app.launch_request", "Lien, fichier ou second lancement reçu", "kind", "target"),
        type("app.close", "Fin normale de la session", "reason", "minutes", "events", "dropped"),
        type("app.unclean_end", "La session précédente s'est arrêtée sans prévenir (crash, arrêt forcé)", "previous_session", "last_seen", "last_events", "crash_file"),
        type("system.sleep", "Réveil après une mise en veille (écart entre deux mesures)", "gap_ms"),
        type("system.screens", "Écrans branchés, débranchés ou reconfigurés", "screens"),
        type("system.power", "Secteur ou batterie", "on_battery", "battery_pct", "windows_saver"),
        type("system.network", "Connexion réseau trouvée ou perdue", "online", "interfaces"),
        type("ui.screen", "Écran ouvert ; previous_ms = temps passé sur le précédent", "screen", "from", "how", "depth", "previous_ms", "item_type", "item_title", "source"),
        type("ui.click", "Clic : élément touché (texte ou description), bouton, position", "target", "role", "button", "count", "x", "y", "window", "lookup_us"),
        type("ui.drag", "Glissement (curseur, réorganisation, barre de défilement)", "target", "role", "dx", "dy", "window"),
        type("ui.shortcut", "Raccourci clavier ou touche spéciale (jamais le texte saisi)", "shortcut", "window"),
        type("ui.scroll", "Défilement regroupé jusqu'à une pause", "units", "horizontal", "events"),
        type("ui.feature", "Fonction visible activée ou fermée", "feature", "active"),
        type("ui.notification", "Message ou erreur affichés", "title", "error", "detail"),
        type("ui.dialog", "Boîte de dialogue ouverte ou fermée", "dialog", "open"),
        type("ui.freeze", "Interface bloquée ; la pile d'appels est dans snapshots", "stack"),
        type("settings.changed", "Réglage modifié (les mouvements d'un curseur sont regroupés)", "setting", "old", "new", "changes", "scope"),
        type("playback.command", "Commande de lecture reçue", "command", "value", "position_ms"),
        type("playback.started", "Un titre devient le titre en cours", "reason", "start_position_ms", "play", "context_type", "context_title"),
        type("playback.state", "Transition : resolving, buffering, playing, paused, stalled, ended", "from", "to", "previous_state_ms", "reason"),
        type("playback.source", "Source choisie et remise au moteur", "mode", "url", "label", "is_video", "extra_audio", "subtitles", "resolve_ms",
            "preferred_quality", "offered_qualities", "chosen_quality", "server", "servers"),
        type("playback.format", "Format réellement décodé", "codec", "bitrate_bps", "sample_rate_hz"),
        type("playback.first_sound", "Premier son", "first_sound_ms", "resolve_ms"),
        type("playback.seek", "Déplacement dans le titre", "from_ms", "to_ms", "delta_ms"),
        type("playback.error", "Échec et suite donnée (retry, skip, stop)", "stage", "error", "action", "attempt"),
        type("playback.ended", "Fin de l'écoute", "reason", "listened_ms", "listened_pct", "end_position_ms", "duration_ms", "pauses", "seeks", "stalls",
            "completed", "skipped", "before_first_sound"),
        type("queue.changed", "File modifiée", "operation", "added", "before", "after", "index", "from", "to", "context_type", "context_title", "titles"),
        type("queue.restored", "File de la session précédente reprise", "items", "position_ms"),
        type("trackmix.batch", "TrackMix : démarrage, recharge ou arrêt", "operation", "seed", "added", "titles"),
        type("preference.set", "Like, bibliothèque, playlist, téléchargement, partage", "kind", "value", "item_type", "item_id", "title", "source"),
        type("search.submitted", "Recherche lancée", "query", "characters", "words", "source"),
        type("search.suggestions", "Suggestions reçues", "query", "results", "source"),
        type("search.results", "Première page de résultats", "query", "results", "sections", "source"),
        type("feed.page", "Page d'un flux chargée (accueil, bibliothèque, artiste…)", "items", "first", "more", "tab", "contents"),
        type("feed.error", "Chargement d'un flux échoué", "first"),
        type("extension.call", "Appel à une extension", "extension", "operation", "type", "results", "result"),
        type("extension.inventory", "Extensions installées", "extensions", "load_errors"),
        type("extension.selected", "Source de musique choisie", "extension", "manual"),
        type("extension.enabled", "Extension activée ou désactivée", "extension", "type", "enabled"),
        type("extension.version", "Choix entre la version intégrée et le .eapk installé", "extension", "type", "file"),
        type("extension.loaded", "Extension convertie et chargée", "extension", "version", "file", "size_bytes", "sha256"),
        type("extension.installed", "Extension installée ou mise à jour", "extension", "version", "previous_version", "file"),
        type("extension.uninstalled", "Extension désinstallée", "extension", "delete_data"),
        type("network.request", "Requête HTTP du client d'Echo (secrets masqués)", "method", "host", "url", "status", "protocol", "dns_ms", "connect_ms",
            "tls_ms", "ttfb_ms", "received_bytes", "sent_bytes", "purpose", "reused_connection", "error"),
        type("network.stream_resumed", "Flux audio coupé par le serveur puis repris", "written_bytes", "attempt"),
        type("network.stream_refused", "Flux audio refusé par le serveur", "host", "status", "details"),
        type("download.requested", "Téléchargement demandé", "source", "tracks", "added", "quality"),
        type("download.state", "Téléchargement : changement d'état ou d'étape", "title", "artists", "source", "status", "step", "previous", "file", "size_bytes",
            "quality", "speed_kb_s"),
        type("library.scan", "Analyse de la bibliothèque locale", "files", "errors", "folder"),
        type("lyrics.result", "Paroles cherchées", "found", "from", "synced", "video", "lines", "title"),
        type("error.uncaught", "Exception non rattrapée", "breadcrumbs"),
        type("error.reported", "Erreur montrée à l'utilisateur", "breadcrumbs"),
        type("tracer.settings", "Réglages de la télémétrie modifiés", "enabled", "recording", "listening", "trace", "sample_ms", "experiment"),
        type("tracer.overload", "Événements perdus faute de place dans la file", "dropped"),
    )

    val byName: Map<String, EventType> = types.associateBy { it.name }

    private fun type(name: String, description: String, vararg properties: String) = EventType(name, 1, description, properties.toList())
}

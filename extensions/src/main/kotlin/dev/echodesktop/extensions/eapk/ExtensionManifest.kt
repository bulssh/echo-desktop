package dev.echodesktop.extensions.eapk

import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.echodesktop.extensions.axml.XmlElement

/** Extension description read from an `.eapk` manifest. */
data class ExtensionManifest(
    val packageName: String?,
    val type: ExtensionType,
    val className: String,
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Long?,
    val description: String,
    val author: String,
    val authorUrl: String?,
    val iconUrl: String?,
    val repoUrl: String?,
    val updateUrl: String?,
    val preservedPackages: List<String>,
    val enabledByDefault: Boolean,
) {
    companion object {
        const val FEATURE_PREFIX = "dev.brahmkshatriya.echo."
        private val ID_PATTERN = Regex("^[A-Za-z0-9._-]{1,64}$")
        private val CLASS_PATTERN = Regex("^[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+$")
        private const val MAX_TEXT = 4_096

        /** Builds a manifest from the decoded `AndroidManifest.xml`, validating every field. */
        fun from(root: XmlElement): ExtensionManifest {
            if (root.name != "manifest") throw InvalidExtensionException("root element is not <manifest>")
            val feature = root.childrenNamed("uses-feature")
                .mapNotNull { it.attr("name") }
                .firstOrNull { it.startsWith(FEATURE_PREFIX) }
                ?: throw InvalidExtensionException("not an Echo extension (no echo feature declared)")
            val typeName = feature.removePrefix(FEATURE_PREFIX)
            val type = ExtensionType.entries.firstOrNull { it.feature == typeName }
                ?: throw InvalidExtensionException("unknown extension type '$typeName'")

            val application = root.childrenNamed("application").firstOrNull()
                ?: throw InvalidExtensionException("missing <application>")
            val meta = application.childrenNamed("meta-data").associate {
                (it.attr("name") ?: "") to it.attr("value")
            }

            fun optional(key: String): String? = meta[key]?.trim()?.takeIf { it.isNotEmpty() }?.also {
                if (it.length > MAX_TEXT) throw InvalidExtensionException("metadata '$key' is too long")
            }
            fun required(key: String): String =
                optional(key) ?: throw InvalidExtensionException("missing metadata '$key'")
            fun url(key: String): String? = optional(key)?.also {
                if (!it.startsWith("https://") && !it.startsWith("http://")) {
                    throw InvalidExtensionException("metadata '$key' is not an http(s) URL")
                }
            }

            val id = required("id")
            if (!ID_PATTERN.matches(id)) throw InvalidExtensionException("invalid extension id '$id'")
            val className = required("class")
            if (!CLASS_PATTERN.matches(className)) throw InvalidExtensionException("invalid class name")

            return ExtensionManifest(
                packageName = root.attr("package"),
                type = type,
                className = className,
                id = id,
                name = required("name"),
                version = required("version"),
                versionCode = optional("version_code")?.toLongOrNull(),
                description = optional("description").orEmpty(),
                author = required("author"),
                authorUrl = url("author_url"),
                iconUrl = url("icon_url"),
                repoUrl = url("repo_url"),
                updateUrl = url("update_url"),
                preservedPackages = optional("preserved_packages").orEmpty()
                    .split(',').map { it.trim() }.filter { it.isNotEmpty() },
                enabledByDefault = optional("enabled")?.toBooleanStrictOrNull() ?: true,
            )
        }
    }
}

/** The file is not a valid or supported Echo extension. */
class InvalidExtensionException(message: String, cause: Throwable? = null) : Exception(message, cause)

package it.tratto.notes.core.data

/**
 * The index of a backup file: format and database schema versions, the app version that wrote it, and the SHA-256
 * of every other entry. Plain `key=value` lines, readable by a person.
 */
data class BackupManifest(val format: Int, val schema: Int, val appVersion: String, val createdAtMillis: Long, val checksums: Map<String, String>) {

    fun encode(): String = buildString {
        appendLine("$KEY_FORMAT=$format")
        appendLine("$KEY_SCHEMA=$schema")
        appendLine("$KEY_APP=$appVersion")
        appendLine("$KEY_CREATED=$createdAtMillis")
        checksums.toSortedMap().forEach { (entry, sha) -> appendLine("$SHA_PREFIX$entry=$sha") }
    }

    companion object {
        const val FORMAT = 1
        private const val KEY_FORMAT = "format"
        private const val KEY_SCHEMA = "schema"
        private const val KEY_APP = "app"
        private const val KEY_CREATED = "created"
        private const val SHA_PREFIX = "sha256."

        /** Null when [text] is not a manifest. */
        fun decode(text: String): BackupManifest? {
            val values = text.lines().filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            return BackupManifest(
                format = values[KEY_FORMAT]?.toIntOrNull() ?: return null,
                schema = values[KEY_SCHEMA]?.toIntOrNull() ?: return null,
                appVersion = values[KEY_APP].orEmpty(),
                createdAtMillis = values[KEY_CREATED]?.toLongOrNull() ?: 0L,
                checksums = values.filterKeys { it.startsWith(SHA_PREFIX) }.mapKeys { it.key.removePrefix(SHA_PREFIX) },
            )
        }
    }
}

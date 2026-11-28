package it.tratto.notes.feature.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.provider.DocumentsContract

/** A cloud or NAS app that offers its files to the system picker (a documents provider). */
data class CloudApp(val packageName: String, val label: String, val icon: Drawable)

/**
 * The apps installed on the device that expose files to the system picker, without the system's own (local
 * storage, downloads, media, USB): Google Drive, Dropbox, OneDrive, Synology Drive / DS file, Nextcloud…
 */
internal fun installedCloudApps(context: Context): List<CloudApp> {
    val pm = context.packageManager
    return pm.queryIntentContentProviders(Intent(DocumentsContract.PROVIDER_INTERFACE), 0)
        .mapNotNull { it.providerInfo?.applicationInfo }
        .filter { app -> app.packageName !in SYSTEM_PROVIDERS && (app.flags and ApplicationInfo.FLAG_SYSTEM == 0 || app.packageName in KNOWN_CLOUD) }
        .distinctBy { it.packageName }
        .map { CloudApp(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
        .sortedBy { it.label.lowercase() }
}

/** How Tratto can sync with an app's files. */
internal enum class FolderSupport { PICKER, WEBDAV, NONE }

/**
 * Apps known (tried on the test tablet) not to offer folders to the system picker: the Synology apps are
 * reached directly on the NAS through WebDAV instead; OneDrive and Dropbox would need their own APIs.
 */
internal fun folderSupport(packageName: String): FolderSupport = when (packageName) {
    "com.synology.dsdrive", "com.synology.DSfile" -> FolderSupport.WEBDAV
    "com.microsoft.skydrive", "com.dropbox.android" -> FolderSupport.NONE
    else -> FolderSupport.PICKER
}

/** Preinstalled on many devices but real cloud apps. */
private val KNOWN_CLOUD = setOf("com.google.android.apps.docs", "com.microsoft.skydrive", "com.dropbox.android")

private val SYSTEM_PROVIDERS = setOf(
    "com.android.externalstorage", "com.android.providers.downloads", "com.android.providers.media.module",
    "com.google.android.providers.media.module", "com.android.mtp", "com.google.android.documentsui", "com.android.traceur",
)

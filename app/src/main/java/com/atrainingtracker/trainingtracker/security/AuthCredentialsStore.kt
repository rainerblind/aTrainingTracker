/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.security

import android.content.Context
import android.content.SharedPreferences
import android.preference.PreferenceManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Dedicated, encapsulated store for third-party OAuth and API authentication credentials
 * (Strava, Google Drive, Dropbox) isolated into a private SharedPreferences file
 * (`auth_credentials_prefs.xml`) to prevent token leakage into Android Auto Backup,
 * device-to-device transfers, and portable `.attbackup` archives (REQ-DAT-032.1).
 */
object AuthCredentialsStore {
    private const val TAG = "AuthCredentialsStore"
    private const val KEY_UPLOAD_TO_DROPBOX = "uploadToDropbox"
    private const val KEY_UPLOAD_TO_GOOGLE_DRIVE = "uploadToGoogleDrive"
    private val FORBIDDEN_XML_CONSTRUCTS = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

    const val PREFS_NAME = "auth_credentials_prefs"
    const val PREFS_FILE_NAME = "auth_credentials_prefs.xml"

    // Strava credential keys
    const val KEY_STRAVA_TOKEN = "stravaToken"
    const val KEY_STRAVA_REFRESH_TOKEN = "stravaRefreshToken"
    const val KEY_STRAVA_TOKEN_EXPIRES_AT = "stravaTokenExpiresAt"
    const val KEY_STRAVA_ATHLETE_ID = "stravaAthleteId"
    const val KEY_STRAVA_OAUTH_STATE = "stravaOAuthState"
    const val KEY_STRAVA_OAUTH_STATE_TIMESTAMP = "stravaOAuthStateTimestamp"

    // Google Drive credential keys
    const val KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL = "sp_google_drive_account_email"
    const val KEY_GOOGLE_DRIVE_AUTH_TOKEN = "googleDriveAuthToken"

    // Dropbox credential keys
    const val KEY_DROPBOX_CREDENTIAL = "sp_dropbox_credential"
    const val KEY_DROPBOX_ACCOUNT_EMAIL = "sp_dropbox_account_email"

    // Legacy credential keys from TrainingApplication.java
    const val LEGACY_KEY_DROPBOX_CREDENTIAL = "dropboxCredential"
    const val LEGACY_KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL = "googleDriveAccountEmail"
    const val LEGACY_KEY_STRAVA_OAUTH_STATE = "SP_STRAVA_OAUTH_STATE"
    const val LEGACY_KEY_STRAVA_OAUTH_STATE_TIMESTAMP = "SP_STRAVA_OAUTH_STATE_TIMESTAMP"

    val LEGACY_KEY_MIGRATION_MAP = mapOf(
        LEGACY_KEY_DROPBOX_CREDENTIAL to KEY_DROPBOX_CREDENTIAL,
        LEGACY_KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL to KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL,
        LEGACY_KEY_STRAVA_OAUTH_STATE to KEY_STRAVA_OAUTH_STATE,
        LEGACY_KEY_STRAVA_OAUTH_STATE_TIMESTAMP to KEY_STRAVA_OAUTH_STATE_TIMESTAMP
    )

    val ALL_CREDENTIAL_KEYS = setOf(
        KEY_STRAVA_TOKEN,
        KEY_STRAVA_REFRESH_TOKEN,
        KEY_STRAVA_TOKEN_EXPIRES_AT,
        KEY_STRAVA_ATHLETE_ID,
        KEY_STRAVA_OAUTH_STATE,
        KEY_STRAVA_OAUTH_STATE_TIMESTAMP,
        KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL,
        KEY_GOOGLE_DRIVE_AUTH_TOKEN,
        KEY_DROPBOX_CREDENTIAL,
        KEY_DROPBOX_ACCOUNT_EMAIL
    )

    val ALL_CREDENTIAL_KEYS_TO_SANITIZE: Set<String> = ALL_CREDENTIAL_KEYS + LEGACY_KEY_MIGRATION_MAP.keys

    fun getPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Sanitizes preferences after a backup restore:
     * 1. Strips any legacy credential keys residing in default SharedPreferences.
     * 2. Clears all credentials in auth_credentials_prefs to enforce the clean re-authentication invariant.
     */
    @JvmStatic
    fun sanitizeAfterRestore(context: Context) {
        try {
            val defaultPrefs = defaultPrefsOrNull(context)
            if (defaultPrefs != null) {
                val keysToRemove = ALL_CREDENTIAL_KEYS_TO_SANITIZE.filter {
                    try { defaultPrefs.contains(it) } catch (_: Throwable) { false }
                }
                if (keysToRemove.isNotEmpty()) {
                    val editor = defaultPrefs.edit()
                    for (key in keysToRemove) {
                        editor.remove(key)
                    }
                    editor.commit()
                    Log.i(TAG, "Stripped ${keysToRemove.size} legacy credential keys from default preferences.")
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Sanitizing default preferences bypassed or failed: ${e.message}")
        }
        try {
            clearAllCredentials(context)
        } catch (e: Throwable) {
            Log.w(TAG, "Clearing credentials bypassed or failed: ${e.message}")
        }

        // Eliminate zombie connected states: if no active Google account exists on device,
        // reset uploadToGoogleDrive to false; reset uploadToDropbox to false as credentials were wiped.
        try {
            val defaultPrefs = defaultPrefsOrNull(context)
            if (defaultPrefs != null) {
                val editor = defaultPrefs.edit()
                if (!hasActiveGoogleSignInAccount(context)) {
                    editor.putBoolean(KEY_UPLOAD_TO_GOOGLE_DRIVE, false)
                }
                editor.putBoolean(KEY_UPLOAD_TO_DROPBOX, false)
                editor.commit()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Resetting cloud upload preferences post-restore failed: ${e.message}")
        }
    }

    /**
     * Disk-only pre-swap sanitization for a staged `shared_prefs/` directory (`REQ-DAT-032.3`, `REQ-MIG-066.1`).
     * Deletes all `auth_credentials_prefs*` files, promotes any orphan `*.xml.bak` before deleting all
     * `*.xml.bak` backups (preventing `SharedPreferencesImpl.loadFromDisk()` resurrection), strips
     * credential keys & [additionalKeysToRemove], resets cloud upload flags (`uploadToDropbox`, and
     * `uploadToGoogleDrive` when [resetGoogleDrive] is true) via Android Harmony-safe XXE-hardened DOM,
     * and atomically rewrites files strictly when modified.
     *
     * @throws SecurityException If any staged XML contains `<!DOCTYPE` or `<!ENTITY` constructs.
     * @throws IOException If any staged XML is malformed or atomic write fails.
     */
    @JvmStatic
    @JvmOverloads
    fun sanitizeStagedPreferencesDirectory(
        stagingPrefsDir: File,
        resetGoogleDrive: Boolean = false,
        additionalKeysToRemove: Set<String> = emptySet()
    ) {
        StagedPrefsXmlSanitizer.sanitizeDirectory(
            stagingPrefsDir = stagingPrefsDir,
            prefsPrefix = PREFS_NAME,
            keysToRemove = ALL_CREDENTIAL_KEYS_TO_SANITIZE + additionalKeysToRemove,
            resetGoogleDrive = resetGoogleDrive,
            forbiddenPattern = FORBIDDEN_XML_CONSTRUCTS
        )
    }

    /**
     * Transparently migrates any legacy credentials residing in default SharedPreferences
     * into `auth_credentials_prefs` and purges them immediately from default preferences.
     */
    @JvmStatic
    fun migrateLegacyCredentials(context: Context) {
        try {
            val defaultPrefs = defaultPrefsOrNull(context) ?: return
            val credPrefs = getPrefs(context)

            val keysToMigrate = ALL_CREDENTIAL_KEYS_TO_SANITIZE.filter { 
                try { defaultPrefs.contains(it) } catch (_: Throwable) { false } 
            }
            if (keysToMigrate.isEmpty()) {
                return
            }

            Log.i(TAG, "Migrating ${keysToMigrate.size} legacy credential keys to $PREFS_NAME...")
            val credEditor = credPrefs.edit()
            val defaultEditor = defaultPrefs.edit()

            for (key in keysToMigrate) {
                val allEntries = try { defaultPrefs.all } catch (_: Throwable) { null } ?: emptyMap()
                val value = allEntries[key]
                val targetKey = LEGACY_KEY_MIGRATION_MAP[key] ?: key
                when (value) {
                    is String -> credEditor.putString(targetKey, value)
                    is Int -> credEditor.putInt(targetKey, value)
                    is Long -> credEditor.putLong(targetKey, value)
                    is Boolean -> credEditor.putBoolean(targetKey, value)
                    is Float -> credEditor.putFloat(targetKey, value)
                }
                defaultEditor.remove(key)
            }

            credEditor.apply()
            defaultEditor.apply()
            Log.i(TAG, "Legacy credential migration complete.")
        } catch (e: Throwable) {
            Log.w(TAG, "Legacy credential migration bypassed or failed: ${e.message}")
        }
    }

    // --- Strava Accessors ---

    @JvmStatic
    fun getStravaAccessToken(context: Context): String? {
        val token = getPrefs(context).getString(KEY_STRAVA_TOKEN, null)
        return if (token.isNullOrBlank()) null else token
    }

    @JvmStatic
    fun setStravaAccessToken(context: Context, token: String?) {
        if (token == null) {
            getPrefs(context).edit().remove(KEY_STRAVA_TOKEN).apply()
        } else {
            getPrefs(context).edit().putString(KEY_STRAVA_TOKEN, token).apply()
        }
    }

    @JvmStatic
    fun getStravaRefreshToken(context: Context): String? {
        val token = getPrefs(context).getString(KEY_STRAVA_REFRESH_TOKEN, null)
        return if (token.isNullOrBlank()) null else token
    }

    @JvmStatic
    fun setStravaRefreshToken(context: Context, token: String?) {
        if (token == null) {
            getPrefs(context).edit().remove(KEY_STRAVA_REFRESH_TOKEN).apply()
        } else {
            getPrefs(context).edit().putString(KEY_STRAVA_REFRESH_TOKEN, token).apply()
        }
    }

    @JvmStatic
    fun getStravaTokenExpiresAt(context: Context): Int {
        return getPrefs(context).getInt(KEY_STRAVA_TOKEN_EXPIRES_AT, 0)
    }

    @JvmStatic
    fun setStravaTokenExpiresAt(context: Context, expiresAt: Int) {
        getPrefs(context).edit().putInt(KEY_STRAVA_TOKEN_EXPIRES_AT, expiresAt).apply()
    }

    @JvmStatic
    fun getStravaAthleteId(context: Context): Int {
        return getPrefs(context).getInt(KEY_STRAVA_ATHLETE_ID, 0)
    }

    @JvmStatic
    fun setStravaAthleteId(context: Context, athleteId: Int) {
        getPrefs(context).edit().putInt(KEY_STRAVA_ATHLETE_ID, athleteId).apply()
    }

    @JvmStatic
    fun getStravaOAuthState(context: Context): String? {
        val state = getPrefs(context).getString(KEY_STRAVA_OAUTH_STATE, null)
        return if (state.isNullOrBlank()) null else state
    }

    @JvmStatic
    fun getStravaOAuthStateTimestamp(context: Context): Long {
        return getPrefs(context).getLong(KEY_STRAVA_OAUTH_STATE_TIMESTAMP, 0L)
    }

    @JvmStatic
    fun setStravaOAuthState(context: Context, state: String?, timestamp: Long) {
        getPrefs(context).edit()
            .putString(KEY_STRAVA_OAUTH_STATE, state)
            .putLong(KEY_STRAVA_OAUTH_STATE_TIMESTAMP, timestamp)
            .apply()
    }

    @JvmStatic
    fun clearStravaOAuthState(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_STRAVA_OAUTH_STATE)
            .remove(LEGACY_KEY_STRAVA_OAUTH_STATE)
            .remove(KEY_STRAVA_OAUTH_STATE_TIMESTAMP)
            .remove(LEGACY_KEY_STRAVA_OAUTH_STATE_TIMESTAMP)
            .apply()
    }

    @JvmStatic
    fun clearStravaCredentials(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_STRAVA_TOKEN)
            .remove(KEY_STRAVA_REFRESH_TOKEN)
            .remove(KEY_STRAVA_TOKEN_EXPIRES_AT)
            .remove(KEY_STRAVA_ATHLETE_ID)
            .remove(KEY_STRAVA_OAUTH_STATE)
            .remove(LEGACY_KEY_STRAVA_OAUTH_STATE)
            .remove(KEY_STRAVA_OAUTH_STATE_TIMESTAMP)
            .remove(LEGACY_KEY_STRAVA_OAUTH_STATE_TIMESTAMP)
            .apply()
    }

    // --- Google Drive Accessors ---

    @JvmStatic
    fun getGoogleDriveAccountEmail(context: Context): String? {
        val email = getPrefs(context).getString(KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL, null)
        return if (email.isNullOrBlank()) null else email
    }

    @JvmStatic
    fun getGoogleDriveAuthToken(context: Context): String? {
        val token = getPrefs(context).getString(KEY_GOOGLE_DRIVE_AUTH_TOKEN, null)
        return if (token.isNullOrBlank()) null else token
    }

    @JvmStatic
    fun storeGoogleDriveCredential(context: Context, email: String?, token: String?) {
        getPrefs(context).edit()
            .putString(KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL, email)
            .putString(KEY_GOOGLE_DRIVE_AUTH_TOKEN, token)
            .apply()
    }

    @JvmStatic
    fun deleteGoogleDriveCredential(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL)
            .remove(KEY_GOOGLE_DRIVE_AUTH_TOKEN)
            .apply()
    }

    // --- Dropbox Accessors ---

    @JvmStatic
    fun readDropboxCredential(context: Context): String? {
        val credential = getPrefs(context).getString(KEY_DROPBOX_CREDENTIAL, null)
        if (!credential.isNullOrBlank()) {
            return credential
        }
        val legacyCredential = getPrefs(context).getString(LEGACY_KEY_DROPBOX_CREDENTIAL, null)
        return if (legacyCredential.isNullOrBlank()) null else legacyCredential
    }

    @JvmStatic
    fun storeDropboxCredential(context: Context, credentialString: String?) {
        if (credentialString == null) {
            getPrefs(context).edit().remove(KEY_DROPBOX_CREDENTIAL).apply()
        } else {
            getPrefs(context).edit().putString(KEY_DROPBOX_CREDENTIAL, credentialString).apply()
        }
    }

    @JvmStatic
    fun deleteDropboxCredential(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_DROPBOX_CREDENTIAL)
            .remove(KEY_DROPBOX_ACCOUNT_EMAIL)
            .apply()
    }

    @JvmStatic
    fun getDropboxAccountEmail(context: Context): String? {
        val email = getPrefs(context).getString(KEY_DROPBOX_ACCOUNT_EMAIL, null)
        return if (email.isNullOrBlank()) null else email
    }

    @JvmStatic
    fun storeDropboxAccountEmail(context: Context, email: String?) {
        if (email == null) {
            getPrefs(context).edit().remove(KEY_DROPBOX_ACCOUNT_EMAIL).apply()
        } else {
            getPrefs(context).edit().putString(KEY_DROPBOX_ACCOUNT_EMAIL, email).apply()
        }
    }

    @JvmStatic
    fun deleteDropboxAccountEmail(context: Context) {
        getPrefs(context).edit().remove(KEY_DROPBOX_ACCOUNT_EMAIL).apply()
    }

    // --- General Maintenance & Purge ---

    @JvmStatic
    fun clearAllCredentials(context: Context) {
        try {
            getPrefs(context).edit().clear().commit()
            Log.i(TAG, "All authentication credentials cleared from $PREFS_NAME.")
        } catch (e: Throwable) {
            Log.w(TAG, "Clear credentials bypassed or failed: ${e.message}")
        }
    }

    @Volatile
    @VisibleForTesting
    internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = {
        DocumentBuilderFactory.newInstance()
    }

    @VisibleForTesting
    fun resetForTesting(context: Context) {
        documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
        getPrefs(context).edit().clear().commit()
    }
}

internal fun hasActiveGoogleSignInAccount(context: Context): Boolean =
    com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager.hasSignedInAccount(context)

@Suppress("DEPRECATION")
private fun defaultPrefsOrNull(context: Context): SharedPreferences? = try {
    PreferenceManager.getDefaultSharedPreferences(context)
} catch (_: Throwable) {
    try {
        val pkg = try { context.packageName } catch (_: Throwable) { null }
        val prefName = if (pkg.isNullOrBlank()) "com.atrainingtracker_preferences" else "${pkg}_preferences"
        context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
        null
    }
}

private object StagedPrefsXmlSanitizer {

    private const val TAG = "AuthCredentialsStore"
    private const val KEY_UPLOAD_TO_DROPBOX = "uploadToDropbox"
    private const val KEY_UPLOAD_TO_GOOGLE_DRIVE = "uploadToGoogleDrive"

    fun sanitizeDirectory(
        stagingPrefsDir: File,
        prefsPrefix: String,
        keysToRemove: Set<String>,
        resetGoogleDrive: Boolean,
        forbiddenPattern: Regex
    ) {
        if (!stagingPrefsDir.exists() || !stagingPrefsDir.isDirectory) return
        stagingPrefsDir.listFiles { f -> f.isFile && f.name.startsWith(prefsPrefix) }?.forEach { it.delete() }
        promoteOrDeleteBackupFiles(stagingPrefsDir)
        val xmlFiles = stagingPrefsDir.listFiles { f -> f.isFile && f.extension == "xml" } ?: return
        xmlFiles.forEach { sanitizeXmlFile(it, keysToRemove, resetGoogleDrive, forbiddenPattern) }
    }

    private fun promoteOrDeleteBackupFiles(stagingPrefsDir: File) {
        val bakFiles = stagingPrefsDir.listFiles { f -> f.isFile && f.name.endsWith(".xml.bak") } ?: return
        for (bakFile in bakFiles) {
            val targetXml = File(stagingPrefsDir, bakFile.name.removeSuffix(".bak"))
            if (!targetXml.exists() || targetXml.length() == 0L) {
                moveAtomicallyWithFallback(bakFile, targetXml)
            } else if (!bakFile.delete() && bakFile.exists()) {
                throw IOException("Failed to delete stale preference backup file: ${bakFile.name}")
            }
        }
    }

    private fun sanitizeXmlFile(
        file: File,
        keysToRemove: Set<String>,
        resetGoogleDrive: Boolean,
        forbiddenPattern: Regex
    ) {
        val rawBytes = file.readBytes()
        if (rawBytes.isEmpty()) {
            Log.w(TAG, "Removing empty 0-byte staged preference XML file: ${file.name}")
            file.delete()
            return
        }
        if (forbiddenPattern.containsMatchIn(String(rawBytes, Charsets.UTF_8))) {
            throw SecurityException("Forbidden XML construct detected in staged preference file: ${file.name}")
        }
        val doc = parsePreferenceXmlHardened(rawBytes, file.name)
        val root = doc.documentElement
            ?: throw IOException("Staged preference XML missing root element: ${file.name}")
        if (sanitizeRootElements(root, keysToRemove, resetGoogleDrive)) {
            writeBytesAtomicallyWithFsync(file, serializeXmlDocument(doc))
            Log.i(TAG, "Sanitized staged preference XML file: ${file.name}")
        }
    }

    private fun sanitizeRootElements(root: Element, keysToRemove: Set<String>, resetGoogleDrive: Boolean): Boolean {
        var modified = false
        val children = root.childNodes
        val nodesToRemove = mutableListOf<org.w3c.dom.Node>()
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val nameAttr = node.getAttribute("name")
            if (nameAttr in keysToRemove) {
                nodesToRemove.add(node)
                modified = true
            } else if (shouldResetCloudFlag(nameAttr, node, resetGoogleDrive)) {
                node.setAttribute("value", "false")
                modified = true
            }
        }
        nodesToRemove.forEach { root.removeChild(it) }
        return modified
    }

    private fun shouldResetCloudFlag(nameAttr: String, node: Element, resetGoogleDrive: Boolean): Boolean {
        val isTarget = nameAttr == KEY_UPLOAD_TO_DROPBOX || (resetGoogleDrive && nameAttr == KEY_UPLOAD_TO_GOOGLE_DRIVE)
        return isTarget && node.getAttribute("value") != "false"
    }

    private fun parsePreferenceXmlHardened(xmlBytes: ByteArray, fileName: String): Document {
        val factory = AuthCredentialsStore.documentBuilderFactoryProvider().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { isXIncludeAware = false }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        var parseFailure: Exception? = null
        val doc = try {
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            builder.parse(ByteArrayInputStream(xmlBytes))
        } catch (e: org.xml.sax.SAXException) {
            parseFailure = e
            null
        } catch (e: javax.xml.parsers.ParserConfigurationException) {
            parseFailure = e
            null
        }
        if (doc == null) {
            throw IOException("Malformed staged preference XML: $fileName", parseFailure)
        }
        if (doc.doctype != null) {
            throw SecurityException("DOCTYPE declaration prohibited in staged preference file: $fileName")
        }
        return doc
    }

    private fun serializeXmlDocument(doc: Document): ByteArray {
        val transformerFactory = TransformerFactory.newInstance().apply {
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }
        }
        val transformer = transformerFactory.newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "utf-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }

    private fun writeBytesAtomicallyWithFsync(targetFile: File, bytes: ByteArray) {
        val parent = targetFile.parentFile ?: throw IOException("Missing parent directory for ${targetFile.name}")
        val tempFile = File.createTempFile(".pref_sanitize_", ".tmp", parent)
        try {
            FileOutputStream(tempFile, false).use { fos -> fos.write(bytes); fos.flush(); fos.fd.sync() }
            moveAtomicallyWithFallback(tempFile, targetFile)
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    private fun moveAtomicallyWithFallback(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

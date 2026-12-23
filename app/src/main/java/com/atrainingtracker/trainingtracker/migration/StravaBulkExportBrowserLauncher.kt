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

package com.atrainingtracker.trainingtracker.migration

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.atrainingtracker.R

/**
 * Launches Strava's web Account Settings page (`https://www.strava.com/settings/account`)
 * strictly via a web browser or Chrome Custom Tab, explicitly excluding the Strava Android app
 * (`com.strava`) so Android App Links cannot hijack the request into the mobile app where bulk
 * archive export is unavailable (`REQ-MIG-071.3`, `REQ-MIG-071.4`, `ATT-10637`).
 */
object StravaBulkExportBrowserLauncher {

    private const val TAG = "StravaExportBrowser"

    const val STRAVA_ACCOUNT_SETTINGS_URL = "https://www.strava.com/settings/account"
    internal const val NEUTRAL_HTTPS_PROBE_URL = "https://example.com"
    internal const val STRAVA_PACKAGE_NAME = "com.strava"
    private const val ANDROID_SYSTEM_PACKAGE = "android"

    enum class LaunchMode {
        CUSTOM_TAB,
        EXPLICIT_BROWSER,
        BROWSER_SELECTOR,
        GENERIC_FALLBACK,
        FAILED_NO_BROWSER
    }

    internal fun isExcludedPackage(packageName: String?, ownPackageName: String? = null): Boolean {
        val pkg = packageName?.takeIf { it.isNotBlank() }
        return pkg == null ||
            pkg == ANDROID_SYSTEM_PACKAGE ||
            (!ownPackageName.isNullOrBlank() && pkg == ownPackageName) ||
            pkg.equals(STRAVA_PACKAGE_NAME, ignoreCase = true) ||
            pkg.startsWith("$STRAVA_PACKAGE_NAME.", ignoreCase = true)
    }

    /**
     * Resolves installed web browser packages ordered with the user's preferred default browser
     * first, explicitly filtering out `com.strava` and this app itself.
     */
    internal fun resolveNonStravaBrowserPackages(context: Context): List<String> {
        val pm = context.packageManager
        val ownPackage = context.packageName
        val ordered = LinkedHashSet<String>()

        val neutralHttpsProbe = Intent(Intent.ACTION_VIEW, Uri.parse(NEUTRAL_HTTPS_PROBE_URL))
            .addCategory(Intent.CATEGORY_BROWSABLE)

        // 1. Prioritize the default handler for a neutral HTTPS URL (never matches domain-locked Strava App Links).
        val defaultPkg = resolveDefaultActivityPackage(pm, neutralHttpsProbe)
        if (!isExcludedPackage(defaultPkg, ownPackage)) {
            ordered.add(defaultPkg!!)
        }

        // 2. Discover browsers declared via CATEGORY_APP_BROWSER.
        val appBrowserIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        for (info in queryActivitiesSafe(pm, appBrowserIntent, allMatches = true)) {
            val pkg = info.activityInfo?.packageName
            if (!isExcludedPackage(pkg, ownPackage)) {
                ordered.add(pkg!!)
            }
        }

        // 3. Discover any additional generic HTTPS browsable handlers via neutral probe URL.
        for (info in queryActivitiesSafe(pm, neutralHttpsProbe, allMatches = true)) {
            val pkg = info.activityInfo?.packageName
            if (!isExcludedPackage(pkg, ownPackage)) {
                ordered.add(pkg!!)
            }
        }

        return ordered.toList()
    }

    internal fun resolveCustomTabsPackage(
        context: Context,
        browserCandidates: List<String>
    ): String? {
        if (browserCandidates.isEmpty()) return null
        val pkg = runCatching {
            CustomTabsClient.getPackageName(context, browserCandidates, true)
        }.getOrNull()
        return pkg?.takeUnless { isExcludedPackage(it, context.packageName) }
    }

    internal fun buildExplicitBrowserIntent(
        uri: Uri,
        browserPackage: String,
        context: Context
    ): Intent {
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            setPackage(browserPackage)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    internal fun buildBrowserSelectorIntent(uri: Uri, context: Context): Intent {
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    internal fun buildGenericFallbackIntent(uri: Uri, context: Context): Intent {
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun openStravaAccountSettingsInBrowser(context: Context): LaunchMode {
        return openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = ::launchCustomTab,
            intentStarter = { ctx, intent -> ctx.startActivity(intent) }
        )
    }

    @VisibleForTesting
    internal fun openStravaAccountSettingsInBrowser(
        context: Context,
        customTabsLauncher: (Context, Uri, String) -> Unit,
        intentStarter: (Context, Intent) -> Unit
    ): LaunchMode {
        val uri = Uri.parse(STRAVA_ACCOUNT_SETTINGS_URL)
        val browserPackages = resolveNonStravaBrowserPackages(context)
        val customTabsPackage = resolveCustomTabsPackage(context, browserPackages)

        val result = when {
            customTabsPackage != null && tryLaunch("Custom Tab ($customTabsPackage)") {
                customTabsLauncher(context, uri, customTabsPackage)
            } -> LaunchMode.CUSTOM_TAB
            browserPackages.any { pkg ->
                val intent = buildExplicitBrowserIntent(uri, pkg, context)
                tryLaunch("browser package ($pkg)") { intentStarter(context, intent) }
            } -> LaunchMode.EXPLICIT_BROWSER
            tryLaunch("CATEGORY_APP_BROWSER selector") {
                intentStarter(context, buildBrowserSelectorIntent(uri, context))
            } -> LaunchMode.BROWSER_SELECTOR
            tryGenericFallback(context, uri, intentStarter) -> LaunchMode.GENERIC_FALLBACK
            else -> {
                showNoBrowserToast(context)
                LaunchMode.FAILED_NO_BROWSER
            }
        }
        return result
    }

    private fun tryGenericFallback(
        context: Context,
        uri: Uri,
        intentStarter: (Context, Intent) -> Unit
    ): Boolean {
        val genericIntent = buildGenericFallbackIntent(uri, context)
        val genericTargetPkg = resolveDefaultActivityPackage(context.packageManager, genericIntent)
        val genericBlockedByStrava = genericTargetPkg != null &&
            isExcludedPackage(genericTargetPkg, context.packageName) &&
            genericTargetPkg != ANDROID_SYSTEM_PACKAGE
        return !genericBlockedByStrava &&
            tryLaunch("generic ACTION_VIEW fallback") { intentStarter(context, genericIntent) }
    }

    private fun launchCustomTab(context: Context, uri: Uri, browserPackage: String) {
        val customTabsIntent = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
        customTabsIntent.intent.setPackage(browserPackage)
        if (context !is Activity) {
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        customTabsIntent.launchUrl(context, uri)
    }

    private fun tryLaunch(label: String, action: () -> Unit): Boolean {
        return try {
            action()
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Strava export browser launch failed via $label", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Strava export browser launch denied via $label", e)
            false
        }
    }

    private fun showNoBrowserToast(context: Context) {
        runCatching {
            Toast.makeText(
                context,
                context.getString(R.string.import_strava_archive_guide_no_browser_toast),
                Toast.LENGTH_LONG
            ).show()
        }.onFailure { e ->
            Log.w(TAG, "Could not display missing-browser Toast", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun queryActivitiesSafe(
        pm: PackageManager,
        intent: Intent,
        allMatches: Boolean
    ): List<ResolveInfo> {
        val flags = if (allMatches) PackageManager.MATCH_ALL else PackageManager.MATCH_DEFAULT_ONLY
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
            } else {
                pm.queryIntentActivities(intent, flags)
            }
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    private fun resolveDefaultActivityPackage(pm: PackageManager, intent: Intent): String? {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            info?.activityInfo?.packageName
        }.getOrNull()
    }
}

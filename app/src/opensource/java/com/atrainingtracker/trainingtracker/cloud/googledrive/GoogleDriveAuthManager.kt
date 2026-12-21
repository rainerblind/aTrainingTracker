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

package com.atrainingtracker.trainingtracker.cloud.googledrive

import android.content.Context
import android.content.Intent
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Open-source no-op Google Drive Auth manager omitting proprietary Google Play Services Auth SDK
 * (`REQ-BLD-004.2`, `REQ-BLD-004.3`).
 */
object GoogleDriveAuthManager {
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val isSupported: Boolean = false
    private const val UNAVAILABLE_MSG = "Google Sign-In is unavailable in opensource builds"

    @Suppress("UnusedParameter")
    fun hasSignedInAccount(context: Context): Boolean = false

    @Suppress("UnusedParameter")
    fun getSignedInAccountEmail(context: Context): String? = null

    @Suppress("UnusedParameter")
    fun getSignInIntent(context: Context): Intent? = null

    @Suppress("UnusedParameter")
    suspend fun handleSignInResult(context: Context, data: Intent?): Result<String?> =
        Result.failure(UnsupportedOperationException(UNAVAILABLE_MSG))

    @Suppress("UnusedParameter")
    fun refreshTokenSync(context: Context): Result<String> =
        Result.failure(UnsupportedOperationException(UNAVAILABLE_MSG))

    @JvmStatic
    @Suppress("UnusedParameter")
    fun getOrRefreshTokenSync(context: Context): String? =
        TrainingApplication.getGoogleDriveAuthToken()?.takeIf { it.isNotBlank() }

    suspend fun refreshToken(context: Context): Result<String> =
        withContext(Dispatchers.IO) { refreshTokenSync(context) }

    @Suppress("UnusedParameter")
    suspend fun disconnect(context: Context) {
        withContext(Dispatchers.IO) {
            TrainingApplication.deleteGoogleDriveCredential()
        }
    }
}

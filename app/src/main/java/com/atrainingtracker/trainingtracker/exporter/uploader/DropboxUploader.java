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

package com.atrainingtracker.trainingtracker.exporter.uploader;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.exporter.BaseExporter;
import com.atrainingtracker.trainingtracker.exporter.ExportInfo;
import com.atrainingtracker.trainingtracker.exporter.FileFormat;
import com.dropbox.core.DbxException;
import com.dropbox.core.DbxRequestConfig;
import com.dropbox.core.NetworkIOException;
import com.dropbox.core.RateLimitException;
import com.dropbox.core.RetryException;
import com.dropbox.core.ServerException;
import com.dropbox.core.oauth.DbxCredential;
import com.dropbox.core.oauth.DbxOAuthError;
import com.dropbox.core.oauth.DbxOAuthException;
import com.dropbox.core.v2.DbxClientV2;
import com.dropbox.core.v2.files.WriteMode;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class DropboxUploader extends BaseExporter {
    private static final String TAG = "DropboxUploader";
    private static final boolean DEBUG = TrainingApplication.getDebug(true);
    private static final Object TOKEN_REFRESH_LOCK = new Object();

    public DropboxUploader(@NonNull Context context) {
        super(context);
    }

    @NonNull
    protected DbxRequestConfig createRequestConfig() {
        return new DbxRequestConfig(BuildConfig.DROPBOX_APP_KEY);
    }

    protected DbxClientV2 createDbxClient(@NonNull DbxCredential credential) {
        return new DbxClientV2(createRequestConfig(), credential);
    }

    @NonNull
    protected DbxCredential refreshCredential(@NonNull DbxCredential credential) throws DbxException {
        credential.refresh(createRequestConfig());
        return credential;
    }

    @NonNull
    @Override
    protected ExportResult doExport(@NonNull ExportInfo exportInfo) throws IOException, IllegalArgumentException {
        final List<File> filesToUpload;
        if (exportInfo.getFileFormat() == FileFormat.RAW_SENSOR) {
            filesToUpload = RawSensorSidecarFiles.resolveExportableSidecars(mContext, exportInfo.getFileBaseName());
            if (filesToUpload.isEmpty()) {
                Log.i(TAG, "Raw sensor sidecar does not exist for " + exportInfo.getFileBaseName() + " (graceful skip)");
                return new ExportResult(true, false, "Raw sensor sidecar does not exist (graceful skip)");
            }
        } else {
            File file = new File(getBaseDirFile(mContext), exportInfo.getShortPath());
            if (!file.exists()) {
                return new ExportResult(false, false, "Dropbox file does not exist: " + file);
            }
            filesToUpload = Collections.singletonList(file);
        }

        final DbxCredential credential;
        try {
            credential = resolveAndRefreshCredential();
        } catch (DbxException e) {
            return handleDbxException(e, true);
        }
        if (credential == null) {
            return new ExportResult(false, false, "Dropbox credential is null or not linked");
        }

        final String initialAccessToken = credential.getAccessToken();
        final Long initialExpiresAt = credential.getExpiresAt();
        final DbxClientV2 dbxClientV2 = createDbxClient(credential);
        final List<String> uploadedPaths = new ArrayList<>(filesToUpload.size());
        try {
            for (File file : filesToUpload) {
                String remotePath = exportInfo.getFileFormat() == FileFormat.RAW_SENSOR
                        ? RawSensorSidecarFiles.shortPathFor(file)
                        : exportInfo.getShortPath();
                try (InputStream inputStream = new FileInputStream(file)) {
                    dbxClientV2.files().uploadBuilder("/" + remotePath)
                            .withMode(WriteMode.OVERWRITE)
                            .uploadAndFinish(inputStream);
                    uploadedPaths.add(remotePath);
                } catch (DbxException e) {
                    return handleDbxException(e, hasRefreshToken(credential));
                } catch (IOException e) {
                    String errorMessage = formatIoErrorMessage(e);
                    Log.e(TAG, errorMessage, e);
                    return new ExportResult(false, true, errorMessage);
                }
            }
        } finally {
            persistCredentialIfChanged(credential, initialAccessToken, initialExpiresAt);
        }

        TrainingApplication.setDropboxLastSyncTimestamp(System.currentTimeMillis());
        String summaryPaths = uploadedPaths.isEmpty() ? exportInfo.getShortPath() : String.join(", ", uploadedPaths);
        if (DEBUG) Log.i(TAG, "successfully uploaded " + summaryPaths + " to Dropbox");
        return new ExportResult(true, false, "successfully uploaded " + summaryPaths + " to Dropbox");
    }

    @Nullable
    private DbxCredential resolveAndRefreshCredential() throws DbxException {
        DbxCredential credential = TrainingApplication.readDropboxCredential();
        if (credential == null || !needsProactiveRefresh(credential)) return credential;
        synchronized (TOKEN_REFRESH_LOCK) {
            DbxCredential latest = TrainingApplication.readDropboxCredential();
            if (latest == null || !needsProactiveRefresh(latest)) return latest;
            DbxCredential refreshed = refreshCredential(latest);
            DbxCredential current = TrainingApplication.readDropboxCredential();
            if (current == null || !Objects.equals(refreshed.getRefreshToken(), current.getRefreshToken())) {
                return null;
            }
            if (shouldPersistOver(refreshed, current)) {
                persistCredentialSafely(refreshed);
                return refreshed;
            }
            return current;
        }
    }

    private static boolean hasRefreshToken(@NonNull DbxCredential credential) {
        String refreshToken = credential.getRefreshToken();
        return refreshToken != null && !refreshToken.isEmpty();
    }

    private static boolean needsProactiveRefresh(@NonNull DbxCredential credential) {
        return hasRefreshToken(credential) && credential.aboutToExpire();
    }

    private static void persistCredentialIfChanged(
            @NonNull DbxCredential credential, @Nullable String initialAccessToken, @Nullable Long initialExpiresAt) {
        if (Objects.equals(credential.getAccessToken(), initialAccessToken)
                && Objects.equals(credential.getExpiresAt(), initialExpiresAt)) {
            return;
        }
        synchronized (TOKEN_REFRESH_LOCK) {
            DbxCredential current = TrainingApplication.readDropboxCredential();
            if (shouldPersistOver(credential, current)) {
                persistCredentialSafely(credential);
            }
        }
    }

    @VisibleForTesting
    static boolean shouldPersistOver(@NonNull DbxCredential candidate, @Nullable DbxCredential current) {
        if (current == null || !Objects.equals(candidate.getRefreshToken(), current.getRefreshToken())) {
            return false;
        }
        if (Objects.equals(candidate.getAccessToken(), current.getAccessToken())
                && Objects.equals(candidate.getExpiresAt(), current.getExpiresAt())) {
            return false;
        }
        Long candidateExp = candidate.getExpiresAt();
        if (candidateExp == null) return false;
        Long currentExp = current.getExpiresAt();
        return currentExp == null || candidateExp > currentExp;
    }

    private static void persistCredentialSafely(@NonNull DbxCredential credential) {
        try {
            TrainingApplication.storeDropboxCredential(credential);
        } catch (Exception e) {
            Log.w(TAG, "Failed to persist refreshed Dropbox credential", e);
        }
    }

    @NonNull
    private ExportResult handleDbxException(@NonNull DbxException e, boolean hasRefreshToken) {
        String errorMessage = formatDbxErrorMessage(e);
        Log.e(TAG, errorMessage, e);
        return new ExportResult(false, isTransientDbxException(e, hasRefreshToken), errorMessage);
    }

    @VisibleForTesting
    static boolean isTransientDbxException(@NonNull DbxException e, boolean hasRefreshToken) {
        if (e instanceof NetworkIOException || e instanceof RetryException
                || e instanceof ServerException || e instanceof RateLimitException) {
            return true;
        }
        return (e instanceof DbxOAuthException) && isTransientOAuthException((DbxOAuthException) e, hasRefreshToken);
    }

    private static boolean isTransientOAuthException(@NonNull DbxOAuthException e, boolean hasRefreshToken) {
        DbxOAuthError oauthError = e.getDbxOAuthError();
        if (oauthError == null) return true;
        String errorCode = oauthError.getError();
        String desc = oauthError.getErrorDescription();
        String lowerDesc = desc != null ? desc.toLowerCase(Locale.US) : "";
        if (DbxOAuthError.INVALID_GRANT.equals(errorCode)
                || DbxOAuthError.UNSUPPORTED_GRANT_TYPE.equals(errorCode)
                || lowerDesc.contains("invalid_grant")
                || lowerDesc.contains("revoked")
                || lowerDesc.contains("no refresh token")) {
            return false;
        }
        return !DbxOAuthError.INVALID_REQUEST.equals(errorCode) || hasRefreshToken;
    }

    @NonNull
    @VisibleForTesting
    static String formatDbxErrorMessage(@NonNull DbxException e) {
        String simpleName = e.getClass().getSimpleName();
        StringBuilder sb = new StringBuilder("DropboxException");
        if (!simpleName.isEmpty() && !"DbxException".equals(simpleName)) {
            sb.append(" (").append(simpleName).append(')');
        }
        sb.append(": ");

        if (e instanceof DbxOAuthException) {
            DbxOAuthError oauthError = ((DbxOAuthException) e).getDbxOAuthError();
            String errorCode = trimToNull(oauthError != null ? oauthError.getError() : null);
            String errorDesc = trimToNull(oauthError != null ? oauthError.getErrorDescription() : null);
            if (errorCode != null) {
                sb.append("error=").append(errorCode);
                if (errorDesc != null) sb.append(" - ").append(errorDesc);
            } else if (errorDesc != null) {
                sb.append(errorDesc);
            } else {
                String msg = trimToNull(e.getMessage());
                sb.append(msg != null ? msg : "OAuth token refresh failed");
            }
            if (DbxOAuthError.INVALID_GRANT.equals(errorCode)) {
                sb.append(" (Dropbox authorization expired or revoked; please reconnect Dropbox)");
            }
        } else {
            String msg = trimToNull(e.getMessage());
            String causeMsg = e.getCause() != null ? trimToNull(e.getCause().getMessage()) : null;
            if (msg != null) {
                sb.append(msg);
            } else if (causeMsg != null) {
                sb.append(e.getCause().getClass().getSimpleName()).append(": ").append(causeMsg);
            } else {
                sb.append("request failed");
            }
        }

        String requestId = trimToNull(e.getRequestId());
        if (requestId != null) sb.append(" [requestId=").append(requestId).append(']');
        return sb.toString();
    }

    @NonNull
    @VisibleForTesting
    static String formatIoErrorMessage(@NonNull IOException e) {
        String msg = trimToNull(e.getMessage());
        if (msg != null) return "IOException: " + msg;
        String simpleName = e.getClass().getSimpleName();
        return "IOException (" + (simpleName.isEmpty() ? "IOException" : simpleName) + "): I/O failure";
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

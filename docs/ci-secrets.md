# CI/CD Secrets Setup

This document explains how to configure the GitHub secrets used by the workflows in `.github/workflows/`.

## Where to add secrets

1. Open the repository on GitHub.
2. Go to **Settings** → **Secrets and variables** → **Actions**.
3. Click **New repository secret** and add each secret listed below.

## Required secrets

The CI workflows can run without any secrets by using placeholder values. To use real credentials, add the following secrets.

### Google Maps and Firebase

| Secret | Purpose | How to obtain |
|--------|---------|---------------|
| `MAPS_API_KEY` | Google Maps API key used in `AndroidManifest.xml` | [Google Cloud Console](https://console.cloud.google.com/) → APIs & Services → Credentials → Create an Android-restricted API key. |
| `GOOGLE_SERVICES_JSON` | Full contents of `app/google-services.json` | [Firebase Console](https://console.firebase.google.com/) → Project settings → Service accounts → Download `google-services.json`. |

> Note: The branch-build workflow currently generates a placeholder `google-services.json`. To use a real one, update the workflow to write `secrets.GOOGLE_SERVICES_JSON` to `app/google-services.json` instead of the placeholder.

### Third-party OAuth credentials (optional)

These are read from `secrets.properties` at build time. The CI workflows generate placeholder values so the project compiles. For a release with real credentials, add:

| Secret | Purpose |
|--------|---------|
| `STRAVA_CLIENT_ID` | Strava API client ID |
| `STRAVA_CLIENT_SECRET` | Strava API client secret |
| `DROPBOX_APP_KEY` | Dropbox app key (uses PKCE; no app secret required) |

> **Note**: Runkeeper (`RUNKEEPER_*`), TrainingPeaks (`TRAININGPEAKS_*`), and Dropbox App Secret (`DROPBOX_APP_SECRET`) are permanently decommissioned (ATT-3551, ATT-4004 / `REQ-SEC-042`). They are excluded from compilation via `secrets.ignoreList` and MUST NOT be added to CI secrets.


## Signed release builds

The release workflow signs the APK and AAB when the following secrets are present. If they are missing, the workflow produces unsigned release artifacts.

| Secret | Purpose | Format |
|--------|---------|--------|
| `RELEASE_KEYSTORE_BASE64` | Android release keystore | Base64-encoded contents of your `.jks` or `.keystore` file. |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password | Plain text |
| `RELEASE_KEY_ALIAS` | Key alias inside the keystore | Plain text |
| `RELEASE_KEY_PASSWORD` | Password for the key alias | Plain text |

### Encoding the keystore

On Linux or macOS:

```bash
base64 -i release.keystore -o release.keystore.b64
```

Then paste the contents of `release.keystore.b64` into the `RELEASE_KEYSTORE_BASE64` GitHub secret.

On Windows (PowerShell):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.keystore")) | Set-Clipboard
```

### Local developer signing configuration (REQ-STP-008)

To comply with ASPICE SUP.8 (Finding B-03), keystore passwords are never stored in working-tree `release.properties`. Passwords resolve dynamically via:
1. Process environment variables (`KEYSTORE_PASSWORD`, `KEY_ALIAS_PASSWORD`).
2. Linux OS Keyring (`secret-tool`):
   ```bash
   secret-tool store --label="aTrainingTracker Keystore Password" service atrainingtracker account keyStorePassword
   secret-tool store --label="aTrainingTracker Key Alias Password" service atrainingtracker account keyAliasPassword
   ```
3. External config outside working tree: `~/.config/atrainingtracker/release.properties` (`chmod 600`).

## Local Credential File Permissions & Secret Hygiene (REQ-PRO-124)

Untracked local credential and signing files (`.env.claude`, `.env.gemini`, `.env.jira*`, `secrets.properties`, `release.properties`, `app/google-services.json`, `release.keystore`) MUST be restricted to owner-only permissions (`0600`) so other local users cannot read developer or Jira tokens:

```bash
# Verify local credential permissions (exits non-zero on permissive modes)
python3 tools/check_secrets_hygiene.py --check-local-perms

# Automatically tighten existing local credential files to 0600
python3 tools/check_secrets_hygiene.py --fix-local-perms
```

Additionally, CI runs `python3 tools/check_secrets_hygiene.py` before assembling debug/release binaries to scan all tracked files (`git ls-files`) for real API keys, tokens, or private keys while allowlisting `secrets.defaults.properties` placeholders (`REQ-SEC-042`) and explicit unit test fixtures.

## Verifying the setup

After adding secrets:

- Push any commit to a branch to trigger the **Android Branch Build** workflow.
- Create and push a tag matching `v*` or `release-*` to trigger the **Android Release** workflow.
- Trigger **Android Weekly Open Testing (Beta)** locally via **Option A** (`python3 tools/baseline_manager.py stage-beta-bundle --schicht "<SCHICHT>" --ticket "<KEY>" --json`); `.github/workflows/android-weekly-beta.yml` was retired by `ATT-10162`.

## Google Play Open Testing (Beta) Publishing (`ATT-9982` / `ATT-10162` / `REQ-PRO-144`)

Weekly PO-approved `develop` $\rightarrow$ Open Testing (`beta`) drops use **Option A (Local Signed AAB Build + PO Play Console Upload Handoff)**:
- **Zero GitHub Secrets or `gh` CLI Required**: Reuses existing local workstation signing & app config (`release.properties`, `~/.config/atrainingtracker/release.properties` / OS keyring, `secrets.properties`, `app/google-services.json`), all kept at `0600` (`python3 tools/check_secrets_hygiene.py --check-local-perms`).
- **Local Staging Directory**: `stage-beta-bundle` builds `:app:bundleRelease -PbetaVersionName=...`, verifies `ATRAININ.(RSA|SF)` signature, commits the `versionCode` bump + annotated `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` tag on local `develop`, and archives `app-release.aab`, `mapping.txt`, `whatsnew-en-US`, and `beta_release_evidence.json` under `~/.cache/att_beta_bundles/` (`latest` symlink).
- **PO Upload Handoff**: The agent posts exact local paths and copy-pasteable What's New text on the Jira ticket and routes it via `route-po-action` to `Bereit für PO Abnahme` (`453`) for manual drag-and-drop upload in Google Play Console (**Testing → Open testing**).

### Optional Future Option B (Local Play Developer API Upload)
If automated local Play Developer API upload (`Option B`) is added later on top of `stage-beta-bundle`, keep credentials strictly outside Git (`0600`) and least-privilege:
1. **Activate Open Testing Track Once**: In Google Play Console (**Testing → Open testing**), upload one initial signed AAB manually to activate the `beta` track (Google Play requires one initial manual upload before the Android Publisher API can create edits on a track).
2. **Create Least-Privilege Service Account**: In Google Cloud Console (linked to Play Console), create a Service Account (e.g. `att-beta-publisher`) and generate a JSON key. Never commit the JSON key to Git; store locally with `0600` permissions (`check_secrets_hygiene.py`).
3. **Grant Minimal Play Console Permissions**: Under **Play Console → Users and permissions → Invite new users**, invite the Service Account email with **App permissions** scoped strictly to `com.atrainingtracker` and **Release to testing tracks** ONLY (explicitly **uncheck** *Release to production* and *Manage store presence*).
4. **Local Credential Binding (No GitHub Secret Required)**: Configure `PLAY_STORE_SERVICE_ACCOUNT_JSON` (or external `~/.config/atrainingtracker/` JSON path) locally rather than duplicating keys in GitHub Secrets.

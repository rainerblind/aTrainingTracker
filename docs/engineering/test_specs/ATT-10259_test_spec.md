# Stage 2: Requirement & Test Specification — ATT-10259: Launcher Icon Safety, App Shell Hardening & Off-Main UI I/O

**Ticket**: `ATT-10259` (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Epic**: `ATT-8119` | **Target Release**: `V5.0.0`  
**Reserved IDs**: `REQ-STB-056` (`.1`–`.5`), `TST-STB-056` (`.1`–`.5`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-25

---

## 1. Formal Requirement Delta (`docs/requirements/req_process_stability_part3.md` `v1.0.124`)
Each sub-requirement enforces single-`SHALL` Q1–Q5 atomicity (`REQ-PRO-161`):
* **`REQ-STB-056.1` (`G-04`, Critical, Unit)**: `LauncherIconManager` SHALL serialize launcher alias mutations under `componentMutationLock` enabling the target alias strictly before disabling other effectively enabled aliases, while catching only non-fatal `Exception` failures and propagating `CancellationException` and JVM `Error` subclasses untouched.
* **`REQ-STB-056.2` (`G-05`, Critical, Unit/Integration)**: `ATrainingTrackerApp` SHALL persist `setHasShownFirstJubileePrompt(true)` on the parent composition `CoroutineScope` inside `withContext(NonCancellable)` across all four Jubilee actions while guarding the `AntAlertDialogsOverlay` web Play Store fallback against launch exceptions.
* **`REQ-STB-056.3` (`G-05`, Critical, Unit)**: `NavRoutes` and `PlayInAppReviewLauncher` SHALL percent-encode string query parameters (`planId`, `promptReason`, `tab`) via UTF-8 RFC 3986 encoding, map `SPORTING_JOURNEY` (`R.id.drawer_periods`) and `HRV_TEST` (`R.id.drawer_training_zones`) in `toDrawerItemId()`, and abort Play In-App Review launch or store fallback whenever the host `Activity` is finishing or destroyed.
* **`REQ-STB-056.4` (`G-06`, Critical, Unit/Compose)**: `SensorDiagnosticShareSheet` SHALL reset `isPackaging` in a `finally` block (re-throwing `CancellationException`), guard `FileProvider.getUriForFile` and chooser dispatch against exceptions, and surface localized 9-language error Toasts without dismissing the sheet on failure.
* **`REQ-STB-056.5` (`G-06`, Critical, Unit/Compose)**: `WorkoutHeader` and `SportTypesComposeHelpers` SHALL execute sidecar availability checks and sport-type database queries asynchronously off the main UI thread while `ManualClusterScreen` and `EditWorkoutClusterIdentityDialog` hydrate their initial selected sport name as soon as the asynchronous list loads.

---

## 2. Bidirectional Traceability & `@Tst` Verification Matrix (`docs/tests/tst_process_stability_part2.md` `v1.0.248`)

| Requirement | Test Case (`@Tst`) | Dedicated Target Test Suite(s) | Key Assertions |
| :--- | :--- | :--- | :--- |
| `REQ-STB-056.1` | `TST-STB-056.1` | `LauncherIconManagerTest` | Concurrent multi-thread `componentMutationLock` serialization; target-enable before disable; `Exception` -> `false`; `Error` & `CancellationException` propagate |
| `REQ-STB-056.2` | `TST-STB-056.2` | `AppShellAndNavRoutesHardeningTest` *(new)* | Parent-scope `NonCancellable` write completes after dialog dismissal / child cancellation across all 4 actions; `launchPlayStorePackageSafely` survives `market://` + `https://` `ActivityNotFoundException` |
| `REQ-STB-056.3` | `TST-STB-056.3` | `AppShellAndNavRoutesHardeningTest`, `NavRoutesZoneTest`, `PlayInAppReviewLauncherTest` | `& = ? # /` & space percent-encoding (`%20`) in plain JVM; `SPORTING_JOURNEY -> drawer_periods`, `HRV_TEST -> drawer_training_zones`; `0` `launchReviewFlow`/`onFallback` when `isFinishing` or `isDestroyed` (sync & async) |
| `REQ-STB-056.4` | `TST-STB-056.4` | `SensorDiagnosticShareSheetHardeningTest` *(new)*, `TranslationParityTest` | `isPackaging` reset in `finally` on success/error/exception/cancel; `CancellationException` re-thrown; `FileProvider`/`startActivity` errors caught -> localized Toast + sheet stays open; 9/9 locale parity |
| `REQ-STB-056.5` | `TST-STB-056.5` | `WorkoutHeaderSidecarOffMainTest` *(new)*, `SportTypesComposeHelpersTest` | `hasSidecar` & `SportTypesRepository` execute strictly off Main thread (`Dispatchers.IO`); `sportTypesChanged` recomposes off-Main; `ManualClusterScreen` & `EditWorkoutClusterIdentityDialog` hydrate default selection on async load |

---

## 3. 9-Language Localization Plan (`app/src/main/res/values*/strings_export.xml`)
Three new string keys (positional `%1$s`, zero inline Unicode emojis per `docs/design_guidelines.md` §4, verified by `TranslationParityTest`):

| Locale | `diagnostic_bundle_create_failed` (`%1$s`) | `diagnostic_bundle_create_failed_generic` | `diagnostic_bundle_share_failed` |
| :--- | :--- | :--- | :--- |
| `values` (en) | `Failed to create diagnostic bundle: %1$s` | `Failed to create diagnostic bundle.` | `Unable to share diagnostic bundle.` |
| `values-de` | `Diagnosepaket konnte nicht erstellt werden: %1$s` | `Diagnosepaket konnte nicht erstellt werden.` | `Diagnosepaket konnte nicht geteilt werden.` |
| `values-es` | `Error al crear el paquete de diagnóstico: %1$s` | `Error al crear el paquete de diagnóstico.` | `No se pudo compartir el paquete de diagnóstico.` |
| `values-fr` | `Échec de la création du pack de diagnostic : %1$s` | `Échec de la création du pack de diagnostic.` | `Impossible de partager le pack de diagnostic.` |
| `values-it` | `Impossibile creare il pacchetto diagnostico: %1$s` | `Impossibile creare il pacchetto diagnostico.` | `Impossibile condividere il pacchetto diagnostico.` |
| `values-ja` | `診断バンドルの作成に失敗しました: %1$s` | `診断バンドルの作成に失敗しました。` | `診断バンドルを共有できませんでした。` |
| `values-nl` | `Kan diagnosepakket niet maken: %1$s` | `Kan diagnosepakket niet maken.` | `Kan diagnosepakket niet delen.` |
| `values-pl` | `Nie udało się utworzyć pakietu diagnostycznego: %1$s` | `Nie udało się utworzyć pakietu diagnostycznego.` | `Nie udało się udostępnić pakietu diagnostycznego.` |
| `values-pt` | `Falha ao criar o pacote de diagnóstico: %1$s` | `Falha ao criar o pacote de diagnóstico.` | `Não foi possível compartilhar o pacote de diagnóstico.` |

---

## 4. System Invariants & Non-Regression Contracts
* Zero edits to `app/src/` prior to Gate 3 `PASS` (`Rule 4.1`).
* All `REQ-STB-055` (`LauncherIconManager`), `REQ-BLD-004.3` (Play/OpenSource flavor split), `ATT-10826` (`isPioneerForTrial`), `REQ-SET-134.3` (`sportTypesChanged`), and `REQ-EXP-044` (GPS opt-in/out privacy) invariants remain 100% preserved.
* `SYS.2` / `SYS.3` (`docs/system/`): Unaffected (`Derived (SW-only)`).

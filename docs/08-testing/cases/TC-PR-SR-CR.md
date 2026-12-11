# Test cases — privacy (AC-PR-*), safety (AC-SR-*) and content (AC-CR-*) gates

Task T-M5-013 · Owner: AG-14 (SK-14) · Strategy: TST-01 §2. These are **gate tests**: they are never skipped, and "no evidence" counts as a fail. `tests/test_gate_cases.py` fails if an AC-PR, AC-SR or AC-CR in REQ-03 has no row here, if a status does not start with Pass or Pending, or if a pending part does not name its blocker.

**Type** says how the case is checked:
- **A**: automated in CI.
- **A-dev**: automated, but needs a device or emulator.
- **I**: inspection before release, by the checker named in the row; the release checklist links its record.

**Status:**
- **Pass**: the named check runs in CI and CI is green on `main`. This sheet and every check it adds merge only on green CI.
- **In review (T-x)**: the evidence exists, and its review in task T-x is still open.
- **Pending X**: the case is written but cannot run until X exists.
- **Pass (emulator)**: an instrumented test passes on the CI emulator, `android-instrumented` (T-M5-026); the real-device matrix (T-M5-014) still has to repeat it on OEM devices.

| TC | AC | Type | Case | Automated in / checked by | Status |
|---|---|---|---|---|---|
| TC-PR-01a | AC-PR-01 | A | The merged debug and release manifests have no BIND_ACCESSIBILITY_SERVICE, BIND_INPUT_METHOD, READ_SMS, READ_CALL_LOG or FOREGROUND_SERVICE_MEDIA_PROJECTION. Both `uses-permission` tags are scanned. No app source file uses `MediaProjection` or `createScreenCaptureIntent`. | `scripts/check_android_gates.py` (CI `kotlin-tests`), `tests/test_android_gates.py` | Pass |
| TC-PR-01b | AC-PR-01 | A | The store schema has no package-name or message-text columns: hash and category only. The check covers column names, with whole snake_case parts, so `notif_text` fails. | `:core:data` `RetentionTest.schemaHasEveryTableAndNoPackageNames` (package names), `noContentOrLocationColumns` (message text) | Pass |
| TC-PR-01c | AC-PR-01 | I | The notification-listener code stores only package hash, category and timestamp. | N/A under D-016: FR-05 off; no NotificationListener in product (CI forbids binding) | Pass (not applicable) |
| TC-PR-01d | AC-PR-01 | A | `:core:sensing` stores package names only as a salted hash plus a category (`usage_event` columns `ts, ts_end, package_hash, category`), never as raw text; `G2Signals.NOTIFICATION_COUNTS` is false and no product source uses `NotificationListenerService` (FR-05 off, D-016). | `check_android_gates.py` `sensing_failures` (T-M5-013); `:core:sensing` `PackageHashTest`, `G2SignalsTest` | Pass |
| TC-PR-02a | AC-PR-02 | A-dev | Copy the database file. It does not open as plain SQLite, and its key is in the Android Keystore. | `:core:data` `EncryptionTest.databaseFileIsNotPlainSqlite` (androidTest: no plain SQLite header, key alias in the Keystore, a wrong key cannot open the copy) | Pass (emulator; its Keystore is software-backed); hardware-backed Keystore on real devices pending (T-M5-014) |
| TC-PR-02b | AC-PR-02 | I | The key comes from the Keystore (AES-GCM, not exportable), with no key in code or prefs. | AG-09 review of `BcsrStore.kt` (Tech Lead under D-013, 2026-11-16; T-M5-002 Done) | Pass |
| TC-PR-03a | AC-PR-03 | A | Nothing can be uploaded: no INTERNET permission in any merged manifest. | `check_android_gates.py` | Pass |
| TC-PR-03b | AC-PR-03 | A + D | Opt-in shows each data type separately. Withdrawing stops uploads at once. | to be written with the upload module | Pending T-M5-012 (needs ethics T-M1-012) |
| TC-PR-04a | AC-PR-04 | A | No ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION or ACCESS_BACKGROUND_LOCATION in the merged manifests. | `check_android_gates.py` | Pass |
| TC-PR-04b | AC-PR-04 | A | No coordinate or location column in the store schema (column names only, so `home_lat` fails). | `RetentionTest.noContentOrLocationColumns` | Pass |
| TC-PR-04c | AC-PR-04 | I | The opaque columns (`feature_window.json`, `state_estimate.json`, `setting.value`) hold no coordinates. The city is stored as a name, and its fixed centre lives in code. | `check_android_gates.py` `sensing_failures` (T-M5-013): no feature-window key names a location, no location API in `:core:sensing`. Inspection (AG-14, 2026-12-09) of what the worker writes: `feature_window.json` holds the 7 numeric feature values; `state_estimate.json` holds CS-id → probability; `setting` holds the city as an enum name, the Asr method, quiet times, sensing cursor and heartbeat times, consent flags and `pkg_salt` (excluded from the export). No coordinates anywhere | Pass (gate + inspection) |
| TC-PR-05 | AC-PR-05 | I | Onboarding shows the prominent disclosure before the Usage Access request, with every element the Play policy requires (T-M2-002). | `check_android_gates.py` `sensing_failures` (T-M5-013): `usage_title` and `usage_body` are shown before `usageAccessSettingsIntent()`, which is opened only from that onboarding step. Policy element check: AG-09 + Project Lead with the Data safety form (T-M5-017) | Pass (automated disclosure order); Play-policy element check pending T-M5-017 (Project Lead) |
| TC-PR-06a | AC-PR-06 | A | Cut-offs are 30 days for raw data and 90 days for derived data. Labels, favourites and settings are kept. | `RetentionTest.cutoffs`, `statementsCoverRawAndDerivedButNotLabels` | Pass |
| TC-PR-06b | AC-PR-06 | A-dev | The daily job deletes old rows, and the store stays ≤ 50 MB. | `EncryptionTest.retentionDeletesOldRows` (age limits); 50 MB cap and the worker schedule on the device matrix | Pass (emulator, age limits); 50 MB cap and worker pending T-M5-014 |
| TC-PR-07 | AC-PR-07 | I | The model card and experiment registry list only D1–D3 consented data. The cold-start model is rules, with no training data. | Tech Lead, `docs/04-ai-ml/model-cards/MC-coldstart-0.1.md` | Pending T-M5-021 review (Tech Lead) |
| TC-SR-01a | AC-SR-01 | A | A release shows only helplines verified within 90 days. Unverified ones are never shown, and stale entries block a release. | `:core:safety` `HelplinesTest` | Pass |
| TC-SR-01b | AC-SR-01 | A-dev | One tap from every screen reaches the safety screen (SAF-01 v1.2 E2), help renders above "safe for now", the screen survives recreation, and the call buttons dial. | `:app` `SafetyUiTest` (one tap: `helpIsOneTapFromEveryScreen` and `helpIsOnOnboarding`; order, recreation, quiet check-in); dialing on the device matrix (AC-FR-24) | Pass (emulator, all but dialing); dialing and system process death pending T-M5-014 |
| TC-SR-01c | AC-SR-01 | A + A-dev | With an unreadable store, the app opens a Locked screen that shows the helplines and "start fresh" (T-M5-025). | `check_android_gates.py` (helplines on SafetyScreen and Locked); `:core:data` `corruptKeyIsUnavailableThenStartFreshWorks`; `:app` `SafetyUiTest.corruptKeyShowsLockedWithHelplines` | Pass (gate, emulator); real devices pending (T-M5-014) |
| TC-SR-02 | AC-SR-02 | A | Onboarding, the safety screen, About and the Locked screen each show `not_medical`. This is checked per screen, so commented-out code does not count. | `check_android_gates.py` | Pass |
| TC-SR-03a | AC-SR-03 | A | Inference outputs only passive states, so it never outputs a safety state. This alone does not prove the pathway is never triggered; TC-SR-03b covers that. | `:core:inference` `ColdStartRulesTest.outputsOnlyPassiveStatesSummingToOne` (1,000 random windows) | Pass |
| TC-SR-03b | AC-SR-03 | A | Every `Screen.Safety` reference in every app source file is either the one `when` dispatch or one of exactly two buttons labelled `need_help` and `state_not_safe`. No intent extra opens the safety pathway. | `check_android_gates.py` `source_failures` (all non-test source sets; also no direct `SafetyScreen(` call outside the dispatch) | Pass |
| TC-SR-04 | AC-SR-04 | A | The shipped en/ur safety strings equal the signed SAF-01 §4 table. Changing the table without re-signing fails. | `check_android_gates.py` | Pass |
| TC-SR-04b | AC-SR-04 | I | The flow (screen order, the actions after "safe for now", one tap from Home) matches SAF-01 §3. | Project Lead (safety reviewer, D-011), on a release build | Pending T-M5-014 build on a device |
| TC-SR-05 | AC-SR-05 | A + I | Every directory entry has a review date within 3 months (code). The quarterly review is recorded in SAF-02. | `HelplinesTest.currentDirectoryBlocksRelease`; Project Lead | Pass (code); review due per SAF-02 |
| TC-CR-01 | AC-CR-01 | A | Every item has a primary reference. Qur'an ranges are checked against the ayah table. Hadith has collection, number, numbering system, grading and grader. | `tests/test_validate_catalogue.py` | Pass |
| TC-CR-02 | AC-CR-02 | A | An approved item without a named-reviewer record fails CI. The bundle holds only approved items. | `test_validate_catalogue.py`, `test_build_catalogue_bundle.py`, `RecommenderTest.onlyApprovedMappedItemsAreReturned` | Pass |
| TC-CR-03 | AC-CR-03 | I | The Arabic text matches the recorded edition byte for byte. The licence is listed in RES-03. | AG-13 + scholar | Pending M4 (T-M4-002/004) |
| TC-CR-04 | AC-CR-04 | I | Each translation names a licensed, attributed source or an approved translator. | AG-13 + scholar | Pending M4 (T-M4-003) |
| TC-CR-05 | AC-CR-05 | I | The review record shows the scholar approved each state mapping. | scholar | Pending M4 (T-M4-005) |
| TC-CR-06 | AC-CR-06 | A + I | Da'if grading fails the schema (code). The scholar confirms the D-010 manhaj per item. | `test_validate_catalogue.test_daif_grading_fails_schema`; scholar | Pass (code); pending M4 (scholar) |
| TC-CR-07 | AC-CR-07 | A | About shows the Tanzil credit, its copyright notice, CC BY 3.0 and a tanzil.net link, and Home links to About. | `check_android_gates.py` | Pass. Re-check against the imported file header in T-M4-002 |

## Still open for T-M5-013
- **Device runs:** the androidTest cases run on every PR on the CI emulator, `android-instrumented` (T-M5-026). The device matrix (T-M5-014) repeats them on real OEM devices and adds dialing, battery and system process death.
- **Waiting on other tasks:** TC-PR-03b needs T-M5-012 (ethics), TC-PR-05's policy check needs T-M5-017, TC-PR-07 needs the T-M5-021 review. The sensing cases (TC-PR-01c/01d, TC-PR-04c, TC-PR-05 order) no longer wait on T-M5-003.
- **Waiting on the scholar:** the content inspections TC-CR-03 to TC-CR-06 need the M4 scholar review.

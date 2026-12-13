# Security review M5 — content loader and on-device store (part 1)

Task T-M5-019 · Reviewer: AG-09 (SK-09) · Gate: Tech Lead · Date: 2026-10-23 · **Status: part 1 of 3.**

- **Part 1 (this document):** the content loader and the on-device store, which exist now.
- **Part 2:** sensing — reviewed 2026-12-09, see "Part 2 — :core:sensing" below.
- **Part 3:** the research backend, after T-M5-012.

The task closes when all three parts are reviewed and every finding is fixed or accepted by the Tech Lead.

**Scope (main branch after PR #29):**
- `:core:content` `Catalogue.kt`
- `:core:data` `BcsrStore.kt` and `Retention.kt`
- `app` `BcsrApp.kt`, `CheckIns.kt`, and the Privacy Center export in `MainActivity.kt`

**Method.** I read the code against the threats in the threat model (`docs/03-architecture/threat-model.md`): TH-01, TH-02, TH-09, TH-10, TH-14 and TH-17. I also checked the gate checks from T-M5-013 (`docs/08-testing/cases/TC-PR-SR-CR.md`).

## Findings

**Severity:**
- **High:** breaks an acceptance criterion or exposes personal data.
- **Medium:** could lose or expose data under a plausible fault.
- **Low:** hardening, or a risk that has no path today.

| ID | Severity | Area | Finding | Resolution |
|---|---|---|---|---|
| S-01 | High | Store (AC-PR-06) | `BcsrStore.runRetention` was never called. Raw events past 30 days and derived data past 90 days would never be deleted, and the store would never be held to 50 MB. | **Fixed.** `CheckInWorker` runs it once a day, using `Retention.due`, which is unit-tested and handles the clock moving backwards. The last-run time is kept in `setting.retention_at`. If a delete-all closes the store mid-run, the worker retries. The worker path itself is not unit-tested; the device check is TC-PR-06b (T-M5-014). |
| S-02 | Medium | Store (TH-01, availability) | The wrapped database passphrase was written in place. A crash or power cut mid-write would leave a truncated key file, so the database could not be decrypted on any later start (see S-06). | **Fixed.** The key goes to a temporary file, which is synced to disk (`fd.sync()`) before the rename. This covers process crashes and power loss on journaling file systems. It is not unit-tested: it needs the Keystore, so a device. |
| S-03 | Medium | Export (TH-10) | The plaintext export in `cache/export/` stayed until delete-all. A copy of the user's whole history sat outside the encrypted store indefinitely, and a fixed file name meant a second export overwrote the first while it might still be read. | **Fixed.** Each export gets a timestamped name. Exports older than 1 hour are deleted at app start and on every worker run (about every 15 minutes), so a fresh share is never removed while the receiving app reads it. A plaintext copy lasts about an hour, longer if the system defers the worker (Doze, battery saver, standby). Files with a future modification time (the clock moved back) are purged too. Delete-all clears everything. `purgeExports` is unit-tested. |
| S-04 | Low | Export (integrity) | Export fields were not escaped. A comma or line break in a value would shift the columns, so the user's copy of their data would be misread. | **Fixed.** RFC 4180 quoting (`csv()`), unit-tested. Spreadsheet formula prefixes (`=`, `+`, `-`, `@`) are not neutralised; no free text is exported today. Revisit when free-text labels exist. |
| S-05 | Low | Store (injection) | `record()` checked the table against an allowlist but put the column names into SQL unchecked. All callers today pass constants. | **Fixed.** Column names must fully match `[a-z_]+`, and the column and value counts must agree. Rejection is not unit-tested (`BcsrStore` needs a device); add it to the `:core:data` androidTest with T-M5-014. |
| S-06 | **High** | Store (availability, AC-SR-01) | If the Keystore key is lost or invalidated (OEM bugs, restore to another device) or the key file is corrupt, `passphrase()` throws inside `Application.onCreate`. The app then crashes before any screen, **including the safety screen and helplines** (FR-24). | **Closed 2026-12-11 (T-M5-025, AG-16 close-out).** Fixed in code (PR #31): an unreadable store opens the Locked screen with the helplines instead of crashing, and start fresh is offered only when the data can never be read. The Locked screen is signed (HC-06, SAF-01 v1.1/v1.2). Emulator evidence: `SafetyUiTest.corruptKeyShowsLockedWithHelplines`, `EncryptionTest.corruptKeyIsUnavailableThenStartFreshWorks`, `RetentionTest.onlyKeyFailuresArePermanent`. Carried as named deferrals: real-device evidence (T-M5-014) and the Urdu native-speaker check (release checklist). |
  - **The key is gone or does not fit** (GCM tag failure, invalidated or unrecoverable key, short key file, "file is not a database"): Locked offers **Start fresh**, which runs delete-all and reopens.
  - **Anything else** (disk full, a locked database, a passing Keystore error): Locked offers only **Try again**, so readable data is never offered for deletion.

  Also fixed: stored feedback with an unknown value is skipped instead of crashing; Privacy-Center delete-all goes through the same guarded path; the worker skips work while locked.

  Tests: `onlyKeyFailuresArePermanent` (JVM), and the androidTest `corruptKeyIsUnavailableThenStartFreshWorks`, which runs with T-M5-014. |
| S-13 | Low | Delete-all (AC-FR-25) | `startFresh` swallows a delete-all failure, so the UI moves to onboarding even if some files remain. The cache is now cleared before the Keystore step, which can throw, and failures are logged to logcat only. | **Open: schedule with T-M5-020 (UX).** Check that the files are gone and tell the user if deletion was incomplete. On the Locked screen, offer start fresh with honest copy after repeated "Try again" failures. Pin the real SQLCipher error text with a T-M5-014 device case. |
| S-07 | Low | Content (TH-02) | Bundle rollback: `CatalogueRepository.offer` accepts any validly signed bundle, including an older one that still holds an item the scholar later withdrew. Today the only bundle is the one shipped in the APK, so there is no path. | **Open: accept for now.** Before any bundle can arrive other than in the APK, reject a version lower than the current one and store the highest version seen. This is recorded as a condition on that future task. |
| S-08 | Medium | Content (availability) | `load()` read the manifest and items with throwing accessors (`jsonPrimitive`, `jsonObject`), some before the signature check. A malformed bundle threw instead of being rejected, which crashed the app at start. A malformed `.pub` key asset did the same. | **Fixed.** `load()` is total: any exception becomes `Rejected("malformed bundle: …")`, unit-tested with four bad shapes. A key file that fails to parse is skipped, so bundles signed with it are rejected. |
| S-09 | Low | Store (TH-01) | The Keystore key does not set `setUnlockedDeviceRequired(true)`, so the store can be decrypted while the phone is locked. The 15-minute worker and future sensing need to write while the phone is locked. The device's file-based encryption still protects the data before first unlock. | **Open: accept.** This is a deliberate trade-off for background work. |
| S-10 | Low | Store | `AppSettings.sentOn/markSent` (per-day `sent_<date>` counters) are defined but never called. If wired up as they are, they would keep a notification history in `setting`, which retention never cleans. | **Closed (cleanup PR):** the unused `sentOn/markSent` were deleted, so no per-day counter exists. If a daily count is needed later (T-M5-008), keep only today's counter or add it to retention. |
| S-11 | Low | App (availability) | The Privacy Center counts rows and writes the export on the main thread, and the worker's VACUUM holds the single connection. With a large store, the UI can stall or show an ANR. | **Partly fixed (PR #33).** Moved off the main thread: the Privacy Center counts and export (with failures caught; a failed export shows a message) and the safety screen's open counter and 24 h quiet write, so the helplines never wait for a VACUUM. Still on the main thread, to move with T-M5-003 when real data volume arrives: the check-in label insert, the recommendation read and insert, feedback, favourites, the pause switch, and delete-all, which closes and reopens the store and replays recommendations. |
| S-12 | Low | Content / store (nits) | Duplicate item IDs inside a signed bundle are not rejected; the build script rejects them first. The SQLCipher passphrase `ByteArray` is not zeroed after the database opens. | **Open: accept**, and revisit with S-07. Also revisit then: `load()` catches `Exception`, not `StackOverflowError` from deeply nested JSON. |

## Checked and found sound
- **Signature verification:**
  - Ed25519 over the exact bytes, with the pinned key for the manifest's `key_id`.
  - Unknown keys, a bad signature, a count mismatch, a hash mismatch and (since S-08) a malformed shape are each rejected.
  - A rejected bundle never replaces the last good one, and non-approved items are filtered even inside a valid bundle.
  - Tested in `CatalogueTest`, plus the Python/Kotlin test vectors.
- **Key handling:**
  - The SQLCipher passphrase is 32 bytes from `SecureRandom`, wrapped with AES-256-GCM in the Android Keystore, with a fresh IV per wrap.
  - No key in code, prefs or Git. `allowBackup=false` and the extraction rules exclude every domain (TC-PR-02, gate checks).
- **Delete-all:**
  - Removes the database with its WAL, SHM and journal files, the wrapped key, the Keystore entry and the cache.
  - Resets the recommender.
- **Network:** no INTERNET permission in any merged manifest, so nothing leaves the device (gate check).
- **Export sharing:** the FileProvider is not exported, is limited to `cache/export/`, and grants read access to the chosen app only.

## Sign-off (part 1)
| Item | Decision | By | Date | Record |
|---|---|---|---|---|
| S-01 to S-05, S-08 | Fixed | AG-09 (fix), AG-16 (review) | 2026-10-23 | PR #30 |
| S-06 | Closed (PR #31; Locked screen signed in HC-06, SAF-01 v1.1/v1.2); real-device evidence carried to T-M5-014 | AG-11, AG-16; Muhammad Usman, Project Lead (D-011) | 2026-10-23 | PR #31, #32, #34 |
| S-07, S-09, S-12 | **Accepted** as recommended above, with S-07's condition (a rollback check before any bundle arrives other than in the APK) | Muhammad Usman, Tech Lead (D-009) | 2026-10-23 | In chat: "approve all as recommended; SAF-01 v1.1; accept CR-REQ-0004", replying to a table that recommended accepting S-07, S-09 and S-12 |
| S-10, S-11 (rest), S-13 | Scheduled with T-M5-003 / T-M5-008 / T-M5-020 | AG-09 | 2026-10-23 | this document |

T-M5-019 stays In Progress until parts 2 (sensing, T-M5-003) and 3 (backend, T-M5-012) are reviewed.

## Part 2 — :core:sensing (T-M5-019, 2026-12-09)

**Scope.** This part covers the sensing code: `app/android/core/sensing/**` (`SensingCollector`, `PackageHash`, `Categories`, `UsageAccess`, `G2Signals`), its call from `CheckInWorker`, the Usage Access onboarding step, and the merged manifests.

**Threats checked.** TH-01, TH-03, TH-09, TH-16 and TH-11 (flows F1–F3), plus PR-01 and PR-04 under the G2 Conditional go (D-016).

The backend (part 3) is still pending T-M5-012. This part makes no backend findings.

| ID | Severity | Area | Finding | Resolution |
|---|---|---|---|---|
| SN-01 | Medium | Export (TH-09) | The data export wrote the `pkg_salt` setting next to every `usage_event.package_hash`. Package names form a small, public set, so anyone holding a shared export could hash candidate names with the salt and learn which apps the user ran. That undoes the TH-09 mitigation. | **Fixed (T-M5-013 branch).** `pkg_salt` is added to `EXPORT_EXCLUDED_SETTINGS`, with a unit test in `RetentionTest.exportLeavesOutSafetyUse`. The hashes alone cannot be reversed without the salt, which stays only in the encrypted store and goes at delete-all. |
| SN-02 | Low | Gate coverage (PR-01, PR-04) | Nothing stopped a later change from storing a raw package name, adding a column to `usage_event`, turning FR-05 on, or adding a location API to sensing. | **Fixed.** `check_android_gates.py` `sensing_failures` (TC-PR-01d, TC-PR-04c) has a negative test for each case. |
| SN-03 | Low | Data quality (FR-07) | `appCategory()` calls `getApplicationInfo` for other apps. On Android 11+, package visibility hides most apps unless they are declared in `<queries>`, so most rows will read `unknown`. This is a quality issue, not a leak. | **Open: AG-11, with T-M5-014.** Measure the share of `unknown` on real devices. If it is high, add a narrow `<queries>` (launcher intent). **Never `QUERY_ALL_PACKAGES`**, which the gate forbids. |
| SN-04 | Low | Data format (FR-25) | `feature_window.json` and `state_estimate.json` hold Kotlin `Map.toString()` text (`{k=v}`), not JSON as ARC-04 names them. The export stays readable, but a parser would fail. | **Fixed (T-M5-019, branch T-M5-019-sn04-json).** `CheckInWorker` writes both columns with `jsonOf()` (kotlinx-serialization, already in `:app`). `StoredJsonTest` parses them back; non-finite values become null. Applies to new rows: older rows keep the old format until retention removes them (≤ 90 days; sensing is not on user devices yet). Content is unchanged (numeric feature values; CS-id → probability), so TC-PR-04c still holds. |

**Checked and found sound.**
- The salt is 16 `SecureRandom` bytes per install, kept only in the encrypted store, and removed with delete-all.
- `usage_event` stores `ts`, `ts_end`, `package_hash` and `category` only.
- `device_event` stores only `SCREEN_ON`, `SCREEN_OFF` and `UNLOCK` with a time.
- No network access: no INTERNET permission in any merged manifest.
- Collection runs only when the user accepted the disclosure (`sensing_consent`), Usage Access is granted, and `G2Signals.USAGE_AND_SCREEN` is true.
- FR-05 is off: `NOTIFICATION_COUNTS = false` and no `NotificationListenerService`, both gate-checked.
- No location permission or API.
- The heartbeat list is capped at 96 entries.
- Raw and derived rows follow the 30/90-day retention (TC-PR-06).

**Sign-off (part 2).** SN-01 and SN-02 are fixed in the T-M5-013 PR, pending AG-16 review. SN-04 is fixed. SN-03 is scheduled with AG-11 and T-M5-014. Tech Lead acceptance of SN-03 is still open. T-M5-019 stays In Progress until part 3 (backend, T-M5-012).


## Part 2b — changes since part 2 (T-M5-019, 2026-12-13)

**Scope.** Code merged after part 2 (2026-12-09): the Usage Access disclosure and pause (T-M5-009), the check-in, minimum gap, notification intent, favourites and library browse (T-M5-010), the one posting function (T-M5-008), and the Urdu strings (T-M5-020). Files: `CheckIns.kt`, `BcsrApp.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `BcsrStore.kt` (`favourites`, `deleteEverything`), `Catalogue.kt` (`browse`). Written by AG-11; this part is the review of that code, by reading it. The author does not sign it off (AG-16 reviews).

**Threats checked.** TH-01, TH-06, TH-09, TH-10, TH-17, and AC-SR-03 (help one tap away).

| ID | Severity | Area | Finding | Resolution |
|---|---|---|---|---|
| D-01 | Low | App (spoofing, AC-SR-03) | `MainActivity` is exported (it is the launcher), so any app can start it with `open_check_in = true` and move the user from any screen, including the safety screen, to the check-in. It reads one boolean and nothing else; no data is read or written by the intent, and the help button stays one tap away on every screen. | **Open: accept** (Tech Lead). A non-exported trampoline would remove it but adds a component for no data risk. Revisit if the intent ever carries data. |
| D-02 | Low | Notification (TH-06) | Checked, no change needed: the check-in is `VISIBILITY_PRIVATE` with a neutral text, the `PendingIntent` is explicit and `FLAG_IMMUTABLE`, and a notification is counted only if shown. Gate-checked (TC-PR-04 / TH-06). | **Sound.** |
| D-03 | Info | Export (TH-09, FR-25) | The new settings `checkin_last`, `checkin_day`, `checkin_sent` are included in the export. They hold only the user's own notification times and counts, and no key or salt. `safety_count`, `safety_until` and `pkg_salt` stay excluded. | **Sound.** |
| D-04 | Info | Store (injection) | `favourites()` and `setFavourite` use constant SQL and bound parameters; `browse` filters in memory. Nothing from the intent or the search box reaches SQL. | **Sound.** |
| S-13 | Low | Delete-all (AC-FR-25) | `startFresh` swallowed a delete-all failure. If a database or key file would not delete, the UI still went to a fresh state and the user believed everything was gone. | **Fixed (this PR).** `deleteEverything` now removes the Keystore key even if a file stays (the data is then unreadable), then throws if any database, key or export file remains. `startFresh` records it in `BcsrApp.deleteIncomplete`, logs it, and the UI shows "Some data may not have been deleted. Please try again." (new `delete_incomplete`, en and a draft ur). Not unit-tested: forcing a file delete to fail needs a device; the happy path is `EncryptionTest.deleteEverythingEmptiesTheStore`. The copy is new user-facing text: AG-12 should check it with T-M5-020. |
| S-11 (rest) | Low | App (availability) | Still open: the check-in label insert, the recommendation read and insert, feedback, favourites, the pause switch and delete-all still run on the main thread. T-M5-003 closed without moving them. | **Open: Tech Lead to accept or schedule.** Recommend accepting until T-M5-014 measures real stalls. |

**Checked and found sound.** No new permission and no INTERNET permission in any merged manifest (gate check passes). The worker still collects only with consent, Usage Access and not paused. No Qur'an or Hadith text appears in the new strings. Urdu copy has no feeling words in `notif_text` (TH-06 gate).

**Sign-off (part 2b).** D-01 and S-11 (rest) wait for the Tech Lead. S-13 is fixed. AG-16 round 1: CHANGES REQUESTED for one slip in the fix (`lockedPermanently` lost its `private set`), corrected in the same PR; AG-16 re-check pending. T-M5-019 stays In Progress until part 3 (backend, T-M5-012).

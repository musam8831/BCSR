# CR-REQ-0005 — AC-FR-02: "no sensing service is scheduled"

| Field | Value |
|---|---|
| raised_by | AG-12 (review of T-M5-009, PR #43) |
| task_id | T-M5-009 |
| routed | AG-00 → AG-02 → Project Lead |
| status | Accepted 2026-12-12 by the Project Lead, proposed text, in chat: "accept CR-REQ-0005 and the carries; merge 43". AC-FR-02 amended in the same PR |

**Gap.** AC-FR-02 says that when the user declines Usage Access and activity permissions, "no sensing service is scheduled". In the app, one worker (`CheckInWorker`) does three jobs: the daily retention, the purge of old exports, and sensing. It is scheduled at the end of onboarding whatever the user chose.

With consent declined, it collects nothing. `shouldCollect()` returns false, and `PrivacyUiTest.workerWithoutConsentStoresNoSensing` checks that no usage, device, feature or estimate rows are stored. Read literally, though, a service is still scheduled.

**Impact.**
- Privacy: none. No sensing data is collected.
- Scope: wording only.
- Risk: low.

**Proposed AC text.** "…then the home screen and check-ins work, recommendations are based on the check-in and time of day only, and no sensing data is collected. A maintenance job (retention, export clean-up) may still run."

**Alternatives.**
- (a) Split the worker, scheduling sensing only after consent. This needs more code and a second schedule.
- (b) Keep the text as it is and accept a literal mismatch.

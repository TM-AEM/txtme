# txtme — Release Preparation (TXTME-PHASE-09)

> **Status: NOT READY FOR GOOGLE PLAY SUBMISSION.**
>
> **Phase 10 verdict: PARTIAL — release remains blocked by unsigned artifacts and
> unavailable device verification.**
>
> **Phase 11 verdict: PARTIAL — documentation/process gaps resolved; device and
> signing blockers remain.**
>
> The Release APK and AAB are **unsigned**. Device verification is **UNVERIFIED**.
> Store assets, privacy-policy publication, and Play declarations require owner action.
> This document is a preparation record, not a submission approval.

## 1. Verified project facts

| Item | Value |
| --- | --- |
| Application ID | `com.txtme.app` |
| Namespace | `com.txtme.app` |
| Version code | `1` |
| Version name | `1.0.0` |
| Minimum SDK | `21` |
| Target SDK | `36` |
| Compile SDK | `36` |
| Language | Java, source/target compatibility 17 |
| Android Gradle Plugin | `8.13.2` |
| Gradle | `8.14.3` |
| Locales | English (default) and Arabic |
| Permissions | **None** |
| `android:allowBackup` | `false` |
| `android:supportsRtl` | `true` |
| Exported components | `MainActivity` only; `EditorActivity` is not exported |
| Runtime dependencies | None |
| Test-only dependency | `junit:junit:4.13.2` |

Release build configuration:

- `minifyEnabled true`
- `shrinkResources true`
- `proguard-android-optimize.txt` plus `app/proguard-rules.pro`
- No custom keep rules; no reflection was found
- R8 full mode is the AGP 8.x default
- Debug variant uses application ID suffix `.debug` and version-name suffix `-debug`

Manifest intent filters:

- `ACTION_VIEW` for `content`/`file` URIs with `text/*`
- `ACTION_EDIT` for `text/plain`
- `ACTION_SEND` for `text/plain`

## 2. Artifacts verified on 2026-12-09

| Artifact | Path | Bytes | Signing |
| --- | --- | ---: | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | 61,397 | Android Debug certificate |
| Release APK | `app/build/outputs/apk/release/app-release-unsigned.apk` | 37,008 | **Unsigned** |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | 53,044 | **Unsigned** |

SHA-256:

```text
941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24  app-debug.apk
1648474cef6fef1c450aae64756b5f5b734cc670c3a1c45b5aad729c62ad4f5d  app-release-unsigned.apk
d323f74a4143c2bf4637d576a5bdece2f614867ebe33308f2a554d75a138ed69  app-release.aab
```

Artifact states:

| State | Artifact | Signing | Intended use |
| --- | --- | --- | --- |
| Debug | `app-debug.apk` | Android Debug certificate | Local development/testing only |
| Unsigned Release | `app-release-unsigned.apk` / `app-release.aab` | None | Audit and build validation only; not distributable |
| Signed Release | Must be produced by the owner after signing setup | Owner-controlled upload key / Play App Signing | Play submission only after device verification and owner approval |

Verification commands (run from the repository root; `ANDROID_HOME` must point at the SDK):

```bash
# Release APK: expected to fail while unsigned.
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs \
  app/build/outputs/apk/release/app-release-unsigned.apk

# AAB: expected to report "jar is unsigned" while unsigned.
jarsigner -verify app/build/outputs/bundle/release/app-release.aab

# Hashes.
sha256sum \
  app/build/outputs/apk/debug/app-debug.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk \
  app/build/outputs/bundle/release/app-release.aab
```

Signing verification:

- `apksigner verify` on the Release APK: `DOES NOT VERIFY` / missing `META-INF/MANIFEST.MF`.
- `jarsigner -verify` on the AAB: `jar is unsigned`.
- Debug APK is signed with `CN=Android Debug`.

Reproducibility:

- The Release APK and AAB were rebuilt with `--rerun-tasks`.
- Both SHA-256 values were unchanged across the two builds.
- **Release APK and AAB are reproducible with the current toolchain and source state.**

## 3. Signing requirements — owner-controlled

No signing configuration, keystore, `storeFile`, `keyAlias`, or password is present in the repository.

Two owner-controlled signing models are supported conceptually:

- **Play App Signing (recommended for a new Play app):** the owner keeps an
  **upload key** outside the repository; Google holds the app-signing key. The
  upload certificate can be reset through Play Console if the upload key is lost.
- **Self-managed signing:** the owner holds the app-signing key and must back it
  up securely. Losing it can prevent updates to an existing Play listing.

The owner must, outside this task:

1. Create or designate an **upload keystore** in a secure location outside the repository, or enroll in Play App Signing as appropriate.
2. Store the keystore and passwords in an owner-controlled secret manager/CI secret store. Do not commit them and do not add placeholder secrets to the repository.
3. Add a Release `signingConfig` that reads credentials from owner-controlled environment variables or an untracked local properties file. Do not put credentials in `build.gradle`.
4. Assign that signing configuration to the Release build only.
5. Build a signed Release APK/AAB.
6. Verify the signature with `apksigner verify` (APK) and `jarsigner -verify` (AAB).
7. Upload the signed AAB to Play Console after device verification and store-document review.

Expected owner build/verification commands after signing is configured:

```bash
./gradlew :app:assembleRelease :app:bundleRelease
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs \
  app/build/outputs/apk/release/app-release*.apk
jarsigner -verify app/build/outputs/bundle/release/app-release.aab
```

The exact signed APK filename depends on the owner's Gradle signing configuration;
verify the generated file in `app/build/outputs/apk/release/`.

No keystore was generated, requested, stored, or exposed during this phase.

**Phase 10 signing audit (2026-12-09):**

- No `signingConfig`, keystore, `storeFile`, `keyAlias`, or password is configured.
- Signing-related environment variables were checked for presence only and are all unset.
- A secret-pattern scan of repository text files found **no matches**.
- `.gitignore` now excludes `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pepk`,
  `keystore.properties`, and `signing.properties` to reduce accidental commits.
- Release APK and AAB remain **unsigned**; no signing was performed.

## 4. Privacy and data-handling audit — DRAFT, OWNER REVIEW REQUIRED

This draft is based on source inspection, the manifest, and declared dependencies. It is not legal advice and must be reviewed by the owner before publication.

### Verified by source inspection

- The manifest declares **no permissions**, including no `INTERNET` permission.
- No network APIs (`HttpURLConnection`, sockets, `java.net` usage, WebView) were found in `app/src/main`.
- No analytics, crash-reporting, advertising, account, authentication, or billing SDKs are declared.
- The only declared dependency is JUnit, scoped to `testImplementation`; it is not packaged in the app.
- Settings are stored locally with `SharedPreferences`: theme, font size, monospace preference, and the selected SAF tree URI.
- `android:allowBackup="false"` is set.
- File contents are read from and written to user-selected SAF locations/URIs through `ContentResolver`/`DocumentsContract`.
- No app-created cache or temporary files were found (`getCacheDir`, `createTempFile`, `openFileOutput`, etc.); the app operates on user-selected SAF documents and local preferences.
- On save failure, the editor shows an error status/toast and keeps unsaved text in memory; it does not upload data or create a fallback copy. Process termination before autosave may lose unsaved edits.
- Sharing is user-initiated through the Android chooser (`ACTION_SEND`); the app adds a read grant when sharing a file URI.
- `MainActivity` is exported to receive text-view/edit/share intents; `EditorActivity` is not exported.

### Draft disclosure wording

> txtme does not request Internet or storage permissions. It edits `.txt` files in folders you choose through Android's system file picker. App settings are stored locally on your device. The app does not include advertising, analytics, account, or tracking SDKs, and it does not transmit file contents to a server. Sharing occurs only when you choose Share and select a destination app.

**Owner action required:** review this wording, publish a privacy-policy URL if required, and complete the Google Play Data Safety declaration. Android, Google Play, and the device platform may process data independently of the app; the owner must account for that in the published policy.

## 5. Store listing checklist — owner-provided

Do not fabricate any of the following. Current values are verified project facts or explicit placeholders.

| Item | Status |
| --- | --- |
| Final app name | Current: `txtme`; owner confirmation required |
| Package | `com.txtme.app` (verified) |
| Version | `1.0.0` (`versionCode 1`); owner decision before upload |
| Short description | Draft below; owner approval required |
| Full description | Draft below; owner approval required |
| App icon | Existing adaptive/vector icon in the project; owner should review final rendering |
| Screenshots | **Not provided**; owner must capture on a verified device/emulator |
| Feature graphic | **Not provided**; owner must provide |
| Privacy policy URL | **Owner-provided**; not fabricated |
| Support contact | **Owner-provided**; not fabricated |
| Content rating | Owner must complete Play Console questionnaire |
| Data Safety form | Owner must complete based on the privacy audit |
| Target API declaration | `targetSdk 36`; meets the current Play requirement described below |
| Signed AAB | **Not available**; signing is owner-controlled |

### Short description draft (owner review)

> A tiny, permission-free .txt editor. No ads, no network, no accounts.

### Full description draft (owner review)

> txtme is a small, focused text editor for `.txt` files. It uses Android's system folder picker, so you choose where your notes live; the app requests no storage or Internet permission.
>
> Features:
> - Create, open, edit, rename, and delete `.txt` files.
> - Automatic saving with a short debounce and a save status indicator.
> - UTF-8 text, including Arabic, English, emoji, and multiline content.
> - Optional monospace font and adjustable font size.
> - System, light, and dark themes.
> - Search file names and contents.
> - Share text or the file through Android's share sheet.
> - Open text files shared from other apps.
> - English and Arabic interface with RTL support.

Store descriptions must not claim device-verified behavior until the manual verification checklist is completed.

## 6. Device verification status

**UNVERIFIED.** The environment has:

- No connected ADB device (`adb devices` returned an empty list).
- No `emulator` executable.
- No AVD.
- No `/dev/kvm`.
- No `androidTest` source set.

Phase 06 remains **UNVERIFIED**. JVM tests and code inspection are not substitutes for device testing.

### Grouped manual verification procedure

All 41 checks below are **UNVERIFIED** until executed on an authorized
device/emulator. Common evidence for every row: device model, Android version/API
level, app version, timestamp, screenshot/screen recording, and relevant logcat.
No row is PASS based on source inspection or JVM tests.

#### A. Installation and startup

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Fresh installation | Debug APK available; remove any prior install | `adb uninstall com.txtme.app.debug` (if present), then `adb install -r app-debug.apk` | Install succeeds; launcher entry appears | adb output, launcher screenshot | UNVERIFIED |
| Launch and startup stability | Debug app installed | Launch from launcher; wait 5 seconds | Main screen appears; no crash/ANR | Screen recording, logcat | UNVERIFIED |
| No unexpected crash on launch | Debug app installed | Launch, rotate once, return to app | No crash/ANR | logcat | UNVERIFIED |

#### B. SAF and file operations

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Select a SAF folder | Fresh install | Tap the folder picker; choose a disposable test folder | Folder is selected and its `.txt` files are listed | Screenshot, logcat | UNVERIFIED |
| Persisted folder permission after close/reopen | Folder already selected | Force-stop and relaunch the app | Folder remains accessible without re-picking | Screenshot, logcat | UNVERIFIED |
| Create a `.txt` file | Folder selected | Tap `+`, enter a name, confirm | File is created and opened in the editor | File listing screenshot | UNVERIFIED |
| Open, edit, save, and reopen a file | Disposable `.txt` file exists | Open it, type text, wait for autosave, go back, reopen | Text is present after reopen | Before/after screenshots, logcat | UNVERIFIED |
| UTF-8 Arabic, English, emoji, and mixed text | Editable file | Enter Arabic, English, emoji, and mixed multiline text; save/reopen | Exact text is preserved | Screenshot, file hash/content export | UNVERIFIED |
| Filename display | Folder contains short and long names | View the file list | Names display correctly with sensible ellipsis | Screenshot | UNVERIFIED |
| Duplicate-name handling | `name.txt` exists | Create a new file named `name.txt` | Unique name is chosen or provider behavior is clearly surfaced; no silent overwrite | File listing screenshot | UNVERIFIED |
| Rename a file | Disposable file exists | Long-press, choose Rename, enter a new name | New name appears; contents remain intact | Screenshot, reopen file | UNVERIFIED |
| Delete a file | Disposable file exists | Long-press, choose Delete, confirm | File is removed; no crash | Screenshot, file listing | UNVERIFIED |

#### C. Editing, autosave, and recovery

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Autosave after debounce | Editable file open | Type text; wait more than 2 seconds without touching the screen | Status shows Saving then Saved; file content updates | Screen recording, logcat | UNVERIFIED |
| Save while navigating away | Editable file open with unsaved text | Press Back immediately | Text is saved before leaving; reopen confirms it | Reopen screenshot, logcat | UNVERIFIED |
| Read-only behavior for oversized files | A file larger than 5 MB | Open the file | Editor is read-only; preview/limit message is shown | Screenshot, logcat | UNVERIFIED |
| 5 MB editing limit | Files exactly 5 MB and 5 MB + 1 byte | Open both files | 5 MB is editable; larger file is read-only | Screenshot, logcat | UNVERIFIED |
| UI responsiveness during save-on-pause | 5 MB file edited | Press Back; observe UI and record timing | No ANR or excessive jank; save outcome is clear | Screen recording, logcat, timing note | UNVERIFIED |

#### D. Search

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Filename search | Folder contains known names | Search for a filename fragment | Matching files appear; non-matches do not | Screenshot | UNVERIFIED |
| Content search | Folder contains known content | Search for unique content text | Matching files appear with content snippet | Screenshot | UNVERIFIED |
| Arabic and mixed-language search | Files contain Arabic and mixed text | Search Arabic, English, and mixed terms | Correct matches appear | Screenshot | UNVERIFIED |
| Empty-query behavior | Search screen open | Clear the query entirely | Normal file list returns; no stale results | Screenshot | UNVERIFIED |
| Search cancellation and responsiveness | Folder with many files | Type quickly; change query while search is running | UI stays responsive; old results do not replace newer results | Screen recording, logcat | UNVERIFIED |

#### E. External intents and sharing

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| `ACTION_VIEW` with valid text URI | Text provider/file manager available | Open a `.txt` file through `ACTION_VIEW` | File opens correctly in the editor/viewer | Screenshot, logcat | UNVERIFIED |
| `ACTION_EDIT` with valid write permission | Writable text URI available | Invoke `ACTION_EDIT` | File opens editable; save works | Screenshot, logcat | UNVERIFIED |
| `ACTION_SEND` using `EXTRA_TEXT` | A sending app/test harness | Send text with `EXTRA_TEXT` | txtme receives the text and offers save | Screenshot, logcat | UNVERIFIED |
| `ACTION_SEND` using `ClipData` text | A sending app/test harness | Send text through `ClipData` | Text is received correctly | Screenshot, logcat | UNVERIFIED |
| `ACTION_SEND` using URI fallback | A sending app/test harness | Send a text URI as fallback | File opens read-only or editable according to grant | Screenshot, logcat | UNVERIFIED |
| Unsupported MIME behavior | A non-text MIME intent | Send/open a non-text MIME | App rejects it without crashing | logcat, screenshot | UNVERIFIED |
| Empty-content behavior | Sending app/test harness | Send empty text/clip | App reports nothing to save; no empty file | Screenshot, logcat | UNVERIFIED |
| Sharing through Android chooser | Editable file open | Tap Share; choose a target app | Text/file is offered; receiving app can read it | Screen recording, receiving-app screenshot | UNVERIFIED |

#### F. Arabic RTL and English UI

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Arabic RTL layout | Device language Arabic | Open main list and editor | Text and controls flow RTL; back icon points correctly; no clipping | Screenshots | UNVERIFIED |
| English layout | Device language English | Open main list and editor | Text and controls flow LTR; no clipping | Screenshots | UNVERIFIED |

#### G. Themes, fonts, navigation, and accessibility

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Back navigation | Editor or search open | Press system Back and toolbar Back | Returns to expected screen; no data loss | Screen recording | UNVERIFIED |
| Font-size controls | Editor open | Tap A− and A+ repeatedly | Font changes within 10–32 sp and persists | Screenshots, reopen check | UNVERIFIED |
| Monospace control | Editor open | Toggle monospace | Typeface changes and persists | Screenshot, reopen check | UNVERIFIED |
| Light theme | Settings | Select Light theme | Light colors and readable contrast | Screenshot | UNVERIFIED |
| Dark theme | Settings | Select Dark theme | Dark colors and readable contrast | Screenshot | UNVERIFIED |
| Basic accessibility and touch targets | TalkBack/accessibility scanner available | Navigate controls; check labels and target sizes | Controls have meaningful labels and usable touch targets | Accessibility scan, screenshots | UNVERIFIED |

#### H. Error handling and permissions

| Check | Preconditions | Exact action | Expected result | Evidence | Status |
| --- | --- | --- | --- | --- | --- |
| Save-failure behavior | Editable file; ability to revoke write access or use a failing provider | Edit text, wait/exit, then force save failure | Error status/toast appears; no crash; unsaved text remains visible | logcat, screenshot | UNVERIFIED |
| Permission-loss behavior | Folder access can be revoked | Revoke folder access, then reopen/refresh | Graceful error or folder-unavailable state; no crash | logcat, screenshot | UNVERIFIED |
| Read-only behavior for inaccessible files | URI without write grant | Open the file | Editor is read-only; save is not offered | Screenshot, logcat | UNVERIFIED |

## 7. Known technical limitations and release impact

| Limitation | Still present? | Release impact | Recommendation |
| --- | --- | --- | --- |
| `EditorActivity.saveSyncOnPause()` performs synchronous UI-thread writes | Yes, code-inspected | Potential jank/ANR on large (up to 5 MB) files during pause/destroy | Benchmark on device; remediate only if reproduced. Do not refactor blindly. |
| Process death before autosave may lose unsaved text | Yes; no editor draft persistence found | Last edits (up to the debounce/lifecycle window) may be lost | Owner decision: document the behavior or add draft persistence in a future scoped task. |
| SAF and external Intent behavior runtime-unverified | Yes | Release blocker until tested | Execute the manual checklist. |
| RTL visual rendering runtime-unverified | Yes; `ic_back` is now auto-mirrored | Release blocker until tested | Verify on an Arabic/RTL device. |
| Release APK/AAB unsigned | Yes | Cannot submit to Play as-is | Owner-controlled signing/Play App Signing. |
| 15 lint warnings | Yes; 0 errors | Non-blocking quality debt | Address selectively in future work; do not suppress. |
| No instrumentation tests | Yes | Runtime regressions are not automated | Add instrumentation tests when a device/emulator is available. |

**Phase 10 reassessment:** All five runtime risks above still apply. No new
demonstrated defect was found, and no application behavior was changed. The
synchronous save-on-pause and process-death draft-loss risks require device
measurement or an owner-approved scoped change before remediation.

### 7.1 Synchronous save-on-pause

**Implementation inspected:** `EditorActivity.saveSyncOnPause()` is called from
`onPause()` and again from `onDestroy()`. It cancels the pending debounce, and if
the editor is dirty it calls `FileStore.write(uri, text)` while holding
`writeLock` on the calling thread — the main thread for lifecycle callbacks.
`FileStore.write()` encodes the entire text as UTF-8 and writes/flushes a
`ContentResolver` output stream. The editable limit is 5 MB.

**Failure scenario:** a slow SAF/provider write of a large file can block the
main thread during pause/destroy, causing visible jank or an ANR. A write
failure shows `save_failed`; a partial provider write may leave an incomplete
file. This is **code-inspected**, not reproduced on a device.

**Severity:** medium. It can affect responsiveness or save reliability for large
files, but no runtime reproduction exists yet.

**Options and trade-offs:**

1. **Keep current behavior and measure** on a device with a 5 MB file. No
   behavior change; accepts a possible slow pause if under the ANR threshold.
2. **Move pause-save to a background executor** without waiting. Improves UI
   responsiveness, but the process may die before completion and lose the save;
   needs a durable draft or lifecycle mechanism.
3. **Use size-dependent behavior** (sync for small files, background for large).
   More complexity and still has process-death risk.
4. **Add durable draft persistence** (cache/preferences/temp file). Improves
   recovery but stores user content locally in a new place and changes the
   privacy/storage model; requires owner approval.

**Decision:** do not change behavior in this task. Request device measurement
before/after the 5 MB scenario; if an ANR/jank is reproduced, implement a
separately scoped owner-approved fix. No focused JVM test can reliably validate
the main-thread/provider timing without an Android test harness.

### 7.2 Process death before autosave

**Implementation inspected:** autosave is scheduled 2 seconds after the last
text change (`AUTOSAVE_DELAY_MS = 2000`). `onPause()`/`onDestroy()` perform a
synchronous save when dirty. `EditorActivity` has no `onSaveInstanceState()`
draft and no draft file. Continuous typing resets the debounce, so process death
before pause/autosave can lose the entire unsaved editing session.

**Failure scenario:** Android kills the process while the editor is foreground
or backgrounded before a save completes; unsaved edits are lost.

**Severity:** medium (potential user-data loss). It is not a security issue, but
it is a release-quality risk.

**Options and trade-offs:**

1. **Document and accept** the behavior; minimal risk, no new storage.
2. **Save on every text change** — worse I/O and battery, still not atomic.
3. **Persist a draft** in app-local storage or SAF; improves recovery but changes
   storage/privacy behavior and needs cleanup/versioning.
4. **Use `onSaveInstanceState`** for small drafts; Android `Bundle`/Binder size
   limits make it unsuitable for a 5 MB editor and still may not survive all
   process deaths.

**Decision:** defer. This requires an owner decision because it changes local
data handling. No existing JVM test covers process death; adding one would
require an Android/instrumentation harness. Existing `DebouncerTest` covers only
scheduling, and `EditorActivityTest` covers only the 5 MB limit.

## 8. Build and validation evidence

Command:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint
```

- Exit code: `0`
- Build: `BUILD SUCCESSFUL`
- JVM tests: **69 passed, 0 failures, 0 errors**
- Debug APK: **61,397 bytes**
- Release APK: **37,008 bytes**, unsigned
- Release AAB: **53,044 bytes**, unsigned
- Lint: **0 errors, 15 warnings**
- Permissions: **0**
- Release APK/AAB reproducibility: verified by matching SHA-256 across two builds

**Phase 10 revalidation:** The same command was rerun after documentation changes;
it exited `0` with the same 69/69 tests, artifact sizes, hashes, and lint results.
No application code or configuration affecting behavior was changed.

### Lint warning classification (15 warnings, 0 errors)

| Warning | Count | Classification | Action |
| --- | ---: | --- | --- |
| Newer Gradle available (`AndroidGradlePluginVersion`) | 1 | Tooling update | Deferred; do not change the build toolchain during release preparation |
| `allowBackup` deprecated / `dataExtractionRules` | 1 | Platform configuration | Deferred; changing backup behavior needs owner/platform decision |
| `OutputStream` should be closed (`Recycle`) | 2 | False positive | Stream is closed by try-with-resources; no change |
| Possible overdraw | 3 | Visual/performance | Deferred; changing backgrounds may alter UI behavior |
| Adaptive icon missing monochrome | 1 | Themed-icon design | Owner/design decision; not a release blocker |
| Missing `autofillHints` | 2 | Input behavior/accessibility | Deferred; adding hints changes autofill behavior |
| Missing accessibility `labelFor`/hint | 1 | Accessibility | Owner/device accessibility review; not suppressed |
| `setText` concatenation (`SetTextI18n`) | 2 | Localization quality | Deferred; resource refactor is broader than this release audit |
| Hardcoded font-control symbols | 2 | Localization quality | Deferred; symbols/UI text; not a release blocker |

No warnings were suppressed. No safe, behavior-preserving lint fix was required
to resolve a release blocker.

## 9. Remaining blockers and owner decisions

| Blocker | Prerequisite | Expected evidence | Status |
| --- | --- | --- | --- |
| Signed Release APK/AAB | Owner-controlled upload keystore or Play App Signing; signing config kept outside repository | `apksigner verify` and `jarsigner -verify` succeed on signed artifacts; signed AAB exists | **BLOCKED** — no credentials/configuration |
| Device verification | Authorized device or emulator with install/test permission | Completed 41-check procedure in Section 6 with device details and evidence | **BLOCKED/UNVERIFIED** — no device/emulator |
| Privacy policy + Play Data Safety | Owner legal review; owner-provided policy URL | Published policy URL; completed Data Safety declaration | **OWNER ACTION** |
| Store listing/assets | Owner-provided short/full description, icon, screenshots, feature graphic, support contact, content rating | Play Console listing ready for review | **OWNER ACTION** |
| Final version decision | Owner approval of `versionCode`/`versionName` | Final values recorded and built | **OPEN** — currently `1` / `1.0.0` |
| Save-reliability decision | Device measurement and/or owner approval for a scoped change | Documented accept-or-fix decision; evidence for any change | **OPEN** — see Section 7.1/7.2 |

**Non-blocking:**

- 15 lint warnings; 0 errors.
- No instrumentation tests.
- Sync-save performance risk pending device measurement.
- Process-death draft-loss risk pending owner decision.

## 10. Google Play target API requirement

Official source: <https://developer.android.com/google/play/requirements/target-sdk>

> “Starting August 31 2026: New apps and app updates must target Android 16 (API level 36) or higher to be submitted to Google Play … Existing apps must target Android 15 (API level 35) or higher to remain available to new users on devices running Android OS higher than your app's target API level.”

`targetSdk 36` meets this requirement. This does not remove the signing, device-verification, or store-documentation blockers above.

## 11. Phase 11 release-blocker audit (2026-12-09)

- Repository re-audited: still unborn, 0 commits, no upstream, all files untracked.
- Documentation gaps resolved in this file: artifact-state distinction, verification
  commands, Play App Signing vs self-managed signing, grouped 41-check manual
  procedure, blocker prerequisite/evidence matrix, and detailed save-risk analysis.
- Save-reliability risks re-assessed: synchronous save-on-pause and process-death
  draft loss remain; no application behavior was changed; no reliable JVM harness
  exists for lifecycle/provider timing.
- Fresh validation: Gradle command exited `0`; 69/69 tests; lint 0 errors/15 warnings;
  0 permissions; no INTERNET permission, analytics, ads, accounts, or runtime
  third-party dependencies; SAF and external Intent filters intact.
- Artifacts remain unchanged: Debug 61,397 bytes; Release APK 37,008 bytes; AAB
  53,044 bytes; SHA-256 values match the Phase 10 record; APK/AAB reproducible.
- Signing remains **BLOCKED** (no signing config/keystore/credentials); device
  verification remains **BLOCKED/UNVERIFIED** (no device/emulator/KVM/androidTest).
- Release verdict: **PARTIAL — not release-ready.**

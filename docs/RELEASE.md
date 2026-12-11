# txtme — Release Preparation (TXTME-PHASE-24)

> **Status: NOT READY FOR GOOGLE PLAY SUBMISSION.**
>
> **Phase 10 verdict: PARTIAL — release remains blocked by unsigned artifacts and
> unavailable device verification.**
>
> **Phase 11 verdict: PARTIAL — documentation/process gaps resolved; device and
> signing blockers remain.**
>
> **Phase 12 verdict: PARTIAL — runtime checks remain UNVERIFIED; personal-use
> readiness is not yet verified because no Android device/emulator is available.**
>
> **Phase 13 verdict: PARTIAL — Debug APK built and verified; device installation
> and runtime checks remain UNVERIFIED because no device/emulator is available.**
>
> **Phase 14 verdict: PARTIAL — no device was available; all 41 runtime checks and
> both save measurements remain UNVERIFIED. The Debug APK and owner evidence
> package are ready for an owner-run device session.**
>
> **Phase 15 verdict: PARTIAL — save-path audit and remediation design complete;
> one deterministic debouncer test added; no production behavior changed. Device
> timing and process-death measurements remain UNVERIFIED.**
>
> **Phase 16 verdict: PARTIAL — 16-B/C/D completed with no production behavior
> change and two SAF read-failure tests; 16-A remains BLOCKED/UNVERIFIED because
> no Android device or emulator is available.**
>
> **Phase 17 verdict: PARTIAL — APK identity and local regression verified; device
> execution remains BLOCKED. All 41 checks and save measurements are UNVERIFIED.**
>
> **Phase 18 verdict: PARTIAL — no device is available; APK identity remains exact;
> all 41 runtime checks, save measurements, lifecycle tests, and SAF failure tests
> remain BLOCKED/UNVERIFIED.**
>
> **Phase 19 verdict: PARTIAL — an API 30 emulator was provisioned and exercised;
> install/launch, SAF grant, create/edit/save/reopen, UTF-8, search, SEND, save
> failure, and folder-loss checks passed. 3–5 MB, rename/delete, RTL, and several
> lifecycle/SAF checks remain blocked by emulator ANR/TCG or were not executed.**
>
> **Phase 20 verdict: COMPLETE for available verification — paged 16K editor and
> long-line threshold removed new large-file ANRs on API 30; 3 MB, 5 MB, exact
> 5 MB, read-only >5 MB, page navigation, and rename/delete passed. Physical
> device/API 21, full RTL, sharing, and Play signing remain unverified.**
>
> **Phase 21 verdict: PARTIAL/PASS for available verification — Arabic RTL,
> long filenames, sharing, VIEW/SEND, read-only, exact-5-MB boundary, paged
> editing/merge, rename/delete, duplicate names, empty files, themes, fonts,
> monospace persistence, and filename/content search passed on API 30. Clipboard
> round-trip and Arabic query input were not proven through ADB automation;
> TalkBack, physical device/API 21, and signing remain BLOCKED.**
>
> **Phase 22R verdict: PARTIAL — runtime execution (emulator/physical device/ADB/TalkBack/API 21)
> is BLOCKED in this AI Studio Build environment (`/app/applet`). Source and JVM
> verification completed: fixed paginated-editor empty-page Next navigation via
> `EditorActivity.PageBuffer`, added 5 deterministic JVM tests (81/81 passing),
> lint 0 errors / 15 warnings, and completed source-level accessibility and API 21
> audits. Personal-use readiness remains NOT YET VERIFIED.**
>
> **Phase 23 verdict: PARTIAL — resolved all 8 source-level accessibility gaps
> identified in Phase 22R without adding dependencies or permissions; added 4
> accessibility/resource JVM regression tests (85/85 passing) and reduced lint
> warnings from 15 to 12 (0 errors). Live TalkBack traversal, emulator/physical-device
> regression, API 21 runtime verification, and release signing remain BLOCKED.
> Personal-use readiness remains NOT YET VERIFIED.**
>
> **Phase 24 verdict: PARTIAL / BLOCKED FOR RUNTIME — attempted Android runtime
> environment verification in this AI Studio Build container (`/app/applet`),
> where no ADB daemon, emulator (`txtme-api30` or API 21), TalkBack runtime, or
> physical device is available. No new production or test defects were
> reproduced and no application code was changed. Gradle build/test/lint checks
> succeeded (85/85 JVM tests, lint 0 errors / 12 warnings). Personal-use
> readiness remains NOT YET VERIFIED.**
>
> **Phase 27 verdict: PARTIAL — verified `DraftCoordinator`, `DraftStore`, `PageBuffer`, and recovery state-machine concurrency under deterministic `CountDownLatch` interleavings; fixed `deleteIfMatchesAsync` post-schedule generation check, serialized `REQ_SAVE_COPY` cleanup through `DraftCoordinator.deleteSync`, and suppressed duplicate recovery dialogs during `Save copy` rotation. 109/109 JVM tests, lint 0 errors / 12 warnings, and full debug/release/AAB builds passed; Android device/emulator verification remains deferred and personal-use readiness remains NOT YET VERIFIED.**
>
> **Phase 28 verdict: PARTIAL — audited all 12 draft-persistence crash boundaries, introduced a narrow package-private `DraftStore.Ops` fault-injection seam, enforced filename-to-URI hash verification inside `DraftStore.listDrafts()`, and ensured `deleteDraftIfTextMatches()` returns `false` when deletion leaves the draft file on disk. Added 5 deterministic fault-injection tests (114/114 JVM tests, lint 0 errors / 12 warnings, full debug/release/AAB builds passed); filesystem-dependent durability limits (no directory `fsync`, non-universal `renameTo` guarantees) are explicitly documented; Android runtime verification remains deferred and personal-use readiness remains NOT YET VERIFIED.**
>
> The Release APK and AAB are **unsigned**. Device verification is **PARTIAL —
> historical emulator API 30 only (Phase 19–21); Phase 22R–28 runtime checks BLOCKED/DEFERRED**.
> Store assets, privacy-policy publication, and Play declarations require owner
> action. This document is a preparation record, not a submission approval.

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
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | 82,876 | Android Debug certificate |
| Release APK | `app/build/outputs/apk/release/app-release-unsigned.apk` | 38,816 | **Unsigned** |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | 55,799 | **Unsigned** |

SHA-256:

```text
39febef4c10f6fd82ca8b74273319e9e1d198c22206c7af68958b9bf43403480  app-debug.apk
a03f551440e218c5d4483bfee3e1b0bb058395443c4ad4261339ef89736865a7  app-release-unsigned.apk
c5e7858f5b982be5d3c270857d42ac9006dce66e3cf4a0f2d184cdb4a60d3408  app-release.aab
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

**PARTIAL — emulator runtime evidence (2026-12-09).** A local AVD
(`txtme-api30`; Android 11/API 30, x86_64, 1080x1920/420dpi, `emulator-5554`)
was provisioned without `/dev/kvm` and run with `-accel off` (TCG). The debug APK
was installed, launched, and exercised. Rows marked PASS/PARTIAL/FAIL below were
executed on that emulator; rows still marked UNVERIFIED were not executed.
Emulator timings include ADB/TCG overhead and are not physical-device
performance. Earlier phases recorded no device; that historical evidence remains
in Sections 12–18.

All 41 checks below are listed with their original preconditions and exact
actions. No row is PASS based on source inspection or JVM tests alone.

### Grouped manual verification procedure

Rows marked **UNVERIFIED** have not been executed; PASS/PARTIAL/FAIL rows were
executed on the Phase 19 emulator. Common evidence for every row: device model,
Android version/API level, app version, timestamp, screenshot/screen recording,
and relevant logcat. No row is PASS based on source inspection or JVM tests.

#### A. Installation and startup

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A1 | Fresh installation | Debug APK available; remove any prior install | `adb uninstall com.txtme.app.debug` (if present), then `adb install -r app-debug.apk` | Install succeeds; launcher entry appears | Fresh uninstall/install succeeded; main screen launched. | adb uninstall/install Success; launch; screenshot | PASS (emulator API 30) |
| A2 | Launch and startup stability | Debug app installed | Launch from launcher; wait 5 seconds | Main screen appears; no crash/ANR | Main screen appeared; no app crash/ANR during launch. | screencap; logcat | PASS (emulator API 30) |
| A3 | No unexpected crash on launch | Debug app installed | Launch, rotate once, return to app | No crash/ANR | Not executed — not tested on Phase 19 emulator | logcat | UNVERIFIED |

#### B. SAF and file operations

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| B1 | Select a SAF folder | Fresh install | Tap the folder picker; choose a disposable test folder | Folder is selected and its `.txt` files are listed | Created `/sdcard/txtme19`; selected it through DocumentsUI; folder listed. | picker screenshot; logcat | PASS (emulator API 30) |
| B2 | Persisted folder permission after close/reopen | Folder already selected | Force-stop and relaunch the app | Folder remains accessible without re-picking | Folder remained accessible after force-stop and relaunch. | before/after screenshots | PASS (emulator API 30) |
| B3 | Create a `.txt` file | Folder selected | Tap `+`, enter a name, confirm | File is created and opened in the editor | Created `test1.txt`; editor opened; file reached 5 B after edit. | file listing; screenshot | PASS (emulator API 30) |
| B4 | Open, edit, save, and reopen a file | Disposable `.txt` file exists | Open it, type text, wait for autosave, go back, reopen | Text is present after reopen | Typed `Hello`, autosave completed, force-stop/relaunch showed `test1.txt` 5 B; content reopened. | file stat; screenshots | PASS (emulator API 30) |
| B5 | UTF-8 Arabic, English, emoji, and mixed text | Editable file | Enter Arabic, English, emoji, and mixed multiline text; save/reopen | Exact text is preserved | Read a 100 KB/1 MB mixed file (Arabic, English, emoji); appended ASCII; saved bytes remained valid UTF-8 with Arabic/emoji intact. | pulled file; sha256/UTF-8 check | PASS (emulator API 30) |
| B6 | Filename display | Folder contains short and long names | View the file list | Names display correctly with sensible ellipsis | Short names displayed correctly; long-name ellipsis not exercised. | screenshots | PARTIAL (short names only) |
| B7 | Duplicate-name handling | `name.txt` exists | Create a new file named `name.txt` | Unique name is chosen or provider behavior is clearly surfaced; no silent overwrite | Not executed. | — | UNVERIFIED |
| B8 | Rename a file | Disposable file exists | Long-press, choose Rename, enter a new name | New name appears; contents remain intact | Phase 20: `rnd20.txt` renamed to `rnd20b.txt` through the menu; no ANR. | UI dump after rename | PASS (emulator API 30, Phase 20) |
| B9 | Delete a file | Disposable file exists | Long-press, choose Delete, confirm | File is removed; no crash | Phase 20: confirmed delete of `rnd20b.txt`; list refreshed; no ANR. | UI dump after delete | PASS (emulator API 30, Phase 20) |

#### C. Editing, autosave, and recovery

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| C1 | Autosave after debounce | Editable file open | Type text; wait more than 2 seconds without touching the screen | Status shows Saving then Saved; file content updates | 100 KB and 1 MB files updated after the 2 s debounce; status text was not separately captured. | file stat; pulled content | PARTIAL (file update verified; status text not captured) |
| C2 | Save while navigating away | Editable file open with unsaved text | Press Back immediately | Text is saved before leaving; reopen confirms it | Phase 20: 5 MB file, typed `Z`, pressed Back; file grew from 5,200,002 to 5,200,003 B and the list returned; no ANR. | file stat; UI dump | PASS (emulator API 30, Phase 20) |
| C3 | Read-only behavior for oversized files | A file larger than 5 MB | Open the file | Editor is read-only; preview/limit message is shown | Phase 20: `over5m.txt` (5,242,881 B) showed `Read-only`, the first-5-MB notice, and page 1 of 320; no ANR. | UI dump; screenshots | PASS (emulator API 30, Phase 20) |
| C4 | 5 MB editing limit | Files exactly 5 MB and 5 MB + 1 byte | Open both files | 5 MB is editable; larger file is read-only | Phase 20: exactly 5,242,880 B was editable (page 1 of 320; `B5` → 5,242,882 B); 5,242,881 B was read-only. | file stat; UI dumps | PASS (emulator API 30, Phase 20) |
| C5 | UI responsiveness during save-on-pause | 5 MB file edited | Press Back; observe UI and record timing | No ANR or excessive jank; save outcome is clear | Phase 20: 5 MB paged edit + Back completed with file growth and no new ANR; timing is TCG/ADB only. | logcat; `/data/anr`; file stat | PASS (emulator API 30, Phase 20) |

#### D. Search

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| D1 | Filename search | Folder contains known names | Search for a filename fragment | Matching files appear; non-matches do not | Query `1m` returned only `1m.txt`. | screenshot | PASS (emulator API 30) |
| D2 | Content search | Folder contains known content | Search for unique content text | Matching files appear with content snippet | Query `Hello` returned `test1.txt` with content snippet. | screenshot | PASS (emulator API 30) |
| D3 | Arabic and mixed-language search | Files contain Arabic and mixed text | Search Arabic, English, and mixed terms | Correct matches appear | Arabic query was not injected; mixed-file display was verified separately. | — | UNVERIFIED |
| D4 | Empty-query behavior | Search screen open | Clear the query entirely | Normal file list returns; no stale results | Clearing the query restored the normal file list. | screenshot | PASS (emulator API 30) |
| D5 | Search cancellation and responsiveness | Folder with many files | Type quickly; change query while search is running | UI stays responsive; old results do not replace newer results | Not executed. | — | UNVERIFIED |

#### E. External intents and sharing

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| E1 | `ACTION_VIEW` with valid text URI | Text provider/file manager available | Open a `.txt` file through `ACTION_VIEW` | File opens correctly in the editor/viewer | Shell could not grant a content URI it did not own; file-URI attempt did not open the editor. | am SecurityException | UNVERIFIED |
| E2 | `ACTION_EDIT` with valid write permission | Writable text URI available | Invoke `ACTION_EDIT` | File opens editable; save works | Not executed. | — | UNVERIFIED |
| E3 | `ACTION_SEND` using `EXTRA_TEXT` | A sending app/test harness | Send text with `EXTRA_TEXT` | txtme receives the text and offers save | `ACTION_SEND` with `EXTRA_TEXT` saved `External_hello_text` to `note.txt` and opened it. | file content; screenshot | PASS (emulator API 30) |
| E4 | `ACTION_SEND` using `ClipData` text | A sending app/test harness | Send text through `ClipData` | Text is received correctly | Not executed. | — | UNVERIFIED |
| E5 | `ACTION_SEND` using URI fallback | A sending app/test harness | Send a text URI as fallback | File opens read-only or editable according to grant | Not executed. | — | UNVERIFIED |
| E6 | Unsupported MIME behavior | A non-text MIME intent | Send/open a non-text MIME | App rejects it without crashing | Not executed. | — | UNVERIFIED |
| E7 | Empty-content behavior | Sending app/test harness | Send empty text/clip | App reports nothing to save; no empty file | Not executed. | — | UNVERIFIED |
| E8 | Sharing through Android chooser | Editable file open | Tap Share; choose a target app | Text/file is offered; receiving app can read it | Not executed. | — | UNVERIFIED |

#### F. Arabic RTL and English UI

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| F1 | Arabic RTL layout | Device language Arabic | Open main list and editor | Text and controls flow RTL; back icon points correctly; no clipping | Not executed; device locale was English. | — | UNVERIFIED |
| F2 | English layout | Device language English | Open main list and editor | Text and controls flow LTR; no clipping | English main list and editor were displayed; clipping stress not performed. | screenshots | PARTIAL (English only) |

#### G. Themes, fonts, navigation, and accessibility

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| G1 | Back navigation | Editor or search open | Press system Back and toolbar Back | Returns to expected screen; no data loss | Back returned from editor to the list; search Back returned to the list. | screenshots | PASS (emulator API 30) |
| G2 | Font-size controls | Editor open | Tap A− and A+ repeatedly | Font changes within 10–32 sp and persists | Not executed. | — | UNVERIFIED |
| G3 | Monospace control | Editor open | Toggle monospace | Typeface changes and persists | Not executed. | — | UNVERIFIED |
| G4 | Light theme | Settings | Select Light theme | Light colors and readable contrast | Not executed. | — | UNVERIFIED |
| G5 | Dark theme | Settings | Select Dark theme | Dark colors and readable contrast | Not executed. | — | UNVERIFIED |
| G6 | Basic accessibility and touch targets | TalkBack/accessibility scanner available | Navigate controls; check labels and target sizes | Controls have meaningful labels and usable touch targets | Not executed. | — | UNVERIFIED |

#### H. Error handling and permissions

| ID | Check | Preconditions | Exact action | Expected result | Actual result | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| H1 | Save-failure behavior | Editable file; ability to revoke write access or use a failing provider | Edit text, wait/exit, then force save failure | Error status/toast appears; no crash; unsaved text remains visible | Deleted the open file, edited it, and waited; `Could not save` appeared and edited text remained visible; no crash. | screenshot; logcat | PASS (emulator API 30) |
| H2 | Permission-loss behavior | Folder access can be revoked | Revoke folder access, then reopen/refresh | Graceful error or folder-unavailable state; no crash | Moved the selected folder away; app showed `Folder access was lost. Choose the folder again.` and no crash. Actual persisted-grant revocation was not performed. | screenshot | PARTIAL (missing-folder simulation) |
| H3 | Read-only behavior for inaccessible files | URI without write grant | Open the file | Editor is read-only; save is not offered | Not executed. | — | UNVERIFIED |

### Phase 13 owner-assisted verification package

**Debug APK (built 2026-12-09):**

| Item | Value |
| --- | --- |
| Path | `/workspace/project/txtme/app/build/outputs/apk/debug/app-debug.apk` |
| Size | 61,397 bytes |
| SHA-256 | `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24` |
| Debug package | `com.txtme.app.debug` |
| Version | `1.0.0-debug` / `versionCode 1` |
| Signature | Android Debug certificate, `CN=Android Debug` |
| Permissions | 0 |

Installation was **not attempted** because no device is connected. This APK is for
local debug installation only; do not install the unsigned Release APK as a
publication artifact.

**Owner installation procedure:**

1. Enable Developer Options and USB debugging on the Android device.
2. Connect the device and confirm it appears in `adb devices` with the `device` state.
3. From the repository root run:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.txtme.app.debug/com.txtme.app.MainActivity
```

If ADB is unavailable, transfer `app-debug.apk` to the device, allow installation
from the file manager when prompted, and open the installed **txtme debug** app.

**Evidence template (one per check):**

```text
Check ID:
Device model / Android version / API:
Test file and SAF provider:
Exact action performed:
Expected result:
Actual result:
Status: PASS / FAIL / UNVERIFIED
Timestamp:
Evidence files (screenshots, screen recording, logcat):
Notes / reproduction steps for FAIL:
```

**Logcat collection:**

```bash
adb logcat -c
adb logcat -v time > txtme-phase13-<device>.log
# Reproduce the check now.
adb logcat -d > txtme-phase13-<device>-after.log
```

Keep the log files with the screenshots/screen recording. Do not include
unrelated personal files or data.

**Save-reliability measurement procedure:**

Use a dedicated folder and disposable test files only. Create four files with a
host Python interpreter, then push them to the device:

```bash
python3 - <<'PY'
from pathlib import Path
for name, size in {
    "phase13-100kb.txt": 100 * 1024,
    "phase13-1mb.txt": 1 * 1024 * 1024,
    "phase13-3mb.txt": 3 * 1024 * 1024,
    "phase13-5mb.txt": 5 * 1024 * 1024,
}.items():
    Path(name).write_text("A" * size, encoding="utf-8")
PY
adb shell mkdir -p /sdcard/Download/txtme-phase13
adb push phase13-*.txt /sdcard/Download/txtme-phase13/
```

In txtme, select `Downloads/txtme-phase13` through SAF.

**Risk A — synchronous lifecycle save:** For each file, open it, append a unique
marker, press Back, and record the time from Back to the main screen (screen
recording + logcat). Record the SAF provider, file size, whether the UI visibly
blocked, whether the save completed, and the resulting file content. Repeat for
100 KB, 1 MB, 3 MB, and 5 MB. Do not infer ANR from code inspection.

**Risk B — process death:** Open a test file, type a unique marker, wait more
than 2 seconds, reopen and verify. Type another marker and immediately press
Home; reopen and verify. Then type continuously for more than 5 seconds so the
autosave debounce keeps resetting, press Home, run
`adb shell am force-stop com.txtme.app.debug`, reopen, and record exactly which
markers survived. Repeat with a disposable SAF folder whose access is revoked;
do not use unrelated user data. Record PASS/FAIL/UNVERIFIED and attach logcat.

**Failure reporting:** include the check ID, device/API, file size and SAF
provider, exact reproduction steps, expected vs actual result, timestamp, and
log/screenshot filenames. Report a FAIL only after reproducing it on the device.

### Phase 14 evidence-capture template (all 41 checks)

Fill one row per check. Leave a row **UNVERIFIED** if it was not actually
executed; do not infer PASS from code inspection.

| ID | Status (PASS/FAIL/UNVERIFIED) | Evidence file(s) | Logcat time/marker | Notes |
| --- | --- | --- | --- | --- |
| A1 |  |  |  |  |
| A2 |  |  |  |  |
| A3 |  |  |  |  |
| B1 |  |  |  |  |
| B2 |  |  |  |  |
| B3 |  |  |  |  |
| B4 |  |  |  |  |
| B5 |  |  |  |  |
| B6 |  |  |  |  |
| B7 |  |  |  |  |
| B8 |  |  |  |  |
| B9 |  |  |  |  |
| C1 |  |  |  |  |
| C2 |  |  |  |  |
| C3 |  |  |  |  |
| C4 |  |  |  |  |
| C5 |  |  |  |  |
| D1 |  |  |  |  |
| D2 |  |  |  |  |
| D3 |  |  |  |  |
| D4 |  |  |  |  |
| D5 |  |  |  |  |
| E1 |  |  |  |  |
| E2 |  |  |  |  |
| E3 |  |  |  |  |
| E4 |  |  |  |  |
| E5 |  |  |  |  |
| E6 |  |  |  |  |
| E7 |  |  |  |  |
| E8 |  |  |  |  |
| F1 |  |  |  |  |
| F2 |  |  |  |  |
| G1 |  |  |  |  |
| G2 |  |  |  |  |
| G3 |  |  |  |  |
| G4 |  |  |  |  |
| G5 |  |  |  |  |
| G6 |  |  |  |  |
| H1 |  |  |  |  |
| H2 |  |  |  |  |
| H3 |  |  |  |  |

**Safe transfer and return of evidence:**

1. Prefer `adb install -r app/build/outputs/apk/debug/app-debug.apk`; otherwise
   transfer the exact file by USB/file manager and verify its SHA-256 before
   installing. On Windows use `Get-FileHash -Algorithm SHA256`.
2. Create an evidence directory outside the repository, for example
   `~/txtme-phase14-evidence/` on Linux/macOS or `%USERPROFILE%\\txtme-phase14-evidence\\`
   on Windows.
3. Name evidence as `<ID>-<result>-<short-description>.<ext>`, for example
   `A1-pass.png`, `C5-fail.mp4`, and `phase14-logcat.txt`.
4. Include the filled template, screenshots/screen recording, and logcat. Zip the
   directory and return it to the owner/agent. Do not include personal documents,
   credentials, or unrelated device data.
5. Record the exact app package installed (`com.txtme.app.debug`) and the APK
   SHA-256 so the evidence can be tied to this build.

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

### 7.3 Phase 12 status

No Android device/emulator is available, so neither save risk has a measured
runtime result. Both remain **code-inspected only**. No application behavior was
changed, no new persistence architecture was introduced, and no regression test
was added because the timing/process-death behavior cannot be validated
reliably without an Android test harness.

### 7.4 Phase 15 save-path audit and remediation design

**Call path inspected:**

- `EditorActivity.setupAutosave()` attaches a `TextWatcher`; each post-load edit
  sets `dirty = true` and calls `Debouncer.schedule()`.
- `Debouncer.schedule()` removes the previous callback and posts `saveLatest`
  after 2 seconds; continuous typing resets that window.
- `saveLatest()` captures the editor text, increments `writeGeneration`, and
  submits to a single-thread `writeExecutor`.
- The worker takes `writeLock`, skips if its generation is stale, calls
  `FileStore.write()`, and posts a UI callback.
- `saveSyncOnPause()` cancels the debounce, increments the generation, takes
  `writeLock`, and calls `FileStore.write()` synchronously from `onPause()` and
  `onDestroy()`.
- `FileStore.write()` opens a SAF `ContentResolver` output stream, writes the
  full UTF-8 byte array, flushes, and closes. It tries `"wt"` then falls back to
  `"w"`.
- `onResume()` reports `Saved`/`Could not save`; no draft persistence exists.

**Twelve failure scenarios:**

| Scenario | Current behavior | Risk | Existing protection | Missing/evidence |
| --- | --- | --- | --- | --- |
| 1. Type and wait for autosave | Debounce fires after 2 s; worker writes; callback updates `lastSavedText`/status | Low | Debounce + generation + status | Provider write not device-tested |
| 2. Type continuously | Every change resets debounce; no autosave until 2 s idle | Medium data-loss window | `onPause`/`onDestroy` sync save | Process death before lifecycle; device test needed |
| 3. Navigate away immediately | `onPause` cancels debounce and writes dirty text synchronously | UI delay on large/slow write | Sync write + `writeLock` | Device timing/ANR not measured |
| 4. Background during pending save | `onPause` waits on `writeLock` until current worker finishes, then writes current text | Potential main-thread block | Serialization/generation | Device timing not measured |
| 5. Destroy while save runs | `onDestroy` saves again, then shuts down executor | Delay; callback may return after destroy | `isFinishing`/`isDestroyed`, `writeLock` | Device lifecycle test needed |
| 6. Open another document before save finishes | Old activity saves on pause; new activity has its own executor/lock | Provider contention/overlap | Per-activity serialization | Device test with same/adjacent provider |
| 7. Slow SAF provider | Sync lifecycle write can block main thread | Potential jank/ANR | None beyond serialization | Measure 100 KB–5 MB on device |
| 8. Provider throws during write | Caught; dirty remains true; error status/toast | Partial/truncated file possible | Exception caught; dirty retry on next edit/lifecycle | Provider-specific device test |
| 9. SAF permission revoked | Write throws; error shown; dirty remains | Unsaved text remains only in memory | Exception handling | Device test; no draft |
| 10. Process terminated before save | Unsaved edits lost; no draft | Data loss | Lifecycle save only if callback ran | Device/process-death test |
| 11. Two saves overlap | Single-thread executor + `writeLock` serializes; generation drops stale work | Low stale-write risk | Generation + lock | No direct JVM seam; device/instrumentation needed |
| 12. Older save completes after newer edit | Generation check prevents stale callback; a write already in progress completes before newer sync write, so newer content wins | Low, but provider ordering unverified | `writeGeneration`, `writeLock` | Device/SAF timing test |

**Confirmed defects versus potential risks:**

- **Confirmed by code inspection:** autosave only after 2 seconds of inactivity;
  lifecycle saves are synchronous on the main thread; no draft persistence;
  stale background callbacks are generation-guarded; writes are serialized by a
  single-thread executor plus `writeLock`.
- **Covered by automated tests:** debounce delay/rescheduling/cancel; UTF-8
  round trips; 5 MB read/edit boundary; no Android lifecycle or ContentResolver
  write test exists.
- **Reproduced defects:** none; no device execution and no failing executable
  test.
- **Potential risks, not demonstrated:** main-thread jank/ANR on slow SAF writes;
  unsaved-session loss on process death; partial/truncated provider writes;
  provider-specific permission-loss behavior; overlapping document/provider
  writes.

**Remediation options:**

| Option | Reliability gain | Complexity/races | SAF/memory/APK | Required tests |
| --- | --- | --- | --- | --- |
| Keep current behavior + measure | Establishes whether risks are real | None | None | Device timing/process-death |
| Move lifecycle save to serialized background executor without waiting | Reduces UI blocking | Process may die before completion; needs coordination | Small code, no dependency | JVM coordinator + device |
| Bounded wait for background save | Limits UI block | Timeout leaves save incomplete | Small code | JVM + device |
| Durable draft storage | Survives process death | New privacy/storage lifecycle and cleanup | Local storage growth | JVM + device |
| Size-dependent strategy | Protects large files | More branches/races | Small code | JVM + device |
| Atomic SAF write (temp document + rename) | Reduces partial-write corruption | Provider rename compatibility | More provider operations | Device/provider |
| Extract pure save coordinator | Better deterministic tests | Refactor risk | No runtime dependency | JVM + full regression |

**Recommendation:** make **no production behavior change** without device
evidence. First measure Risk A at 100 KB, 1 MB, 3 MB, and 5 MB, and run the
process-death matrix. If a reproducible ANR/jank or corruption is observed, the
smallest defensible follow-up is to extract the save state machine into a pure,
testable coordinator, then move only the lifecycle write to a serialized
executor with an explicit durability strategy. Do not add durable drafts,
background architecture, or atomic-write changes speculatively.

**Tests added in Phase 15:** `DebouncerTest.cancelThenRescheduleUsesFreshPendingRun`
verifies the deterministic cancel→reschedule state transition (posts=2,
removals=3, same pending action). It does **not** validate Android lifecycle,
ContentResolver, or SAF behavior. No test claims to cover those paths.

## 8. Build and validation evidence

Command:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint
```

- Exit code: `0`
- Build: `BUILD SUCCESSFUL`
- JVM tests: **76 passed, 0 failures, 0 errors**
- Debug APK: **82,876 bytes**
- Release APK: **38,816 bytes**, unsigned
- Release AAB: **55,799 bytes**, unsigned
- Lint: **0 errors, 15 warnings**
- Permissions: **0**
- Release APK/AAB reproducibility: recorded in Phase 20; Phase 21 re-ran the
  test/lint targets and retained the same artifact bytes and SHA-256 values

**Phase 21 revalidation:** `./gradlew :app:testDebugUnitTest :app:lint` exited `0`;
the test result XML files report 76 tests with 0 failures/errors, and the lint
report reports 0 errors/15 warnings. The Phase 20 artifact bytes and hashes
remain unchanged because Phase 21 changed documentation only.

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
| Device verification | Authorized device or emulator with install/test permission | Completed 41-check procedure in Section 6 with device details and evidence | **PARTIAL** — API 30 emulator executed core checks plus Phase 21 RTL/sharing/VIEW/SEND/large-file/theme/font checks; physical device/API 21, TalkBack, clipboard round-trip, and some lifecycle/SAF rows remain blocked/unverified |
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
- Phase 11 artifact record: Debug 61,397 bytes; Release APK 37,008 bytes; AAB
  53,044 bytes; APK/AAB reproducible. Phase 12 rebuilt after the initial Git
  commit and recorded the current values in Section 12.
- Signing remains **BLOCKED** (no signing config/keystore/credentials); device
  verification remains **BLOCKED/UNVERIFIED** (no device/emulator/KVM/androidTest).
- Release verdict: **PARTIAL — not release-ready.**

## 12. Phase 12 device and personal-use verification (2026-12-09)

- **Repository baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`,
  1 commit, clean working tree, upstream `origin/main`.
- **Device/emulator:** no connected ADB device, no `emulator` executable, no AVD,
  no `/dev/kvm`, and no `androidTest` source set. Runtime testing was not possible.
- **41-check matrix:** all IDs A1–H3 are **UNVERIFIED**; no PASS/FAIL is claimed.
  The matrix includes preconditions, exact actions, expected results, actual
  result (`Not executed — not tested on Phase 19 emulator`), evidence requirements, and status.
- **Save reliability:** no measured timing or process-death results. Both risks
  remain code-inspected only; no application code, persistence architecture, or
  write-serialization behavior was changed. No regression test was added because
  reliable validation requires an Android device/instrumentation harness.
- **Validation:** full Gradle command exited `0`; 69/69 JVM tests; lint 0 errors/
  15 warnings; 0 permissions; no INTERNET/analytics/ads/accounts/runtime deps;
  SAF and external Intent filters intact.
- **Current artifacts:** Debug 61,397 bytes; Release APK 37,080 bytes; AAB 53,117
  bytes; Release APK/AAB unsigned; both reproducible across two `--rerun-tasks`
  builds with matching SHA-256.
- **Personal-use readiness:** **NOT YET VERIFIED** — no device execution; no
  claim of runtime reliability.
- **Out of scope:** no Play publication, store listing, signing, or deployment.

## 13. Phase 13 owner-assisted verification handoff (2026-12-09)

- **Baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`; the three
  documentation files from Phase 12 were already modified and preserved. No
  application source or test change was made.
- **Device/emulator:** no connected ADB device, no emulator executable, no AVD,
  no `/dev/kvm`, and no `androidTest`. Runtime execution was impossible.
- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`, 61,397 bytes,
  SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`,
  package `com.txtme.app.debug`, version `1.0.0-debug`, signed with
  `CN=Android Debug`. Installation was not attempted because no device exists.
- **Runtime matrix:** all IDs A1–H3 remain **UNVERIFIED**; the owner handoff in
  Section 6 includes installation, evidence, logcat, failure-reporting, and safe
  save-measurement instructions.
- **Save reliability:** no measured results. Risk A and Risk B remain
  **code-inspected/unmeasured**; no speculative fix or persistence change was
  made. No regression test was added because no reliable device harness exists.
- **Validation:** full Gradle command exited `0`; 69/69 JVM tests; lint 0 errors/
  15 warnings; 0 permissions; no network/analytics/ads/accounts/runtime deps;
  SAF/Intent filters intact.
- **Artifacts:** Debug 61,397 bytes; Release APK 37,080 bytes; AAB 53,117 bytes;
  Release artifacts unsigned; reproducible across two `--rerun-tasks` builds.
- **Personal-use readiness:** **NOT YET VERIFIED**.
- **Out of scope:** no Play publication, store listing, release signing, or
  deployment was performed.

## 14. Phase 14 owner device verification run (2026-12-09)

- **Baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`; the three
  documentation modifications from Phase 12/13 were preserved. No application
  source or test change was made.
- **Device:** `adb devices -l` was empty and `adb get-state` returned
  `error: no devices/emulators found`; no emulator executable, AVD, `/dev/kvm`,
  or `androidTest` exists. No device model, Android/API, resolution, storage, or
  SAF provider could be recorded.
- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`; 61,397 bytes;
  SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`;
  package `com.txtme.app.debug`; version `1.0.0-debug`; Android Debug certificate;
  0 permissions. Installation was **not attempted** because no device exists.
- **Runtime matrix:** all IDs A1–H3 remain **UNVERIFIED**. No screenshots, logs,
  device details, or measurements were fabricated. The all-41 evidence template
  and safe evidence-return procedure are in Section 6.
- **Save measurements:** none; 100 KB, 1 MB, 3 MB, and near-5 MB runs were not
  executed. Risk A and Risk B remain code-inspected/unmeasured.
- **Fixes:** none; no reproducible defect evidence exists, so no speculative code
  or persistence change was made.
- **Validation:** full Gradle command exited `0`; 69/69 JVM tests; lint 0 errors/
  15 warnings; 0 permissions; no network/analytics/ads/accounts/runtime deps;
  SAF/Intent filters intact.
- **Artifacts:** Debug 61,397; Release APK 37,080; AAB 53,117; Release artifacts
  unsigned; reproducible in the current source state.
- **Notion:** not updated because `NOTION_INTEGRATION_KEY` is unset and no
  authenticated Notion connection is available. No other page was accessed.
- **Personal-use readiness:** **NOT YET VERIFIED**.
- **Out of scope:** no Play publication, store listing, release signing, upload,
  or deployment was performed.

## 15. Phase 15 save reliability audit (2026-12-09)

- **Baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`; the three
  existing documentation modifications were preserved. No application source
  behavior was changed.
- **Save path:** `TextWatcher` → 2 s `Debouncer` → `saveLatest` → single-thread
  executor/`writeLock`/`writeGeneration` → `FileStore.write` (SAF
  `ContentResolver`). Lifecycle `onPause`/`onDestroy` call `saveSyncOnPause`
  synchronously. Full scenario matrix and classifications are in Section 7.4.
- **Findings:** no reproduced defect. Confirmed by inspection: debounce resets;
  no draft persistence; synchronous lifecycle writes; generation and lock
  guards. Potential/unmeasured: main-thread jank/ANR, process-death loss,
  provider partial writes, permission-loss behavior.
- **Tests added:** one deterministic `DebouncerTest` case
  (`cancelThenRescheduleUsesFreshPendingRun`); test total **70**. It covers only
  the debouncer state transition, not Android lifecycle/SAF behavior.
- **Implementation:** **no production behavior change**; no new persistence,
  executor, or dependency. Recommendation is in Section 7.4: measure on a device
  before any scoped fix.
- **Validation:** full Gradle command exited `0`; 70/70 JVM tests; lint 0 errors/
  15 warnings; 0 permissions; artifacts unchanged (Debug 61,397; Release
  37,080; AAB 53,117); release artifacts unsigned.
- **Device verification:** remains **UNVERIFIED/UNMEASURED**.
- **Notion:** not updated — `NOTION_INTEGRATION_KEY` is unset.
- **Out of scope:** no Play publication, release signing, upload, or deployment.

## 16. Phase 16 personal-use reliability workstream (2026-12-09)

### 16-A — Device verification and save measurements: BLOCKED

- `adb devices -l` was empty; `adb get-state` returned
  `error: no devices/emulators found`; no emulator/AVD/KVM/androidTest exists.
- No device model, Android/API, screen configuration, storage, or SAF provider
  was available.
- All A1–H3 checks remain **UNVERIFIED/BLOCKED**; no PASS/FAIL is claimed.
- No 100 KB/1 MB/3 MB/5 MB save measurements or process-death results exist.
- The owner procedure, all-41 evidence template, safe transfer, and save
  measurement steps remain in Section 6.

### 16-B — Save reliability: COMPLETE (audit only, no production change)

- Re-inspected `EditorActivity`, `Debouncer`, `FileStore`, executor,
  `writeGeneration`, `writeLock`, `saveLatest`, `saveSyncOnPause`, lifecycle
  callbacks, and success/failure paths.
- No defect was reproduced by executable test or device evidence.
- Production behavior is unchanged. No drafts, persistence framework, new
  executor, or speculative lifecycle/threading change was added.
- Phase 15 scenario matrix and remediation options remain authoritative in
  Section 7.4.

### 16-C — SAF failure handling: COMPLETE (deterministic JVM coverage only)

- Audited open/create/read/write/rename/delete/folder-access/error paths.
- Confirmed by inspection: null/invalid streams and false create/rename/delete
  results throw; UI paths surface `open_failed`, `create_failed`,
  `rename_failed`, `delete_failed`, `save_failed`, or `folder_unavailable`;
  save failure leaves editor text and `dirty` state rather than silently
  discarding it.
- Added two deterministic tests in `FileStoreEdgeTest`:
  `missingInputStreamIsReported` and `streamReadFailureIsPropagated`. These test
  helper failure propagation, **not** real `ContentResolver`/DocumentsProvider
  behavior.
- Provider-dependent checks remain unverified: persisted grants, revocation,
  missing documents, slow/failing providers, partial writes, and duplicate-name
  behavior through a real provider.

### 16-D — Integrated regression and handoff: COMPLETE for local build

- Full Gradle command exited `0`; **72/72** JVM tests pass; lint **0 errors/
  15 warnings**; 0 manifest permissions; no network/analytics/ads/accounts or
  runtime dependencies.
- Artifacts unchanged: Debug 61,397; Release APK 37,080; AAB 53,117; Release
  artifacts unsigned.
- No feature redesign, package/version change, or signing/publication work.
- **Overall Phase 16: PARTIAL** — device verification and save measurements
  remain blocked. Personal-use readiness remains **NOT YET VERIFIED**.

**Notion:** not updated; `NOTION_INTEGRATION_KEY` is unset. No other page was
accessed.

## 17. Phase 17 device verification and save measurement (2026-12-09)

- **Baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`; five
  pre-existing modified files preserved. No production source change.
- **Device:** `adb devices -l` empty; `adb get-state` returned
  `error: no devices/emulators found`; no emulator/AVD/KVM/androidTest.
  Installation was **not attempted**.
- **APK identity:** `app/build/outputs/apk/debug/app-debug.apk`; 61,397 bytes;
  SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`;
  package `com.txtme.app.debug`; version `1.0.0-debug`; minSdk 21; targetSdk 36;
  0 permissions; signed with `CN=Android Debug`. The hash matches the Phase 16
  reference exactly.
- **41 checks:** all A1–H3 remain **UNVERIFIED/BLOCKED**; no PASS/FAIL is claimed.
- **Save measurements:** 100 KB, 1 MB, 3 MB, and near-5 MB not executed.
  Autosave, continuous typing, backgrounding, force-stop, process death, SAF
  revocation, missing documents, slow provider, and provider failure remain
  **BLOCKED/UNMEASURED**.
- **Defects/fixes:** none reproduced; no production change and no speculative
  fix.
- **Regression:** Gradle exit `0`; 72/72 JVM tests; lint 0 errors/15 warnings;
  0 permissions; artifacts unchanged (Debug 61,397; Release 37,080; AAB 53,117).
- **Owner execution:** use Section 6 evidence template; install with
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`, launch with
  `adb shell am start -n com.txtme.app.debug/com.txtme.app.MainActivity`, and
  return screenshots/recordings/logcat plus save timings.
- **Personal-use readiness:** **NOT YET VERIFIED**.
- **Notion:** not updated; no authenticated connection.

## 18. Phase 18 owner device run (2026-12-09)

- **Baseline:** `main` at `c331b4d31525e8945b2d70d707e3afef6518a3b2`; five
  pre-existing modified files preserved. No production source change.
- **Device:** ADB 1.0.41 / platform-tools 37.0.3 available, but `adb devices -l`
  was empty and `adb get-state` returned
  `error: no devices/emulators found`; no emulator/AVD/KVM/androidTest.
  Installation was **not attempted**.
- **APK:** `app/build/outputs/apk/debug/app-debug.apk`; 61,397 bytes; SHA-256
  `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`, an exact
  match to the Phase 17 reference; `com.txtme.app.debug`; `1.0.0-debug`;
  minSdk 21/targetSdk 36; 0 permissions; Android Debug certificate.
- **41 checks:** all A1–H3 remain **BLOCKED/UNVERIFIED**. No PASS/FAIL is claimed.
- **Save measurements:** 100 KB, 1 MB, 3 MB, and near-5 MB not executed.
- **Lifecycle/SAF:** autosave, continuous typing, navigation, backgrounding,
  force-stop, process death, document switching, permission revocation, missing
  documents, provider read/write failure, slow provider, and partial writes are
  **NOT TESTED**.
- **Defects/fixes:** none reproduced; no production change.
- **Regression evidence:** no code change since Phase 17; existing test evidence
  remains 72/72 JVM tests and lint 0 errors/15 warnings. No expensive rebuild was
  repeated without a reason.
- **Owner execution:** `adb install -r app/build/outputs/apk/debug/app-debug.apk`;
  launch `adb shell am start -n com.txtme.app.debug/com.txtme.app.MainActivity`;
  use Section 6 matrix/evidence template and return evidence.
- **Personal-use readiness:** **NOT YET VERIFIED**.
- **Notion:** not updated; the txtme page is maintained separately by the
  ChatGPT-side workflow. No other page was accessed.

## 19. Phase 19 device access provisioning and owner run (2026-12-09)

**Status: PARTIAL.** This is the first phase with actual Android runtime
evidence, on a local emulator rather than a physical device.

### Environment and artifact

- AVD `txtme-api30`; Android 11/API 30; x86_64; 1080x1920/420dpi;
  `emulator-5554`.
- No `/dev/kvm`; launched with `-accel off` (TCG), so input/UI timings are slow
  and not representative of a physical phone.
- APK: `app/build/outputs/apk/debug/app-debug.apk`; 61,397 bytes; SHA-256
  `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`;
  package `com.txtme.app.debug`; `1.0.0-debug`; minSdk 21; targetSdk 36;
  0 permissions; Android Debug certificate.
- Fresh `adb uninstall com.txtme.app.debug` then `adb install -r` returned
  `Success`; launch of `MainActivity` succeeded.

### Runtime checks completed

- SAF: created `/sdcard/txtme19`, selected it through DocumentsUI, granted the
  tree, and confirmed the grant survived `am force-stop` plus relaunch.
- Created `test1.txt`; typed `Hello`; autosave wrote 5 B; force-stop/relaunch
  displayed the file and the saved content.
- UTF-8: opened mixed Arabic/English/emoji files (100 KB and 1 MB), appended
  ASCII, and pulled the saved bytes. Both files decode as valid UTF-8 and retain
  the Arabic and emoji sequences.
- Search: filename query `1m` returned only `1m.txt`; content query `Hello`
  returned `test1.txt` with a snippet; clearing the query restored the list.
- External `ACTION_SEND` with `EXTRA_TEXT`: text was saved to `note.txt` and
  opened in the editor.
- Save failure: deleted the open file, typed, and observed `Could not save`;
  the edited text stayed in the editor and the app did not crash.
- Folder loss: moved the selected folder; the app showed `Folder access was
  lost. Choose the folder again.` with a chooser button; no crash.
- Back navigation from editor/search returned to the file list.

### Save measurements (emulator, TCG; include ADB overhead)

| File | Before → after | Input command | Input → complete file |
| --- | --- | --- | --- |
| 100 KB | 102,400 → 102,402 B | 3,368 ms | 5,491 ms |
| 1 MB | 1,048,576 → 1,048,577 B | 4,294 ms | 6,293 ms |

The configured debounce is 2,000 ms. The actual `FileStore.write` duration was
not separately observable without instrumentation, so it is not claimed. These
numbers measure the end-to-end path on TCG and must not be presented as
physical-device latency.

### Emulator failures and untested rows

- 3 MB: opening/editing produced `ANR in com.txtme.app.debug` and
  `Input dispatching timed out ... Waited 5009ms`; the append did not save.
- 5.2 MB: editing was not completed; UiAutomator returned null root/timeouts.
- Long-press Rename/Delete: the menu appeared, but the app became unresponsive
  and was force-closed; neither operation was completed.
- `ACTION_VIEW` content URI from the shell was denied because the shell did not
  own a grant; the `file://` attempt did not open an editor. E1/E2 remain
  unverified.
- Not tested: files >5 MB read-only behavior, exact 5 MB boundary, RTL/Arabic
  locale, themes, font/monospace controls, accessibility, sharing through the
  chooser, ClipData/URI SEND, duplicate names, search cancellation, rotation,
  process death, permission revocation, slow/failing providers, partial writes.

### Verdict

No production code was changed. The 72/72 JVM tests, lint 0 errors/15 warnings,
0 permissions, and existing artifacts remain the regression baseline. Phase 19
is **PARTIAL**: core runtime behavior is now directly verified on API 30, but
personal-use readiness is still **NOT YET VERIFIED** until a physical device/API
21 and the blocked 3–5 MB, rename/delete, RTL, and lifecycle/SAF checks are
executed.

---

## 20. Phase 20 large-file ANR and UI responsiveness (2026-12-09)

**Status:** COMPLETE for the available emulator verification. Personal-use
readiness remains **NOT FULLY VERIFIED** for a physical device/API 21, full RTL,
sharing, licensing, and Play signing.

### Root cause and fix

- The original 3 MB ANR blocked the main thread in
  `minikin::getNextWordBreakForCache` while the full file was laid out in one
  `EditText`. A later 5 MB attempt hit `libc`/`mmap`; an unfragmented 100 KB
  single-line file also froze the full editor. The common cause is full-text
  layout on the main thread, especially for very long lines.
- `EditorActivity` now uses a paged editor: `LARGE_PAGE_CHARS = 16 * 1024`,
  with surrogate-pair-safe page boundaries. Paging is selected when total text
  exceeds 256 KB **or** the longest line exceeds 16 KB, so ordinary multi-line
  files keep the normal editor.
- Page navigation is `Page X of Y` with previous/next controls. The current
  page is merged into the in-memory full text when navigating and before saving.
  Autosave writes the merged full text on a single background executor; pause
  still performs a synchronous save after merging. Files above 5 MB remain
  read-only with the first-5-MB preview and page navigation.

### Emulator verification (API 30, TCG)

| Scenario | Result | Evidence |
| --- | --- | --- |
| `5m.txt` single line, 5,200,000 B | PASS | `M5` inserted; 5,200,002 B; page 1 of 318; after removing the marker the bytes equal the original; no ANR |
| `boundary5m.txt`, 5,242,880 B | PASS | `B5` inserted; 5,242,882 B; page 1 of 320; no read-only notice; no ANR |
| `3m.txt` single line, 3,145,728 B | PASS | `T3` inserted; 3,145,730 B; marker removal restores the original; no ANR |
| `1m.txt`, 1,048,576 B | PASS | `O1` inserted; 1,048,578 B; page 1 of 64; no ANR |
| `100k.txt` single line, 102,400 B | PASS | 7 pages; `K1` inserted; 102,402 B; no ANR |
| `100k_lines.txt`, 102,400 B | PASS | normal editor (no page bar); `L1` inserted; 102,402 B; no ANR |
| `over5m.txt`, 5,242,881 B | PASS | title `over5m.txt · Read-only`; first-5-MB notice; page 1 of 320; no ANR |
| save on pause, 5 MB | PASS | `Z` then back: 5,200,003 B; file list resumed; no ANR |
| page navigation | PASS | 100 KB: `Page 1 of 7` → next → `Page 2 of 7` → previous → `Page 1 of 7` |
| rename and delete | PASS | `rnd20.txt` → `rnd20b.txt`; confirmed delete; list refreshed; no ANR |

No new `/data/anr` trace appeared after the final fix. Existing traces from
19:38, 19:55, and 20:14 are retained as historical evidence. ADB/TCG timing is
not presented as real device latency; the verdicts rest on file completion,
byte comparison, and absence of new ANRs.

### Regression and artifacts

- JVM: **76/76** tests passed; 0 failures/errors.
- Lint: **0 errors / 15 warnings** (the two new hardcoded-arrow warnings were
  removed by moving the symbols into string resources).
- Debug APK: **82,876 bytes**, SHA-256
  `39febef4c10f6fd82ca8b74273319e9e1d198c22206c7af68958b9bf43403480`.
- Unsigned release APK: **38,816 bytes**, SHA-256
  `a03f551440e218c5d4483bfee3e1b0bb058395443c4ad4261339ef89736865a7`.
- Unsigned AAB: **55,799 bytes**, SHA-256
  `c5e7858f5b982be5d3c270857d42ac9006dce66e3cf4a0f2d184cdb4a60d3408`.
- 0 permissions; no AndroidX/Material; no network; no signing configuration or
  keystore.

### Remaining limitations

Not covered in Phase 20: physical device/API 21, full Arabic RTL pass, sharing
through the chooser, `ACTION_VIEW`/`ACTION_EDIT`, themes/font/accessibility,
duplicate-name behavior, rotation/process death, permission revocation,
slow/failing providers, Play signing, and publication. These remain release
blockers or explicitly unverified items; Phase 20 does not change that status.
Phase 21 below extends the available-verification coverage to Arabic RTL,
sharing, VIEW/SEND, themes/fonts, duplicate names, and related checks on API 30.

## 21. Phase 21 regression and personal-use verification (2026-12-09)

**Status:** PARTIAL/PASS for the available emulator verification. This phase did
not change application code or tests. Arabic RTL, long filenames, sharing,
external `VIEW`/`SEND`, read-only large files, the exact-5-MB boundary, page
navigation/edit/merge, rename/delete, duplicate names, empty files, themes,
fonts, monospace persistence, and filename/content search passed on API 30.
Clipboard round-trip and Arabic search-query input were not proven through ADB
automation. TalkBack, a physical device/API 21, and Play signing remain blocked.

### Environment

- AVD `txtme-api30`, Android 11 / API 30, x86_64, TCG without KVM.
- Package `com.txtme.app.debug`, version `1.0.0-debug`, 0 permissions.
- System locale switched to `ar-EG` for RTL tests, then back to `en-US`; app data
  retained. The debug APK under test is the Phase 20/21 artifact (82,876 bytes,
  SHA-256 `39febef4c10f6fd82ca8b74273319e9e1d198c22206c7af68958b9bf43403480`).

### Regression matrix

| # | Scenario | Result | Direct evidence |
| --- | --- | --- | --- |
| 1 | Arabic file list, long filename, Arabic size/date | PASS | `p21_ar_اسم_طويل_جدًا_...txt` row visible; `50 B`; Arabic date `٠٩/١٢/٢٠٢٦` |
| 2 | Open/edit/autosave small UTF-8 file | PASS | `p21_ar.txt` `E21` appended; 126 bytes; Arabic/English/emoji intact |
| 3 | Save immediately on back | PASS | `p21_empty.txt` contained `BACK123` (7 bytes) after immediate back |
| 4 | Share text through chooser/SMS | PASS | SMS contained the exact mixed text; source file SHA-256 unchanged (`a370be17…`) |
| 5 | `ACTION_VIEW` small file | PASS | `EditorActivity` title `p21_ar.txt`, correct content |
| 6 | `ACTION_VIEW` 657 KB paged file | PASS | `p21_bidi_paged.txt` opened at page 1 of 30; bidirectional content rendered |
| 7 | `ACTION_VIEW` missing/invalid URI | PASS | Returned to `MainActivity`; no crash |
| 8 | `ACTION_SEND` Arabic/emoji text | PASS | DocumentsUI created `p21_send.txt` with `SEND_p21_عربي_🚀` (22 bytes) |
| 9 | Read-only >5 MB | PASS | `over5m.txt · قراءة فقط`; first-5-MB notice; page 1 of 320; editor not editable |
| 10 | Exact 5 MB boundary | PASS | 5,242,880 → 5,242,882 bytes after `B5`; original bytes restored after marker removal |
| 11 | Long-line page boundaries | PASS | 40,011 chars = 16,384 + 16,384 + 7,243; concatenation matched original |
| 12 | Edit page 1 then page 2 and save | PASS | `P1` at 350 and `P2` at 16,386; 40,015 bytes matched the expected merged string |
| 13 | Bidirectional file page navigation | PASS | SHA-256 `36502c7d…` unchanged after next/previous/exit |
| 14 | Rename and delete with confirmation | PASS | `p21_clip.txt` → `p21_clip.txt_rn.txt`; cancel preserved file; confirm deleted it |
| 15 | Duplicate filename | PASS | Creating `p21_Small` beside `p21_small.txt` produced `p21_Small (1).txt` (0 bytes) |
| 16 | Empty file | PASS | Empty editor opened without crash; `BACK123` then saved |
| 17 | Light/dark/system theme | PASS | Light background `(250,250,250)`; dark `(48,48,48)`; theme values 0/1/2; `cmd uimode night` tested |
| 18 | Font size and monospace | PASS | 10/14/16/32 sp persisted and reset to 16; `monospace=true` survived force-stop |
| 19 | Filename/content search | PASS | `English` matched `p21_bidi_paged.txt` content with Arabic snippet; `longline` matched the long-line file name |
| 20 | Arabic RTL layout | PASS | Toolbar mirrored (More at left; Search/New at right); right-aligned title/text; Arabic page labels |
| 21 | Clipboard copy/paste | NOT TESTED | Selection toolbar appeared with select-all/cut/copy/paste/share; a complete copy-paste round-trip was not proven through ADB. No app verdict is drawn |
| 22 | TalkBack/accessibility | BLOCKED | TalkBack is not installed; static labels exist in both locales; no formal screen-reader or contrast test |
| 23 | Physical device/API 21/signing | BLOCKED | No physical device or API 21 AVD; release APK/AAB are unsigned |

### Save/lifecycle and large-file details

- Autosave after 2 seconds and synchronous save on back both produced the exact
  expected file bytes.
- Force-stop/relaunch preserved `p21_longline.txt` page 1 with the `P1` marker
  at character 350; page 2 held `P2` at character 16,386; final save matched
  the concatenated full text.
- Navigation across the 480,333-character bidirectional file (30 pages) did not
  mutate the file; one later exact-5-MB navigation attempt in Phase 20 showed a
  transient +2-byte/duplicate-marker anomaly, but the repeated Phase 21 runs and
  the current file comparisons were stable. Treat the old anomaly as resolved for
  the available verification rather than as a proven fixed bug.
- No `com.txtme.app` crash or ANR entry was found in logcat during Phase 21.
  Emulator-level System UI ANRs after TCG reboot are separate system processes,
  not the app.
- The clipboard experiment accidentally emptied `p21_small.txt`; the original
  fixture was restored from the local copy and no user data was involved.

### Artifacts and validation

| Item | Value |
| --- | --- |
| JVM tests | 76/76, 0 failures, 0 errors |
| Lint | 0 errors, 15 warnings |
| Debug APK | 82,876 bytes, SHA-256 `39febef4c10f6fd82ca8b74273319e9e1d198c22206c7af68958b9bf43403480` |
| Unsigned release APK | 38,816 bytes, SHA-256 `a03f551440e218c5d4483bfee3e1b0bb058395443c4ad4261339ef89736865a7` |
| Unsigned AAB | 55,799 bytes, SHA-256 `c5e7858f5b982be5d3c270857d42ac9006dce66e3cf4a0f2d184cdb4a60d3408` |
| Permissions | 0 |

### Verdict

Phase 21 is **COMPLETE for the available emulator verification**, not a claim of
full personal-use or Play readiness. Before release, the owner must run the
remaining checks on a physical device and API 21, verify TalkBack/contrast,
confirm clipboard behavior with a real IME, and sign the release artifacts.

The prior blockers remain:

- **Signing:** no keystore/signing config; APK and AAB are unsigned.
- **Physical device/API 21:** not available in this environment.
- **Accessibility:** TalkBack not installed; no formal accessibility audit.
- **Store materials/privacy policy/Data Safety:** owner action required.

---

## 22. Phase 22R verification, defect fix, and readiness assessment (2026-12-10)

**Status: PARTIAL.** Runtime execution is **BLOCKED** in this AI Studio Build
container (`/app/applet`) because no ADB, emulator (`txtme-api30` or API 21), or
physical Android device is available. Historical Phase 21 evidence is preserved
above.

### Baseline and project isolation

- **Project identity:** `txtme` (`com.txtme.app`). No unrelated project
  (`OpenHandBot`, `Zulti Predictor`, or scraping/lottery files) exists or was
  touched.
- **Repository/workspace state:** AI Studio Build workspace `/app/applet`
  (imported from `TM-AEM/txtme` without `.git`). `app/build.gradle` preserves the
  `debugConfig` signing configuration pointing to `${rootDir}/debug.keystore`
  applied during initial import migration.
- **Baseline build/tests:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint`
  exited `0` with 76/76 JVM tests passing and lint 0 errors / 15 warnings.

### Verification matrix

| Area | Runtime status | Source / JVM status | Evidence & findings |
| --- | --- | --- | --- |
| A. Clipboard and text editing | **BLOCKED** (no emulator/ADB) | **PASS with fix** | Normal `EditText` delegates copy/cut/paste to system `TextView`; `makeReadOnly()` sets `setFocusable(false)` without `setTextIsSelectable(true)`, preventing copy in read-only files (consistent with Phase 21). Found and fixed a paginated-editor bug in `EditorActivity.movePage(1)` when cutting/clearing an entire page. |
| B. Arabic search | **BLOCKED** (no emulator/ADB) | **PASS** | Inspected `FileStore.nameMatches`, `indexOfIgnoreCase`, `snippet`, `isWithinContentSearchLimit`: Arabic strings preserve length under `Locale.ROOT`, snippets preserve surrogate pairs, and paginated-size documents (`>256 KB`, `<=2 MB`) remain content-searchable. Added 2 JVM tests in `SearchTest` (25/25 passing). |
| C. Lifecycle and SAF | **BLOCKED** (no emulator/ADB) | **PASS (source audit)** | Inspected `EditorActivity.saveSyncOnPause()` (`onPause`/`onDestroy`), `MainActivity.refresh()` (`isTreeAccessible` clearing `treeUri` and showing `folder_unavailable` + `btnPickFolder`), and error state preservation. Process-death durability before `onPause` and live SAF grant revocation remain runtime-unverified. |
| D. Accessibility | **BLOCKED** (no TalkBack/device) | **PARTIAL (8 gaps)** | Localized `contentDescription` present on `btnSearch`, `btnAdd`, `btnMore`, `btnBack`, `btnPagePrev`, `btnPageNext`; high-contrast palette in `values/colors.xml`. Gaps: `editor` lacks `hint`/`labelFor` (lint `LabelFor`); `btnFontDown`/`btnFontUp` use hardcoded `"A−"`/`"A+"` without `contentDescription` and `40dp` width; `btnMonospace`/`btnShare` are `44dp` and monospace toggle state is alpha-only; `btnPagePrev`/`btnPageNext` are `40dp` tall; `btnClearSearch` is `40dp`×`40dp`; Settings `−`/`+` lack `contentDescription`; rename dialog `EditText` lacks hint/description. |
| E. API 21 compatibility | **BLOCKED** (no API 21 AVD/device) | **PASS** | `minSdk 21`. SAF tree APIs (`ACTION_OPEN_DOCUMENT_TREE`, `DocumentsContract.*`), `StandardCharsets`, `Objects.equals`, `Theme.Material`, `VectorDrawable`, and `autoMirrored` are all API ≤21. API 33 `OnBackInvokedCallback` is guarded by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU` with `Object` field; `forceDarkAllowed` is isolated in `values-v29/`; `<adaptive-icon>` is isolated in `mipmap-anydpi-v26/` with `<vector>` fallback in `mipmap-anydpi/`. |
| F. Physical device | **BLOCKED** (no physical device) | — | No physical Android device attached in this environment. |

### Defect reproduced and fixed

- **Defect:** In `EditorActivity.movePage(int direction)`, cutting or clearing
  all text on the current page in paginated mode (`current` becomes `""`, so
  `flushPage()` leaves `pageEnd == pageStart`) and tapping Next (`direction = 1`)
  pushed `pageStart` onto `pageHistory` and then hit `nextStart == pageStart`
  and returned early without loading the remaining text at `pageStart`, leaving
  the editor blank and displaying an invalid page indicator (e.g. `Page 2 of 1`).
- **Fix:** Extracted `EditorActivity.PageBuffer` inside `EditorActivity.java`
  and updated `move(current, direction)` to reload the slice at `pageStart`
  when `direction > 0 && pageEnd == pageStart && pageStart < fullText.length()`
  without corrupting `history`.
- **Regression tests added:** 3 tests in `EditorActivityTest`
  (`cuttingEntireFirstPageAdvancesToRemainingContent`,
  `cuttingEntireMiddlePageKeepsHistoryConsistent`,
  `pastingLargeTextOnPageMergesAndPreservesSubsequentPages`) and 2 tests in
  `SearchTest` (`arabicSearchMatchesLargePaginatedSizedContent`,
  `arabicFilenameMatchTrimsQuery`).

### Post-fix build, test, and lint evidence

- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint`
- **Exit code:** `0` (`BUILD SUCCESSFUL`)
- **JVM tests:** **81 passed, 0 skipped, 0 failures, 0 errors** (`DebouncerTest` 6, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25)
- **Lint:** **0 errors, 15 warnings**
- **Artifacts:** `app/build/outputs/apk/debug/output-metadata.json` (`app-debug.apk`, signed with `debugConfig`), `app/build/outputs/apk/release/output-metadata.json` (`app-release-unsigned.apk`, **unsigned**), and `app-release.aab` (**unsigned**). Exact post-fix byte sizes and SHA-256 hashes were not measured because shell hashing/stat utilities are outside allowed commands in this container.
- **Installation/device testing:** Not installed or executed on an emulator or physical device in Phase 22R.

### Remaining blockers and personal-use readiness

- **Personal-use readiness verdict:** **NOT YET VERIFIED** — runtime clipboard round-trip, Arabic IME search input, process-death durability, live SAF permission revocation, TalkBack audit, API 21 runtime verification, and physical-device verification remain **BLOCKED**.
- **Release blockers:** unsigned release APK/AAB, incomplete device/API 21/accessibility verification, and owner-provided privacy policy / Play store assets.
- **Recommended next task:** Run the remaining runtime verification matrix (clipboard cut/copy/paste round-trip, Arabic IME search, live SAF permission revocation, process-death check, TalkBack traversal, and API 21 check) on a real ADB-connected emulator/physical device, then record exact artifact sizes/hashes and address owner release signing.

---

## 23. Phase 23 accessibility remediation and regression verification (2026-12-10)

**Status: PARTIAL.** All 8 source-level accessibility gaps identified in Phase 22R were remediated cleanly in pure Java and XML resources without adding dependencies, AndroidX/Material, network calls, or permissions. Live TalkBack, emulator, physical device, and API 21 runtime verification remain **BLOCKED** in this AI Studio Build container (`/app/applet`).

### Accessibility remediation summary

| # | Area | Source / JVM status | TalkBack runtime status | Changes & evidence |
| --- | --- | --- | --- | --- |
| 1 | Editor label/hint (`activity_editor.xml`) | **PASS** | **BLOCKED** | Kept `android:labelFor="@id/editor"` on `@id/title` and added fallback `android:text="@string/untitled"` (replaced at runtime by filename and `· Read-only` when read-only); omitted `android:hint` on `@id/editor` so TalkBack and lint avoid redundant/conflicting label+hint announcements (`LabelFor` warnings 2 → 0). |
| 2 | Editor font size buttons (`btnFontDown`, `btnFontUp`) | **PASS** | **BLOCKED** | Resized both to `48dp × 48dp`, added `clickable="true"`, `focusable="true"`, localized `contentDescription` (`font_size_decrease` / `font_size_increase` in `en` & `ar`), and `@string/font_down_symbol` / `@string/font_up_symbol` (`HardcodedText` warnings 2 → 0). |
| 3 | Monospace & Share targets (`btnMonospace`, `btnShare`) | **PASS** | **BLOCKED** | Resized both from `44dp × 44dp` to `48dp × 48dp` while preserving `@string/monospace` and `@string/share` descriptions. |
| 4 | Monospace toggle state (`EditorActivity.java`) | **PASS (source audit)** | **BLOCKED** | Attached a `View.AccessibilityDelegate` to `btnMonospace` setting `info.setCheckable(true)` and `info.setChecked(prefs != null && prefs.monospace())`, and updated `applyEditorStyle()` to call `btnMonospace.setSelected(monospace)` alongside `setAlpha(...)`. |
| 5 | Pagination controls (`btnPagePrev`, `btnPageNext`) | **PASS** | **BLOCKED** | Resized both from `48dp × 40dp` to `48dp × 48dp`; preserved `setEnabled(...)` in `updatePageBar()` and localized `page_prev` / `page_next` descriptions and `page_status` labels. |
| 6 | Search clear button (`btnClearSearch`) | **PASS** | **BLOCKED** | Resized from `40dp × 40dp` to `48dp × 48dp`; preserved `@string/clear_search` and `closeSearch()` behavior. |
| 7 | Settings dialog (`MainActivity.showSettings()`) | **PASS (source audit)** | **BLOCKED** | Added `contentDescription` (`font_size_decrease` / `font_size_increase`) to `minus`/`plus`, enforced 48dp minimum touch targets (`Math.round(48f * density)`) on `minus`/`plus` (`setMinimumWidth`/`Height`, `setMinWidth`/`Height`) and `radio`/`mono` (`setMinHeight`/`setMinimumHeight`), and enabled `View.ACCESSIBILITY_LIVE_REGION_POLITE` on `sizeValue`. |
| 8 | Rename dialog (`MainActivity.renameFile()`) | **PASS (source audit)** | **BLOCKED** | Added `input.setHint(R.string.file_name_hint)` matching `createFile()` while preserving pre-filled filename and cursor selection. |

### Regression, build, and lint evidence

- **Test suite added:** `app/src/test/java/com/txtme/app/AccessibilityResourcesTest.java` (4 tests checking bilingual EN/AR strings, `48dp` layout targets across `activity_editor.xml` and `activity_main.xml`, `labelFor`/`untitled` linkage, and `item_file.xml` icon description).
- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint`
- **Exit code:** `0` (`BUILD SUCCESSFUL`)
- **JVM tests:** **85 passed, 0 skipped, 0 failures, 0 errors** (`AccessibilityResourcesTest` 4, `DebouncerTest` 6, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25).
- **Lint:** **0 errors, 12 warnings** (down from 15: `HardcodedText` 2 → 0 and `LabelFor` 1 → 0; remaining warnings are preexisting `AndroidGradlePluginVersion` 1, `DataExtractionRules` 1, `Recycle` 2, `Overdraw` 3, `MonochromeLauncherIcon` 1, `Autofill` 2, `SetTextI18n` 2).
- **Artifacts:** `app/build/outputs/apk/debug/output-metadata.json` (`app-debug.apk`, signed with `debugConfig`), `app/build/outputs/apk/release/output-metadata.json` (`app-release-unsigned.apk`, **unsigned**), and `app-release.aab` (**unsigned**). Exact post-edit artifact byte sizes and SHA-256 hashes were `NOT TESTED` because stat/hashing shell commands are outside allowed container commands.
- **Permissions / dependencies:** 0 manifest permissions; JUnit 4 (`testImplementation` only); no AndroidX, Material, network, or signing changes.

### Remaining blockers and personal-use readiness

- **Personal-use readiness verdict:** **NOT YET VERIFIED** — TalkBack live traversal/announcements, clipboard cut/copy/paste round-trip, Arabic IME search, live SAF permission revocation, process-death durability, API 21 runtime verification, and physical-device verification remain **BLOCKED**.
- **Release blockers:** unsigned release APK/AAB, unverified runtime checks (including TalkBack and API 21), and owner-provided privacy policy / Play store assets.

---

## 24. Phase 24 Android runtime verification & remaining accessibility audit (2026-12-10)

**Status: PARTIAL (runtime Phases A–G BLOCKED; build/test/lint verified).**

### Baseline & project isolation

- **Project:** `txtme` (`com.txtme.app` / namespace `com.txtme.app`). No unrelated projects (`OpenHandBot`, `Zulti Predictor`, scraping/lottery artifacts) exist or were modified.
- **Workspace & Git:** `/app/applet` contains the Phase 23 source tree, 9 JVM test files (`85` tests), `signingConfigs.debugConfig` in `app/build.gradle`, and no `.git` or `.openhands/` directory (`Git state cannot be verified`).

### Environment discovery & emulator recovery

- **Environment verdict:** **Unavailable** for runtime execution in this AI Studio Build cloud container (build toolchain is present via Gradle/Android SDK compile target 36, while **ADB, Android emulator executable/AVD `txtme-api30`, API 21 system images, `/dev/kvm`/TCG host emulator control, TalkBack runtime, and physical USB/ADB devices are unavailable** to the agent environment).
- **Boot / Install / Launch:** Emulator booted `BLOCKED`; APK installed `BLOCKED`; app launched `BLOCKED`. No blind downloads of system images or destructive SDK changes were attempted.

### Runtime workstream summary (Phases A–I)

- **Phase A (TalkBack & accessibility):** **BLOCKED** at runtime (`TalkBack` unavailable). Source & JVM checks for all 8 Phase 23 items remain verified (`AccessibilityResourcesTest`, Lint 0 `LabelFor`/0 `HardcodedText`).
- **Phase B (Clipboard):** **BLOCKED** at runtime (no device/emulator). Source and `PageBuffer` JVM tests remain passing.
- **Phase C (Arabic search with real IME):** **BLOCKED** at runtime (no device/IME). `SearchTest` (25/25) and `SearchPerformanceTest` (2/2) remain passing.
- **Phase D (SAF & file integrity):** **BLOCKED** at runtime (no live document provider). `FileStoreTest` (21/21) and `FileStoreEdgeTest` (10/10) remain passing.
- **Phase E (Lifecycle & save durability):** **BLOCKED** at runtime; process-death durability before `onPause` cannot be claimed as verified (`NOT TESTED` / unverified). `DebouncerTest` (6/6) passes.
- **Phase F (API 21) & Phase G (Physical device):** **BLOCKED** (`minSdk 21` preserved; source-level API 21 audit retained).
- **Phase H (Defects & remediation):** No new defects reproduced in Phase 24; no production or test code modified.
- **Phase I (Build, tests, lint, artifacts):**
  - Command: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` → exit code `0` (`BUILD SUCCESSFUL`).
  - JVM tests: **85 passed, 0 skipped, 0 failures, 0 errors**.
  - Lint: **0 errors, 12 warnings**.
  - Manifest permissions: **0**; runtime dependencies: **0** (`junit:junit:4.13.2` test-only).
  - Artifact metadata: `app-debug.apk` (`com.txtme.app.debug`, `1.0.0-debug`, debug-signed via `debugConfig`), `app-release-unsigned.apk` (`com.txtme.app`, `1.0.0`, **unsigned**), `app-release.aab` (**unsigned**). Exact post-build byte sizes and SHA-256 hashes are `NOT TESTED` because stat/hashing shell commands are outside allowed container tools.

### Phase J — Readiness & verification matrix

| Area | Source | JVM | Emulator | Physical device | Verdict |
| --- | --- | --- | --- | --- | --- |
| Editor | PASS | PASS | PARTIAL (Phase 20–21 historical); BLOCKED (Phase 24) | BLOCKED | PARTIAL |
| Pagination | PASS | PASS | PARTIAL (Phase 20–21 historical); BLOCKED (Phase 24) | BLOCKED | PARTIAL |
| Clipboard | PARTIAL (`makeReadOnly` non-selectable) | PASS (`PageBuffer` merge) | NOT TESTED (Phase 21); BLOCKED (Phase 24) | BLOCKED | BLOCKED |
| Arabic search | PASS | PASS | PARTIAL (name/content EN query Phase 21; Arabic IME BLOCKED) | BLOCKED | PARTIAL |
| SAF | PASS | PASS | PARTIAL (grant/persist/loss Phase 19; revoke/move BLOCKED) | BLOCKED | PARTIAL |
| Lifecycle | PASS (process-death risk noted) | PASS (`DebouncerTest`) | PARTIAL (autosave/pause/force-stop Phase 19–21; kill during debounce NOT TESTED) | BLOCKED | PARTIAL |
| TalkBack | PASS (Phase 23 remediated) | PASS (`AccessibilityResourcesTest`) | BLOCKED (no TalkBack) | BLOCKED | BLOCKED |
| API 21 | PASS | PASS | BLOCKED (no API 21 AVD) | BLOCKED | BLOCKED |
| Large files | PASS | PASS | PASS (Phase 20–21 up to >5MB on API 30); BLOCKED (Phase 24) | BLOCKED | PARTIAL |
| UTF-8 / RTL | PASS | PASS | PASS (Phase 21 on API 30); BLOCKED (Phase 24) | BLOCKED | PARTIAL |
| Build artifacts | PASS | — | — | — | PARTIAL (build PASS; sizes/SHA-256 `NOT TESTED`; release **unsigned**) |

### Remaining blockers & personal-use readiness

- **Personal-use readiness verdict:** **NOT YET VERIFIED** — runtime execution of TalkBack, clipboard round-trip, Arabic IME search, live SAF grant revocation/move/delete, process-death save durability, API 21, and physical-device verification are **BLOCKED** in this container.
- **Release blockers:** unsigned release APK/AAB, unverified runtime verification items above, and owner-provided privacy policy / Play store assets.
- **Recommended next task:** Execute the Phase 24 runtime verification checklist (Phases A–G) on an external host with `adb`, TalkBack-enabled emulator/physical device, and an API 21 AVD/device, record artifact byte sizes and SHA-256 hashes, and then address owner release signing.

---

## 25. Phase 25 durable draft recovery and process-death protection (2026-12-10)

**Status: PARTIAL (implementation, JVM unit tests, build, and lint verified; Android device/emulator verification deferred).**

### Baseline and isolation

- **Project:** `txtme` (`com.txtme.app` / namespace `com.txtme.app`). No unrelated projects (`OpenHandBot`, `Zulti Predictor`, scraping/lottery artifacts) were accessed or modified.
- **Architecture:** Remains strictly 4 top-level Java classes (`MainActivity`, `EditorActivity`, `FileStore`, `Prefs`), 0 manifest permissions, 0 network calls, `minSdk 21`, and 0 runtime third-party dependencies.
- **Git state:** `NOT AVAILABLE` (`.git` metadata is absent in `/app/applet`). Pre-existing `debugConfig` in `app/build.gradle` was preserved.

### Draft recovery design & implementation

- **Storage location & isolation:** App-private internal storage (`context.getFilesDir()/drafts/<sha256(uri)>.draft`). Each draft header (`TXTMEDRAFT1`) stores hex-encoded `uri` and `displayName`, `baseSha256`, `baseModified`, `baseSize`, `savedAt`, followed by raw UTF-8 body bytes (`minSdk 21` compatible without `java.util.Base64` or `java.nio.file.Files`). `loadDraft(uri)` verifies exact `uri` equality.
- **Atomic writes & background debouncing:** `EditorActivity` triggers a `400 ms` `draftDebouncer` on edits and page switches, flushing paginated content (`PageBuffer.fullText`) and persisting atomically on single-threaded `draftExecutor` (`write .tmp` → `flush()` → `FileDescriptor.sync()` → `renameTo(.draft)`). Failed draft writes clean `.tmp` while preserving the last valid `.draft`.
- **Safe cleanup:** Successful SAF saves (`saveLatest` and `saveSyncOnPause`) only delete a draft via `deleteDraftIfTextMatches(uri, text)` when the written text matches the stored draft text; edits reverted to `lastSavedText` clear the obsolete draft; failed SAF writes retain the draft on disk.
- **Recovery flows (`EditorActivity.load()` & `MainActivity.onResume()`):**
  - `ALREADY_SYNCED`: deletes obsolete draft automatically without interrupting the user.
  - `RESTORE_CLEAN`: prompts `Restore` / `Discard` (or `Save copy` if read-only/oversized) and marks restored content `dirty = true` to autosave to SAF.
  - `CONFLICT_EXTERNAL_MODIFIED`: never overwrites external changes automatically; offers `Use draft`, `Save copy` (`ACTION_CREATE_DOCUMENT`), or `Discard`.
  - `SOURCE_UNAVAILABLE`: avoids finishing/crashing or discarding edits; offers `Save copy` (`ACTION_CREATE_DOCUMENT`), `View draft` (read-only + shareable), or `Discard`.
  - `MainActivity`: checks `draftStore.listDrafts()` off the main thread on startup/resume (skipping external `VIEW`/`EDIT`/`SEND` launches and repeating only once per session via `draftPromptShown`), cleans synced drafts, and offers `Open` / `Later` for pending drafts.

### Verification, tests, and build evidence

- **Tests added:** `app/src/test/java/com/txtme/app/DraftStoreTest.java` (8 tests covering UTF-8/metadata round-trips, recovery across recreated `DraftStore`, paginated `PageBuffer` >256 KB / long-line recovery, `SOURCE_UNAVAILABLE`, failed atomic `.tmp` write preserving prior valid draft, matching-only safe cleanup, `ALREADY_SYNCED`/`RESTORE_CLEAN`/`CONFLICT_EXTERNAL_MODIFIED` classification, and URI isolation/corruption resilience), plus 14 EN/AR recovery string checks added to `AccessibilityResourcesTest`.
- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` → exit code `0` (`BUILD SUCCESSFUL`); `compile_applet` → `Build succeeded`.
- **JVM tests:** **93 passed, 0 skipped, 0 failures, 0 errors** (`AccessibilityResourcesTest` 4, `DebouncerTest` 6, `DraftStoreTest` 8, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25).
- **Lint:** **0 errors, 12 warnings** (no new warnings introduced).
- **Manifest & dependencies:** 0 manifest permissions; 0 runtime dependencies (`junit:junit:4.13.2` test-only).
- **Artifacts:** `app-debug.apk` (`com.txtme.app.debug`, `1.0.0-debug`, signed with `debugConfig`), `app-release-unsigned.apk` (`com.txtme.app`, `1.0.0`, **unsigned**), and `app-release.aab` (**unsigned**). Exact post-edit APK/AAB byte sizes and SHA-256 hashes are `NOT TESTED` (stat/hashing shell commands unavailable under container tool rules).

### Deferred runtime checks & personal-use readiness

- **Deferred Android runtime verification:** Process kill during the 400 ms–2,000 ms window, reopening from launcher after kill, live SAF permission revocation/missing document recovery, `Save copy` via `ACTION_CREATE_DOCUMENT`, TalkBack traversal, clipboard cut/copy/paste round-trip, Arabic IME search, API 21 runtime, and physical device testing remain **UNVERIFIED / DEFERRED** until tested on an ADB-connected emulator or physical Android device.
- **Personal-use readiness verdict:** **NOT YET VERIFIED** (pending runtime execution on Android).

---

## 26. Phase 26 independent draft-recovery audit & reliability hardening (2026-12-10)

**Status: PARTIAL (independent audit, defect remediation, 101/101 JVM tests, build, and lint verified; Android device/emulator verification deferred).**

### Baseline and workspace isolation

- **Project:** `txtme` (`com.txtme.app` / namespace `com.txtme.app`) in `/app/applet`.
- **Git state:** `NOT AVAILABLE` (no `.git` directory). Pre-existing `debugConfig` signing configuration in `app/build.gradle` preserved.
- **Constraints upheld:** Pure Java, 4 top-level classes (`MainActivity`, `EditorActivity`, `FileStore`, `Prefs`), 0 manifest permissions, 0 network calls, `minSdk 21`, 0 runtime third-party dependencies.

### Independent audit findings & remediation

| # | Severity | Confirmed defect & source evidence | Smallest safe fix |
| --- | --- | --- | --- |
| 1 | **High** | `EditorActivity.saveSyncOnPause()` called `persistDraftAsync()` and later bumped `++draftGeneration` + `draftStore.deleteDraftIfTextMatches(...)` without mutual exclusion against `draftExecutor`'s `if (gen != draftGeneration)` check, allowing a preempted async draft write to resurrect a stale `.draft` after synchronous SAF save succeeded. | Extracted `EditorActivity.DraftCoordinator` synchronizing `generation` checks and `DraftStore` mutations under a shared `guard` lock (`onSyncSaveSuccess`, `writeIfCurrent`). |
| 2 | **High** | Inside `EditorActivity.saveSyncOnPause()`, if `store.write(uri, text)` failed (`IOException`), draft persistence had only been queued asynchronously on `draftExecutor`, leaving a window where process death after `onPause()` could lose edits typed within the 400 ms debounce window. | Added `DraftCoordinator.onSyncSaveFailure(buildDraft(uri, text))` inside the `catch` path of `saveSyncOnPause()` to synchronously persist and fsync the draft under `guard` while advancing `generation`. |
| 3 | **Medium** | `EditorActivity.load()` passed `loaded.text` to `DraftStore.evaluateRecovery(...)` without signaling `loaded.truncated == true` (>5 MB file preview), allowing an externally grown >5 MB file whose first 5 MB matched `draft.text` to be misclassified as `ALREADY_SYNCED` and deleted. | Overloaded `DraftStore.evaluateRecovery(..., boolean currentFileTruncated)` so `currentFileTruncated == true` never returns `ALREADY_SYNCED` or `RESTORE_CLEAN` and instead triggers `CONFLICT_EXTERNAL_MODIFIED`. |
| 4 | **Medium** | `MainActivity.checkPendingDraftsAsync()` posted the startup recovery `AlertDialog` checking only `isFinishing() || isDestroyed() || draftPromptShown`, risking dialog display after navigation paused `MainActivity`. `EditorActivity.load()` also re-opened `showUnavailableSourceDialog` after rotation while `REQ_SAVE_COPY` was pending (`pendingCopyText != null`) and `makeReadOnly()` queried dead URIs on the UI thread. | Tracked `resumed` across `MainActivity.onResume`/`onPause` and gated dialog presentation with `!resumed`; suppressed duplicate `showUnavailableSourceDialog` when `pendingCopyText != null` and used retained draft `displayName` in `makeReadOnly()`. |
| 5 | **Low** | Crashed writes leaving `<key>.tmp` files in `filesDir/drafts/` were ignored by `DraftStore.listDrafts()` and never reclaimed unless that exact URI was later rewritten or deleted. | Updated `DraftStore.listDrafts()` under `synchronized (lock)` to safely delete abandoned `.tmp` files (`saveDraft` holds the same `lock`, preventing interference with active writes). |

### Regression testing & build evidence

- **Tests added (`app/src/test/java/com/txtme/app/DraftStoreTest.java`, 16 total tests):**
  - `abandonedTempFilesAreCleanedByListDrafts`
  - `truncatedHeaderAndForgedInternalUriAreRejected`
  - `truncatedOversizedPreviewNeverAutoDeletesOrClaimsCleanRestore`
  - `rapidSuccessiveEditsKeepNewestAndSkipStaleGenerations`
  - `staleAsyncDraftCannotResurrectAfterSyncSaveSuccess`
  - `syncSaveFailurePersistsDraftEvenBeforeAsyncQueueRuns`
  - `completedSaveCleanupDoesNotDeleteNewerDraftFromConcurrentEdit`
  - `multiplePendingDraftsRemainIndependentlyRecoverable`
- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` → exit code `0` (`BUILD SUCCESSFUL`); `compile_applet` → `Build succeeded`.
- **JVM tests:** **101 passed, 0 skipped, 0 failures, 0 errors** (`AccessibilityResourcesTest` 4, `DebouncerTest` 6, `DraftStoreTest` 16, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25). Note: JVM tests validate serialization, ordering, coordination, and state logic; they do not prove Android process death or real SAF provider behavior.
- **Lint:** **0 errors, 12 warnings** (no new warnings).
- **Manifest & dependencies:** 0 manifest permissions; 0 runtime dependencies (`junit:junit:4.13.2` test-only).
- **Artifacts:** `app-debug.apk` (`com.txtme.app.debug`, `1.0.0-debug`, debug-signed via `debugConfig`), `app-release-unsigned.apk` (`com.txtme.app`, `1.0.0`, **unsigned**), and `app-release.aab` (**unsigned**). Exact post-edit artifact byte sizes and SHA-256 hashes are `NOT AVAILABLE` (stat/hashing shell commands unavailable under container rules).

### Remaining risks & deferred verification

- **Remaining architectural risks:** Edits typed within the 400 ms `draftDebouncer` window prior to `onPause()` still rely on `onPause()`/`saveSyncOnPause()` completing or process surviving 400 ms; external SAF `DocumentsProvider` write atomicity and transient provider latency remain runtime-dependent.
- **Deferred runtime checks:** Android 12 physical-device tests, real process termination during draft writes, TalkBack runtime verification, live SAF permission revocation and recovery, API 21 runtime testing, clipboard round-trip, Arabic IME search, and `Save copy` runtime behavior remain **UNVERIFIED / DEFERRED**.
- **Personal-use readiness:** **NOT YET VERIFIED**.

---

## 27. Phase 27 draft coordinator concurrency & recovery state-machine verification (2026-12-10)

**Status: PARTIAL (deterministic concurrency verification, targeted state-machine hardening, 109/109 JVM tests, build, and lint verified; Android device/emulator verification deferred).**

### Baseline and invariant verification

- **Project & isolation:** `txtme` (`com.txtme.app` / namespace `com.txtme.app`) in `/app/applet`; no unrelated projects touched; no `.git` metadata (`Git state: NOT AVAILABLE`); pre-existing `debugConfig` in `app/build.gradle` preserved.
- **Constraints upheld:** Pure Java, 4 top-level classes (`MainActivity`, `EditorActivity`, `FileStore`, `Prefs`), 0 manifest permissions, 0 network calls, `minSdk 21`, 0 runtime third-party dependencies.
- **Invariants verified against code & JVM tests:**
  1. Newer user edits always supersede older pending draft writes (both queue-ordered and multi-threaded `CountDownLatch`-gated interleavings).
  2. Completed `saveSyncOnPause` / `onSyncSaveSuccess` cannot have a stale async draft resurrected afterward.
  3. Failed synchronous SAF save (`onSyncSaveFailure`) persists the latest draft synchronously under `guard` and cannot be overwritten by older async tasks or pre-scheduled matching cleanups.
  4. `deleteDraftIfTextMatches` never deletes a draft whose text changed after the triggering SAF write.
  5. Paginated edits across multiple pages (`PageBuffer.move` forward/backward + surrogate pairs across `LARGE_PAGE_CHARS`) flush complete content before draft persistence or SAF save.
  6. Atomic `.tmp` -> `FD.sync()` -> `renameTo(.draft)` replacement preserves any existing valid draft on I/O failure.
  7. External modifications never silently overwrite user changes (`CONFLICT_EXTERNAL_MODIFIED`, including truncated `> 5 MB` previews).
  8. Unavailable SAF sources never drop recovered drafts (`SOURCE_UNAVAILABLE` retains draft until `Discard` or `Save copy` completes).
  9. Drafts stay isolated per URI without cross-URI corruption and tolerate malformed numeric metadata fields or corrupt headers.
  10. Every destructive recovery action (`Discard`, `Save copy` completion) is explicit and non-silent.

### Confirmed defects fixed

| # | Area | Confirmed defect | Minimal fix |
| --- | --- | --- | --- |
| 1 | `EditorActivity.DraftCoordinator.deleteIfMatchesAsync` | Matching async cleanup ran under `guard` without checking whether a newer coordinator event (`onSyncSaveFailure`, `saveAsync`, `deleteSync`, `onSyncSaveSuccess`) bumped `generation` after `deleteIfMatchesAsync` was scheduled, allowing a stale cleanup scheduled for `"v1"` to delete a failure-recovery draft with matching text `"v1"`. | Captured `expectedGen = generation` under `guard` (without bumping `generation` so concurrent newer `saveAsync` tasks are never invalidated) and skipped `deleteDraftIfTextMatches` if `expectedGen != generation` when executed. |
| 2 | `EditorActivity.onActivityResult` (`REQ_SAVE_COPY`) | Successful `Save copy` deleted the old URI's draft directly through `draftStore.deleteDraft` instead of `draftCoordinator.deleteSync`. | Routed `REQ_SAVE_COPY` cleanup through `draftCoordinator.deleteSync(oldUri.toString())` (with fallback to `draftStore.deleteDraft`) for strict serialization under `guard`. |
| 3 | `EditorActivity.load()` | Only `SOURCE_UNAVAILABLE` checked `pendingCopyText == null`; `RESTORE_CLEAN` and `CONFLICT_EXTERNAL_MODIFIED` could re-open a recovery dialog behind the system `ACTION_CREATE_DOCUMENT` picker after configuration rotation. | Added `&& pendingCopyText == null` guards to both `RESTORE_CLEAN` and `CONFLICT_EXTERNAL_MODIFIED` dialog launches. |

### Deterministic concurrency & state-machine tests added (`DraftStoreTest.java`, 24 total)

- **Scenario A (`concurrentEditOrderingWithLatchesPreservesLatestDraft`):** Two-thread `CountDownLatch` barrier pausing edit A before `writeIfCurrent` while edit B runs; verifies edit B wins.
- **Scenario B (`concurrentSyncSaveSuccessBlocksDelayedAsyncResurrectionWithLatches`):** `CountDownLatch`-gated pending async draft released after `onSyncSaveSuccess`; verifies no resurrection.
- **Scenario C (`concurrentSyncSaveFailurePreservesNewestDraftOverDelayedOlderWrite`):** Delayed older async write released after `onSyncSaveFailure`; verifies newest recoverable draft stays intact.
- **Scenario D (`staleCleanupScheduledBeforeSyncSaveFailureDoesNotDeleteRecoveryDraft`, `concurrentCleanupAndNewerEditWithLatchesPreservesNewerDraft`):** Proves both `onSyncSaveFailure` and `saveAsync("v2")` remain safe against queued `deleteIfMatchesAsync(uri, "v1")` under barrier interleaving.
- **Scenario E (`paginatedForwardBackwardEditsAndDraftPersistenceKeepAllContentIntact`):** Multi-page forward/backward `PageBuffer` edits across a surrogate-pair boundary + out-of-order queued draft snapshots; verifies exact full content and intact code point.
- **Scenario F (`recoveryStateMachineCoversTransitionsAndMalformedMetadata`):** Full `NONE` -> `RESTORE_CLEAN` -> `CONFLICT_EXTERNAL_MODIFIED` -> `SOURCE_UNAVAILABLE` -> `RESTORE_CLEAN` -> `ALREADY_SYNCED` -> `NONE` transitions plus malformed header numbers, empty `baseSha256`, and invalid hex fields.
- **Scenario G (`multipleDraftsCleanupAndSessionRecreationStayIsolated`):** Multiple drafts across `ALREADY_SYNCED` cleanup, explicit `deleteSync`, and `DraftStore` session recreation.

### Verification, build, and lint evidence

- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` -> exit code `0` (`BUILD SUCCESSFUL`); `compile_applet` -> `Build succeeded`.
- **JVM tests:** **109 passed, 0 skipped, 0 failures, 0 errors** (`AccessibilityResourcesTest` 4, `DebouncerTest` 6, `DraftStoreTest` 24, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25).
- **Lint:** **0 errors, 12 warnings** (unchanged baseline warnings).
- **Manifest & dependencies:** 0 permissions; 0 runtime dependencies (`junit:junit:4.13.2` test-only).
- **Artifacts:** `app-debug.apk` (`com.txtme.app.debug`, `1.0.0-debug`, signed with `debugConfig`), `app-release-unsigned.apk` (`com.txtme.app`, `1.0.0`, **unsigned**), `app-release.aab` (**unsigned**). Exact post-edit artifact byte sizes and SHA-256 hashes are `NOT AVAILABLE` (stat/hashing shell commands unavailable in container).

### Deferred runtime checks & personal-use readiness

- **Deferred Android runtime verification:** Android 12 physical device, actual OS process kill during draft writes, live SAF revocation/recovery, `Save copy` via `ACTION_CREATE_DOCUMENT`, TalkBack traversal, clipboard cut/copy/paste round-trip, Arabic IME search, API 21 runtime, and real activity recreation/lifecycle transitions remain **UNVERIFIED / DEFERRED**.
- **Personal-use readiness:** **NOT YET VERIFIED**.

---

## 28. Phase 28 draft persistence crash-consistency & fault-injection verification (2026-12-11)

**Status: PARTIAL (crash-consistency audit, narrow fault-injection coverage, 114/114 JVM tests, build, and lint verified; Android device/emulator verification deferred).**

### Baseline and isolation

- **Project & root:** `txtme` (`com.txtme.app` / namespace `com.txtme.app`) in `/app/applet`; no unrelated projects touched.
- **Git state:** `NOT AVAILABLE` (`.git` absent in `/app/applet`). Pre-existing `debugConfig` signing configuration in `app/build.gradle` preserved.
- **Draft format & write sequence:** `<key>.draft` (`key = sha256Hex(uri)`) containing `TXTMEDRAFT1` header (`uri`, `name` hex-encoded, `baseSha256`, `baseModified`, `baseSize`, `savedAt`), `---`, and raw UTF-8 body bytes; written via `<key>.tmp` -> `write(header)` -> `write(body)` -> `flush()` -> `FileDescriptor.sync()` (ignoring `SyncFailedException`) -> `renameTo(<key>.draft)`.

### Crash-consistency threat matrix (12 persistence boundaries)

| # | Boundary | Previous `.draft` survives? | New draft recoverable? | Corrupt/partial artifact mistaken as valid? | Guarantee level |
| --- | --- | --- | --- | --- | --- |
| 1 | Before `.tmp` creation (`mkdirs`/URI validation) | **Yes** (`.draft` untouched) | No (not yet written) | **No** | Guaranteed by implementation |
| 2 | During `.tmp` creation (`openTemp`) | **Yes** | No | **No** (`catch` removes `.tmp`) | Guaranteed (fault-tested in JVM) |
| 3 | During metadata header write | **Yes** | No | **No** (`.tmp` deleted; even if retained, ignored by `.tmp` extension & missing `---`) | Guaranteed (fault-tested in JVM) |
| 4 | During draft-body write | **Yes** | No | **No** (`.tmp` cleaned up or ignored by `listDrafts`/`loadDraft`) | Guaranteed (fault-tested in JVM) |
| 5 | During `flush()` | **Yes** | No | **No** | Guaranteed (fault-tested in JVM) |
| 6 | During `FileDescriptor.sync()` | **Yes** if non-`SyncFailedException` I/O error; **Replaced** if `SyncFailedException` is tolerated | Only if rename runs after `SyncFailedException` (not power-loss durable without fsync) | **No** | Implementation + filesystem `sync()` semantics |
| 7 | Before `rename` (`.tmp` complete) | **Yes** | No (stays `.tmp`, not auto-promoted) | **No** | Guaranteed for single-instance; concurrent separate `DraftStore` instances do not share `lock` |
| 8 | During or immediately after `rename` | **Yes** on `renameTo` `false` / atomic replacement failure | Depends on OS/FS directory-entry completion | Depends on POSIX same-directory atomic replacement in app-private storage | **Filesystem-dependent** (`File.renameTo` is not universally atomic/durable across all Android filesystems/power loss; no directory `fsync`) |
| 9 | After `rename` before caller observes return | **Replaced** by new `.draft` | **Yes** (for process kill once rename completes in kernel page cache; power loss remains FS/dir-sync dependent) | **No** | Implementation + OS page-cache / FS semantics |
| 10 | During stale `.tmp` cleanup | **Yes** (never deletes `.draft`) | Old `.draft` stays valid | **No** (`listDrafts` checks `.tmp` deletion cleanly) | Guaranteed (fault-tested in JVM) |
| 11 | Discovery while incomplete/forged files exist | **Yes** | Valid `.draft` only | **No** (`listDrafts` ignores `.tmp`/non-`.draft` and rejects `.draft` whose filename != `keyForUri(uri).draft`) | Guaranteed (fault-tested in JVM) |
| 12 | Recovery while metadata malformed/truncated | **Yes** (`.draft` read-only) | Truncated/corrupt/bad-hex rejected (`null`); malformed numeric fields fall back cleanly; empty `baseSha256` forces `CONFLICT_EXTERNAL_MODIFIED` | **No** | Guaranteed (fault-tested in JVM) |

### Defects found and fixed

1. **`DraftStore.listDrafts()` did not verify filename-to-URI hash integrity (`FileStore.java:752–757`):**
   - While `loadDraft(uri)` checked `uri.equals(draft.uri)`, `listDrafts()` accepted any `.draft` file whose internal header parsed. A forged, misplaced, or renamed `.draft` file could surface under `d.uri` in `MainActivity` even when `loadDraft(d.uri)` pointed to a different file hash.
   - **Fix:** Enforced `(keyForUri(d.uri) + DRAFT_EXT).equals(name)` inside `listDrafts()`.
2. **`DraftStore.deleteDraftIfTextMatches()` reported `true` even when file deletion failed (`FileStore.java:782–794`):**
   - `deleteDraftIfTextMatches` returned `true` without checking whether `target` actually disappeared from disk.
   - **Fix:** Returned `!draftFile(uri).exists()` under `lock` so failed cleanup returns `false` while leaving the draft intact for subsequent recovery.
3. **Deterministic fault-injection seam (`DraftStore.Ops`, `FileStore.java:617–663`):**
   - Added a narrow package-private 4-method `Ops` interface (`openTemp`, `sync`, `rename`, `delete`) inside `DraftStore` so JVM tests can deterministically fail every disk boundary without timing sleeps or altering release behavior.

### Remaining crash-consistency limitations

- **Parent directory `fsync` & `renameTo` semantics:** Android `java.io.File.renameTo` returns only a boolean without errno detail and does not `fsync` the parent `drafts/` directory (`minSdk 21` `FileOutputStream` cannot `fsync` a directory fd). While POSIX same-directory rename on internal storage (`ext4`/`f2fs`) protects `.draft` against mid-write process kills, OS power-loss durability of directory updates remains dependent on underlying Android filesystem/mount barriers.
- **Cross-instance lock scope:** `DraftStore.lock` synchronizes per `DraftStore` instance rather than globally by directory path (`MainActivity` and `EditorActivity` construct separate instances; normal Activity lifecycle transitions serialize `EditorActivity.onPause()` before `MainActivity.onResume()`, whereas split-screen simultaneous access across both activities is not cross-locked).
- **Header size limit:** `MAX_HEADER_BYTES = 16 * 1024`; headers exceeding 16 KB (only possible with unusually massive >8 KB URIs/names due to hex expansion) would fail header parsing and return `null`.

### Fault-injection & regression evidence

- **Tests added (`DraftStoreTest.java`, 29 total tests):**
  - `faultInjectionTempCreationAndHeaderWriteFailurePreservePreviousDraft`
  - `faultInjectionBodyWriteAndFlushFailurePreservePreviousDraft`
  - `faultInjectionSyncBehaviorAndRenameFailurePreserveValidDraft`
  - `incompleteTempFilesAndCleanupFailuresNeverLoseOrFabricateDrafts`
  - `forgedFilenameInvalidArtifactsAndEmptyDraftAreHandledSafely`
- **Command:** `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` -> exit code `0` (`BUILD SUCCESSFUL`); `compile_applet` -> `Build succeeded`.
- **JVM tests:** **114 passed, 0 skipped, 0 failures, 0 errors** (`AccessibilityResourcesTest` 4, `DebouncerTest` 6, `DraftStoreTest` 29, `EditorActivityTest` 8, `FileStoreEdgeTest` 10, `FileStoreTest` 21, `FontAndSharingTest` 4, `IntegrationTest` 5, `SearchPerformanceTest` 2, `SearchTest` 25).
- **Lint:** **0 errors, 12 warnings** (unchanged pre-existing baseline warnings).
- **Manifest & dependencies:** 0 manifest permissions (no `INTERNET`), 0 runtime third-party dependencies (`junit:junit:4.13.2` test-only), `minSdk 21`, `targetSdk 36`, `debugConfig` intact, release APK/AAB unsigned.
- **Artifacts:** `output-metadata.json` verified for `app-debug.apk` (`com.txtme.app.debug`, `1.0.0-debug`) and `app-release-unsigned.apk` (`com.txtme.app`, `1.0.0`, unsigned), plus `bundleRelease`; exact APK/AAB byte sizes and SHA-256 hashes are `NOT AVAILABLE` (binary outputs not exposed by container file listing and stat/hash shell commands unavailable).

### Deferred runtime checks & personal-use readiness

- **Deferred Android runtime checks:** Android 12 physical-device testing, emulator installation/runtime verification, actual Android OS process kill during draft writes, live SAF permission revocation, `Save copy` via system document picker, TalkBack runtime traversal, clipboard round-trip, Arabic IME search, and API 21 runtime testing.
- **Personal-use readiness:** **NOT YET VERIFIED**.








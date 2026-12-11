# AGENTS.md — txtme

ذاكرة المستودع للوكلاء. تُحدَّث عند تعلّم تفاصيل مهمة عن البناء أو البنية.

## ما هذا المشروع

تطبيق أندرويد صغير لملفات `.txt`، بكود Java خالص وبلا AndroidX/Material، هدفه أقل
حجم APK ممكن. الخطة الكاملة والحالة في `PLAN.md`.

## قرارات ثابتة

- اللغة: **Java** فقط (لا Kotlin).
- لا **AndroidX** ولا **Material**؛ واجهات النظام فقط (`Activity`, `ListView`,
  `EditText`, `AlertDialog`).
- **بلا صلاحيات** وبلا شبكة.
- `minSdk = 21`، المعرّف `com.txtme.app`.
- أربعة كلاسات فقط: `MainActivity`, `EditorActivity`, `FileStore`, `Prefs`.
- الوصول للملفات عبر **SAF** (`ACTION_OPEN_DOCUMENT_TREE` وغيرها).

## أوامر البناء

```bash
./gradlew :app:assembleDebug      # نسخة تصحيح
./gradlew :app:assembleRelease    # نسخة مُصغَّرة (R8)
./gradlew :app:testDebugUnitTest  # اختبارات JVM
./gradlew :app:lint               # فحص
```

حجم الـ APK: `app/build/outputs/apk/release/app-release*.apk`.

## بيئة التطوير

- JDK: 21 (OpenJDK 21.0.13)
- Gradle: 8.14.3 (عبر الغلاف)
- Android Gradle Plugin: 8.13.2
- Android SDK: `platforms;android-36`، `build-tools;36.0.0` (وAGP يجلب 35.0.0 تلقائيًا)
- `ANDROID_HOME`: `$HOME/android-sdk`
- `local.properties` يشير إلى `sdk.dir` (غير مُتعقَّب في Git)
- لا يوجد KVM في بيئة التنفيذ الحالية. تم توفير `emulator` + نظام `android-30;default;x86_64` + AVD `txtme-api30` وتشغيله بـ`-accel off` (TCG)؛ التحقق الفعلي جزئي على API 30، وليس على جهاز فعلي.

## ملاحظات

- بعد كل مرحلة: بناء `release` وتسجيل الحجم في `PLAN.md` و`AGENTS.md`.
- عند إنجاز قسم: تحديث حالته في `PLAN.md` (القسم + جدول المتابعة + سجل التقدّم).
- كلاس التخزين اسمه `FileStore` (وليس `Store`)؛ يحوي العمليات عبر SAF.
- لا توجد صلاحيات في المانيفست، ولا صلاحية إنترنت.
- اختبارات الوحدة في `app/src/test/java/com/txtme/app/` وتستخدم JUnit 4 (تبعية اختبار فقط، لا تدخل APK).
- المحرر (`EditorActivity`): حفظ تلقائي بمهلة 2000ms، كتابات متسلسلة عبر خيط واحد + قفل + `writeGeneration`، وحفظ متزامن عند `onPause`/`onDestroy`، وتحديث الحالة عند `onResume`.
- الملفات الكبيرة (TXTME-PHASE-20): وضع صفحات عند تجاوز النص 256KB أو أطول سطر 16KB؛ صفحة `LARGE_PAGE_CHARS=16K` لا تشطر surrogate؛ دمج الصفحة في `fullText` عند التنقل/الحفظ؛ شريط `Page X of Y`؛ عرض >5MB للقراءة فقط؛ لا تخطيط `EditText` لملف كامل.
- تحميل المحرر: حالة `Loading…` مرئية والمحرر معطّل حتى اكتمال التحميل؛ `exceedsEditableLimit(size, truncated)` يقرر القراءة فقط.
- فشل الحفظ المتزامن عند `onPause`/`onDestroy` يظهر كـ Toast مرة واحدة عبر `syncSaveFailureNotified`، حتى لو أُغلق النشاط.
- اختبارات UTF-8 تغطي 2/3/4 بايت وحد 5MB؛ اختبارات المحرر تغطي قرار حد 5MB.
- حد التحرير 5MB (`FileStore.MAX_EDITABLE_BYTES`)؛ الملفات الأكبر تُفتح للقراءة فقط بمعاينة أول 5MB، و`FileStore.readUtf8` يقصّ عند حد بايت سليم.
- مؤشر الحفظ في `activity_editor.xml` (`@id/status`): Saving / Saved / Could not save.
- البحث (`FileStore.search`): ملفات `.txt` فقط، عمق 3، محتوى ≤2MB، مقتطف ~160 حرفًا، نتائج الاسم أولًا ثم الأحدث، منع التكرار، وإلغاء عبر `Cancellation`.
- واجهة البحث (`MainActivity`): شريط بحث داخل الشاشة، تأخير 250ms، `ExecutorService` بخيط واحد، `loadGeneration` لمنع النتائج القديمة، وزر مسح.
- الخط: الحدود 10–32sp في `Prefs` مع `clampFontSize`؛ القيم المخزّنة غير الصالحة تُقصّ.
- المشاركة: `SHARE_MIME_TYPE=text/plain`، وحد `MAX_SHARE_TEXT_CHARS=100000`؛ الملف يُشارك بالـ URI عند تجاوز الحد.
- المظهر: شريط تنقل داكن في الوضع الفاتح، وForce Dark معطّل في `values-v29`، وإعادة إنشاء النشاط عند تغيّر المظهر المحدد.
- التكامل الخارجي: `ACTION_VIEW`/`ACTION_EDIT` يقبلان `text/*` أو نوعًا غير محدد ويرفضان غير النصي؛ `ACTION_EDIT` قابل للتحرير حسب `FileStore.canWrite`.
- `ACTION_SEND` يدعم `EXTRA_TEXT` كـ `CharSequence`، و`ClipData` (`getText`/`getHtmlText`)، و`EXTRA_STREAM`/`ClipData` URI عند غياب النص؛ النص له الأولوية عند وجود الاثنين.
- كتابة النص المشترك/إنشاء الملف غير متزامنة؛ مسار الشجرة يحذف الملف الذي أُنشئ عند فشل الكتابة، ومسار `ACTION_CREATE_DOCUMENT` لا يفتح ملفًا فارغًا عند الفشل.
- `pendingSharedText` يُحفظ عبر `onRetainNonConfigurationInstance` (وليس في `Bundle` لتجنّب حد Binder)، و`intentHandled` في `onSaveInstanceState` يمنع إعادة معالجة النية.
- اختبارات JVM الحالية: 114 (AccessibilityResourcesTest 4 + DebouncerTest 6 + DraftStoreTest 29 + EditorActivityTest 8 + FileStoreEdgeTest 10 + FileStoreTest 21 + FontAndSharingTest 4 + IntegrationTest 5 + SearchPerformanceTest 2 + SearchTest 25).
- Release: `minifyEnabled true`، `shrinkResources true`، `proguard-android-optimize.txt`، ولا قواعد keep إضافية؛ R8 full mode افتراضي في AGP 8.x. `mapping.txt`/`usage.txt`/`resources.txt`/`seeds.txt` تُنتَج.
- الحجم الحالي (TXTME-PHASE-20): debug 82,876 بايت؛ release unsigned 38,816 بايت؛ AAB 55,799 بايت؛ lint 0 أخطاء/15 تحذيرًا؛ 0 صلاحيات. القطعة الأولية debug 68,380 لم تكن قابلة لإعادة الإنتاج؛ إعادة البناء بنفس الموارد الأصلية أعطت 61,671، وهو خط الأساس السابق.
- أُزيلت موارد غير مستخدمة أكدها lint وغياب أي مرجع: `show_all`، `shared_title`، `divider_light`، `divider_dark`؛ release انخفض 40 بايت وdebug 373 بايت.
- `android.r8.optimizedResourceShrinking=true` وتعطيل R8 full mode رُفضا لأنهما زادا release (32 و244 بايت على التوالي).
- SDK: `compileSdk 36`، `targetSdk 36`، `minSdk 21`، AGP 8.13.2، Gradle 8.14.3، Java 17. وفق صفحة Play الرسمية، من 31 أغسطس 2026 يجب أن تستهدف التطبيقات الجديدة/التحديثات API 36+، والحالية 35+؛ targetSdk 36 يلبي ذلك.
- release غير موقّع (لا signing config)؛ debug موقّع بمفتاح Android Debug. Phase 6 device verification ما زال **UNVERIFIED**.
- إصلاح جودة (TXTME-PHASE-08): `FileStore.rename` يرمي `IOException` إذا أعاد `renameDocument` القيمة `null` (بدلاً من فشل صامت)، و`ic_back` أصبح `autoMirrored` لاتجاه RTL.
- `:app:bundleRelease` ينجح وينتج AAB غير موقّع (55,799 بايت في TXTME-PHASE-20)؛ لا `signingConfig` ولا keystore. release APK كان reproducible بايتًا ببايت عبر بناءين قبل Phase 20؛ لم يُعَد اختبار ذلك بعد تغييرات المحرر.
- محاكي API 30 (AVD `txtme-api30`، TCG بلا KVM) متاح عبر `$HOME/android-sdk/platform-tools/adb`؛ لا جهاز فعلي ولا API 21 ولا `androidTest`. قائمة التحقق اليدوي في `PLAN.md` (TXTME-PHASE-08/19/20).
- `docs/RELEASE.md` هو سجل تحضير الإصدار: الحقائق المتحقق منها، التحف، التوقيع، مسودة الخصوصية، قائمة المتجر، والقيود. الحالة **NOT READY FOR PLAY SUBMISSION**.
- تحف TXTME-PHASE-09: debug 61,397 بايت؛ release APK 37,008 بايت؛ AAB 53,044 بايت. Release APK/AAB **غير موقّعين**؛ لا `signingConfig` ولا keystore. SHA-256 وُثّق في `docs/RELEASE.md`، والتحف reproducible.
- تدقيق الخصوصية: 0 صلاحيات، لا `INTERNET`، لا شبكة/تحليلات/إعلانات/حسابات في المصدر أو التبعيات؛ التخزين محلي (SharedPreferences + SAF) والمشاركة عبر chooser بطلب المستخدم. المسودة تتطلب مراجعة المالك وسياسة خصوصية/Data Safety.
- لا جهاز فعلي/API 21/KVM/androidTest؛ محاكي API 30 متاح فقط. Phase 06 وRTL/SAF/Intent/المشاركة ما زالت **UNVERIFIED** على جهاز فعلي.
- TASK TXTME-PHASE-10 (2026-12-09): لا جهاز/AVD/KVM/androidTest؛ التحقق التشغيلي **BLOCKED/UNVERIFIED**. لا signingConfig/keystore/credentials؛ release APK/AAB غير موقّعين. أُضيفت أنماط keystore/خصائص التوقيع إلى `.gitignore` فقط، دون توليد مفاتيح. التحف الحالية: debug 61,397؛ release 37,008؛ AAB 53,044؛ 69/69 اختبارًا؛ lint 0/15؛ `docs/RELEASE.md` يحوي مصفوفة 41 فحصًا كلها UNVERIFIED.
- TASK TXTME-PHASE-11 (2026-12-09): فجوات توثيق الإصدار مسدودة في `docs/RELEASE.md` (حالات debug/unsigned/signed، أوامر التحقق، Play App Signing/التوقيع الذاتي، 41 فحصًا مجمّعًا، مصفوفة عوائق). أُضيف تحليل مفصّل لمخاطر `saveSyncOnPause` وفقد الحفظ عند موت العملية؛ لا تغيير سلوك/اختبارات. 69/69، lint 0/15، تحف ثابتة، جهاز/توقيع **BLOCKED**، Notion غير متاح.
- TASK TXTME-PHASE-12 (2026-12-09): لا جهاز ADB/emulator/AVD/KVM/androidTest؛ كل IDs A1–H3 في `docs/RELEASE.md` **UNVERIFIED** مع Actual result صريح. مخاطر الحفظ بقيت **code-inspected only**؛ لا تغيير كود/اختبارات. 69/69، lint 0/15، 0 صلاحيات. التحف الحالية: debug 61,397؛ release 37,080؛ AAB 53,117؛ release غير موقّع؛ reproducible عبر بناءين متتاليين. جاهزية الاستخدام الشخصي **NOT YET VERIFIED**؛ لا نشر/توقيع.
- TASK TXTME-PHASE-13 (2026-12-09): Debug APK عند `app/build/outputs/apk/debug/app-debug.apk`، 61,397 بايت، SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`، الحزمة `com.txtme.app.debug`، `1.0.0-debug`، موقّع `CN=Android Debug`، 0 صلاحيات. لا جهاز/AVD/KVM/androidTest؛ 41 فحصًا A1–H3 **UNVERIFIED**؛ التثبيت لم يُحاول. أُضيفت إلى `docs/RELEASE.md` حزمة تثبيت/أدلة/logcat/قياس حفظ للمالك. لا تغيير كود/اختبارات؛ لا نشر/توقيع.
- TASK TXTME-PHASE-14 (2026-12-09): لا جهاز؛ `adb devices -l` فارغ و`adb get-state` = no devices/emulators؛ لا emulator/AVD/KVM/androidTest. Debug APK 61,397، SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24`، الحزمة `com.txtme.app.debug`، `1.0.0-debug`، موقّع Debug، 0 صلاحيات؛ التثبيت لم يُحاول. 41 فحصًا A1–H3 **UNVERIFIED**؛ قياسات الحفظ غير منفذة؛ لا تغيير كود/اختبارات؛ لا نشر/توقيع. Notion غير متاح.
- TASK TXTME-PHASE-15 (2026-12-09): تدقيق مسار الحفظ: TextWatcher → Debouncer 2s → saveLatest → single-thread executor + writeLock + writeGeneration → FileStore.write (SAF)؛ onPause/onDestroy يحفظان متزامنًا؛ لا draft. 12 سيناريو في `docs/RELEASE.md` §7.4. لا عيب reproduced؛ المخاطر المحتملة: jank/ANR، فقدان عند موت العملية، كتابة جزئية، فقدان SAF. أُضيف اختبار `DebouncerTest.cancelThenRescheduleUsesFreshPendingRun`؛ 70/70. **لا تغيير سلوك إنتاجي**؛ لا drafts/executor/اعتماديات. الجهاز ما زال غير متاح؛ القياس مطلوب قبل أي إصلاح. Notion غير متاح.
- TASK TXTME-PHASE-16 (2026-12-09): 16-A جهاز **BLOCKED** (لا ADB/emulator/AVD/KVM/androidTest؛ 41 فحصًا UNVERIFIED)؛ 16-B تدقيق حفظ بلا عيب reproduced وبلا تغيير إنتاجي؛ 16-C أضاف اختبارَي `missingInputStreamIsReported` و`streamReadFailureIsPropagated` (72/72، لا تدّعي ContentResolver حقيقيًا)؛ 16-D 72/72، lint 0/15، 0 صلاحيات، Debug 61,397/Release 37,080/AAB 53,117 كما هي. لا تغيير `app/src/main`، لا drafts/executor/اعتماديات، لا نشر/توقيع. Notion غير متاح.
- TASK TXTME-PHASE-17 (2026-12-09): Debug APK identity verified: 61,397 bytes, SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24` (يطابق Phase 16)، `com.txtme.app.debug`، `1.0.0-debug`، minSdk 21/targetSdk 36، 0 صلاحيات، موقّع Debug. لا جهاز: `adb devices -l` فارغ و`adb get-state` = no devices/emulators؛ لا emulator/AVD/KVM/androidTest؛ التثبيت لم يُحاول. 41 فحصًا A1–H3 **UNVERIFIED/BLOCKED**؛ قياسات 100KB/1MB/3MB/5MB وlifecycle/SAF **غير منفذة**. لا عيب reproduced؛ **لا تغيير إنتاجي**. 72/72، lint 0/15؛ التحف كما هي. Notion غير متاح.
- TASK TXTME-PHASE-18 (2026-12-09): ADB 1.0.41/platform-tools 37.0.3 متاح، لكن `adb devices -l` فارغ و`adb get-state` = no devices/emulators؛ لا emulator/AVD/KVM/androidTest. Debug APK 61,397، SHA-256 `941e15000431d97469b14dab326f3a8609f87836753fb05c64fcb68b1f3afe24` مطابق Phase 17؛ `com.txtme.app.debug`، `1.0.0-debug`، minSdk 21/targetSdk 36، 0 صلاحيات، Debug signature. التثبيت لم يُحاول؛ 41 فحصًا **BLOCKED/UNVERIFIED**؛ قياسات 100KB/1MB/3MB/5MB وlifecycle/SAF **NOT TESTED**. لا عيب reproduced، لا تغيير إنتاجي/اختبارات. لم يُعد البناء الكامل بلا سبب؛ دليل 72/72 وlint 0/15 من Phase 17. Notion لم يُحدَّث.
- TASK TXTME-PHASE-19 (2026-12-09): **أول تحقق فعلي على محاكي** AVD `txtme-api30` (Android 11/API 30 x86_64، TCG بلا KVM). Fresh uninstall/install Success؛ MainActivity أُقلعت؛ SAF `/sdcard/txtme19` مُنح وبقي بعد force-stop/relaunch؛ إنشاء/تعديل/حفظ/إعادة فتح `test1.txt` ناجح؛ UTF-8 عربي/إنجليزي/إيموجي محفوظ؛ بحث الاسم/المحتوى/الاستعلام الفارغ ناجح؛ `ACTION_SEND` (`EXTRA_TEXT`) حفظ `note.txt`؛ فشل الحفظ أظهر `Could not save` مع بقاء النص؛ فقدان المجلد أظهر `Folder access was lost` بلا crash. القياسات: 100KB 5,491ms و1MB 6,293ms end-to-end (تشمل ADB/TGC؛ زمن الكتابة وحده غير مقاس). **محجوب:** 3MB/5MB أحدثا ANR/Input timeout؛ إعادة التسمية/الحذف ANR؛ >5MB/RTL/المظهر/الخط/المشاركة/VIEW/تكرار الاسم لم تُختبر. لا تغيير إنتاجي؛ 72/72، lint 0/15، التحف كما هي. الحكم **PARTIAL**، والاستخدام الشخصي **NOT YET VERIFIED**. `PLAN.md` و`docs/RELEASE.md` محدّثان؛ لا commit/push/توقيع.
- TASK TXTME-PHASE-20 (2026-12-09): أُصلح ANR الملفات الكبيرة بتحرير مُصفّح 16K وعتبة سطر 16K (أو حجم >256KB)، مع دمج الصفحة وحفظ خلفي. تحقق API 30: 5MB أحادي السطر 5,200,000→5,200,002 ومطابق للأصل بعد إزالة العلامة؛ 5MB حدّي 5,242,880→5,242,882؛ 3MB 3,145,728→3,145,730؛ 1MB؛ 100KB أحادي (7 صفحات) ومتعدد الأسطر (محرر عادي)؛ >5MB قراءة فقط؛ حفظ عند الخروج 5MB؛ تنقل صفحات؛ إعادة تسمية/حذف؛ لا ANR جديد بعد الإصلاح. 76/76 اختبارًا، lint 0/15، Debug 82,876 / Release 38,816 / AAB 55,799. يبقى جهاز فعلي/API 21 وRTL/المشاركة/التوقيع **NOT FULLY VERIFIED**؛ لا commit/push/توقيع.
- TASK TXTME-PHASE-21 (2026-12-09): تحقق انحدار موسّع على API 30 (ar-EG ثم en-US) شمل: قائمة/اسم عربي طويل، تحرير وحفظ تلقائي وفوري، مشاركة SMS مطابقة، VIEW صغير/كبير/مفقود، SEND عربي/إيموجي، قراءة فقط >5MB، حد 5MB، صفحات 40,011 حرفًا ودمج P1/P2، bidi 30 صفحة، إعادة تسمية/حذف/تكرار/ملف فارغ، فاتح/داكن/نظام، 10/14/16/32sp وخط ثابت محفوظ، بحث اسم/محتوى. لا تغيير كود/اختبارات. الحافظة (نسخ-لصق كامل) وTalkBack واستعلام بحث عربي عبر ADB **NOT TESTED/BLOCKED**؛ جهاز فعلي/API 21 والتوقيع **BLOCKED**. 76/76، lint 0/15، Debug 82,876 / Release 38,816 / AAB 55,799 بنفس بصمات Phase 20. `PLAN.md` و`docs/RELEASE.md` محدّثان؛ لا commit/push/توقيع.
- TASK TXTME-PHASE-22R (2026-12-10): استئناف التحقق في بيئة AI Studio (`/app/applet`، بلا `.git`، وبلا ADB/محاكي/جهاز فعلي، مع إبقاء `debugConfig` في `app/build.gradle`). تدقيق مصدري/JVM للحافظة والبحث العربي ودورة الحياة/SAF وإمكانية الوصول وتوافق API 21. أُصلح عيب مؤكد في `EditorActivity.PageBuffer` عند مسح/قص صفحة كاملة ثم الضغط على التالي (`pageEnd == pageStart`)؛ أُضيفت 5 اختبارات JVM (3 `EditorActivityTest` + 2 `SearchTest`). النتيجة: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` exit 0؛ **81/81** اختبارًا؛ lint **0/15**؛ تحف release غير موقّعة؛ فحوص التشغيل (الحافظة/البحث العربي العملي/دورة الحياة/SAF/TalkBack/API 21/الجهاز الفعلي) **BLOCKED**. الجاهزية الشخصية **NOT YET VERIFIED**؛ لا نشر/توقيع/تحديث Notion.
- TASK TXTME-PHASE-23 (2026-12-10): معالجة فجوات إمكانية الوصول الثماني من Phase 22R دون إضافة تبعيات أو صلاحيات: ربط `title` بـ `labelFor="@id/editor"` و`text="@string/untitled"` (وإزالة `hint` المتعارض)، وتوسيع أهداف اللمس في `activity_editor.xml` و`activity_main.xml` إلى `48dp×48dp` (`btnMonospace`, `btnShare`, `btnFontDown`, `btnFontUp`, `btnPagePrev`, `btnPageNext`, `btnClearSearch`)، واستبدال نصوص `"A−"`/`"A+"` بموارد `@string/` مع `contentDescription` ثنائية اللغة، وتعريف `AccessibilityDelegate` (`checkable`/`checked`) و`setSelected` على `btnMonospace`، وإضافة أوصاف صوتية و`minHeight`/`minWidth` (48dp) و`ACCESSIBILITY_LIVE_REGION_POLITE` في `MainActivity.showSettings()`، و`setHint(R.string.file_name_hint)` في `renameFile()`. أُضيفت 4 اختبارات في `AccessibilityResourcesTest`؛ البناء و**85/85** اختبارًا وlint **0 أخطاء / 12 تحذيرًا** (اختفى `LabelFor` و`HardcodedText`). التحقق الفعلي بـ TalkBack/محاكي/جهاز/API 21 والتوقيع **BLOCKED**؛ الجاهزية **NOT YET VERIFIED**.
- TASK TXTME-PHASE-24 (2026-12-10): تدقيق التحقق الفعلي على أندرويد: البيئة الحالية (AI Studio Build `/app/applet`، بلا `.git`، وبلا ADB أو محاكي `txtme-api30` أو KVM أو جهاز فعلي أو TalkBack) تمنع تشغيل المراحل A–G (`BLOCKED`). لم تُكتشف عيوب جديدة ولم تُعدّل ملفات التطبيق/الاختبار. تأكد البناء الكامل `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lint` (exit 0) و**85/85** اختبار JVM وlint **0 أخطاء / 12 تحذيرًا** و0 صلاحيات؛ أحجام وبصمات SHA-256 بعد التعديل غير مقاسة (`NOT TESTED`) لقيود أدوات الحاوية. الجاهزية الشخصية **NOT YET VERIFIED**؛ لا نشر/توقيع/تحديث Notion.
- TASK TXTME-PHASE-25 (2026-12-10): إضافة استرداد مسودات متين محليًا في تخزين التطبيق الخاص (`filesDir/drafts/<sha256(uri)>.draft`) داخل `FileStore.DraftStore` (بقاء 4 كلاسات رئيسية فقط: `MainActivity`, `EditorActivity`, `FileStore`, `Prefs`، وبلا صلاحيات أو شبكة أو تبعيات إضافية، وتوافق `minSdk 21`). كتابة ذرّية عبر `.tmp` + `FD.sync()` + `renameTo` بمهلة 400ms على `draftExecutor` مع `draftGeneration` ودمج الصفحات، وحذف المسودة فقط بعد نجاح كتابة SAF وطابق النص أو تراجع المستخدم للنص المحفوظ؛ والتعامل مع `ALREADY_SYNCED` و`RESTORE_CLEAN` و`CONFLICT_EXTERNAL_MODIFIED` (عدم الكتابة الفوقية التلقائية) و`SOURCE_UNAVAILABLE` (حفظ نسخة/عرض مسودة/تجاهل) وفحص المسودات المعلّقة عند تشغيل `MainActivity`. أُضيف `DraftStoreTest` (8 اختبارات) وتحقّق نصوص EN/AR في `AccessibilityResourcesTest`: **93/93** اختبار JVM، lint **0 أخطاء / 12 تحذيرًا**، بناء release/AAB ناجح (غير موقّعين؛ أحجام/SHA-256 غير مقاسة)، تحقق Android/موت العملية الفعلي مؤجّل (**DEFERRED/UNVERIFIED**)، والجاهزية الشخصية **NOT YET VERIFIED**؛ لا نشر/توقيع/تحديث Notion.
- TASK TXTME-PHASE-26 (2026-12-10): تدقيق مستقل وتقوية لاسترداد المسودات: اكتشاف وإصلاح 5 عيوب (High: سباق `saveSyncOnPause`/`persistDraftAsync` وبقاء مسودة شبحية عبر عزل `EditorActivity.DraftCoordinator` بقفل `guard`؛ High: عدم ضمان حفظ المسودة تزامنيًا عند فشل `saveSyncOnPause` فأصبح `onSyncSaveFailure` يحفظها فوريًا داخل `guard`؛ Medium: معاينة >5MB المبتورة `truncated=true` لم تعد تُصنَّف `ALREADY_SYNCED`؛ Medium: حراسة `resumed` في `MainActivity` ومنع حوار مكرر أثناء `Save copy` واستعلام URI ميت في `makeReadOnly`؛ Low: تنظيف `.tmp` اليتيمة داخل `DraftStore.listDrafts` تحت `lock`). أُضيفت 8 اختبارات في `DraftStoreTest` (**101/101** اختبار JVM)، lint **0 أخطاء / 12 تحذيرًا**، بناء debug/release/AAB ناجح، 0 صلاحيات؛ لا `.git`؛ التحقق الفعلي على Android/المحاكي/موت العملية ما زال مؤجّلًا؛ الجاهزية **NOT YET VERIFIED**.
- TASK TXTME-PHASE-27 (2026-12-10): تحقق مستقل لتزامن `EditorActivity.DraftCoordinator` وآلة حالات الاسترداد: إصلاح 3 حالات مؤكدة (`deleteIfMatchesAsync` يتحقق من `expectedGen == generation` تحت `guard` دون رفع `generation` لمنع حذف مسودة أنشأها `onSyncSaveFailure` أو تعديل لاحق، وتوجيه حذف مسودة `REQ_SAVE_COPY` عبر `draftCoordinator.deleteSync`, وتعميم `pendingCopyText == null` على `RESTORE_CLEAN`/`CONFLICT_EXTERNAL_MODIFIED` لمنع حوار مكرر أثناء تدوير الشاشة). أُضيفت 8 اختبارات حتمية في `DraftStoreTest` تشمل حواجز `CountDownLatch` متعددة الخيوط (`A`–`G`): **109/109** اختبار JVM (0 إخفاق/خطأ/تخطٍ)، lint **0 أخطاء / 12 تحذيرًا**، `assembleDebug`/`assembleRelease`/`bundleRelease` ناجحة، 0 صلاحيات؛ `.git` غير متاح؛ التحقق الفعلي على Android/المحاكي/موت العملية ما زال مؤجّلًا؛ الجاهزية الشخصية **NOT YET VERIFIED**.
- TASK TXTME-PHASE-28 (2026-12-11): تدقيق اتساق التحطم وحقن الأعطال لحفظ المسودات (`FileStore.DraftStore`): تحليل الحدود الاثني عشر في مسار الحفظ، وإضافة واجهة `DraftStore.Ops` الضيقة داخل الحزمة، وتطبيق تحقق تطابق اسم الملف مع `keyForUri(d.uri) + ".draft"` داخل `listDrafts()` ومنع عودة `true` من `deleteDraftIfTextMatches()` إذا بقي الملف على القرص عند فشل الحذف. أُضيفت 5 اختبارات حقن أعطال حتمية في `DraftStoreTest` تغطي فشل إنشاء `.tmp`، كتابة الترويسة، كتابة المتن، `flush`، `SyncFailedException` مقابل `IOException` في `sync`، فشل `rename`، بقاء `.tmp` اليتيمة، فشل الحذف، المسودة الفارغة، وتزوير اسم الملف؛ **114/114** اختبار JVM (0 إخفاق/خطأ/تخطٍ)، lint **0 أخطاء / 12 تحذيرًا**، البناء الكامل ناجح، 0 صلاحيات، `.git` غير متاح؛ قيود `renameTo` غير المضمونة مطلقًا عبر كل أنظمة ملفات Android/غياب `fsync` للدليل موثقة؛ التحقق الفعلي على الجهاز/المحاكي/موت العملية مؤجّل والجاهزية الشخصية **NOT YET VERIFIED**.


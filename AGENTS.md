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
- لا يوجد KVM في بيئة التنفيذ الحالية، لذا اختبار الجهاز/المحاكي غير متاح.

## ملاحظات

- بعد كل مرحلة: بناء `release` وتسجيل الحجم في `PLAN.md` و`AGENTS.md`.
- عند إنجاز قسم: تحديث حالته في `PLAN.md` (القسم + جدول المتابعة + سجل التقدّم).
- كلاس التخزين اسمه `FileStore` (وليس `Store`)؛ يحوي العمليات عبر SAF.
- لا توجد صلاحيات في المانيفست، ولا صلاحية إنترنت.
- اختبارات الوحدة في `app/src/test/java/com/txtme/app/` وتستخدم JUnit 4 (تبعية اختبار فقط، لا تدخل APK).
- المحرر (`EditorActivity`): حفظ تلقائي بمهلة 2000ms، كتابات متسلسلة عبر خيط واحد + قفل + `writeGeneration`، وحفظ متزامن عند `onPause`/`onDestroy`، وتحديث الحالة عند `onResume`.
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
- اختبارات JVM الحالية: 69 (FileStoreEdgeTest + IntegrationTest + EditorActivityTest + FontAndSharingTest + SearchTest + SearchPerformanceTest + FileStoreTest + DebouncerTest).
- Release: `minifyEnabled true`، `shrinkResources true`، `proguard-android-optimize.txt`، ولا قواعد keep إضافية؛ R8 full mode افتراضي في AGP 8.x. `mapping.txt`/`usage.txt`/`resources.txt`/`seeds.txt` تُنتَج.
- الحجم الحالي (TXTME-PHASE-08): debug 61,397 بايت؛ release unsigned 37,008 بايت؛ lint 0 أخطاء/15 تحذيرًا؛ 0 صلاحيات. القطعة الأولية debug 68,380 لم تكن قابلة لإعادة الإنتاج؛ إعادة البناء بنفس الموارد الأصلية أعطت 61,671، وهو خط الأساس المعتمد.
- أُزيلت موارد غير مستخدمة أكدها lint وغياب أي مرجع: `show_all`، `shared_title`، `divider_light`، `divider_dark`؛ release انخفض 40 بايت وdebug 373 بايت.
- `android.r8.optimizedResourceShrinking=true` وتعطيل R8 full mode رُفضا لأنهما زادا release (32 و244 بايت على التوالي).
- SDK: `compileSdk 36`، `targetSdk 36`، `minSdk 21`، AGP 8.13.2، Gradle 8.14.3، Java 17. وفق صفحة Play الرسمية، من 31 أغسطس 2026 يجب أن تستهدف التطبيقات الجديدة/التحديثات API 36+، والحالية 35+؛ targetSdk 36 يلبي ذلك.
- release غير موقّع (لا signing config)؛ debug موقّع بمفتاح Android Debug. Phase 6 device verification ما زال **UNVERIFIED**.
- إصلاح جودة (TXTME-PHASE-08): `FileStore.rename` يرمي `IOException` إذا أعاد `renameDocument` القيمة `null` (بدلاً من فشل صامت)، و`ic_back` أصبح `autoMirrored` لاتجاه RTL.
- `:app:bundleRelease` ينجح وينتج AAB غير موقّع (53,044 بايت)؛ لا `signingConfig` ولا keystore. release APK reproducible بايتًا ببايت عبر بناءين متتاليين (SHA-256 متطابق).
- لا ADB devices، ولا `emulator`/AVD، ولا `/dev/kvm`، ولا `androidTest`؛ لا يمكن إجراء تحقق جهاز. قائمة التحقق اليدوي في `PLAN.md` (TXTME-PHASE-08).
- `docs/RELEASE.md` هو سجل تحضير الإصدار: الحقائق المتحقق منها، التحف، التوقيع، مسودة الخصوصية، قائمة المتجر، والقيود. الحالة **NOT READY FOR PLAY SUBMISSION**.
- تحف TXTME-PHASE-09: debug 61,397 بايت؛ release APK 37,008 بايت؛ AAB 53,044 بايت. Release APK/AAB **غير موقّعين**؛ لا `signingConfig` ولا keystore. SHA-256 وُثّق في `docs/RELEASE.md`، والتحف reproducible.
- تدقيق الخصوصية: 0 صلاحيات، لا `INTERNET`، لا شبكة/تحليلات/إعلانات/حسابات في المصدر أو التبعيات؛ التخزين محلي (SharedPreferences + SAF) والمشاركة عبر chooser بطلب المستخدم. المسودة تتطلب مراجعة المالك وسياسة خصوصية/Data Safety.
- لا جهاز/AVD/KVM/androidTest؛ Phase 06 وRTL/SAF/Intent ما زالت **UNVERIFIED**.
- TASK TXTME-PHASE-10 (2026-12-09): لا جهاز/AVD/KVM/androidTest؛ التحقق التشغيلي **BLOCKED/UNVERIFIED**. لا signingConfig/keystore/credentials؛ release APK/AAB غير موقّعين. أُضيفت أنماط keystore/خصائص التوقيع إلى `.gitignore` فقط، دون توليد مفاتيح. التحف الحالية: debug 61,397؛ release 37,008؛ AAB 53,044؛ 69/69 اختبارًا؛ lint 0/15؛ `docs/RELEASE.md` يحوي مصفوفة 41 فحصًا كلها UNVERIFIED.
- TASK TXTME-PHASE-11 (2026-12-09): فجوات توثيق الإصدار مسدودة في `docs/RELEASE.md` (حالات debug/unsigned/signed، أوامر التحقق، Play App Signing/التوقيع الذاتي، 41 فحصًا مجمّعًا، مصفوفة عوائق). أُضيف تحليل مفصّل لمخاطر `saveSyncOnPause` وفقد الحفظ عند موت العملية؛ لا تغيير سلوك/اختبارات. 69/69، lint 0/15، تحف ثابتة، جهاز/توقيع **BLOCKED**، Notion غير متاح.

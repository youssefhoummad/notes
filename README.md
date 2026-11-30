# ملاحظات (Notes)

تطبيق ملاحظات مستقل، بلا إنترنت وبلا تتبع: ملاحظات ومهام مع تصنيفات، ثيمات، خطوط، مشاركة نصوص من التطبيقات الأخرى، وسلة محذوفات تستعيد العناصر خلال 30 يومًا.

## البناء

1. ثبّت Android SDK (platform 34 + build-tools 34.0.0) و JDK 17، و Gradle 8.2.1.
2. أنشئ ملف local.properties فيه: sdk.dir=/path/to/android-sdk
3. للبناء الموقّع: ضع notes3.keystore في جذر المشروع وأنشئ ملف key.properties فيه:
   storeFile=../notes3.keystore
   storePassword=...
   keyAlias=notes3
   keyPassword=...
   (كلا الملفين مستثنيان من Git)
4. نفّذ: gradle assembleRelease

الحزمة: com.temzit.notes — الإصدار 1.65 (versionCode 68)، targetSdk 34.
الصلاحيات: RECORD_AUDIO فقط (للتسجيل الصوتي). لا توجد صلاحية INTERNET.
الأنواع: ملاحظة (نص، صور، صوت، رسم، قوائم داخلية) / مهمة (عنوان + عناصر فقط).

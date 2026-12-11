# حافظهٔ پروژهٔ پِرسی (Purrsi) — یادداشت کاری

آخرین به‌روزرسانی: ۲۰ قوس ۱۴۰۵ (۱۱ دسامبر ۲۰۲۶)
نسخهٔ جاری: ۱.۴.۱ (versionCode 16)
شاخهٔ کاری: `dev`؛ کار بصری ۱.۵.۰ روی PR #61 (`feature/1.5.0-experience-overhaul`)

> **توجه:** این فایل از نسخهٔ ۱.۳.۲ عقب مانده بود. اعداد و فهرست فایل‌ها
> به‌روز شد. برای تاریخچهٔ دقیق تغییرها `CHANGELOG.md` و `docs/releases/`
> را ببینید؛ برای نقشهٔ کد `docs/ARCHITECTURE.md`.

---

## ۱. پروژه چیست

- اپ اندروید **پِرسی (Purrsi)**: دستیار هوشمند با گربهٔ متحرک روی «جزیرهٔ پویا» کنار دوربین.
- زبان: **فارسی (دری) و انگلیسی**.
- کلید Gemini مال خود کاربر است. حساب کاربری، سرور اختصاصی، تبلیغ و ردیابی ندارد.
- Kotlin + Jetpack Compose. `minSdk 26` (اندروید ۸ به بالا)، `targetSdk 36`.
- مجوز: MIT.
- اپ دوم برای تست: پوشهٔ `tester/` با نسخهٔ ۱.۲.۰ (versionCode 3).

## ۲. قواعد کار (مهم)

- کاربر **فارسی** می‌خواهد. پاسخ کوتاه، ساده و مستقیم.
- **build و تست روی GitHub Actions** انجام می‌شود، نه روی ماشین مجازی. روی VM جاوا و Android SDK نیست.
- شاخه‌ها:
  - `dev` = در حال توسعه. با هر push بیلد و تست اجرا می‌شود.
  - `main` = تست‌شده. merge فقط از `dev` به `main` و فقط وقتی تست‌ها سبز باشند.
  - انتشار = تگ `vX.Y.Z` روی `main`.
- **CI حالا روی PR ها هم بیلد می‌زند** (قبلاً فقط push روی `dev`/`main`). PR ها
  debug-signed بیلد می‌شوند و هرگز منتشر نمی‌شوند.
- `tools/check_version_bump.py` سه قاعده دارد:
  1. `versionCode` باید از همهٔ تگ‌های منتشرشده بزرگ‌تر باشد.
  2. روی تگ، نام تگ باید `v` + `versionName` باشد.
  3. کامیت تگ‌خورده باید روی `main` باشد. انتشار از `dev` ممنوع است.
- کاربر APK را در Google Drive می‌خواهد تا خودش روی گوشی تست کند.
- تم فعال گوشی کاربر: **NOTHING** (تک‌رنگ، سوییچ‌های قرمز).

## ۳. وضعیت فعلی

### کامیت‌های اخیر (از قدیم به جدید)

| کامیت | کار |
|---|---|
| `df5ef63` | بلندتر کردن پنل بازشدهٔ جزیره (۲۰۸ → ۲۳۲dp) |
| `e744935` | مرتب‌کردن تنظیمات: چیپ‌های پرش در FlowRow، اسلایدر، گرید مدل و صدا، کمد لباس سه ستونه |
| `79c6511` | جزیره: سه فعالیت هم‌زمان، دکمه‌های تایمر و چراغ، باتری هنگام شارژ، لرزش |
| `96f3912` | رسپانسیو کامل: `DexResponsive.kt`، عرض محتوا و شیت‌ها، گریدهای تطبیقی، حباب چت |
| (این دور) | نسخه ۱.۳.۲ + این فایل حافظه |

### جزیرهٔ پویا — چه دارد

- فعالیت اصلی (قرص) + دو حباب کنارش: تا **سه فعالیت زنده هم‌زمان** (مثل iOS 27).
- حالت‌ها: چت صوتی، مدیا، تمرکز، اذان، تسبیح، تایمر/کرنومتر، مسیریابی، دانلود، زیرنویس، ضبط، بازی، رویداد، بازشده.
- پنل بازشده سه ردیف دکمه دارد: صدا/فرمان/تمرکز/ظاهر، برو تو/رقص/حرکت/نشون بده، و تایمر ۱/۵/۱۰ دقیقه + چراغ.
- وقتی گوشی شارژ می‌شود، جزیرهٔ بسته «⚡۸۵٪» نشان می‌دهد.
- هر ضربه روی جزیره و هر دکمه یک تیک لرزشی می‌دهد.
- ارتفاع پنل بازشده ۲۶۸dp؛ در صفحهٔ کوتاه (`compactExpanded`) ۲۳۶dp.

### رسپانسیو — چه دارد

- فایل `app/src/main/java/com/purrsi/ui/DexResponsive.kt`:
  - `DexWindow(width, height, fontScale)` با `widthClass` (COMPACT زیر ۶۰۰dp، MEDIUM زیر ۸۴۰dp، EXPANDED بالاتر).
  - `contentMaxWidth` (۷۶۰dp), `pagePadding`, `sheetPadding`, `sheetMaxWidth` (۷۲۰dp), `bubbleMaxWidth()`.
  - `LocalDexWindow` و `ProvideDexWindow { }`.
- `ProvideDexWindow` در `MainActivity.setContent` دور کل اپ است.
- صفحهٔ اصلی وسط‌چین و محدود به عرض خوانا؛ تنظیمات، استودیو و انتخاب تم هم محدود و وسط‌چین.
- گریدها: مدل‌ها و صداها ۲ ستون روی گوشی و ۳ ستون روی تبلت؛ کمد لباس ۳ و روی تبلت ۴؛ کارت‌های تم ۲ و روی تبلت ۳.
- روی گوشی معمولی همهٔ عددها با قبل یکی است، پس ظاهر گوشی عوض نمی‌شود.

### تأیید

- CI برای `df5ef63` سبز (run `48489757650`)، `e744935` سبز (`48493160034`)، `79c6511` سبز (`48498444156`)، `96f3912` سبز (`48502153590`).
- **۱۱ دسامبر ۲۰۲۶:** تقسیم `MainActivity.kt` (۲٬۹۵۵ → ۱٬۷۲۱ خط) با CI سبز
  (run `48771950471`) — بیلد release + کل تست Robolectric + امضا.
- `tools/check_no_emoji.py` قبل از هر کامیت سبز بود.
- هیچ تست تازه‌ای برای این تغییرها نوشته نشد؛ تأیید با CI و مقایسهٔ ابعاد.
- ظاهر تغییرها روی گوشی توسط دستیار دیده نشده. کاربر باید تست کند.

## ۳.۵ وضعیت بدهی فنی (۱۱ دسامبر ۲۰۲۶)

- `MainActivity.kt`: ۲٬۹۵۵ → **۱٬۷۲۱** خط (انجام شد).
- `NotchOverlayService.kt`: **۳٬۷۷۷** خط — هنوز دست‌نخورده. سه تکه دارد:
  `OverlayLifecycleOwner` (خط ۱۰۰)، `NotchOverlayService` (خط ۱۲۷)،
  `IslandTouchFrame` (خط ۳٬۶۵۸). دو کلاس آخر بی‌خطر قابل انتقال‌اند؛
  کلاس اصلی یک کلاس است و بدون تبدیل به extension/partial قابل شکستن نیست.
- `GeminiLiveClient.kt`: ۱٬۹۷۶ خط — دست‌نخورده.
- `PurrsiActionExecutor.kt`: ۱٬۸۲۰ خط — `object` تنهاست، دست‌نخورده.

## ۴. کارهای باز (TODO)

1. کاربر APK را نصب و این‌ها را چک کند: دو حباب کنار جزیره، ردیف تایمر و چراغ، نمایش باتری هنگام شارژ، حالت افقی، تنظیمات روی صفحهٔ بزرگ.
2. **«ناهماهنگی رنگ» تم NOTHING** هنوز مشخص نشده. منتظر توضیح کاربر.
   - نکته: `IslandGreen` در تم NOTHING سفید است. رنگ طلایی قاب جزیره از `IslandSpec` می‌آید.
3. نسخه ۱.۳.۲ منتشر شد؛ باید در Releases گیت‌هاب دیده شود.

## ۵. فایل‌های کلیدی

- `app/src/main/java/com/purrsi/ui/DexResponsive.kt` — اندازهٔ پنجره و همهٔ عددهای رسپانسیو.
- `app/src/main/java/com/purrsi/ui/DynamicIslandNotchBar.kt` — قرص، حباب‌ها (`IslandBubble`)، پنل بازشده (`ExpandedIsland`)، دکمه‌ها (`IslandTile`, `QuickTimerTile`).
- `app/src/main/java/com/purrsi/ui/DexIslandModel.kt` — `primaryMode`، `secondaryMode`، `tertiaryMode`، `sizeFor`، `focusProgress`.
- `app/src/main/java/com/purrsi/feature/island/DexTimers.kt` — تایمر و کرنومتر (`DexTimers.start(context, ms)`).
- `app/src/main/java/com/purrsi/actions/PurrsiActionExecutor.kt` — `toggleTorchDirect(context)` و `isTorchCurrentlyOn`.
- `app/src/main/java/com/purrsi/feature/settings/DexSettingsSheet.kt` — تنظیمات، گرید `gridCols`.
- `app/src/main/java/com/purrsi/feature/settings/DexWardrobe.kt` — کمد لباس، `cols`.
- `app/src/main/java/com/purrsi/ui/skin/DexSkinPicker.kt` — تم‌ها و جزیره، `gridCols`.
- `app/src/main/java/com/purrsi/ui/PurrsiStudioSheet.kt` — استودیو.
- `app/src/main/java/com/purrsi/MainActivity.kt` — ریشهٔ اپ، تب‌ها، `dexWin`.
  (کامپوزبل‌های کمکی از این فایل جدا شدند: `ui/MainToolbar.kt`،
  `ui/StageHosts.kt`، `ui/VoiceStages.kt`، `ui/ChatConsoleStage.kt`.)
- `app/build.gradle.kts` — `versionCode` و `versionName`.
- `.github/workflows/android-ci.yml` — «Android Release CI & OTA Publisher»، حدود ۷ تا ۸ دقیقه.
- `tools/check_no_emoji.py` — قبل از هر کامیت.
- `tools/check_version_bump.py` — قواعد نسخه و تگ.

## ۶. دستورهای عملی

### push و بررسی CI
1. `git add` فقط فایل‌های همین تغییر، بعد `git commit` روی `dev`.
2. `cloud_git push` (همیشه HEAD را می‌فرستد).
3. صبر ۷ تا ۸ دقیقه.
4. بررسی CI با `GITHUB_LIST_WORKFLOW_RUNS_FOR_A_REPOSITORY` با `head_sha` کامل از `git rev-parse HEAD`.

### انتشار نسخه
1. `versionCode` را یکی بالا و `versionName` را عوض کن.
2. روی `dev` کامیت و push، صبر تا CI سبز.
3. `git checkout main`، `git merge dev`، push به `main`.
4. `git tag vX.Y.Z` روی `main` و push تگ.
5. `tools/check_version_bump.py` روی تگ اجرا می‌شود و باید سبز باشد.

### گرفتن APK از CI و گذاشتن در Drive
1. artifact: `Purrsi-v1.3.1-Signed-per-ABI` (نامش با نسخه عوض می‌شود).
2. `GITHUB_DOWNLOAD_AN_ARTIFACT`، لینک `s3url`، بعد `curl` و `unzip`.
3. آپلود به `https://tmpfiles.org/api/v1/upload`.
4. صفحهٔ `tmpfiles.org/<id>/<file>` را بگیر و لینک واقعی `/dl/<عدد>.<hash>/...` را از HTML استخراج کن. لینک `/dl/<id>/<file>` مستقیم کار نمی‌کند.
5. `GOOGLEDRIVE_UPLOAD_FROM_URL` در پوشهٔ `1fflL6sAnBQOaD77_bRegWp78tlUggnGo`.
6. `GOOGLEDRIVE_TRASH_FILE` روی فایل قبلی.

### حساب‌ها و شناسه‌ها
- GitHub: `github_suety-azured` — مخزن `omar-sakhavat/purrsi`.
- Google Drive: `googledrive_macaw-facula`.
- پوشهٔ QA در Drive: `1fflL6sAnBQOaD77_bRegWp78tlUggnGo` (نام: Purrsi QA).

## ۷. یادداشت‌های دیگر

- صفحهٔ تنظیمات: ردیف Tavily دکمهٔ «ذخیره» قرمز دارد و «تنظیمات پیشرفته شبکه» پایین آن است.
- لیست صداهای پرسی ۱۷ مورد دارد.
- محدودیت محیط: دستورها حداکثر ۵ دقیقه. کارهای طولانی را در پس‌زمینه با فایل log اجرا کن.
- چک‌پوینت‌ها `node_modules` و build output را نگه نمی‌دارند. بعد از restore دوباره نصب کن.
- `qa-apk/`, `qa-out/`, `qa2/`, `qa3/` در ریشهٔ پروژه فایل‌های موقت QA هستند و کامیت نمی‌شوند.

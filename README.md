# ChatJSON Exporter

**[دانلود مستقیم APK نسخهٔ ۱٫۰٫۰](https://github.com/morteza-code-lab/ChatJSON-Exporter/raw/refs/heads/main/downloads/ChatJSON-Exporter-1.0.0.apk)** · [SHA-256](downloads/ChatJSON-Exporter-1.0.0.apk.sha256) · [Releases](https://github.com/morteza-code-lab/ChatJSON-Exporter/releases)

اپلیکیشن رایگان و مستقل برای تبدیل لینک اشتراک عمومی ChatGPT به JSON روی Android 9 و بالاتر. برنامه فارسی و انگلیسی است و بدون ورود به حساب، کلید API، افزونه، روت، پرداخت و تبلیغ کار می‌کند. این پروژه وابسته به OpenAI نیست.

[ساختار JSON](docs/JSON.md) · [نمونهٔ استاندارد](docs/sample.json) · [نمونهٔ خام](docs/sample.raw.json) · [گزیده از صفحهٔ عمومی](docs/public-excerpt.json) · [آزمون‌ها و محدودیت‌ها](docs/LIMITATIONS.md) · [MIT](LICENSE)

<p>
<img src="docs/home-fa.png" width="220" alt="استخراج مکالمه در حالت تاریک">
<img src="docs/privacy-fa.png" width="220" alt="اطلاع‌رسانی پیش از استخراج">
<img src="docs/home-en.png" width="220" alt="English light theme">
</p>

## نصب و استفاده

1. فایل APK را از منبع مورد اعتماد بگیرید. مقدار SHA-256 آن را با فایل تحویل‌شده مقایسه کنید. روی گوشی فایل را باز کنید و در صورت درخواست سیستم، نصب از همان منبع را مجاز کنید. بعد از نصب می‌توانید این مجوز را بردارید.
2. در ChatGPT لینک اشتراک مکالمه را بسازید و در منوی اشتراک اندروید **ChatJSON Exporter** را انتخاب کنید. اگر فقط گزینهٔ کپی لینک در دسترس است، لینک را در برنامه بچسبانید. نشانی خصوصی `/c/…` کار نمی‌کند.
3. «استخراج JSON» را بزنید و پیام حریم خصوصی را بخوانید. برنامه بعد از تأیید شما صفحه را مستقیم از ChatGPT می‌گیرد. تا پایان خواندن صفحه می‌توانید عملیات را لغو کنید.
4. تعداد و ترتیب پیام‌ها را در پیش‌نمایش ببینید. نسخهٔ استاندارد برای پردازش مناسب است. نسخهٔ خام در صورت دسترسی، ساختار عمومی اصلی مکالمه را نگه می‌دارد. اگر برنامه نشانه‌ای از ناقص بودن ببیند، تا وقتی هشدار را تأیید نکنید امکان خروجی گرفتن ندارید.
5. با «ذخیرهٔ JSON» مقصد را در انتخاب‌گر اندروید تعیین کنید. برای ماندن داده روی گوشی، یک پوشهٔ محلی انتخاب کنید. همچنین می‌توانید فایل را به برنامهٔ دیگری بفرستید یا JSON را کپی کنید.
6. در تاریخچه روی یک فایل بزنید تا بدون اینترنت باز شود. جست‌وجو، تغییر نام و حذف روی نسخه‌های خصوصی برنامه کار می‌کنند. نسخه‌هایی که قبلاً در مقصد دیگری ذخیره شده‌اند مستقل‌اند. در تنظیمات می‌توانید زبان، ظاهر و نگهداری تاریخچه را تغییر دهید.

لینک عمومی ممکن است تنها شامل یک پاسخ باشد. هر کس که لینک عمومی را دارد می‌تواند محتوای منتشرشده را بخواند. فقط از لینک‌هایی استفاده کنید که مجاز به پردازش آن‌ها هستید. [راهنمای اشتراک‌گذاری OpenAI](https://help.openai.com/en/articles/7925741-sharing-conversations-and-scheduled-tasks-in-chatgpt)

## Installation and development

ChatJSON Exporter reads user-supplied public share pages directly over HTTPS. Share a link as plain text from ChatGPT or paste it, confirm export, review the messages, then save via Android’s system picker, share the JSON file or copy its text. Turn history off in Settings to skip future private archives. Previously saved files remain until you delete them. No account login, external browser or API key is required.

The universal APK supports ARM64, ARMv7 and x86 emulators. Use JDK 17, Android SDK 35, build tools 34.0.0 and the included Gradle 8.10.2 wrapper. The first build needs internet access to Google Maven and Maven Central. Set `ANDROID_HOME` to the SDK root or create an untracked `local.properties` with `sdk.dir`. Use a Unix shell from the repository root or use `gradlew.bat` on Windows.

```sh
sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools"
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds use the local Android debug key. Release builds enable R8 and resource shrinking. To produce an installable release, create a private keystore once, save it securely outside the checkout and enter the same store and key password when prompted. Use the same key for upgrades.

```sh
export CHATJSON_STORE="$HOME/chatjson.p12"
keytool -genkeypair -keystore "$CHATJSON_STORE" -alias chatjson -keyalg RSA -keysize 3072 -validity 12500
read -rs -p "Signing password " CHATJSON_PASSWORD
export CHATJSON_PASSWORD
./gradlew assembleRelease
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose app/build/outputs/apk/release/app-release.apk
unset CHATJSON_PASSWORD
```

The signing step requires both variables. Without a configured keystore, `assembleRelease` produces an unsigned build. Different signing certificates cannot overwrite the same installed package. Save any needed history before uninstalling. A debug install or a newly generated signing key will generally require uninstalling a previously signed APK.

### Tests

`./gradlew testDebugUnitTest` runs parser, network simulation, private archive and Robolectric tests. Android tests target API 28 and 35. The first run downloads the instrumented Android jars. The live network tests and external fixture comparison are opt-in. Supply an authorized public link and/or a local directory containing only downloaded ChatGPT mobile share HTML pages. The fixture comparison writes JSON next to each HTML file. Keep personal files outside the repository.

```sh
./gradlew testDebugUnitTest -Dshare.test.link='https://chatgpt.com/share/68388f15-0b6c-8013-b787-f92cefa56ab8'
./gradlew testDebugUnitTest -Dshare.test.dir="$HOME/chatjson-public-fixtures"
./gradlew testDebugUnitTest --tests '*DocumentationTest' -Dshare.test.example="$PWD/docs"
```

To exercise the receiving activity with a public link on an attached device, run the following command and check that the URL appears without a download. Network access starts only after confirmation.

```sh
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT https://chatgpt.com/share/68388f15-0b6c-8013-b787-f92cefa56ab8 -p dev.chatjson.exporter
```

### Components

| Source | Responsibility |
|---|---|
| `Transport.kt` | Allowlisted links, direct document request, transfer and cancellation |
| `Extractor.kt`, `Markdown.kt` | Streaming HTML parser, source selection, content preservation, derived indexes |
| `Archive.kt`, `JsonFileProvider.kt` | Local archive, staged UTF-8 output, SAF, read grants |
| `ExportModel.kt` | Operation lifecycle, preferences, warnings, history |
| `MainActivity.kt`, `Exporter.kt` | Share Intents, Material 3 screens, theme and language |
| `app/src/test` | Automated tests and a documentation-only bilingual fixture |

### Continuous integration

The [Android workflow](.github/workflows/android.yml) produces a signed debug APK on pushes to main, pull requests and manual runs. With `CHATJSON_STORE_BASE64` and `CHATJSON_PASSWORD` set in repository secrets, trusted main-branch runs also sign and verify a release. The first secret holds the base64-encoded keystore with alias `chatjson`. Keep private keys and exports out of Git. Artifacts stay in Actions and the workflow does not publish to any store.

Project code is MIT-licensed. AndroidX, Kotlin, Gradle and Gson remain under their respective licenses, including Apache 2.0. jsoup uses the MIT license. Conversation content and trademarks belong to their respective owners.

The separate [Publish signed APK](.github/workflows/publish-apk.yml) workflow runs manually from main. It checks the SHA-256 and signing certificate of the APK in `downloads/` before publishing it and its checksum to an existing version tag. It does not need the private signing key.

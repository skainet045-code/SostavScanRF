# СоставСкан: Е-шки и Аллергены (`SostavScanRF`)

Offline-first Android MVP на Kotlin, Jetpack Compose Material 3, CameraX, Google ML Kit Text Recognition и Tesseract OCR.

## Что реализовано

- CameraX Preview + ImageAnalysis, локальное распознавание кадров на устройстве, пауза/заморозка последнего превью, зум 1–5× и вспышка.
- Русский/кириллический OCR через Tesseract LSTM (`rus`) с увеличением небольшого текста, переводом в оттенки серого и повышением контраста; ML Kit используется только для извлечения E-кодов, чтобы не подмешивать ошибочно распознанную латиницу в русский текст. Tesseract обрабатывает и кадры камеры, и фото из галереи.
- Выбор фото через Android Photo Picker (`PickVisualMedia`) и локальная обработка изображения.
- Цветовая индикация найденных компонентов (зелёный / янтарный / красный), bottom sheet результатов и карточка справочника.
- Локальная база из **188** записей: E-добавки, сахара, основные аллергены и распространённые масла.
- Нормализация E/Е, разделителей E-кода, русские синонимы и осторожный fuzzy-match для небольших OCR-опечаток.
- Профили детского контроля, халяль (включая явное обнаружение свинины и её производных в составе), без добавленного сахара, веган и аллергены; настройки и история сохраняются локально в SharedPreferences.
- История сканирований, белый/чёрный список и удаление записей.
- Unit-тесты для IngredientMatcher и OCR-объединения, включая латинскую/кириллическую E, синонимы и фильтры.
- GitHub Actions: debug assemble, unit tests, lint и release APK. РуStore signing включается при наличии четырёх secrets.

## Русский OCR и модель

ML Kit Text Recognition 16.0.1 распознаёт латинский алфавит и не заявляет русский язык. Поэтому в приложение добавлен второй полностью офлайн-движок Tesseract (`cz.adaptech.tesseract4android:tesseract4android:4.9.0`) с официальной быстрой LSTM-моделью `rus.traineddata` из [tesseract-ocr/tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast). Модель скачивается на этапе сборки и упаковывается в APK; во время работы приложения сеть не нужна. Tesseract обрабатывает кадры камеры и выбранные изображения. ML Kit оставлен только для распознавания латинских E-кодов и их координат; прочие результаты латинского OCR отбрасываются, чтобы не загрязнять русский текст ложными словами. Текст, найденный Tesseract, передаётся в matcher, но без покоординатных рамок в текущем MVP.

Для локальной сборки сначала скачайте модель:

```bash
mkdir -p app/src/main/assets/tessdata
curl -L --fail https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/rus.traineddata \
  -o app/src/main/assets/tessdata/rus.traineddata
```

GitHub Actions делает этот шаг автоматически перед Gradle-сборкой. Модель Tesseract распространяется отдельно от исходного кода движка; см. [официальный репозиторий моделей и сведения о лицензировании](https://github.com/tesseract-ocr/tessdata_fast).

## Приватность

- В `AndroidManifest.xml` нет запрашиваемого `INTERNET`: manifest-merger директива дополнительно удаляет это разрешение, если его попытается добавить транзитивная библиотека. GitHub Actions проверяет разрешения уже собранного APK через `aapt`.
- Нет рекламных/аналитических SDK.
- Оба OCR-движка выполняются на устройстве; история и настройки хранятся локально.
- Для сборки нужны сетевые зависимости Gradle на этапе разработки/CI, но установленное приложение не обращается в сеть.

## Сборка локально

Требуется JDK 21 и Android SDK Platform 35. Скрипты `gradlew` / `gradlew.bat` загружают закреплённый Gradle 8.10.2 в пользовательский кэш при первом запуске и проверяют официальный SHA-256 дистрибутива (в среде сборки нужен доступ к `services.gradle.org`). Версии проекта: AGP 8.7.3, Kotlin 2.1.20, CameraX 1.4.1.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleRelease
```

Без секретов РуStore релизный APK собирается с debug-ключом (для тестирования, не публикации). Для реальной подписи добавьте GitHub repository secrets:

- `RUSTORE_KEYSTORE_BASE64` — base64 содержимое keystore `.jks`;
- `RUSTORE_STORE_PASSWORD`;
- `RUSTORE_KEY_ALIAS`;
- `RUSTORE_KEY_PASSWORD`.

Workflow создаёт `keystore/rustore.jks` на время job и использует его для release signing. Не коммитьте keystore или пароли в репозиторий.

## Дерево

```text
SostavScanRF/
├── .github/workflows/android.yml
├── app/
│   ├── src/main/assets/additives_db.json
│   ├── src/main/java/ru/sostavscan/rf/ocr/OfflineRussianOcr.kt
│   ├── src/main/java/ru/sostavscan/rf/
│   ├── src/main/res/
│   └── src/test/java/ru/sostavscan/rf/data/IngredientMatcherTest.kt
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── gradlew
└── gradlew.bat
```

## Методология каталога

Статусы LOW/MEDIUM/HIGH и флаги `kidsSafe`, `isHalal`, `isVegan`, `hasSugar`, `isAllergen` — информационная эвристика, а не медицинское заключение или религиозная сертификация. Для E471, E472, E470 и других добавок с возможным разным сырьём статусы выставлены консервативно: реальный источник надо уточнять у изготовителя. Уровень «опасности» не является рейтингом токсичности и не учитывает дозу.

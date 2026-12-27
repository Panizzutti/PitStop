# Build PitStop

To try the app, [install the signed APK](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk). No developer account or personal server is needed. The QR in the [README](../README.md) points directly to the same file. On a computer you can verify the downloaded version against the checked-out commit with these commands.

```sh
(cd downloads && sha256sum -c PitStop.apk.sha256)
apksigner verify --verbose --print-certs downloads/PitStop.apk
```

## Android project

Open the repository root in Android Studio or use the Gradle wrapper. The first build fetches dependencies from Google Maven, Maven Central and the Gradle plugin portal. Use JDK 21, the Android SDK with platform **37.2**, platform tools and build tools **37.0.0**. Set `ANDROID_HOME` to your SDK directory or configure it in Android Studio. The build targets Android 17 (API 37) and supports Android 8 (API 26) and later.

```sh
./gradlew --version
./gradlew :mobile:assembleDebug
./gradlew :mobile:testDebugUnitTest :mobile:lintDebug
adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
```

On Windows, run `gradlew.bat`. The debug installation has the suffix `.debug` and a separate database. Use the app's JSON export and restore to move your garage. A fresh debug build will have an empty log.

The module uses Android Gradle Plugin 9.5.3 with built-in Kotlin, Kotlin 2.5.0 compiler plugins, Jetpack Compose and Material 3. The wrapper pins Gradle 9.9.4 and validates its distribution checksum. Android release builds use R8. One APK contains the offline Latin OCR libraries for arm64-v8a, armeabi-v7a, x86 and x86_64.

### Release builds

```sh
./gradlew :mobile:assembleRelease
apksigner sign --ks /private/path/your-release-store.p12 \
  --out /private/path/PitStop.apk \
  mobile/build/outputs/apk/release/mobile-release-unsigned.apk
apksigner verify --verbose --print-certs /private/path/PitStop.apk
zipalign -c -P 16 4 /private/path/PitStop.apk
```

Use your own signing key and let the signing tool prompt for credentials. Keep the private key, passwords and all real logs outside the repository. Android requires the original signing identity for updates. Back up your garage before uninstalling a build signed with a different key. Maintainers should increase `versionCode` on subsequent releases and regenerate `downloads/PitStop.apk.sha256` from the signed binary.

## Source layout

| Area | Entry points |
| --- | --- |
| Local log, consumption, expenses, import and sync | [data](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/data) |
| Seven-segment pump and odometer readings | [Segments.java](../mobile/src/main/java/io/github/panizzutti/pitstop/data/Segments.java) and [Scanner.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/data/Scanner.kt) |
| Station directory, price matches, timed photo windows and review queue | [stops](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/stops) |
| ELM327 transport, supported sensor decoding and recordings | [obd](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd) |
| Italian and English screens | [ui](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/ui) |
| Go service, web viewer and reverse proxy example | [server](../server/README.md) |

## Checking changes

[Android tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop) include native-graphics Compose tests with Robolectric API 37, SQLite round trips, interrupted stop recovery, mixed fuel and odometer handling, ambiguous prices, CSV import/export, sync conflicts and a loopback TCP responder that fragments ELM frames. The standard test suite uses synthetic data. To capture demo screens, set `PITSTOP_SCREENSHOTS` to an existing absolute output directory and run the test task with `--rerun-tasks`.

Two additional tests run if `PITSTOP_FIXTURES` points to a directory **outside** this repository containing the following files.

- `pump-test.png` is a photograph of a seven-segment fuel pump displaying the total, quantity and unit price on three rows.
- `pump-values.csv` contains just the three expected decimal values in that order, for example `59.73,32.48,1.839`.
- [sample-file.csv](https://www.fuel.io/attachments/sample-file.csv) is the example Fuelio export.
- [anagrafica_impianti_attivi.csv](https://www.mimit.gov.it/images/exportCSV/anagrafica_impianti_attivi.csv) and [prezzo_alle_8.csv](https://www.mimit.gov.it/images/exportCSV/prezzo_alle_8.csv) should come from the same [MIMIT publication](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti).

```sh
PITSTOP_FIXTURES=/private/path/fixtures ./gradlew :mobile:testDebugUnitTest --rerun-tasks
(cd server && go test -count=1 ./... && go vet ./...)
```

### Simulate a Wi-Fi adapter

Run the [ELM simulator](../tools/elm_simulator.py) on your development machine with Python 3.9 or newer.

```sh
python3 tools/elm_simulator.py
```

Open PitStop in a standard Android emulator and add a **test** vehicle outside demo mode. Go to **OBD-II → Connect adapter → Wi-Fi**, enter `10.0.2.2` and port `35000`, then connect. This emulator address maps to the computer's loopback interface. The script only listens on loopback. Expect changing RPM, a simulated P0420 code and a sample odometer starting at 84,000 km. End recording, inspect session history and stop the simulator with Ctrl+C. These readings are saved in the selected test vehicle like any other recording.

### Device checks

- Add a vehicle and try a receipt, pump and total odometer photo. Verify each field and decimal separator before saving.
- With a test vehicle, enable detection while stationary. Check the ongoing notification. Open a manual window, take one photo per fuel and one of the total odometer in the system camera. Tap **Finish now**, verify saved lines or open the review queue, then stop monitoring. Repeat with the screen locked during the wait. Selected photo access alone cannot read future shots.
- For OBD, connect while parked. Verify the adapter, supported PIDs, dashboard readings and stored codes against the vehicle. Stop recording, reopen the history and export the samples. BLE profiles currently recognized are FFE0, FFF0, Nordic UART, 18F0 and FF00 with their expected serial characteristics. Some adapters use proprietary profiles.
- Verify cloud analysis only with non-sensitive test data and a configured private server. Automatic photo monitoring uses local models only. Gemini Nano availability is device-specific.
- Check **More → Import & export** by restoring a JSON backup into a separate test installation. Only restore after verifying that replacing its current records is safe.

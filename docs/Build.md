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

The module uses Android Gradle Plugin 9.5.3 with built-in Kotlin, Kotlin 2.5.0 compiler plugins, Jetpack Compose and Material 3. The wrapper pins Gradle 9.9.4 and validates its distribution checksum. Android release builds use R8. One APK contains the offline Latin OCR and MapLibre Native OpenGL libraries for arm64-v8a, armeabi-v7a, x86 and x86_64. The map uses an [embedded style](../mobile/src/main/assets/map.json), [OpenFreeMap vector tiles](https://openfreemap.org/quick_start/) and the [OpenMapTiles schema](https://openmaptiles.org/schema/). A browser or the Google Maps app handles driving directions. Registering a Maps SDK key is unnecessary.

### Release builds

```sh
./gradlew :mobile:assembleRelease
apksigner sign --ks /private/path/your-release-store.p12 \
  --out /private/path/PitStop.apk \
  mobile/build/outputs/apk/release/mobile-release-unsigned.apk
apksigner verify --verbose --print-certs /private/path/PitStop.apk
zipalign -c -P 16 4 /private/path/PitStop.apk
sh tools/check_ocr.sh /private/path/PitStop.apk
```

The [release check](../tools/check_ocr.sh) uses `apkanalyzer` from the Android SDK command-line tools. It checks the packaged manifest and DEX files for the ML Kit classes and constructors loaded through reflection. Run the scanner samples on a device as well.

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

To rebuild the standalone Linux server packages, run [`sh tools/package_server.sh`](../tools/package_server.sh) at the repository root with Go, GNU tar and sha256sum. The script runs the Go tests and writes the archives and their SHA-256 file under `downloads/`.

### Scanner samples

Save these synthetic JPEGs on a phone. Choose **Explore demo → +**. Select the scan type indicated below, choose a photo, then tap **Read on device**. When the result looks correct, tap **Use these values**. You can scan the odometer into the same draft as the receipt.

| Photo | Scan type | Expected result |
| --- | --- | --- |
| [Receipt](samples/receipt.jpg) | Pump / receipt | Gasolio, 20 L at €2.099/L, €41.98 |
| [Pump A](samples/pump-a.jpg) | Pump / receipt | 20 L at €2.099/L, €41.98 |
| [Pump B](samples/pump-b.jpg) | Pump / receipt | 20 L at €2.079/L, €41.58 |
| [Odometer](samples/odometer.jpg) | Odometer | 85,394 km |

The two pump displays have no fuel labels. Product matches depend on station and date. The receipt and Pump A depict the same purchase. For a two-product test use A, B and the odometer. Downloads are excluded from background scanning. To test that flow, photograph the sample displays from another screen during an active window using a test vehicle.

These are the results from the signed app on an Android 9 emulator. The last screenshot shows both scans applied to one entry. The separate OBD suggestion came from a simulated drive.

<p align="center">
  <img src="screens/receipt.webp" width="31%" alt="On-device OCR reading a sample receipt for 20 litres of Gasolio">
  <img src="screens/odometer.webp" width="31%" alt="On-device OCR reading a total of 85,394 km">
  <img src="screens/draft.webp" width="31%" alt="Draft retaining both the purchase and the odometer reading">
</p>

### Simulate a Wi-Fi adapter

Run the [ELM simulator](../tools/elm_simulator.py) on your development machine with Python 3.9 or newer.

```sh
python3 tools/elm_simulator.py
```

Open PitStop in a standard Android emulator and add a **test** vehicle outside demo mode. Go to **OBD-II → Connect adapter → Wi-Fi**, enter `10.0.2.2` and port `35000`, then connect. This emulator address maps to the computer's loopback interface. The script only listens on loopback. Expect changing RPM, a simulated P0420 code and a sample odometer starting at 84,000 km. End recording, inspect session history and stop the simulator with Ctrl+C. These readings are saved in the selected test vehicle like any other recording.

### Testing the optional filter profile in 1.1

```sh
python3 tools/elm_simulator.py --grandland
```

Select the **Grandland X · 1.5 BlueHDi** read-only profile on the test vehicle before connecting. Verify the DPF view shows an initial 12.50 g of soot and 45 mbar pressure difference. The simulated odometer comes from the fallback DID. The simulator also sends fragmented fuel counter responses. Read [Grandland.md](Grandland.md) for the diagnostic addresses, formulae and public references. This exercise cannot validate your vehicle's ECU.

The [consumption tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/ConsumptionTest.kt) cover same-tank top-ups, missing entries, changes to historical purchases, first-interval estimates, overlapping GPS and OBD, trip computer totals and lifetime counter rollback. The [filter tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/FilterTest.kt) check addresses, frame lengths, units, supported bits, unavailable parameters and adapter reset. The [station tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StationBoardTest.kt) cover combined prices and town or street searches.

For a reproducible blend test, open the demo and select **HVO & diesel**. Replace the amount with 40 L. At 30%, expect 12.00 L HVO and 28.00 L diesel. Use **Find a station → Mix 30/70**, tap a station, then choose **Use both prices**. Review and save the two quantities. Check both share a station and close a single interval. Leave the demo to discard the simulated changes.

Version 1.2.0 passed all 73 Android tests with the private fixtures present. A build from the published sources can run 71 tests and skips the two that need external fixtures. The following checks used signed builds from the 1.1 and 1.2 series on Android emulators.

| Check | Result |
| --- | --- |
| Upgrade an existing 1.0.1 garage | The test vehicle remained available on Android 9 and 17. |
| Filter MIMIT offers in Torino | Both versions showed €2.029/L HVO, then €2.050/L for the mix. Tapping the price opened that station and its calculator. |
| Disconnect mobile data and Wi-Fi on Android 9 | The cached list found station 55690. A local test intercepted the Google Maps intent and verified the station coordinates and driving mode. |
| Start a GPS trip on Android 9 | A simulated 155 m drive in the background saved timed distances without coordinates. |
| Select the receipt and odometer samples on Android 9 | Both local scans populated the same draft with 20 L, €41.98 and 85,394 km. |
| Connect to the synthetic ECU | Android 9 and 17 read 12.50 g soot and 45 mbar pressure difference. |

The [server packages](../server/README.md) were downloaded and checked through a test HTTPS Nginx prefix. The arm64 test ran under emulation.

### Checking the station map

1. On a test vehicle with EUR as its currency, open the map and enter **Torino**. Switch from **HVO** to **Mix 30/70** while leaving the camera still. The selected chip should change and each individual pin should show the price for the new selection.
2. Tap a price, then open the station card. Check the same three decimals in all views. For a test with €2.029/L HVO and €2.059/L diesel, the expected mix is €2.050/L. The actual stations and their prices change over time.
3. Verify that **Directions · Google Maps** opens a route to the selected station. Return to the app and check **Calculate blend**. With **Self** active, both components must have a listed self-service price.
4. Return to the map, switch to list view and check that the cached directory is still searchable in airplane mode.

Some Android emulators using OpenGL can omit street names, as reported in [MapLibre Native issue 3648](https://github.com/maplibre/maplibre-native/issues/3648). The Android 9 emulator with ANGLE rendered town, neighbourhood and street names. The screenshots in this guide use that renderer for the map. Price labels and cluster counts are drawn separately in Compose. Test on a phone as well.

On the [MIMIT snapshot](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti) of 27 December 2026, the map indexed **24,026** of 24,030 stations. The other four lacked coordinates. Fourteen different labels containing HVO mapped to the HVO filter. **2,705** stations had both diesel and HVO, including **2,664** with both fuels sold in self-service mode. The external fixture test recomputes every weighted price from the two individual offers for each service filter. These counts change with the daily feed.

### Test the drive after a fuel stop

On a **dedicated test vehicle**, create a full tank at **85,394 km** with the current time. Use the same adapter settings as above and enable the Grandland profile. Run the simulator with the following options.

```sh
python3 tools/test_elm_simulator.py
python3 tools/elm_simulator.py --refuel 300
```

Connect from PitStop within 30 minutes of the fill. The emulator stays at the pump for 300 seconds after connection. It then drives 9 km at 60 km/h, taking nine minutes, and parks. Keep recording until the next sample arrives. Expect **85,403 km** on the odometer, **9.0 km** since the full tank and **0.54 L** used. The blend calculator rounds this to **0.16 L HVO** and **0.38 L diesel**. The initial counter is 5,125.00 L. The final counter is 5,125.54 L. Reconnecting resets the simulation.

The optional number after `--refuel` is the waiting time in seconds. Use `--refuel 15` for a quicker start. This is a local sensor simulation. Recording a trip in your real vehicle profile would change your log.

### Adaptive stops in 1.2.0

The [timing tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdaptiveStopTest.kt) replay position sequences with a simulated clock. They cover a slow drive past a station, two nearby pumps that swap order, repeated stops without a purchase, sparse history, a stop over 40 minutes, GPS jumps and signal loss, confirmed departure, return to the pump and manual extensions. The [service tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopServiceTest.kt) exercise persistence and forgetting history per vehicle. The [UI tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UiTest.kt) check the timing controls and the long-stop view with synthetic data.

For a manual check, start detection while stationary at a test station, leave **Adaptive window** enabled and use the normal camera. With the app in the background, take a pump photo, an unrelated picture and an odometer photo. Verify **Photos checked** and **Relevant** separately. Leave the station safely and check the result only once parked again. A new visit should appear after a verified save. Check **Forget stop history** clears the visit and leaves the fill-up intact.

On the signed 1.2.0 build, the Android 9 emulator detected the test station with no timing history. Three of four pictures were relevant. The first position away from the pump was recorded at 78 seconds. Once departure was confirmed, the 20-minute deadline changed to 176 seconds. At 176.9 seconds the app had saved both products in one visit at 85,394 km for €83.56. Only one line closed the tank. The learned visit had a duration of 78 seconds and a last useful picture 32 seconds from arrival. The next visit at that station began with an estimate of 945 seconds (15 minutes 45 seconds). Adding ten minutes changed the deadline by 600 seconds. After **Skip stop**, the driver remained parked for 45 seconds. The window stayed closed, one non-fuel visit was recorded and the two earlier purchases were unchanged.

Installing over 1.1.1 retained the log on Android 9 and 17. On Android 9 the 9 km trip still showed 0.54 L and the same blend. On Android 17 the emulator reconnected over TCP, recorded new readings and showed saved particulate filter measurements after disconnection. Tests with simulated sensors do not establish compatibility with a specific car or ECU.

### Automatic stops and location time in 1.1.1

The [location check](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/stops/LocationClock.kt) uses [Android elapsed realtime](https://developer.android.com/reference/android/location/Location#getElapsedRealtimeNanos()) to measure the age of a fix. It converts the result to the phone’s time for comparison with camera and OBD timestamps. One Android 9 emulator supplied GPS timestamps an hour behind its own clock. The [service tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopServiceTest.kt) cover both clock offsets and genuinely stale fixes.

The [stop tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopsTest.kt) include an OBD recording spanning the stop, a trip after departure, inconsistent readings and an implausible odometer jump. The odometer at the pump is checked at the time of the stop, even if the driver leaves while the photo window is still active.

On the signed 1.1.1 APK the Android 9 emulator ran a full 20-minute background stop with OBD connected. Three of four synthetic camera pictures matched. PitStop saved two products at 85,394 km after 20 minutes and 13 seconds, exactly one full tank and €83.56 total. The simulated ECU had already reached 85,403 km. The trip screen showed 9 km and 0.54 L and the calculator suggested 0.16 L HVO and 0.38 L diesel.

### Tested on 1.0.1

The signed APK was installed over 1.0.0 on Android 9 and Android 17 emulators. Both connected to a simulated ELM327 over TCP. Android 9 retained the previous drive after the update. The scanner screenshots above use the signed APK.

For the Android 17 background test, a simulated GPS stop at an Italian station opened the window. Four synthetic photos were placed in the system camera folder with the app in the background. Three were relevant. Ending the window with **Finish now** saved a partial Gasolio entry and a full HVOlution entry at 85,394 km, totaling €83.56. Those prices describe the test fixture only.

The [service test](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopServiceTest.kt) separately exercises automatic saving after 20 minutes. It starts the service with a stop just past its deadline and never requests early completion. Physical adapters, in-car GPS behavior, camera quality and vendor battery policies require testing on the target device.

### Device checks

- Add a vehicle and try a receipt, pump and total odometer photo. Verify each field and decimal separator before saving.
- With a test vehicle, enable detection while stationary. Check the ongoing notification. Open a manual window, take one photo per fuel and one of the total odometer in the system camera. Tap **Finish now**, verify saved lines or open the review queue, then stop monitoring. Repeat with the screen locked during the wait. Selected photo access alone cannot read future shots.
- For OBD, connect while parked. Verify the adapter, supported PIDs, dashboard readings and stored codes against the vehicle. Stop recording, reopen the history and export the samples. BLE profiles currently recognized are FFE0, FFF0, Nordic UART, 18F0 and FF00 with their expected serial characteristics. Some adapters use proprietary profiles.
- Verify cloud analysis only with non-sensitive test data and a configured private server. Automatic photo monitoring uses local models only. Gemini Nano availability is device-specific.
- Check **More → Import & export** by restoring a JSON backup into a separate test installation. Only restore after verifying that replacing its current records is safe.

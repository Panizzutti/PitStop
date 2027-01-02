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

The module uses Android Gradle Plugin 9.5.3 with built-in Kotlin, Kotlin 2.5.0 compiler plugins, Jetpack Compose and Material 3. The wrapper pins Gradle 9.9.4 and validates its distribution checksum. Android release builds use R8. The universal Gradle APK includes the offline Latin OCR and MapLibre Native OpenGL libraries for arm64-v8a, armeabi-v7a, x86 and x86_64. The signed downloads below group these libraries by processor. Optional model runtimes ship on 64-bit architectures. The photo reader uses CPU inference for both vision and text. Its unused OpenCL and OpenGL accelerator is excluded from all APKs. The map uses an [embedded style](../mobile/src/main/assets/map.json), [OpenFreeMap vector tiles](https://openfreemap.org/quick_start/) and the [OpenMapTiles schema](https://openmaptiles.org/schema/). A browser or the Google Maps app handles driving directions. Registering a Maps SDK key is unnecessary.

### Release builds

```sh
./gradlew :mobile:assembleRelease
zipalign -f -z -P 16 4 mobile/build/outputs/apk/release/mobile-release-unsigned.apk \
  /private/path/PitStop-aligned.apk
apksigner sign --ks /private/path/your-release-store.p12 \
  --out /private/path/PitStop.apk \
  /private/path/PitStop-aligned.apk
apksigner verify --verbose --print-certs /private/path/PitStop.apk
zipalign -c -P 16 4 /private/path/PitStop.apk
sh tools/check_ocr.sh /private/path/PitStop.apk
```

The official package uses the Android SDK’s `zipalign -z` before signing. It recompresses ZIP entries with Zopfli. This can take several minutes on a universal build. For a faster local test, omit `-z`. Keep the alignment step before signing.

The [release check](../tools/check_ocr.sh) uses `apkanalyzer` from the Android SDK command-line tools. It checks the packaged manifest and DEX files for the ML Kit classes and constructors loaded through reflection. Run the scanner samples on a device as well.

Use your own signing key and let the signing tool prompt for credentials. Keep the private key, passwords and all real logs outside the repository. Android requires the original signing identity for updates. Back up your garage before uninstalling a build signed with a different key.

### Publishing an Android update

Increment `versionCode` and `versionName` for each release. Build one unsigned APK as described above. Keep the universal build for local use. The [packaging tool](../tools/prepare_apks.py) keeps shared code and resources identical and selects the required native libraries from that build. It checks every entry before alignment. Use a new directory outside the repository and Android SDK `zipalign`, `apksigner` and `aapt2` on your PATH.

```sh
set -eu
dest=/private/path/pitstop-release
python3 tools/prepare_apks.py mobile/build/outputs/apk/release/mobile-release-unsigned.apk "$dest"
for target in arm64-v8a; do
  dir="$dest/$target"
  zipalign -z -P 16 4 "$dir/gradle.apk" "$dir/aligned.apk"
  apksigner sign --ks /private/path/your-release-store.p12 \
    --out "$dir/PitStop.apk" "$dir/aligned.apk"
  zipalign -c -P 16 4 "$dir/PitStop.apk"
  apksigner verify "$dir/PitStop.apk"
  case "$target" in
    arm64-v8a) folder=downloads ;;
    *) folder="downloads/$target" ;;
  esac
  mkdir -p "$folder"
  cp "$dir/PitStop.apk" "$folder/"
done
sh tools/check_ocr.sh downloads/PitStop.apk
python3 tools/update_manifest.py \
  --it "Novità in questa versione" --en "Changes in this release"
python3 tools/update_manifest.py --check
```

On Android 9, the [archive parser](https://android.googlesource.com/platform/frameworks/base/+/android-9.0.0_r1/core/java/android/content/pm/PackageManager.java#4414) needs `GET_SIGNATURES` to collect certificates. For APKs on API 28 and above, request both flags and compare the current signers from `SigningInfo`. Reject a missing or mismatched signer. To test a release, install a lower version signed with the same certificate on an emulator. Exercise the GitHub download, the first-use installer permission and package replacement. Verify that the new build opens the same garage.

The [generator](../tools/update_manifest.py) verifies the public release certificate fingerprint and reads metadata from the APK. It checks the ABI sets and shared version before regenerating `update.json`, `notes.json` and `PitStop.apk.sha256` in each directory. Publish just `downloads/PitStop.apk` and its three matching metadata files with the source in one commit on `main`. ARM32 and Intel downloads stay at 1.7.7. To resume all architectures, add `--all-abis` to the preparation and both manifest commands and include `armeabi-v7a x86_64 x86` in the signing loop. The QR code and original path serve 64-bit ARM. Devices running 1.7.1 or earlier on 32-bit ARM or Intel need the matching APK once. Later updates use a fixed directory selected on the device. All clients receive the same Italian and English manifest format. For 1.6 clients still set to French or German, the tool generates a matching English fallback in `notes.json`. Starting with 1.7 the app only reads the main manifest. Run `--check` on the public downloads as well. A fork needs its own distribution URL, application ID and release fingerprint. Keep the signing key private.

`More → App updates` reads the manifest from fixed HTTPS endpoints. Manual checks use the GitHub Contents API with a time-based query and fall back to the raw branch URL if the API is unavailable. Foreground checks use only the raw branch URL. An older response cannot replace a pending offer. Starting with 1.6.1, foreground checks default to on for the official package and off for debug builds. An explicit user choice always wins. Checks run on reopening after at least 10 minutes, or one minute after a failed attempt. A clock rollback allows a fresh check. **Later** defers that build for 24 hours across restarts. A more recent version code has its own reminder. The notice stays off the driving screen and out of active recording sessions. No background job polls GitHub. An explicit download is bounded to the advertised size and an absolute 128 MiB limit. The client rejects redirects, mismatching digests, unsupported SDKs, unexpected package names, signing certificates and versions. It offers only a higher version code. The app grants read access to a private APK through [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider) and requests confirmation through Android. [Installation permission](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()) is needed only for installing from PitStop. The GitHub updater is for the sideloaded APK. The optional Go server has a separate [upgrade procedure](../server/README.md#upgrading-an-existing-server).

### Checking the update prompt

The [update tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UpdateTest.kt) cover the manifest, bounded downloads, digest verification and reminder clock. [UpdateUiTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UpdateUiTest.kt) supplies a synthetic newer build in memory so the test cannot install an APK. The [example screenshot](screens/update-offer-it.webp) uses that simulated release.

To try the whole path on a test phone, keep an older signed build installed and add a test vehicle. On 1.4.1 through 1.5.1, open **More → App updates → Check for updates**. On a build with the launch prompt, check that **Later** survives process restart, **Update** opens the notes, and no APK is downloaded before you ask. Finish any recordings before installing. After Android replaces the app, check the test vehicle, fuel entries and any saved UN sightings. A new manual check should show the current version.

## Source layout

| Area | Entry points |
| --- | --- |
| Local log, consumption, expenses, import and sync | [data](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/data) |
| Seven-segment pump and odometer readings | [Segments.java](../mobile/src/main/java/io/github/panizzutti/pitstop/data/Segments.java) and [Scanner.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/data/Scanner.kt) |
| Station directory, price matches, timed photo windows and review queue | [stops](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/stops) |
| ELM327 transport, supported sensor decoding and recordings | [obd](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd) |
| GitHub version checks, APK verification and Android installer | [updates](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/updates) |
| UN numbers, hazard summaries, speech parsing and local sightings | [adr](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr) and [data guide](ADR.md) |
| Private route points and OBD bookmarks | [journal](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/journal) and [playback guide](Journeys.md) |
| Trip comparisons, DPF estimates and HVO Lab | [insights](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/insights) |
| Optional European station index, country price feeds and route cost | [europe](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/europe) and [database guide](StationAtlas.md) |
| English and Italian UI | [ui](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/ui), [i18n](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/i18n) and [resources](../mobile/src/main/res) |
| Go service, web viewer and reverse proxy example | [server](../server/README.md) |

## Localisation workflow

1. Add complete phrases with stable resource names under `mobile/src/main/res/values` (English) and `values-it`. Run `python3 tools/translation_status.py` after editing. [The translation archive](../translations/README.md) needs no changes during normal development. Use numbered format arguments and Android plurals. Keep protocol values, product identifiers, export keys and numbers separate from the translated labels. The interface uses `LocalLang.current` for the chosen resource configuration. Background services use `appText`.
2. First launch selects the region once through `Language.current`. The app retains the old explicit IT/EN choice on upgrade. The interface language and optional voice override are separate. The APK includes English and Italian. An old French or German preference falls back to English. To change the first-launch rules, run [LanguageTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/LanguageTest.kt).
3. For UN content, preserve the four-digit key, including leading zeroes, across tables. Keep both summaries aligned to the same references. [ADR.md](ADR.md) lists the exact column order and credit requirements. The catalogue tests read every entry in every language. Never infer a precise chemical, present use or cargo from a broader group.
4. Run the tests and lint below. [LanguageUiTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/LanguageUiTest.kt) checks text layout in native Compose on small and standard phone profiles. [AdrUiTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdrUiTest.kt) covers dictation ambiguity, history, sources, collection badges and landscape view. Review the rendered pages with long strings and a keyboard open. Test Android speech separately on a device with the desired voices installed.
5. The personal server embeds [messages.js](../server/web/messages.js). For each key provide English and Italian. Use `data-label` for static HTML and `t()` for rendered text. The Go test `TestViewerLanguages` checks both code paths and both options. In a browser, change the language while a station is selected and verify that the filter remains in place. The selector makes no network request.

## Checking changes

[Android tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop) include native-graphics Compose tests with Robolectric API 37, SQLite round trips, interrupted stop recovery, mixed fuel and odometer handling, ambiguous prices, CSV import/export, sync conflicts and a loopback TCP responder that fragments ELM frames. The standard test suite uses synthetic data. To capture demo screens, set `PITSTOP_SCREENSHOTS` to an existing absolute output directory and run the test task with `--rerun-tasks`.

Four additional tests run if `PITSTOP_FIXTURES` points to a directory **outside** this repository containing the following files.

- `pump-test.png` is a photograph of a seven-segment fuel pump displaying the total, quantity and unit price on three rows.
- `pump-values.csv` contains just the three expected decimal values in that order, for example `59.73,32.48,1.839`.
- [sample-file.csv](https://www.fuel.io/attachments/sample-file.csv) is the example Fuelio export.
- [anagrafica_impianti_attivi.csv](https://www.mimit.gov.it/images/exportCSV/anagrafica_impianti_attivi.csv) and [prezzo_alle_8.csv](https://www.mimit.gov.it/images/exportCSV/prezzo_alle_8.csv) should come from the same [MIMIT publication](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti).

```sh
PITSTOP_FIXTURES=/private/path/fixtures ./gradlew :mobile:testDebugUnitTest --rerun-tasks
(cd server && go test -count=1 ./... && go vet ./...)
```

To rebuild the standalone Linux server packages, run [`sh tools/package_server.sh`](../tools/package_server.sh) at the repository root with Go, GNU tar and sha256sum. The script runs the Go tests and writes the archives and their SHA-256 file under `downloads/`.

### Regression checks for 1.7.4

A local check varied the volumes and prices for 200 synthetic purchases, with equal unit prices in half the cases. For every initial ordering of the three photos it repeated the scan in each possible order. All 7,200 comparisons preserved the cost in cents, mileage, linked payments and existing notes without creating an extra visit. A further 10,080 cases introduced a decimal shift in one payment of a fragmented visit. Each comparison kept the original log until approval and preserved the payment IDs and notes after applying the recommendation.

The [camera tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/RecentRecoveryTest.kt) use generated geotags, temporary gallery permissions and a controlled reader. They check which pictures reach the model, what a restart reuses, and how selected files and captured locations stay out of an exported garage. They also cover whole-second copy timestamps, subsecond camera times, foreground notifications and stale start requests. [Stop tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/PhotoStopTest.kt) cover both pump orders, an optional second fuel, possible partial fills and stricter checks before unattended saving.

[Day review](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/DayReviewTest.kt) covers both daylight-saving boundaries, two visits to one station, collision detection, single-stop retries and undo. [Merge tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/DayMergeTest.kt) compare both directions of decimal errors, keep payments intact, distinguish a missing pump from a changed payment and check repeated scans. [UI tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/ReviewUiTest.kt) exercise the photo viewer, corrections, acceptance and undo. The screenshots in this guide use synthetic data.

For an on-device check, use a test garage and keep a private backup.

1. With the car parked, photograph the pump or pumps and the total odometer. Let the camera save location and grant PitStop access to the photos and their locations. Take additional pictures away from the station. Confirm the progress counter includes only matched photos.
2. Lock the phone during a scan. Reopen PitStop and check the completed work. If the process was reclaimed, a saved work list can resume within 24 hours. An image batch still being analysed can run again. A revoked grant or a deleted original may require a new selection.
3. Reanalyse the date. Inspect both pump photos, select a stop and accept. Repeat for the same date. Check that the log still contains a single visit, the two payments keep their amounts and only one line closes the tank. Undo and compare with the backup.
4. Verify the reader shown for each visit. Tests with controlled model output and emulator OCR do not measure Gemma speed or recognition on a phone. An ARM64 device with the optional model installed is needed for that check.

### Regression checks for 1.7.3

The full Android run passed 465 checks. Four require private fixtures and skip on a clean checkout. The UI checks cover 320, 360 and 412 dp widths in both languages. The release includes the same signing certificate as 1.7.2. The optional speech and image models download separately.

The [connection tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AutoObdTest.kt) cover migration from an older single-vehicle garage, pairing, missing permissions, retries, cancellation of a blocked socket, stop from a notification, a single handoff to the recorder, and GPS deferral. [Compose tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UiTest.kt) cover one-tap connection, stereo selection, Home suggestions, active and paused downloads, and compact layouts. The devices and readings in these tests are synthetic.

For a hardware check, use a parked car and a paired ELM327.

1. With the ignition off, open PitStop. An automatic search without sensor values should leave the trip history unchanged. Switch on the ignition and check for live readings. Stop from the notification and check that retries pause.
2. Select the paired stereo separately. Android 12 and newer use a [companion association](https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing) for [foreground service startup](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). The app listens for [Bluetooth connection events](https://developer.android.com/develop/background-work/background-tasks/broadcasts/broadcast-exceptions). Only the stored stereo address can request a session. The association and adapter are stored locally.
3. Close the activity normally. Reconnect the stereo and check for a brief search notification, then an OBD recording notification. Without an adapter, the bounded search should stop. Compare foreground-only location permission with background location access for an opted-in GPS trip.
4. Start both model downloads on a supported device. Switch pages, pause just one, reopen and resume it. Verify the integrity check and offline operation. To test a failed transfer, disconnect the network and retry after reconnection.

### Regression checks for 1.7.2

The Android suite runs without any optional model weights. Photographs, personal databases and device logs are never inputs to a public build.

| Feature | Reproducible check | Expected result |
| --- | --- | --- |
| [Trip totals](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/TripTotalsTest.kt) | Overlap OBD and GPS, cross local midnight and then end a recording. | Trip fuel survives midnight. Today starts at local midnight. The overlapping distance is counted once. Missing flow uses the consumption estimate only where available. |
| [Pump readings](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/PhotoLogicTest.kt) | Try a missing decimal in the unit price, a value beyond tank capacity and a low trip meter next to a six-digit odometer. | Total, volume and price must agree. Implausible mileage is dropped. A price alone cannot create a purchase. |
| [Recent photos](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/RecentRecoveryTest.kt) | Reopen after taking camera photos, without a prior location trace, then repeat after more information becomes available. | Proposals stay local. An incomplete visit can be improved without duplicating an accepted fill. |
| Grandland | Run `python3 tools/elm_simulator.py --grandland --latency-ms 34` and use the read-only MD1CS003 profile. Inspect the hex response and both soot interpretations. | Standard DPF temperatures, exhaust probes and pre-catalyst temperatures have distinct labels. An absent response stays unavailable. See the [evidence and hardware limitations](Grandland.md). |
| [UN numbers](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdrUiTest.kt) | With a test vehicle, dictate **one two zero three** on Home. Check the log, undo the entry and try another number. | One valid match logs immediately. The microphone stops after one request. A dismissed session cannot add a sighting. |
| [Playback](ADR.md#choosing-a-voice) | Preview M1 and M4 on a 64-bit phone. Choose different voices for English and Italian. Open UN 1977 and return from voice settings. | The original card stays open. The language choices persist independently. A preview never changes the log. |
| Backup | Use the shortcut in **More**. Test a new exhaust sample with the corresponding server build. | The export contains the garage data. An outdated server that rejects new fields produces a visible error. |

For a device test of the optional photo model, start its download on Home. Verify the byte count advances, pause, reopen, resume and wait for checksum verification. A fresh install keeps both model packs outside the APK. Gemma 4 for photos uses its own private process. The device-dependent Nano status and OCR remain separate. Use the same signed APK for the update test on all supported Android versions.

#### Results from the signed 1.7.2 build

The 1.7.2 suite ran 444 Android checks. The public source archive omits private fixtures. Four optional checks skip when these inputs are missing. Lint reported no errors. The hardware checks below used dedicated emulators with synthetic garages.

- Android 9 recorded both GPS and OBD, then stopped both. The routine log omitted RPM. A driver bookmark kept 295 packets spanning 59.8 seconds on each side of the tap. A second run without a fuel flow PID displayed an estimate and left the sensor field empty.
- With the bundled ELM simulator, the saved DPF temperatures were 600 and 560 °C, the upstream catalyst readings were about 577 and 553 °C, DeNOx was 399 °C, and bank 1 had three readings of 460, 440 and 420 °C. Probe four stayed blank. The refusal test displayed NRC 31 for `22 D5 26`. Physical sensor availability and the soot byte order still need verification on a vehicle.
- In the photo-only flow, a 28 L pump, a 12 L pump, an odometer with `TRIP 960` and `ODO 86434`, and an unrelated image produced one proposal for 40 L at 86,434 km. The scan used the display reader and OCR, with GPS off. The same draft survived a second launch with no duplicate purchases or automatic change to the fuel log.
- Android 17 used a test speech provider to deliver two low-confidence alternatives in each language. The first valid match was saved exactly once, `33/1203` in Italian and `30/1202` in English. Each reading went to the installed offline test voice. The entries survived relaunches in both languages. These checks cover app behaviour after recognition. Real recognition accuracy depends on the system speech service.
- The Android 17 emulator played and stopped a bundled voice preview, switched from M1 to M4 and back without changing the English selection, then downloaded and verified the complete voice pack. The settings regression test also checks that only one voice test button remains when the download finishes on screen.
- A Gemma download started from the Home bar, paused at 11 MB, resumed and reached 16 MB. This exercise used a partial Gemma download on Android. A separate local CPU run used the full Gemma 4 file. Neither run measures inference speed on a Pixel.

### Earlier regression checks for 1.7.1

The [Android tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop) use synthetic vehicles and transactions. The following cases can be repeated without a car, API key or location history.

| Area | How to reproduce | Expected result |
| --- | --- | --- |
| Fuelio | Import a mixed visit twice, changing the phone time zone between imports. Include winter and summer rows with legacy IDs from a zone that changes its clocks on different dates. Then import a file that adds a second purchase to an earlier visit. | The original transactions retain their IDs and notes. Only the new purchase is added. |
| Units and partial fills | Record 30 L remaining and 6 L used since full. Update the trip computer total to 14 L with no other purchases. Change units and edit a note. | 22 L remain. The original measurements keep their precision. |
| Dashboard | Run `UiTest` at 320 dp, 800 × 360 dp and 170% text size. Simulate an active regeneration, then interrupt the fuel flow signal. | Flow, range and regeneration state remain readable. Labels and units stay accessible. The dashboard identifies estimated flow. |
| OBD and GPS | Replay 10 km at 60 km/h with 3.6 L/h flow and a whole-kilometre odometer. Drop the speed signal for half of every minute. | 10 km and 0.60 L. The odometer and integrated speed cover the same distance. |
| Receipts | Edit the price of 20 L of diesel to match a methane offer. Try a second photo with two receipts. | Changing the price keeps the diesel label and litres. Multiple receipts require review. |
| Nearby stations | Read a Q8 receipt with “Via Filippo Rossi” in the header near an IP station. | The letters “IP” inside the address cannot establish the brand. |
| Garage and backup | Start a second export during a slow write. Try removing a vehicle after a stop has entered review. | No second empty document is created. The vehicle remains available for review. |
| UN plates | Dictate a correction, rotate before choosing a result, then leave the keypad with a request pending. Search the log using both rows of a panel. | In that release, explicit confirmation keeps the original sighting time. Late results do not create extra sightings. Both panel numbers are checked. |

Run a short selection with the command below. The full command above also checks the [station simulation](#national-station-matching-test) when the two public files are available.

```sh
./gradlew :mobile:testDebugUnitTest \
  --tests '*ImportContinuityTest' --tests '*UnitChangeUiTest' \
  --tests '*DriveContinuityTest' --tests '*TravelCoverageTest' \
  --tests '*UiTest.dashboard*' --tests '*UiTest.activeRegeneration*' \
  --tests '*TicketIdentificationTest' --tests '*OfferSelectionUiTest' \
  --tests '*GarageUpdateUiTest' --tests '*TransferLifecycleUiTest' \
  --tests '*NavigationUiTest' --tests '*VoiceLifecycleTest'
```

### Trips, bookmarks and station comparisons in 1.7

- The [moment tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/MomentTest.kt) cover the 60-second boundaries, delayed voice recognition, overlapping windows, session changes and a burst crossing the tap. [SQLite tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/JourneyStoreTest.kt) check isolation, deletion, notes, route retention and read-only CSV sharing. They reopen a 1,202-reading clip at 10 Hz with a burst split by the bookmark and a corrected sample at a checkpoint. The tests also check that each checkpoint writes a small fragment, deleting a moment removes those fragments and a previous single-block recording still opens. [Replay tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/ReplayTest.kt) check discontinuities.
- For an integration test, start the [Wi-Fi simulator](#simulate-a-wi-fi-adapter) with the optional Grandland responses. On an emulator use `10.0.2.2`, grant GPS permission and enable both linked GPS and route retention for a test car. Supply a moving series of GPS fixes. Connect with ordinary RPM history off. After a minute, tap the bookmark and wait another minute before ending the connection. Reopen the app, play the moment, inspect RPM and DPF, and verify that the regular trip has no stored RPM. Repeat with route retention off and verify the GPS trip still records distance.
- [European station tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/EuropeTest.kt) verify the hash and regional coverage of the checked-in database, direction-dependent travel, currency conversion and station-to-fill defaults. Country parser tests use synthetic records. Live services are separate from CI. See [coverage and limitations](StationAtlas.md).
- To test upgrades, start with a 1.6.1 installation set to French or German. Keep the existing installation and install the new APK over it. Verify the dashboard opens in English, only English and Italian are offered in settings, language changes survive relaunch and garage records remain unchanged. In a release package, check the locale list with `aapt2 dump badging` and inspect the ZIP entries under `assets/adr/wiki/`. Only the English and Italian article files belong there.
- On the signed 1.7.0 test build on Android 9, running `python3 tools/elm_simulator.py --grandland --latency-ms 34 --refuel 70` with simulated GPS produced a 358-reading clip covering 59.825 s before and 59.959 s after the tap. It included both a stop and movement at 60 km/h, 1,800 rpm and 3.60 L/h. The normal history omitted RPM. Its GPS samples contained distance and time only, with the opted-in trace in a separate database. Disconnecting stopped both linked services. These are simulator measurements. The [Grandland profile](Grandland.md) still needs verification on the car.
- A test speech service returned the Italian bookmark command on the first microphone use with OBD running. The saved clip contained 439 samples and the UN log stayed unchanged. On the Android 17 emulator, the same test service supplied one Italian and one English UN number, received both reading requests, and both entries survived a restart. This tests the Android integration. It does not evaluate recognition of a human speaker or audio quality.
- Both Linux packages were run through a local HTTPS Nginx proxy at `/pitstop/`. The ARM64 build ran under QEMU. Chromium exercised eight viewport and locale combinations, including French, German and Spanish browser preferences falling back to English. A two-product stop retained both purchases and its station association across restart.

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

### Testing the optional filter profile

```sh
python3 tools/elm_simulator.py --grandland
```

Select the **Grandland X · 1.5 BlueHDi** read-only profile on the test vehicle before connecting. Verify the DPF view shows an initial 12.50 g of soot and 45 mbar pressure difference. The simulated odometer comes from the fallback DID. The simulator also sends fragmented fuel counter responses. Read [Grandland.md](Grandland.md) for the diagnostic addresses, formulae and public references. This exercise cannot validate your vehicle's ECU.

The [consumption tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/ConsumptionTest.kt) cover same-tank top-ups, missing entries, changes to historical purchases, first-interval estimates, overlapping GPS and OBD, trip computer totals and lifetime counter rollback. The [filter tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/FilterTest.kt) check addresses, frame lengths, units, supported bits, unavailable parameters and adapter reset. The [station tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StationBoardTest.kt) cover combined prices and town or street searches.

### Testing live readings and linked GPS

```sh
python3 tools/elm_simulator.py --needs-session --latency-ms 34
```

1. Enable the Grandland X test profile, leaving **Extended DPF session** off. Connect and open **DPF & soot → ECU response → Details**. The simulator returns `NRC 31` for `22 D5 26` until it sees a session request.
2. End the recording. Enable **Extended DPF session** and **Start GPS with OBD**, grant precise location and notification access and connect again. The simulator remains stationary for the first 30 seconds, accepts one `10 03` request, then drives at 60 km/h. Override the initial pause with `--refuel 120` for a slow emulator.
3. Send location fixes to the emulator. Look for **GPS · REC auto** and active OBD and GPS notifications. Stop OBD and check that both services stop. Repeat with a manual GPS trip started first. That trip must still be running after OBD stops.
4. Check a session longer than 30 seconds. History has a first point, approximately 15-second snapshots and the final reading. The live feed is independent. Enable **Save RPM to history** to keep RPM with each snapshot.
5. Restart the simulator with `--no-rate` added. With an average of 6 L/100 km configured in the garage and speed at 60 km/h, expect a 3.60 L/h estimate. Check that estimated fuel flow stays out of the measured PID field.

For a reproducible blend test, open the demo and select **HVO & diesel**. Replace the amount with 40 L. At 30%, expect 12.00 L HVO and 28.00 L diesel. Use **Find a station → Mix 30/70** to select a station offering both products.

### Dashboard and trip checks

- [LiveTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/LiveTest.kt) gives the simulated ELM a deterministic clock. With 38 ms per reply the 32-second test requires more than 90 RPM and 75 speed reads, three stored points and a final snapshot on stop. At 175 ms per reply it also checks that the fuel rate and slower sensors get a turn. Two three-minute runs with the full set of simulated sensors check that the filter readings remain available and no batch holds the CAN header for more than four measurements. PitStop pairs soot and pressure with up to two other DIDs. These are simulation results. Physical adapters can respond at very different rates.
- [FilterTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/FilterTest.kt) checks CAN addressing, flow control setup and restoration, fallback filtering, asymmetric frames observed on a simulated adapter, valid and refused replies, the standstill condition, independent standard and manufacturer replies and an advertised but unavailable odometer. [TripServiceTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/TripServiceTest.kt) covers opt-in, permission denial, stale GPS fixes, a failed connection, ownership of manual trips and the transition to the driving screen. The UI waits for both requested services to enter the foreground before drawing the dashboard. Android imposes a [short startup deadline](https://developer.android.com/develop/background-work/services/fgs/troubleshooting).
- [UiTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UiTest.kt) exercises portrait, compact and landscape screens, GPS fallback, diagnostics, consent and the switch from live to saved data.

In 1.5.1, a catch-up read immediately after fuel flow keeps the scheduled turn for DPF. In 1.5.0, four requests taking at least 900 ms together could put flow back at the front of the queue indefinitely. The regression test exercises 225, 250, 300 and 375 ms per sensor reply, with 35 ms per adapter command. It repeats each run with variable delays and checks the first and last gaps as well as the intervals between replies. A separate test with missing soot readings verifies continued pressure readings and recovery after the retry interval.

The 1.5.0 release candidates were installed over 1.4.1 on Android 9 and Android 17 emulators. Both connected to a local simulated ELM over TCP, showed the live view and started and stopped the linked GPS service. Both databases contained timestamped GPS distances without coordinates, DPF readings and no RPM by default. Android 9 also retained all eight purchases and six earlier drives, kept an independent manual trip alive on OBD stop, and shut down the linked GPS on connection failure. With no flow PID and a rejected MD1 soot request, the dashboard displayed an estimate and the standard pressure, and left both missing fields empty in storage. The checks used synthetic data. They do not validate a physical adapter or the vehicle-specific commands on an Opel.

### Server viewer in 1.6.1

Both x86-64 and ARM64 Linux packages were run behind a local HTTPS Nginx proxy at `/pitstop/`. The ARM64 executable ran under QEMU. Checks included a synthetic Android logbook with a measured partial-tank level, concurrent update handling, station IDs, persistence across restarts and the offline translations embedded in the binary.

Chromium checks covered eight viewport and locale combinations from 320 to 1,280 pixels. The two purchases at the selected station still counted as a single stop after a language change. The backup retained all entries. Locking cleared the visible data, and the session left browser storage empty.

### Earlier emulator checks

The [station survey](#national-station-matching-test) needs two public CSVs and two other tests need private fixtures. The following checks used signed builds from the 1.1 and 1.2 series on Android emulators.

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

### National station matching test

[StationSurveyTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StationSurveyTest.kt) only needs the public [MIMIT station and price files](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti) from the same day. Put `anagrafica_impianti_attivi.csv` and `prezzo_alle_8.csv` in a directory outside the sources and run the test below. The counters appear in the test report under standard output.

```sh
PITSTOP_MIMIT=/path/to/csv ./gradlew :mobile:testDebugUnitTest --rerun-tasks --tests '*StationSurveyTest'
```

For each listed price, the test simulates a 20-unit purchase, without a fuel label, using the listed station as the known answer. For each station offering both diesel and HVO it also simulates 28 L of diesel and 12 L of HVO at the lowest prices available there. The code checks the full set of nearby candidates, the selected ID, product and unit. It repeats the checks with a fixed offset to the north. Results with the 27 December 2026 files follow.

| Position | Single purchases accepted | Held for review | Two-product visits accepted | Held for review |
| --- | ---: | ---: | ---: | ---: |
| Listed location | 78,369 | 14,547 | 756 | 1,949 |
| 45 m north | 74,786 | 18,130 | 712 | 1,993 |
| 100 m north | 0 | 92,916 | 0 | 2,705 |

No accepted purchase had the wrong station, product or unit in these simulations. **This is a consistency check with ideal inputs.** Prices and coordinates come from the same snapshot used for matching. It cannot measure camera recognition, actual position errors, delayed price updates, or real-world accuracy.

### Test the drive after a fuel stop

On a **dedicated test vehicle**, create a full tank at **85,394 km** with the current time. Use the same adapter settings as above and enable the Grandland profile. Run the simulator with the following options.

```sh
python3 tools/test_elm_simulator.py
python3 tools/elm_simulator.py --refuel 300
```

Connect from PitStop within 30 minutes of the fill. The emulator stays at the pump for 300 seconds after connection. It then drives 9 km at 60 km/h, taking nine minutes, and parks. Keep recording until the next sample arrives. Expect **85,403 km** on the odometer, **9.0 km** since the full tank and **0.54 L** used. The blend calculator rounds this to **0.16 L HVO** and **0.38 L diesel**. The initial counter is 5,125.00 L. The final counter is 5,125.54 L. Reconnecting resets the simulation.

The optional number after `--refuel` is the waiting time in seconds. Use `--refuel 15` for a quicker start. This is a local sensor simulation. Recording a trip in your real vehicle profile would change your log.

### CSV, tank levels and updates in 1.4.0

- Import [the synthetic CSV](samples/fuelio.csv) into a new garage. The preview should show four purchases in three visits. Check €142.60, 76 L and a 50 L tank. The two products at 1,000 km total 30 L and close one cycle. The last top-up leaves 28 L at 1,500 km. The dashboard should show 500 km, 42 L used and 22 L to refill. Reimport the file to the same vehicle and check that all four purchases are skipped.
- Turn **Full tank** off and enter 8 L before adding 20 L or 28 L after. The two entries have the same meaning. The level is carried in the JSON backup and the CSV export. Use a separate test garage to check a mixture, a photo review or a later correction.
- For an update test, keep a populated garage in an older build signed with the same key. Verify the available version and release notes before downloading. Check that Android offers an update, then reopen the log and pending reviews. To verify the distribution files, run `python3 tools/update_manifest.py --check` from a checkout containing the signed APK.

The [import tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/FuelioTest.kt) cover timestamps, partial levels, distinct products at equal prices, imperial units, duplicate imports and export round trips. The [update tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UpdateTest.kt) include time limits, incompatible versions, malformed metadata, truncated files and invalid digests. [UpdateUiTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UpdateUiTest.kt) exercises the signed build’s package name with a local fixture, opt-out, reminder scope, all four interface languages and suppression during recording.

### Confirmations in 1.3.0

[StopCheckTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopCheckTest.kt) covers station and product ties, inconsistent payments, isolated vehicles, duplicate purchases, old prices and missing products. It checks that original media references survive a local queue round trip and never enter a saved fill. [ReviewUiTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/ReviewUiTest.kt) opens a simulated two-product proposal twice, chooses the second of two similar stations and checks the IDs in storage and the log. It also checks the one-tap path, disabling the prompt and reopening a draft without interruption.

To repeat manually, turn **Save verified stops** off before a stop. A single verified match should offer **Confirm and save**. Choose **Later**, switch to another app and return to PitStop. Check that the same stop reappears. For tied locations neither candidate should be selected. Choose the address, inspect both photos and save. Verify that only the selected lines appear, that every line shares the chosen station and that the original files remain in the gallery. An unreadable or removed original should leave the proposal editable.

On signed Android 9 and Android 17 installations, upgrading from 1.2.0 preserved pending proposals. Android 17 kept its three previous drive records, presented an odometer conflict and left the log unchanged after **Later**. On Android 9 the earlier proposal returned after leaving the app and coming back. Two further checks used the actual background service, synthetic GPS positions, synthetic gallery images and the MIMIT snapshot of 27 December 2026.

- Caltanissetta stations 53146 and 63891 had the same published coordinates and the same €2.099/L diesel price under different service modes. Two of three photos yielded readings. Neither station was preselected. Both photos reopened from the review form. Selecting the self-service address saved 20 L of Gasolio at €41.98 and 85,434 km, linked to ID 63891.
- Tortona station 64032 offered Gasolio and HVO at the same €2.099/L. Three of four images yielded readings. The user had to choose the HVO photo. Picking the 12 L picture saved 28 L of Gasolio and 12 L of HVO, totalling €83.96 at 85,568 km. Both rows shared station and stop IDs. Only the second row counted as full. The previous queue and entries remained intact on both devices.

The optional server was checked through a local HTTPS Nginx prefix. The garage retained a station ID shared by diesel and HVO after restart. In Chromium, the station filter showed one visit and two purchases totalling €83.96 in the Italian desktop and English phone layouts. The filter survived a language change and a refresh. The downloaded backup included all entries, and locking the page cleared the station options.

### Adaptive stops in 1.2.0

The [timing tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdaptiveStopTest.kt) replay position sequences with a simulated clock. They cover a slow drive past a station, two nearby pumps that swap order, repeated stops without a purchase, sparse history, a stop over 40 minutes, GPS jumps and signal loss, confirmed departure, return to the pump and manual extensions. The [service tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/StopServiceTest.kt) exercise persistence and forgetting history per vehicle. The [UI tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/UiTest.kt) check the timing controls and the long-stop view with synthetic data.

For a manual check, start detection while stationary at a test station, leave **Adaptive window** enabled and use the normal camera. With the app in the background, take a pump photo, an unrelated picture and an odometer photo. Verify **Photos checked** and **Relevant** separately. Leave the station safely and check the result only once parked again. A new visit should appear after a verified save. Check **Forget stop history** clears the visit and leaves the fill-up intact.

On the signed 1.2.0 build, the Android 9 emulator detected the test station with no timing history. Three of four pictures were relevant. The first position away from the pump was recorded at 78 seconds. Once departure was confirmed, the 20-minute deadline changed to 176 seconds. At 176.9 seconds the app had saved both products in one visit at 85,394 km for €83.56. Only one line closed the tank. The learned visit had a duration of 78 seconds and a last useful picture 32 seconds from arrival. The next visit at that station began with an estimate of 945 seconds (15 minutes 45 seconds). Adding ten minutes changed the deadline by 600 seconds. After **Skip stop**, the driver remained parked for 45 seconds. The window stayed closed, one non-fuel visit was recorded and the two earlier purchases were unchanged.

Installing over 1.1.1 retained the log on Android 9 and 17. On Android 9 the 9 km trip still showed 0.54 L and the same blend. On Android 17 the emulator reconnected over TCP, recorded new readings and showed saved particulate filter measurements after disconnection. Tests with simulated sensors do not establish compatibility with a specific car or ECU.

A second Android 9 run kept the window open through a long stop. Four photos arrived after 20 minutes 43 seconds. Three readings were useful. The window closed after 23 minutes 16 seconds and left a duplicate in review. A fifth image taken on the road was excluded. Driving past the station raised no proposal. A separate 125-second parking visit added no purchase or review. Android 17 also excluded the picture taken after departure and kept the stop for review when the odometer conflicted with the recorded vehicle data.

### Replay a visit on an Android emulator

[replay_stop.py](../tools/replay_stop.py) drives the GPS of an Android Virtual Device and, for two scenarios, adds the sample JPEGs to its camera folder. Use a disposable emulator with a **separate test garage** and no sync or cloud photo backup. The emulator's apps can observe the simulated location. The test can create real entries in that garage. Preview mode needs only Python 3.9 or later.

1. Install the APK, create a EUR / km test vehicle and open **More → Fuel stop detection**. Leave **Adaptive window** on and set the camera limit to at least 4. Enable monitoring, grant full photo and precise location permissions and wait for the station directory to load.
2. Run `adb devices` from your Android SDK platform tools. Substitute your emulator's serial below. The helper checks the serial, emulator properties, emulator console and running service before sending a position.
3. Pick one scenario and watch the window in PitStop. The following commands show a preview of a longer visit and then run a short visit.

```sh
python3 tools/replay_stop.py long --preview
python3 tools/replay_stop.py visit --emulator emulator-5554
```

| Scenario | What it sends | What to check |
| --- | --- | --- |
| `pass` | Drive past the station without stopping | No window |
| `park` | Stay for two minutes without pictures, then drive off | No purchases. A confirmed single-station visit without a purchase can influence the next arrival. |
| `visit` | Take four pictures after 48 seconds, then leave at two minutes | Three useful pictures and a shorter deadline once departure is confirmed |
| `long` | Stay at the station and take pictures after 21 minutes | The window should still be active if the GPS signal remained reliable. |

The route uses MIMIT station 31523 in Landriano. Photos are synthetic and the prices reflect one test day. They might require review if prices changed, the station list is stale, a previous purchase matches, or the odometer conflicts with the trip history. The samples include [an unrelated picture](samples/unrelated.jpg) to test filtering. Background folder indexing varies by Android version. The script runs in real time, so use an emulator whose clock advances normally. It changes no permissions or app settings. Leave monitoring running until the app has finished processing. The test files remain in `DCIM/Camera` with the printed `PitStop-test-` prefix. Discard the test emulator or remove those pictures from its gallery when done.

To check the scenario logic and local ELM simulator without a device, run `python3 -m unittest discover -s tools -p 'test_*.py'`.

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

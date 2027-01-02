# PitStop

An Android fuel log with a live OBD-II dashboard, trip replay, station prices and an offline guide to orange UN plates. Works in English and Italian without an account.

<a href="https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk"><img align="right" src="docs/install.png" width="145" alt="Scan to download the signed Android APK"></a>

## [Download PitStop for Android ↗](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk)

**v1.7.9** · Android 8 or later · Signed ARM64 APK · [SHA-256](downloads/PitStop.apk.sha256)

Open the download on your phone or scan the QR code. Tap the APK to install it. If prompted, allow installs for the browser or file manager that opened it. You can turn that permission back off afterwards.

In PitStop 1.4.1 or later, open **More → App updates → Check for updates**, then download and install. Android asks you to confirm. If you have an earlier version, back up your garage, open the signed APK above and choose **Update**. Keep the existing app installed. PitStop checks the [GitHub manifest](downloads/update.json), size, SHA-256, signing certificate and version before handing an update to Android. On official builds, reopening the app checks for updates after ten minutes, or one minute after a connection failure. Choose **Update** on the home screen to see the release notes and download size, or **Later** to hide that version for 24 hours. An explicit opt-out in **More → App updates → Check on launch** is preserved.

**Archived builds 1.7.7** · Only ARM64 receives new releases. Last builds for [32-bit ARM](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/armeabi-v7a/PitStop.apk) phones and Intel devices or emulators ([x86_64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/x86_64/PitStop.apk), [x86](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/x86/PitStop.apk)).

If you use the optional private server, [update its binary or image](server/README.md#upgrading-an-existing-server) before syncing recordings with the new exhaust measurements. Existing garage data is preserved.

**[Italiano](docs/Guida.md)** · [Server with Nginx](server/README.md) · [Build and test](docs/Build.md)

**Changes in 1.7.9** · The dashboard highlights DPF regeneration when the ECU reports it in progress. UN cards use a third of the screen and close five seconds after narration. Speech now starts without a jingle by default. Choose **Simple** for the original short cues or **Melody** for the longer ones under **More → UN jingle**.

**Changes in 1.7.8** · Manual diesel guidance now distinguishes upshift, hold and downshift, with an adjustment for sustained slopes when GPS height readings are reliable. Common UN cards start with one short guitar chord. The reader prepares speech earlier and requests a music pause through the end of narration. Switch melodies off in **More**. Manual refresh checks the GitHub Contents API first to catch new releases while the raw branch URL still serves a cached version. Older responses can no longer hide a pending update.

**Changes in 1.7.7** · Each [UN rarity](docs/ADR.md#choosing-a-voice) has its own two-second melody, full-card colour and decorative frame. Speech starts when the melody ends. Switch off the music in **UN numbers → Voice & log** to hear the name immediately.

**Changes in 1.7.6** · A short chime identifies each [UN rarity](docs/ADR.md#choosing-a-voice). The voice starts with the material name. The dashboard card stays open for 30 seconds after the reading. For a six-speed manual diesel, [shift guidance](docs/Guida.md#marcia-consigliata) shows an estimated gear and an arrow when the OBD readings support a change.

**Changes in 1.7.5** · UN readings use the Android voice again, including after an upgrade. Your downloaded voices stay available. Choose one in **UN numbers → Voice & log** to use it for the selected language.

**Changes in 1.7.4** · [Reanalyse a day](#reanalyse-a-day) to recover missing stops and combine split entries. Compare the log with the original photos, choose which values to keep and undo the last change. The screen stays awake while PitStop is visible. [Tests and limits](docs/Build.md#regression-checks-for-174)

**Changes in 1.7.3** · Tap an adapter once to start reading sensors. PitStop remembers it for that car. You can also start OBD when your phone connects to the car stereo. Home offers Gemma and natural voices with individual download controls. [Setup and checks](docs/Build.md#regression-checks-for-173)

**Changes in 1.7.2** · See fuel used on this trip and today. Tap the orange mic on Home to log a UN number and hear how the material is used. Preview four offline voices. Check recent pump and odometer photos on open, download Gemma 4 for local reading and save a private garage backup directly from More. The revised Grandland profile separates exhaust temperatures by sensor. [Testing and limitations](docs/Build.md#regression-checks-for-172)

<br clear="right">

<p align="center">
  <img src="docs/screens/dashboard.webp" alt="Dashboard with speed, RPM, live fuel flow and DPF" width="31%">
  <img src="docs/screens/diagnostics.webp" alt="Interactive cutaway with fuel level history" width="31%">
  <img src="docs/screens/fill.webp" alt="Add a purchase from a pump, receipt or odometer photo" width="31%">
</p>

## Try it in a minute

PitStop uses the Android region once on first launch. Italy, San Marino, Vatican City and Italian-speaking Switzerland start in Italian. Other regions start in English. You can switch in **More → Language** or in settings on the welcome screen. Existing English and Italian selections persist. An upgrade from a [paused language](translations/README.md) selects English. The GitHub APK has no download-country information.

Choose **Explore demo** on the welcome screen. The dashboard shows simulated speed, RPM, fuel flow, distance since a full tank and filter data. Tap the expand icon for driving view. In **OBD-II → Car diagram**, tap a component or open a saved session. Use **+ → Pump / receipt** to try a photo. Demo changes are discarded on exit.

No photos handy? Save a [test receipt](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/receipt.jpg) and a [test odometer](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/odometer.jpg). Scan them into one draft and check for **20 L, €41.98 and 85,394 km**. [More samples](docs/Build.md#scanner-samples)

Start your own garage with **Add a vehicle** or **Import from Fuelio**. Use **More → Import & export** for subsequent imports. Bring one vehicle CSV at a time and review the units, currency, dates and skipped rows. Keep your original [Fuelio CSV](https://www.fuel.io/en-US/faq/import-from-other-apps/) until you've checked the result. Attachments, recurring templates and some proprietary fields do not transfer. The preview shows purchases, visits, level readings and editable suggestions for numeric fuel codes. A mixed visit can contain separate purchases at the same mileage, each with its own price and time.

Try the [sample CSV](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/fuelio.csv) as a new vehicle. It has four purchases in three visits, 76 L, €142.60 and one partial reading. Importing it into the same vehicle a second time should show zero new entries.

When merging a CSV into an existing vehicle, check the currency. PitStop blocks a merge if the file specifies a different currency. It keeps both purchases when you buy the same volume at different times. Editing notes or switching display units preserves the original measurements.

## Save a moment and replay your drive

With OBD connected, tap the bookmark to keep up to **60 seconds before and after** a noise or hesitation. The driving microphone also accepts **Mark this moment**. From **Trips & moments**, replay the readings, add a note or share a sensor CSV. Trip summaries and trends stay out of the way while you drive. Enable **Keep the route on this phone** before recording GPS to see a route on replay.

<p align="center">
  <img src="docs/screens/moment-en.webp" width="31%" alt="RPM and sensors around the time of a bookmark">
  <img src="docs/screens/replay-en.webp" width="31%" alt="Trip playback with a local GPS trace">
  <img src="docs/screens/lab-en.webp" width="31%" alt="Comparison of HVO and diesel purchases">
</p>

**HVO Lab** compares consumption across full-to-full cycles grouped by the mix purchased. **Trends** compares similar drives and can estimate the distance to the next DPF regeneration when the vehicle supplies enough readings. See [measurements, controls and privacy](docs/Journeys.md). Bookmarks and route traces are device-only, outside the garage sync and backup.

## Read an orange plate

From the welcome screen or Home, open **UN numbers**. In the demo, try the lower row **1203**. The first screen shows your own collection. Open **Catalogue** to search all 2,351 numbers without logging a sighting. The catalogue covers the ADR numbering system used across Europe.

<p align="center">
  <img src="docs/screens/un-shelf-en.webp" width="31%" alt="Personal collection of UN numbers">
  <img src="docs/screens/un-detail-en.webp" width="31%" alt="Brief explanation and hazards for one plate">
  <img src="docs/screens/un-progress-en.webp" width="31%" alt="Collection levels, medals and rarity colours">
</p>

- While parked or with help from a passenger, tap the orange **UN** microphone on the dashboard or driving screen and say **one two zero three**. The first matching Android transcription is logged immediately and can be read aloud. You can also enter four digits on the keypad. An optional upper row such as **33** narrows the possible hazards. Use **Undo** to remove a wrong entry, or edit the sighting in your log.
- **Listen** reads a short explanation of what the code can mean, common uses and general hazards. Under **Voice & log**, try the [four synthetic voices](docs/ADR.md#choosing-a-voice). Their optional 400 MB pack works offline on 64-bit phones. Android speech remains the default until you choose a different voice. Android speech input can require a network connection. Each tap starts one listening session.
- Search by industry in 439 cards, including all 38 initially ranked Common or Uncommon. For example, look up *paper mills* to find how hydrogen peroxide helps with paper recycling.
- A plate can describe a whole group of products. For example, **1202** alone cannot identify HVO. **Sources for this card** links to the ADR entry and the references behind the summary. Optional Wikipedia introductions are stored on the phone.
- Colours indicate estimated rarity for collecting. Your history can change the rating. Rarity says nothing about danger. Use the guide for general interest only. In an emergency, stay clear and contact local emergency services.
- Each sighting stores the code, optional upper row, time and a random identifier on this phone. No location or microphone recording is saved. Sightings have their own **Export** and **Import** in **Voice & log**, separate from the garage backup and server.

[How to read the cards, sources, limitations and media credits](docs/ADR.md)

## Partial fill-ups

Turn **Full tank** off. You can enter the fuel in the tank **before** or **after** filling. For example, 8 L left plus 20 L added gives 28 L in a 50 L tank. The calculator will suggest adding 22 L. Mileage keeps accumulating from the last full tank. Enter the tank capacity in **Garage** or import it from Fuelio. Leave the level blank if unknown.

<p align="center">
  <img src="docs/screens/fuelio-preview-it.webp" width="31%" alt="Fuelio CSV preview with editable fuel codes">
  <img src="docs/screens/tank-before-it.webp" width="31%" alt="Entering eight litres before a partial fill">
  <img src="docs/screens/tank-saved-it.webp" width="31%" alt="Twenty-eight litres remaining and twenty-two to refill">
</p>

## Since the last full tank

Open **Update mileage**. Enter the odometer, take a photo of it or connect OBD-II. For a trip without the adapter, start **GPS trip** before leaving and stop it once parked. A foreground notification stays visible. By default PitStop records times and accumulated distances. You can opt into [route playback](docs/Journeys.md#replay-a-trip) for future GPS sessions. The GPS trip and automatic photo detection can run independently.

If the trip computer reports litres used since the full tank, enter the total. Otherwise PitStop combines supported ECU counters or fuel flow with estimates for uncovered kilometres. A new total odometer replaces the earlier distance estimate. With no history, enter a starting rate in the vehicle settings. The app compares each completed interval with the earlier prediction and adjusts the average, giving longer and more recent intervals more weight. A partial fill reduces what you need to add.

**HVO & diesel** starts with 30% HVO and 70% diesel. Change the split per tank, enter any residual fuel and its known HVO content if desired, then confirm the amounts actually pumped. A two-product stop closes one interval. This ratio is a calculation preference. Check the vehicle’s XTL marking or confirm compatibility with the manufacturer before using HVO. See [Stellantis guidance](https://www.media.stellantis.com/it-it/corporate/press/gamma-stellantis-compatibile-con-il-green-diesel-hvo).

## Station map

Tap the map icon on Home, or go to **More → Station prices**. Search an Italian town, address or station ID, or tap **Near me**. Select a product and optionally **Self**. Tap a group to zoom in, a price to inspect the station, then a fuel to fill in the purchase. Switch to the list to compare offers. **Mix 30/70** keeps stations offering both fuels and displays a weighted price. Tap **Calculate blend** in the station details, or open the map from the calculator to use both prices in the same draft.

Search and price matching use the downloaded Italian directory. The background map uses [MapLibre Native](https://maplibre.org/maplibre-native/) and [OpenFreeMap](https://openfreemap.org/). Fetching tiles reveals the visible area and IP address to the [map service](https://openfreemap.org/privacy/). Directions open [Google Maps](https://developers.google.com/maps/documentation/urls/get-started) with the destination when you tap that button. No developer key is needed. A cached list remains useful without tiles.

<p align="center">
  <img src="docs/screens/map.webp" alt="MIMIT prices for a 30% HVO blend in Torino" width="31%">
  <img src="docs/screens/prices.webp" alt="Stations with both fuels, ordered by the weighted price" width="31%">
  <img src="docs/screens/station.webp" alt="Single-station pricing and directions" width="31%">
</p>

## Worth the detour?

<img align="right" src="docs/screens/detour-en.webp" width="223" alt="Example detour savings after fuel costs">

Open **More → Worth the detour?** to see how much a cheaper fill-up could save after allowing for the fuel used to get there. Enter the complete extra distance, or request a route estimate. A destination compares the direct route with a trip via the station. Without one PitStop counts a return trip. A currency selector and optional ECB exchange rates support cross-border comparisons.

**European stations** offers a one-time 3.56 MB [offline position index](docs/StationAtlas.md) of 173,615 points in 51 countries and territories, excluding the UK. Data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). Select a point to start a linked fill-up.

Separate price sources cover Italy, France, Spain, mainland Portugal, Croatia, Moldova, Iceland, selected Danish networks and Germany with a personal [Tankerkönig · MTS-K](https://creativecommons.tankerkoenig.de/) key under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Enter the posted price manually wherever a grade or feed is missing. Check [coverage, sources and network requests](docs/StationAtlas.md).

<br clear="all">

## At the pump

**Manual entry.** Press **+** and take or select a picture of the pump or receipt. Include the amount paid, quantity and unit price. Photograph the total odometer separately, keeping the ODO label and km or mi visible. Confirm the readings. You can also type any two of the three payment fields to calculate the third. Pick a product or use **Match station & fuel · MIMIT**.

**One stop, one entry.** Select **Choose photos** and pick the pump and total odometer photos together, in any order. If you also bought HVO, include a shot of each pump. An identified product or a unique current station price takes precedence. For two otherwise unlabelled purchases on a diesel car, PitStop suggests diesel for the larger volume and HVO for the smaller. Check the station, mileage, volumes and cost together. If the tank seems to have taken less than expected, check the full-tank switch. The log shows a combined entry you can expand to see each payment.

**Already left the station?** Choose **Just check photos on open** on the first dashboard, or tap **Find at station**. PitStop checks camera metadata from the last 24 hours before sending any image to the local reader. A matching location tag, a recorded stop, a saved stationary stretch of the route or a short burst around a tagged pump photo can link a picture to a station. A location elsewhere excludes a photo even if its timestamp matches. If Android hides the location or your camera does not record it, choose the photos manually. Control checks under **More → Fuel stop detection → Check photos when I open PitStop**.

### Reanalyse a day

1. While parked, tap **Reanalyse day** on Home or in the log to check today. Tap the calendar next to it to choose another date, then **Reanalyse day**. Grant access if asked. The date runs from midnight to midnight in the phone’s time zone. Photos must be available to Android on this phone.
2. PitStop checks all matched camera shots for that date, including previous reads. It groups visits by station and time. Returning to the same station hours later creates a separate visit. If Android indexes several copied photos at the same second, PitStop checks the original EXIF capture times. For an imported image indexed under another day, use **Choose photos** to include it manually. The progress bar shows the station, reader and number of matched photos. Locking the screen does not cancel the job. A local checkpoint lets PitStop resume unfinished work when reopened.
3. Review the [proposed stops](docs/screens/day-review-en.webp). Tap the photo count to view or zoom in on the originals, or **Re-read this stop** to run the reader again just there. If a reading is missing, choose **Edit reading** or **Exclude photo** in the viewer. You can restore the original reading. A recorded visit with no matching photos stays in the log.
4. For a [disagreement](docs/screens/day-merge-en.webp), compare the original reading and the proposed one. Choose the station, odometer and payment independently. Litres, unit price and amount stay together. A suggested correction explains why it fits. If a single purchase and a single photo show different pumps at the same stop, use **Two different pumps** and check the sum. Check the projected daily total, then tap **Accept day**. Nothing in the log changes during the scan. Ambiguous duplicates are excluded. Use **Undo day changes** in the log to reverse the latest accepted comparison.

**Automatic stops.** On the first dashboard choose **Enable & allow** while parked. Android asks for precise location, notifications and photo access. This starts an ongoing notification. You can decline or enable it later under **More → Fuel stop detection**. A first connection downloads Italy’s station directory. For an unlisted station or a trip abroad, choose **My stations → Add at my location** while parked there. Coordinates stay on the phone. For these stops you confirm the fuel manually.

1. Choose how many new camera shots to check per stop. The default is 10, configurable from 2 to 50. For diesel, HVO and the odometer, choose at least 3.
2. With **Adaptive window** enabled, PitStop checks several recent positions near a listed or saved station. Use your normal camera. Take **one picture per fuel and one of the total odometer**. If you take a photo while PitStop is checking that you have stopped, it can pick it up from the first qualifying position.
3. At the end of the window, or after **Finish now**, PitStop groups the purchases at the same mileage. If you leave the station with OBD recording, PitStop keeps the dashboard reading from the photo and counts the drive home toward the next tank. Automatic saving requires consistent totals, one reliable odometer reading, one station and a unique fuel match for each price. Ambiguous readings are kept for review. If nothing is recognized, use manual entry.
4. Turn off **Save verified stops** to review everything. Turn off **Assume full tank** if you usually top up. With diesel and HVO going into one tank, only the last purchase closes the full-tank interval.

### Review a stop when you open the app

Leave **Review when opening** enabled. When you return to the garage, a pending stop shows the vehicle, time, odometer, candidate stations, products and payments. **Review matches** explains why PitStop needs your input. Use **Later** to keep the proposal or **Check scanned photos** to reopen it from Home.

- **Verify the station.** Compare addresses, MIMIT IDs and matching self-service or attended prices. Tied stations start unselected. You can also find a different station on the map. A confirmed station links every product in the stop. Correcting it later updates the other purchases for the same stop and vehicle.
- **Verify the readings.** Open a pump or odometer photo and zoom in. Original photos must still be readable in the gallery. Correct the mileage, price or quantity, deselect repeated entries and check the full-tank setting. The app checks odometer readings against vehicle history. For a diesel vehicle with two otherwise unidentified purchases, it can [suggest diesel for the larger volume and HVO for the smaller](docs/screens/equal-price-it.webp). Printed labels and unique station price matches take priority. You can swap the suggestion before saving.
- **Choose how much to automate.** Disable **Save verified stops** before your next visit to approve every stop. A single tap then confirms a consistent proposal. PitStop checks totals to the cent, odometer history, recent prices, duplicate entries and possible missing products. These checks do not establish a statistical confidence level.
- **Review uncertain prices.** For automatic matching, the station list must be from the day of the stop or the day before. A dated price report must be at most seven days old. PitStop asks for review when these checks fail. If the photo appears to contain two receipts, check each purchase and add any missing one separately.

[See the confirmation screens](docs/Guida.md#verifica-delle-soste) · [Test an automated stop on an Android emulator](docs/Build.md#replay-a-visit-on-an-android-emulator)

<img align="right" src="docs/screens/stops.webp" alt="Fuel stop detection, timing and photo settings" width="216">

### How the window adapts

The initial estimate is 20 minutes. PitStop learns how long stops take for your vehicle, including how late you take the last relevant photo. After two verified fills at the same station, it gives priority to your routine there. A long break after the photos has less influence than a wait before the first purchase. If you typically buy diesel and HVO, PitStop waits for the second product even when you take the odometer picture first. A missing product prompts a review. Only actual purchases can enter the log.

- **Short stop.** After several positions confirm departure, PitStop gives Android time to index photos taken during the stop. It excludes later photos taken on the road. Returning to the pump in time reopens the same window.
- **Long stop.** Staying nearby with missing readings extends the window up to 90 minutes automatically. A late picture leaves extra time for the second product. A single GPS jump does not close the window. If the signal disappears, the displayed deadline applies.
- **Parking nearby.** Choose **Skip stop** if you didn’t refuel. After repeated stops without a purchase, PitStop waits for stronger evidence that you have stopped at that station.
- **Manual control.** While parked, use **+ 10 min** to add time up to two hours from arrival, or **Finish now**. Choose **Manual stop · 20 minutes** to start a timed window. Turn off **Adaptive window** to use a fixed 20 minutes for future stops.

**Stop history** stays on this device. The recent GPS positions used for detection are held in memory. Up to 48 visits per vehicle from the last 90 days include station ID, day, duration, time to the last useful photo, distance from the station rounded to 25 m, and whether you refuelled. **Forget stop history** resets learning for this vehicle while keeping the logbook, trips and photos. [View both examples in the guide](docs/Guida.md#finestra-intelligente).

Station matching uses [MIMIT open data](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti) and preserves commercial names such as Gasolio, HVO and HVOlution. It also checks other listed products. The daily snapshot may lag pump prices. The optional live check sends nearby station IDs to [Osservaprezzi](https://carburanti.mise.gov.it/ospzSearch/), which can reveal the area. A price alone never establishes which fuel you bought.

GPS precision, Android battery management, camera folders and permissions can all affect detection. The scanner checks newly taken local camera images within the stop window. It does not continuously analyze your gallery. After a reboot or force-stop, check that monitoring is running.

<br clear="right">

## Live dashboard

<p align="center">
  <img src="docs/screens/driving-wide-it.webp" width="86%" alt="PitStop in landscape with simulated sensor data">
</p>

Set up the adapter while parked. Automatic connections keep the current dashboard on screen. The expand button opens driving view. The screen stays awake while it is showing an active trip. Speed and RPM take priority on the serial connection. Actual rates depend on the adapter. Temperature, tank level and DPF reads run at longer intervals.

- **ECU flow** shows the measured litres per hour. If the vehicle has no flow PID, **Estimate** uses current speed and the per-tank consumption model. The speed source is marked GPS when used. Estimates begin at 5 km/h. At idle only measured flow is shown.
- **Range** uses the same level as the fuel bar. The flag marks the estimated distance left and the pump marks the fuel remaining. A live percentage needs a known tank capacity to give a volume. In the [DPF panel](docs/screens/driving-regen-it.webp), an active regeneration is highlighted when the ECU reports it.
- **Trip** and **Today** show the fuel used on the current recording and since local midnight. Tap the row for measured and estimated portions. While parked, **Last trip** keeps the latest recording visible. Overlapping GPS and OBD sections count once. A ≈ symbol indicates an estimate and ≥ indicates a measured minimum when no average is available. These figures cover recorded driving only. **Since full** is independent and can span several days.
- **Start GPS with OBD** is opt-in per vehicle. Turn it on in **Connect adapter** or **Update mileage**, then grant precise location and notification permissions. GPS begins when you connect and ends on disconnect or connection failure. An existing manual trip remains independent. The dashboard shows OFF, waiting, error, REC or REC auto. Saving precise route points for replay and detecting fuel stops have separate switches.

## Quick setup on Home

A parked dashboard offers one setup choice at a time. Tap **Download Gemma 4** for local receipt, dispenser and odometer reading (2.59 GB). The voice pack is optional and separate (400 MB). Preview the voices with the play icon. Each transfer can run over mobile data or Wi-Fi. Each has a progress bar, byte count and individual pause and resume controls at the top. A check runs before new files become available.

Close a suggestion to skip it. Open **Set up PitStop** below the dashboard to revisit the choices. Fuel stop detection and photo access are separate from trip recording.

## Diagnostics and history

With the vehicle parked, connect an ELM327-compatible adapter and follow the vehicle's instructions for turning on the ignition. On Home, tap **Connect adapter**. Select the ELM327 in the paired list to start reading sensors. No separate start button is required.

**Next trip** · Bluetooth connections start when you open PitStop. The app checks for a live sensor reading before it starts recording automatically. If the car is unavailable, the dashboard shows the connection state and a retry control. Stop from the dashboard or notification to pause. **More → OBD adapter** lets you change or forget the adapter and turn automatic connections off. An older installation with one vehicle keeps its previous adapter. With several vehicles, select the correct adapter per car.

**Start with the car stereo** · Choose **All options → Start with the car’s Bluetooth** or tap **Choose car Bluetooth** on Home. Select the paired audio device you normally use for calls and approve the Android prompt. Use the stereo as the trigger and the ELM327 for data. When the stereo connects, PitStop can wake with its screen closed and checks the adapter for up to 90 seconds. No continuous background scan is needed. The Wi-Fi option stays manual.

**Trip distance** · Turn on **Start GPS with OBD** if you want a linked trip. With location access limited to app use, GPS joins a radio-started session when you open PitStop. To start both with the screen locked, grant **Allow all the time** after enabling trip GPS. A manual GPS trip keeps its own stop control. See [Android background service rules](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

| Connection | Setup |
| --- | --- |
| Classic Bluetooth | Pair in Android settings, then choose the adapter in PitStop. |
| Bluetooth LE | Scan nearby. The adapter needs a supported serial GATT service. |
| Wi-Fi | Join the adapter network. Enter its private IPv4 address and TCP port. Android 17 may ask for local network access. |

The app reads supported Mode 01 sensors, stored Mode 03 trouble codes and Mode 09 fuel counters when advertised. **OBD-II → DPF & soot** shows available filter data. The optional [Grandland X 1.5 diesel profile](docs/Grandland.md) for Bosch MD1CS003 offers fixed sensor requests and a separate switch to request a temporary extended diagnostic session when stationary. If a reading fails, inspect **ECU response → Details**. PitStop cannot clear codes, force a regeneration or change calibration. The profile uses a revised byte order for five measurements. It distinguishes DPF inlet and outlet, pre-catalyst inlet and outlet, DeNOx and numbered EGT probes. **ECU response → Details** compares two interpretations of soot mass. Confirm sensor support and byte order on the actual ECU. Developers can [simulate a Wi-Fi adapter](docs/Build.md#simulate-a-wi-fi-adapter) with no car attached.

PitStop integrates live samples before saving history roughly every 15 seconds and at the end of the session. RPM is live-only by default. Enable **Save RPM to history** in the connection screen to include it in those samples. You can stop from the notification or dashboard. Operate the controls while parked.

<p align="center">
  <img src="docs/screens/log.webp" alt="Searchable timeline of purchases and maintenance" width="31%">
  <img src="docs/screens/statistics.webp" alt="Spending by month and full-tank consumption" width="31%">
  <img src="docs/screens/welcome.webp" alt="First run with settings, demo, import and restore controls" width="31%">
</p>

**Log and costs.** Keep separate vehicles, currencies and unit preferences. Record fuel, service expenses and reminders by mileage or date. Consumption uses the distance between full tanks, includes partial fills and resets across missed stops. Liquid consumption excludes kg and kWh entries. Use **Log → Charts** for spending, consumption and price trends.

## Recognition and privacy

- **Download Gemma 4** starts a separate 2.59 GB download on mobile data or Wi-Fi. The top bar shows progress and offers pause and resume. PitStop verifies [this Gemma 4 E2B-it file](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/tree/6e5c4f1e395deb959c494953478fa5cec4b8008f) before use. Remove it under **More**. Model availability elsewhere on the phone is independent.
- In the foreground, the reader uses the downloaded model with [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md), then tries [Gemini Nano](https://developers.google.com/ml-kit/genai/prompt/android/get-started) if Android reports it available. The prompt is in English. A batch contains at most three images from the same stop. Invalid output gets a targeted retry. The bundled seven-segment reader and Latin-script OCR work without a generative model and handle background monitoring. Cloud reading requires a separate choice for each image.
- Optional [OpenAI image reading](https://developers.openai.com/api/docs/guides/images-vision) works inside the app through your private server. Choose it separately for each photo. It requires a server-side API key and may incur API charges. Local reading takes over if the service fails. **Background scans always run locally.**
- The logbook lives in the app's private SQLite database. The review queue holds extracted readings, station candidates and local photo references for pending stops. The last day comparison and an interrupted scan are kept locally for up to 24 hours from the scan, including references needed to review older shots. The last edit or accepted day can be undone locally. The undo record stays outside garage exports and server sync. The linked station name and ID remain in the log, backups, CSV and optional sync. They can identify your location. PitStop does not keep a copy of the scanned image in the logbook. Saving a GPS route is a separate opt-in. Original photos stay wherever your camera saved them.
- Use **More → Save a backup** before reinstalling, merging or restoring. JSON contains all vehicles, entries, mileage checkpoints and OBD sessions. Restoration replaces local records after confirmation. Photos, bookmarked clips, route points, saved station coordinates, stop history, pending stops, settings and credentials are excluded. Exported JSON and CSV files are readable, so keep them private.

## Optional server

[Run the Go server behind Nginx](server/README.md) under a path such as `/pitstop/`. Sync is manual. Review changes and resolve conflicts before applying. The server stores a readable copy and five previous snapshots, with an authenticated web viewer for the latest sync. The app works without it.

The web viewer also supports English and Italian. The web [logbook filter](docs/Guida.md#registro-sul-server-facoltativo) shows all purchases at a linked station. It counts a shared diesel and HVO stop once and shows the amount spent there. Filtering never changes the full backup.

Download a prebuilt Linux server for [x86-64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop-server-linux-amd64.tar.gz) or [ARM64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop-server-linux-arm64.tar.gz). Both include source code, the web dashboard and deployment files. [Checksums](downloads/servers.sha256)

<img src="docs/screens/server.webp" width="760" alt="Personal web dashboard with example Italian data">

## Project

- [Build instructions and test coverage](docs/Build.md)
- [Car illustrations and collection artwork](docs/Artwork.md)
- [ADR data, Wikipedia text and Wikimedia Commons credits](docs/ADR.md)
- Maps by [OpenFreeMap](https://openfreemap.org/) · © [OpenMapTiles](https://openmaptiles.org/) · © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)
- [Supertonic 3 model terms](mobile/src/main/assets/licences/Supertonic-3-OpenRAIL-M.txt) · [ONNX Runtime](mobile/src/main/assets/licences/ONNX-Runtime-MIT.txt) · [Runtime notices](mobile/src/main/assets/licences/ONNX-Runtime-NOTICE.txt)
- [LiteRT-LM licence](mobile/src/main/assets/licences/LiteRT-LM-LICENSE.txt) · [LiteRT-LM notices](mobile/src/main/assets/licences/LiteRT-LM-NOTICE.txt)
- [MapLibre Native licence](mobile/src/main/assets/licences/MapLibre-Native-BSD.txt) · [SDK source](https://github.com/maplibre/maplibre-native/tree/android-v13.8.1)
- [Manrope font licence](mobile/src/main/assets/licences/Manrope-OFL.txt)
- Italian fuel data © Ministero delle Imprese e del Made in Italy, [IODL 2.0](https://www.dati.gov.it/iodl/2.0/). The app downloads the national files when needed. No user log, photo, server token or signing key is part of this repository.

PitStop is an independent project. Fuelio CSV import and OBD compatibility do not imply affiliation with other apps or adapter vendors.

# Trips & moments

Open **Trips & moments** from Home or **More**. The app starts on the dashboard. Trip summaries and comparisons stay here until you choose to open them. **Explore demo** uses synthetic readings, routes and fill-ups.

<p align="center">
  <img src="screens/trips-en.webp" width="31%" alt="Trip distance, duration and a speed trace">
  <img src="screens/replay-en.webp" width="31%" alt="Replay with an offline route and a time slider">
  <img src="screens/moment-en.webp" width="31%" alt="Saved moment showing RPM, other readings and sensor positions">
</p>

## Mark a moment

During a live OBD session the bookmark button in the dashboard or driving view marks an instant. There is also a notification action. The existing microphone in driving view accepts a small set of explicit commands. Tap it once, then say **PitStop, mark this moment**, **Save this moment** or **Mark now**. Italian examples include **Segna questo momento**, **Salva questo momento** and **Segna adesso**. The microphone uses the Android recognition service and is never continuously listening. A voice engine may use its provider's network service. Use the controls while parked or ask a passenger for help.

The timestamp is the tap time. Moment commands work before the UN catalogue is loaded. Closing the voice panel during a first number lookup cancels the pending entry. PitStop keeps a rolling in-memory buffer during a connection. A bookmark retains readings up to 60 seconds before and after the tap. The extra 20 seconds of memory allow the speech service to finish. A command that arrives too late or refers to another session is rejected. Two presses in less than three seconds count as one. Bursts are coalesced in 100 ms slots. Actual sampling depends on the adapter.

- The first part is written immediately, then updated approximately every five seconds as readings arrive. Ending the connection saves the available part. A trip that just started or an interrupted connection can yield a shorter clip. The card reports actual coverage.
- This clip may contain RPM even when **Save RPM to history** is off. Ordinary trip history keeps its own sampling and RPM preferences. Unmarked high-frequency readings leave memory at disconnection.
- In **Moments**, choose a card, play or scrub the graph, select a sensor, add a note or share a CSV. The file contains relative milliseconds, readings in metric units and status fields. It omits the absolute time, vehicle and trip IDs, location, odometer and note. Missing values remain blank.
- Moment data and notes live in the app's private database. Deleting the trip keeps the bookmarked moment. Delete it from its detail page or remove the vehicle. Your database and any copies already sent to a recipient have separate lifetimes.

## Replay a trip

**Trips** shows the latest recording first with a summary and earlier sessions below. OBD and GPS recordings that cover the same trip are matched to avoid showing duplicate journeys. Use the slider to compare the speed, selected sensor and vehicle diagram at one instant. The standard history is sampled more slowly than a marked clip. Gaps can produce empty sections in the trace.

**Keep the route on this phone** is off by default, per vehicle. Turn it on before a GPS recording if you want to see the route. GPS recording and route storage are separate controls. Previously recorded distance alone cannot recreate a route. Turn it off to stop keeping future traces. Remove a saved route from the trip or clear the vehicle's routes from route settings.

The default route drawing uses the saved points offline. Missing segments stay separate. **Street map** downloads the visible map area from [OpenFreeMap](https://openfreemap.org/), using MapLibre, © OpenMapTiles and [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Coordinates for the route, bookmarked clips and notes are excluded from the garage backup, standard exports and personal server. Keep that in mind before clearing app data or uninstalling PitStop.

## Read the numbers

- The trip summary distinguishes ECU counters, integrated fuel flow, estimated fuel and combined results. Estimates can use earlier full-to-full cycles available at the time of the trip. GPS distance paired with OBD counts once. A comparison needs at least three earlier trips with comparable distance and average speed and measured consumption.
- **Trends** compares the median of three recent suitable trips with five to twenty earlier ones. It checks consumption, coolant temperature and voltage separately. A difference is highlighted only when all three recent values move far enough in one direction. No push notification or automatic intervention follows. See the [matching rules](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/insights/Insights.kt).
- The **DPF** estimate refers to the displayed reading. It uses distance since the last regeneration and either the median of three to five observed counter intervals or an available ECU average. It withholds a remaining distance for conflicting evidence, unexplained jumps, an active regeneration or an elapsed interval. [Detailed logic](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/insights/Dpf.kt) and [Grandland data limitations](Grandland.md). Old snapshots keep the values that the original app version decoded.
- **HVO Lab** groups full-to-full cycles by the HVO percentage **purchased at the opening fill**. A joint 15 L HVO and 35 L diesel purchase belongs to the 30% group. Residual fuel can change the true mix. Measured litres at the closing fill determine consumption. Ambiguous cycles are excluded. **Similar use** requires at least two cycles for each of two blends, comparable average speeds and trip lengths, and OBD coverage of at least 60% of the distance. The display also reports observed DPF counter resets and available temperature data. Traffic, weather, loads and driving habits can all influence the figures. [Cycle selection](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/insights/HvoLab.kt).

<p align="center">
  <img src="screens/trends-en.webp" width="36%" alt="DPF distance estimate and passive comparisons">
  <img src="screens/lab-en.webp" width="36%" alt="HVO purchase percentages compared across full-to-full cycles">
</p>

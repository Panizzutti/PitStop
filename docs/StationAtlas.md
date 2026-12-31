# European stations and detour costs

**Italiano** · Dal menu **Altro → Conviene deviare?** apri **Distributori in Europa**. Scegli un Paese e imposta la zona. La prima posizione proposta è un riferimento per la ricerca. Per usare il GPS tocca il mirino. **Tutti gli impianti** scarica le posizioni una volta. **Prezzi locali** interroga i fornitori disponibili. Per i dettagli vedi la [guida in italiano](Guida.md#conviene-deviare).

## Is a detour worth it?

Open **More → Worth the detour?** or use a station on the Italian price map. Compare the same grade and quantity at two pumps. Set the first price to what you would pay on the original route. You can enter both prices, your expected consumption and the complete extra distance offline.

For example, 45 litres at €1.702/L instead of €1.829/L save €5.715 before travel. Driving an extra 8.4 km at 6.1 L/100 km burns about 0.51 L valued at €0.94. That leaves **€4.78** before tolls, time and other running costs. The break-even distance is about 51.2 km. Displayed totals use unrounded inputs.

- Bring a different currency into the comparison using a manual rate or the [ECB reference rates](https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html). Enter units of the second currency for one unit of the first. The ECB download is common to all currencies. Card charges are excluded.
- List distances are straight-line distances. The optional [OSRM Table](https://project-osrm.org/docs/v5.24.0/api/#table-service) estimate sends the selected start, station and optional destination to `router.project-osrm.org` on request. With a destination, PitStop subtracts the direct drive from the drive via the station. Otherwise it adds the outward and return legs separately. It rejects missing legs and snaps more than 350 metres from the chosen points. Road estimates are indicative.
- Street maps request the visible area from [OpenFreeMap](https://openfreemap.org/). Maps use MapLibre and © OpenMapTiles, with [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Opening Google Maps hands it the selected coordinates. The [public routing service](https://routing.openstreetmap.de/about.html) has limited capacity. Avoid scripted requests. Use a provider with adequate capacity for wider distribution.
- **Add a fill-up** brings the station name and identifier into an editable entry. Only single-product quotes in the vehicle currency with a reported date in the past seven days or today can prefill the price here. Check the actual receipt. A calculated blend price, an undated quote or a foreign currency leaves the price for you to enter. The existing Italian stop detector uses its own stricter matching rules.

## Station positions

The [optional station download](../downloads/Europe-20261231.tsv.gz) is a derived database **© [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)**, distributed under the [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/). The database has its own licence separate from the application code. The downloadable, machine-readable database and [conversion script](../tools/station_atlas.py) are available for reuse under the applicable terms.

The 31 December 2026 snapshot contains 173,615 points in 51 countries and territories, including 22,703 in Italy. The UK is excluded. It is a selection of mapped fuel stations, with gaps, particularly near borders, on islands, in the far north and outside the continental bounds. A location can have moved, closed or changed brands. Product hints require explicit tags. No listed tag guarantees that a pump works or that a fuel is in stock.

| Area codes in this snapshot | Coverage |
| --- | --- |
| AD AL AM AT AZ BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GE GR | Mapped points inside the extract |
| HR HU IE IS IT KZ LI LT LU LV MC MD ME MK MT NL NO PL PT RO | Mapped points inside the extract |
| RS RU SE SI SK SM TR UA VA XK | Mapped points inside the extract |

**All stations** retrieves one 3,556,372 byte file from GitHub without sending the search coordinates. The app verifies the length and SHA-256 before replacing its local copy. Search by area and radius, or enter part of the name, brand, street or town for a search in the selected country. Text search ignores the radius. The bin icon removes the downloaded file. The street map and price services require separate connections.

## Price sources

Prices are fetched separately from the OpenStreetMap database. No country has guaranteed full coverage. The app shows available grades, the source and a date if supplied. For other regions you can enter posted prices directly. The app accepts an HVO offer only when explicitly identified.

| Region | Source and conditions |
| --- | --- |
| Italy | [MIMIT national files](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti) under IODL 2.0. Self-service, attended and HVO/diesel comparisons. |
| France, Spain, mainland Portugal | [National feeds and reported products](PricesWest.md). Distinct reporting dates. |
| Denmark and Iceland | [Selected networks and Gasvaktin](PricesNorth.md). Coverage varies by grade. |
| Germany | [Tankerkönig · MTS-K](https://creativecommons.tankerkoenig.de/) under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). [Personal key and provider conditions](PricesNorth.md#germany). Sends the search centre and radius on request. |
| Croatia and Moldova | [Min2Go and ANRE](PricesCentral.md). Check the displayed grade and date information. |

Except for the German service, the integrated providers use country or network downloads. PitStop filters those files locally. The prices and search centre are separate from the garage sync. Saving a fill-up includes the selected station and the purchase in the garage.

### Snapshot checks

On 31 December 2026 a manual JVM check ran the compiled Android lookup code with a 15 km radius around each capital reference point. It found diesel offers at 268 sites near Paris, 355 near Madrid, 214 near Lisbon, 109 near Zagreb, 158 near Chișinău, 75 near Reykjavík and 50 near Copenhagen. These are counts from a single check. They can change with prices, availability and the provider. Germany was checked with synthetic responses only. An OSRM sample in Turin returned 4.1054 km directly and 4.5975 km via the selected point. The estimate used the extra 0.4921 km.

## Rebuilding the station file

Use local extracts or a suitably provisioned Overpass instance. The original country groups used this schema, with the area selector changed for each group. Preserve the area rows that precede each country's points. For Russia and Kazakhstan the request also limited the selected facilities to the bounding box `(34,-26,72,61)`.

```text
[out:csv(::type,::id,::lat,::lon,"ISO3166-1",name,brand,operator,access,"addr:city","addr:street","fuel:diesel","fuel:hvo","fuel:hvo100","fuel:HVO100","fuel:octane_95","fuel:lpg","fuel:e85";true;"\t")][timeout:135][maxsize:268435456];
area["ISO3166-1"~"^(CH|LI)$"]["admin_level"="2"]->.region;
foreach.region->.nation(
  .nation out tags;
  nwr["amenity"="fuel"](area.nation);
  out center;
);
```

Write the grouped files as UTF-8 `eu-*.tsv` under a private working directory. From the project root, substitute the actual snapshot date for `YYYYMMDD`.

```sh
python3 tools/station_atlas.py /path/to/extracts downloads/Europe-YYYYMMDD.tsv.gz
sha256sum downloads/Europe-YYYYMMDD.tsv.gz
wc -c downloads/Europe-YYYYMMDD.tsv.gz
```

The converter filters access tags and coordinates, sanitises labels and deduplicates by OSM identifier or rounded point. Records are sorted and contain latitude and longitude scaled by 100,000, country code, object type and ID, fuel flags, brand or name, and a short address. The flags D, H, P, L and E represent reported diesel, HVO, 95 petrol, LPG and E85. The snapshot SHA-256 is `92b2202eb0ba76983d4cf4e18b0f2efb0e9733abacf6011b229668ce61fdd140`.

Update the name, bytes and digest in [Atlas.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/europe/Atlas.kt), review the [tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/EuropeTest.kt), size labels and documentation, and keep previous named downloads for older APKs. A newer extract can have different points and checksums.

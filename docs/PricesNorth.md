# Fuel prices in northern Europe

These are lookup results for a selected radius and fuel, in the supplier’s currency per litre. A station can have several grades. Keep its product name visible and compare prices only within a currency. A blank date means the supplier omitted the time of the report. Always check the pump display before refuelling.

## Sources used by the app

### Iceland

[Gasvaktin](https://gasvaktin.is/) is an independent project. Its [data and reuse notes](https://github.com/gasvaktin/gasvaktin#readme) expressly allow use of current and historical data. The repository carries an [MIT licence](https://github.com/gasvaktin/gasvaktin/blob/master/LICENSE), copyright 2016 gasvaktin. PitStop fetches the [nationwide JSON file](https://raw.githubusercontent.com/gasvaktin/gasvaktin/master/vaktin/gas.min.json) on demand and calculates distances locally.

Only regular diesel and 95 octane prices in ISK are included. Card discounts and the members-only Costco station are excluded. Gasvaktin combines retailer prices with a static list of locations. Its JSON has no individual timestamps.

### Denmark

[Section 16a of the Danish price disclosure rules](https://www.retsinformation.dk/eli/lta/2025/1351) and the [Danish Competition and Consumer Authority’s API guidance](https://kfst.dk/media/e23na2zv/20251216-vejledning-til-udarbejdelse-af-api-a.pdf) describe public machine access to pump prices. PitStop queries three retailer-operated public services directly for price comparison in DKK. Each quote credits its retailer. Coverage is partial.

| Network | Public interface | Included products |
|---|---|---|
| OK | [API documentation](https://www.ok.dk/globalassets/pdfer/diverse/offentlig-api-dokumentation.pdf) and [snapshot](https://mobility-prices.ok.dk/api/v1/fuel-prices) | Svovlfri Diesel, Blyfri 95, Oktan 100 |
| Shell | [Retailer’s API link](https://shellservice.dk/pumpepriser) and [snapshot](https://shellpumpepriser.geoapp.me/v1/prices) | FuelSave Diesel, V-Power Diesel, Blyfri 95 and V-Power with the supplied octane |
| OIL! | [Public API documentation](https://www.oil-tankstationer.dk/fileadmin/user_upload/dk/downloads-dk/Oil-API-Dokumentation-V3.pdf) | Diesel B7, 95 E10 and BIO100 Diesel. [OIL! identifies this specific product as HVO](https://www.oil-tankstationer.dk/om-oil/produktinformation/braendstof/). |

Requests contain no coordinates. The OIL! request specifies only the selected grade. HVO searches use this network alone. The other searches can return partial results when a retailer is unavailable. The date comes from each Shell price or the station update for the other two networks. Dates in the future or older than 30 days are excluded using the Copenhagen calendar.

[Go’on](https://goon.nu/wp-content/uploads/2025/12/Goon_Standerpriser_API_Dokumentation.pdf) requires a personal token. [Uno-X](https://erhverv.unoxmobility.dk/privat/braendstofpriser) directs developers to request access. The [Circle K and INGO country response](https://www.ingo.dk/media-assets/uploads/2026-03/DK%20Fuel%20Prices%20API%20doc%202_1.pdf) returned addresses without coordinates. PitStop avoids guessing their locations.

### Germany

[Tankerkönig](https://www.tankerkoenig.de/) provides MTS-K price information under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). It is on the [Bundeskartellamt’s list of authorised consumer services](https://www.bundeskartellamt.de/DE/Aufgaben/MarkttransparenzstelleFuerKraftstoffe/TankApps/tankapps_node.html). PitStop converts each reported grade to a separate quote in EUR, with the original price and opening status when supplied.

- Use your own registered and activated key from [Tankerkönig onboarding](https://onboarding.tankerkoenig.de/). The optional German provider has no built-in credentials. No key is required to consult the website directly.
- A user-initiated lookup transmits the requested centre and radius (up to 25 km) to Tankerkönig. Keep every compatible reported price, including those for closed stations. An unavailable grade has no quote. The radius endpoint does not supply per-price dates.
- Follow the [API usage rules](https://creativecommons.tankerkoenig.de/?page=info) and [agreement](https://onboarding.tankerkoenig.de/geschaeftsbedingungen). Avoid background requests, bulk collection and unsolicited filtering. Keep Tankerkönig attribution in the app and any store listing. Do not republish datasets, keys, request URLs or transport errors. The service restricts access by fuel retailers, oil companies and related organisations.

## Verification on 31 December 2026

The Android parsers were run on the JVM against public HTTPS responses. The counts below describe those snapshots only. No live German credentials or demo key were used. Tests for Germany use synthetic responses and a randomly generated placeholder with a fake transport.

| Source | Observed coverage |
|---|---|
| Gasvaktin | [Price file updated on 30 December](https://github.com/gasvaktin/gasvaktin/commit/1aac59a3730c27637aac366e1d7543d0466141b4), 243 stations in the download, 242 eligible for each grade |
| OK, Shell, OIL! | 691, 213 and 72 station records respectively. After product and date checks, 970 station IDs offered diesel, 961 offered petrol and 17 offered HVO. |

## Manual checks and coverage limits

The following links explain the current omissions. A national average, a regulated maximum or a price for a chain cannot stand in for a price at a particular pump. The [European Commission’s Weekly Oil Bulletin](https://energy.ec.europa.eu/data-and-analysis/weekly-oil-bulletin_en) provides country-level context for EU members.

| Country | Manual reference and reason for keeping it outside the automatic lookup |
|---|---|
| Belgium | [FPS Economy](https://petrolprices.economie.fgov.be/petrolprices/) publishes national ceilings. Commercial station data are offered [separately by Fuel Media Service](https://fuelmediaservice.com/fr/data-supply/). |
| Netherlands | [ANWB](https://www.anwb.nl/auto/brandstof/tankstation-in-de-buurt) explains how to check nearby stations. The [ACM report](https://www.acm.nl/nl/publicaties/rapport-prijstransparantie-brandstofprijzen) describes limited access to current price data. [CBS](https://www.cbs.nl/nl-nl/cijfers/detail/80416ENG) reports weighted averages. |
| Switzerland | [TCS price map](https://benzin.tcs.ch/) and [conditions of use](https://benzin.tcs.ch/downloads/Conditions%20dutilisation_TCS%20Radar%20prix%20des%20carburants_2024_02.pdf). No third-party data reuse grant was identified for this map. [Benzio](https://benzio.ch/de/about/api-benzio) advertises developer access, but keyless access and reuse terms could not be verified. |
| Lithuania | [LEA station map](https://degalukainos.ena.lt/). [LEA encourages reuse](https://www.ena.lt/Naujiena/dk-realiuoju-laiku-20261231/) with [credit to the agency and primary sources](https://www.ena.lt/eda/). Both the [LEA price endpoint](https://api-degalukainos.ena.lt/api/v1/public/prices/latest) and the [secondary data](https://degalu-kaina.lt/duomenu-saltinis) returned HTTP 403 to the direct client. |
| Latvia | [Economics Ministry monitor](https://www.em.gov.lv/lv/degvielas-cenu-monitorings) and [reported average prices](https://data.gov.lv/dati/lv/dataset/videjas_cenas). The [separate Latvian prices API](https://api.atvertiedati.lv/docs/prices) advertises chain prices and requires an API key. |
| Estonia | [Estonian Competition Authority market review](https://www.konkurentsiamet.ee/en/news/estonian-fuel-market-functioning-needs-effective-supervision-and-transparency-serve-consumers). [FuelEst](https://fuelest.ee/en) offers driver reports. No reusable public station feed was verified. |
| Finland | [Statistics Finland](https://pxdata.stat.fi/PxWeb/pxweb/en/StatFin/StatFin__khi/11xx.px/) publishes monthly averages. [Litrahinta](https://litrahinta.net/tietoa) describes a driver-reporting service. No open licence for its price feed was verified. |
| Sweden | [Swedish Energy Agency](https://pxexternal.energimyndigheten.se/pxweb/en/Energimyndighetens_statistikdatabas/Energimyndighetens_statistikdatabas__Energiindikatorer__12__12.7/) publishes historical aggregate prices. [Bensinpriser](https://bensinpriser.nu/) has station listings, with no verified keyless data reuse agreement. |
| Norway | [Statistics Norway](https://www.ssb.no/statbank/table/09654/) gives monthly prices. [Drivstoffpriser open data](https://drivstoffpriser.github.io/Drivstoffpriser-App/data/index.html) is available under [ODbL](https://github.com/Drivstoffpriser/Drivstoffpriser-App#readme), but its 31 December export contained 202 reports and the newest was dated 15 May 2026. |
| Ireland | [SEAI](https://www.seai.ie/blog/fuel-price-comparison) publishes a quarterly comparison. [FuelFinder.ie](https://www.fuelfinder.ie/) shows station reports, with [terms](https://www.fuelfinder.ie/terms) excluding automated scraping. |

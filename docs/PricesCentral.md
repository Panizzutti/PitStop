# Station price sources in Croatia and Moldova

**Italiano** · [Croazia](#croatia) in euro e [Moldova](#moldova) in lei moldavi. Il telefono scarica il listino nazionale senza inviare le coordinate al fornitore dei prezzi. Manca la data di aggiornamento di ogni singolo prezzo. Controlla il carburante e il prezzo alla pompa.

For each of these sources PitStop requests one national file over HTTPS. Distance filtering and the detour estimate run on the phone. The request to the price publisher contains no location, vehicle details or selected station. The publisher can still see the requesting IP address.

Check the price and grade on the pump. Neither national file provides a timestamp for each price, so PitStop leaves that date blank. A recent download can contain an old report. Neither source confirms HVO, opening status, card eligibility or the availability of self-service. A station may have several grades at different prices.

## Croatia

[Min2Go](https://mzoe-gor.hr/) · Ministarstvo gospodarstva Republike Hrvatske · [national data file](https://webservis.mzoe-gor.hr/data.gz) · [ministry reuse policy](https://mingo.gov.hr/pravo-na-pristup-informacijama/2392?big=1).

Sadrži informacije tijela javne vlasti u skladu s [Otvorenom dozvolom](https://narodne-novine.nn.hr/clanci/sluzbeni/2017_07_67_1577.html) (Prilog I). Izvor je [Min2Go, Ministarstvo gospodarstva Republike Hrvatske](https://webservis.mzoe-gor.hr/data.gz). PitStop povezuje zapise o postajama i gorivima, usklađuje koordinate, filtrira cijene i prikazuje vlastitu procjenu troška vožnje.

PitStop joins station tariffs to the product table by fuel ID, checks both coordinate orders against Croatia's bounds, and shows the original grade names and EUR per litre. It uses Eurodizel (codes 7, 8), Eurosuper 95 and 100 (1, 2, 5, 6), and Autoplin (9). It excludes dyed diesel, heating oil, bottled gas and generic biofuels.

Some legacy entries still contain amounts in kuna or cents. The parser accepts €0.30–2.50 per litre of LPG and €0.50–5.00 for petrol or diesel. It screens out extremely old-looking tariff IDs using the lower Tukey outer fence across all national tariff IDs (Q1 − 3 × IQR). This is a heuristic. It can miss old reports or omit a valid unchanged price. It avoids sending a list of nearby stations to the individual history service. The [example station history](https://webservis.mzoe-gor.hr/api/cjenici-postaja/803) illustrates why historical euro prices can look plausible.

## Moldova

[ANRE](https://anre.md/) · [e-Carburanți](https://ecarburanti.anre.md/pages/lowprice.html) · [public data file](https://api.ecarburanti.anre.md/public/) · [ANRE's explanation of the daily reports](https://anre.md/index.php/in-atentia-consumatorilor-de-carburanti-anre-a-lansat-o-platforma-electronica-de-monitorizare-a-preturilor-la-produsele-petroliere-3-396).

Conține informații de la [ANRE, e-Carburanți](https://api.ecarburanti.anre.md/public/). PitStop selectează stațiile active, convertește coordonatele și estimează costul deplasării. [Licența standard pentru date deschise, HG 563/2025, anexa 2](https://www.legis.md/cautare/getResults?doc_id=150592&lang=ro).

The reference for public information reuse is [Law 109/2025, articles 4 and 10](https://www.legis.md/cautare/getResults?doc_id=148946&lang=ro). The ANRE response contains no separate licence field. PitStop reads public prices on demand and does not bundle or republish the database. It discards company identifiers, contact details and licence records. The data are provided as available, without an assurance of accuracy or endorsement.

The app reads active stations with individual reports for Motorină, Benzină A95 and GPL in MDL per litre. It does not substitute national price ceilings. It converts [Web Mercator](https://proj.org/en/stable/operations/projections/webmerc.html) metres to geographic coordinates. Since no public station ID is provided, the rounded projected coordinates identify each site. A correction to a station's coordinates may change its ID.

## Verification

A check on 31 December 2026 used the national files and the same Kotlin parsers as the app. Counts refer to distinct station IDs after validation, including the Croatian outlier filter. They will vary over time.

| Source | Response size | Station records | Diesel | Petrol | LPG |
| --- | ---: | ---: | ---: | ---: | ---: |
| Min2Go | 337,447 bytes compressed | 914 | 834 | 830 | 472 |
| ANRE | 551,857 bytes | 761 | 551 | 551 | 425 |

[CentralTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/CentralTest.kt) uses synthetic inputs and needs no network. Both publishers can change their file layouts. A failed download or unknown grade must never become a zero price.

## Other countries checked

| Area | Finding |
| --- | --- |
| [Austria](https://www.e-control.at/web/guest/spritpreisrechner) | E-Control's FAQ explicitly excludes third-party apps from reuse. |
| [Slovenia](https://goriva.si/goriva/terms-of-use/) | Section 7 requires an access request for the API. |
| [Cyprus](https://data.gov.cy/el/dataset/paratiritirio-lianikon-timon-kaysimon-api) | The open data listing requires an application for XML access. |
| [Greece](https://www.fuelprices.gr/) and [Romania](https://monitorulpreturilor.info/Home/Gas/Descriere) | Public comparison services exist. We could not verify a reusable, keyless download with station prices and coordinates. |
| [Czechia](https://data.csu.gov.cz/datastat/data/VYBER/CENPHMTT01?lang=cs), [Slovakia](https://slovak.statistics.sk/ExportPdf2/PdfExportSrvlt?Document=39be4c33-7a40-4bd7-8ebe-4a6b7d3b86fe) and [Hungary](https://ksh.hu/s/en/experimental-statistics/publications/motor-fuel-price-statistics-2026-12-04/) | The statistical sources reviewed publish averages. PitStop never assigns such figures to individual pumps. |

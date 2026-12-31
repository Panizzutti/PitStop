# Fuel prices in France, Spain and Portugal

PitStop downloads official price lists over HTTPS when a lookup is requested. The search radius and coordinates stay on the phone for these three providers. The Portuguese request identifies the fuel group. Each provider sees the network request, including the IP address.

Prices are in euros per litre. A station can publish several grades, so its ID can have multiple offers. The product name identifies each grade. Compare the grade your vehicle uses. A published price does not guarantee that the pump is open or that the price is unchanged.

| Area | Source and coverage | Date shown |
| --- | --- | --- |
| France | [French government open data](https://www.prix-carburants.gouv.fr/rubrique/opendata/) under the Licence Ouverte. Gazole, SP95, SP98, E10, E85 and GPLc. | Last update for that product. An unchanged price can carry an older date. |
| Spain | [MITECO Geoportal](https://geoportalgasolineras.es/geoportal-instalaciones/Inicio), land stations selling to the public. Gasóleo A, Gasóleo Premium, 95 and 98 E5/E10 including 95 E5 Premium, 95 E85 and GLP. | Date of the ministry's price list. The [API](https://energia.serviciosmin.gob.es/ServiciosRESTCarburantes/PreciosCarburantes/help/operations/PreciosEESSTerrestres) has no individual price-change timestamp. |
| Mainland Portugal | [Direção-Geral de Energia e Geologia (DGEG)](https://precoscombustiveis.dgeg.gov.pt/). Gasóleo simples and especial, Gasolina 95 and 98 including especial, GPL Auto. | Last update for that product. The time next to DGEG is mainland Portuguese local time, as published. |

**HVO.** None of these feeds identifies HVO unambiguously. Spain reports all fully renewable diesel under one heading, including HVO, as specified in [MITECO's reporting instructions, page 5](https://www.miteco.gob.es/content/dam/miteco/es/energia/files-1/risp/normativa/Documents/Anexos%20Orden%20ITC23082007%20modificados%20por%20Resolucion%205%20diciembre%202025.pdf#page=5). PitStop excludes that heading, biodiesel, heating fuel and non-road diesel.

**Luxembourg.** The [government price limits](https://guichet.public.lu/en/entreprises/commerce/prix-horaires/prix/liberte-prix.html) apply at national level. PitStop leaves individual station prices unfilled from this source.

## Reading the dates

- **Italiano** · La data indica l’ultimo aggiornamento del prezzo in Francia e nel Portogallo continentale. L’ora accanto a DGEG è quella di Lisbona. In Spagna la data si riferisce al listino ministeriale.

## Data checks

- The [French ZIP feed](https://donnees.roulez-eco.fr/opendata/instantane_ruptures) includes out-of-stock notices. The reader processes XML incrementally, checks for outages before returning a station's prices and uses the street as the label because the government omits brands. Coordinates are in hundred-thousandths of a degree.
- The [Spanish JSON feed](https://energia.serviciosmin.gob.es/ServiciosRESTCarburantes/PreciosCarburantes/EstacionesTerrestres/) includes regional codes and several rates. Only public sales marked `P` are eligible.
- [DGEG's product list](https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/GetTiposCombustiveis) supplies the identifiers for [diesel](https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/PesquisarPostos?idsTiposComb=2101,2105&qtdPorPagina=25000&pagina=1), [petrol](https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/PesquisarPostos?idsTiposComb=3201,3205,3400,3405&qtdPorPagina=25000&pagina=1) and [LPG](https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/PesquisarPostos?idsTiposComb=1120&qtdPorPagina=25000&pagina=1). The reader rejects a partial page and ignores unexpected products.

On 31 December 2026 the national downloads contained 9,846 French stations (1.23 MB ZIP), 11,424 Spanish stations (12.15 MB JSON) and 5,668 diesel, 6,030 petrol and 417 LPG price rows for mainland Portugal (0.15–2.25 MB per group). The Kotlin readers and an independent check agreed on 910 offers within 15 km of central Paris, 1,236 in Madrid and 919 in Lisbon. These counts describe the samples before ranking and change over time.

The [offline tests](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/WesternTest.kt) use synthetic responses and run with `./gradlew :mobile:testDebugUnitTest --tests io.github.panizzutti.pitstop.WesternTest`.

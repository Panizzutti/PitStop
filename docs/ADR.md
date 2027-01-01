# What is on the orange plate?

PitStop is a guide for curious passengers and parked drivers. **The four digits in the lower row are a UN number.** Keep leading zeroes. Where present, the upper row is a hazard identification number, sometimes called a Kemler code. It can start with X. Leave it empty if you only saw the lower row. Not every load carries a numbered plate. Never infer the contents of an unnumbered vehicle.

| Example | What the card can tell you | What remains unknown |
| --- | --- | --- |
| 33 / 1203 | Petrol, some typical uses and why its vapours can ignite | Amount, condition of the tank and actual incident risk |
| 30 / 1202 | A group that includes diesel and light heating oil | Whether it is fossil diesel, HVO or a specific blend |
| 90 / 3082 | An environmentally hazardous liquid, with examples of products that can fall in this group | Chemical identity, concentration and exact use |
| 22 / 1977 | Nitrogen transported as a refrigerated liquid | Who will use it and why |

Use a passenger or wait until parked. In an emergency, stay clear and call emergency services. See [the European emergency number](https://digital-strategy.ec.europa.eu/en/policies/112). PitStop cannot assess a particular tanker, advise emergency responders or replace the transport document, safety data sheet or applicable regulations.

## Follow one card back to its sources

**Sources for this card** opens the references for that number. The catalogue, summary, audio text and optional background reading are local. Only opening a source in the browser requires a network connection. Android's voice recogniser can have separate network requirements.

For **1203** you can open [table A on PDF page 350](https://digitallibrary.un.org/record/4068196/files/ECE_TRANS_352-EN.pdf#page=350). The matching right-hand page contains the upper code. The everyday explanation draws on the [US Energy Information Administration](https://www.eia.gov/energyexplained/gasoline/). The warning about vapours draws on the [ATSDR gasoline public health statement](https://wwwn.cdc.gov/tsp/PHS/PHS.aspx?phsid=466&toxid=83) and [ERG guide 128](https://www.phmsa.dot.gov/sites/phmsa.dot.gov/files/2024-04/ERG2024-Eng-Web-a.pdf#page=188). The optional local encyclopedia article has its own credits. The source panel distinguishes each of these roles.

For **1202**, see the multiple entries on the same page. [Special provision 681 for 2027](https://unece.org/sites/default/files/2026-06/ECE-TRANS-WP15-274a1e_0.pdf#page=4) expressly covers paraffinic diesel meeting EN 15940. [This HVO example, section 14](https://media.hoyer.de/documents/11.240-1.EN_HVO_100_unversteuert.pdf) shows why the number cannot identify the fuel's origin. The short description also explains that recycled cooking oil can be a raw material for HVO, as in [this production example](https://www.neste.com/products-and-innovation/neste-my-renewable-diesel/what-is-hvo). The collection has no effect on the fuel log or the HVO mix calculator.

**3129** describes a group of corrosive liquids that react with water. An example in [section 14 of a coating safety data sheet](https://seplnanomagic.com/wp-content/uploads/2023/12/SDS-9H-Ceramic-Coating.pdf#page=12) shows why the card mentions a liquid used to create a ceramic coating. The panel alone cannot tell you which product the vehicle is carrying.

## Coverage and editions

- The baseline is the UN [ADR 2025, volumes I and II](https://digitallibrary.un.org/record/4068196?v=pdf), chapter 3.2, table A. We paired the two halves by UN number for 2,939 entries on PDF pages 302–553, then grouped variants into **2,347 distinct numbers**. Columns 1, 2, 3a, 5 and 20 supply the number, name and description, class, danger labels and upper code. The official names can be very long. The UI shows short, translated names. The standard describes shipping entries, with technical qualifications where needed. It rarely tells you what an everyday product is used for.
- The [2027 amendments](https://unece.org/sites/default/files/2026-02/ECE-TRANS-WP15-274e.pdf) and [addendum](https://unece.org/sites/default/files/2026-06/ECE-TRANS-WP15-274a1e_0.pdf) have a [1 January 2027 effective date](https://treaties.un.org/doc/Publication/CN/2026/CN.395.2026.Reissued.30102026-Eng.pdf). We include **3561–3564**, keep **2941** for historical entries and mark changes to **1040, 1041, 1727, 2348, 2359, 2372, 3300 and 3536**. For changed combinations the app accepts both upper codes where relevant and includes additional hazards. This is a selection of changes affecting identification. The **2,351 cards** include historical, prohibited and exempt entries with appropriate caveats. Some never appear on an orange road plate.
- The guide follows the ADR numbering system in Europe. The [EU inland transport directive](https://eur-lex.europa.eu/eli/dir/2008/68/2025-02-13/eng) gives the EU context. The guide excludes country-specific emergency action codes such as UK Hazchem codes. It does not cover local procedures or every exemption.
- Terminology was cross-checked against the [French ADR 2025](https://digitallibrary.un.org/record/4068196/files/ECE_TRANS_352-FR.pdf), the [German text published in Austria](https://www.bmimi.gv.at/dam/jcr%3A9ca6204a-7382-40b1-b1ee-aef130e5d2ec/ADR-2025-konsolidiert_20250901.pdf) and matching Italian substance names in the [Italian transport ministry's 2017 ADN vocabulary](https://www.mit.gov.it/nfsmitgov/files/media/normativa/2018-08/ADN_2017%20italiano.pdf). Only the names are borrowed from the older inland waterways vocabulary. The format, classes and upper codes come from the ADR road table.

## The brief explanation and audio

PitStop has a written summary in English and Italian for each number. It combines the selected one with the title, a short phrase about uncertainty where applicable, the hazards and a conditional explanation about explosions. The selected voice reads this fixed text. [PlateReader](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/PlateReader.kt) parses a spoken number separately. Microphone activation is one-shot. The first valid match is saved immediately and can be undone.

**Industrial uses.** In version 1.7.2, 439 cards carry a [sector label](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/Industry.kt) in English and Italian. They cover 37 sectors and all 38 initially ranked Common or Uncommon. Search the catalogue for *paper mills*, *rubber products* or *refrigeration*. The industry panel and the spoken summary share one short example. These are editorial explanations, with the references available on each card. A use is never a prediction of the truck’s destination. For example, [a supplier lists zinc oxide under UN 3077](https://sds.ixom.com/pdf/shess-en-mtr-UGHS-000031023401.pdf) for tyres and ceramics. The number also covers other substances. Cards without a specific example keep the description of the material or group.

Each row in [uses.tsv](../mobile/src/main/assets/adr/uses.tsv) records its references. `A` denotes a plain-language explanation of the ADR name, group or technical description, including the glossary in 2.2.1.4 for class 1. `W` identifies background facts from the linked English Wikipedia introduction. Additional keys refer to the product-specific [source list](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/Sources.kt), including the Royal Society of Chemistry, energy agencies and technical data sheets. A generic entry describes possible examples, without claiming to have identified the substance in a particular vehicle.

[Hazards.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/Hazards.kt) uses the matching primary and secondary labels. If the upper number is missing, it considers the possible variants. See [ADR 5.3.2.3](https://digitallibrary.un.org/record/4068196/files/ECE_TRANS_352-EN.pdf#page=941), [ADR 5.4.3.4](https://digitallibrary.un.org/record/4068196/files/ECE_TRANS_352-EN.pdf#page=960) and the [Italian fire service's explanation](https://www.vigilfuoco.it/servizi-ai-cittadini/sicurezza-nel-quotidiano/segnaletica-di-sicurezza/kemler-onu). The [2024 Emergency Response Guidebook](https://www.phmsa.dot.gov/hazmat/erg/emergency-response-guidebook-erg) supplies supplementary context. The source panel links the yellow index's guide numbers, including several guides when needed. For explosives the division determines guide 112 or 114 where assigned. No ERG guide is assumed for 0190 or the four new entries. The app does not reproduce response distances or give operational instructions.

<p align="center">
  <img src="screens/un-petrol-it.webp" width="31%" alt="Petrol in Italian">
  <img src="screens/un-detail-en.webp" width="31%" alt="Example in English">
  <img src="screens/un-diesel-sources-en.webp" width="31%" alt="Where the diesel card gets its data">
</p>

## A personal collection

The **Found** tab groups your own sightings by number. **Log** preserves each event in time order. **Catalogue** allows browsing without a save. Identical recent entries have a short duplicate guard. You can add another pass explicitly, undo a new entry or correct the plate without changing its time. Badges depend on distinct numbers and groups. There are no time, speed or distance goals.

Colours and gem shapes indicate a **collection estimate**. No public, current count of vehicles per UN number for the whole of Europe is assumed. The two regional data sets used here are historical and overlap. Counts are shown separately in the app. **38 codes** have at least one such count. The other **2,313** start from a rule of thumb. A zero in the data means no count was used.

1. Common includes the [DESTINATION 2015 top ten](https://re.public.polimi.it/retrieve/e0c31c09-c625-4599-e053-1705fe0aef77/depliant_analisi_dati_2015.pdf#page=34) or at least 100 numbered passes in the [2016 A2 Coldrerio table in Ticino](https://www4.ti.ch/fileadmin/DT/temi/protezione_abc/documenti/Statistica_passaggi_autobotti_merci_pericolose_A2_2016.pdf#page=6). From that table, 10–99 gives uncommon and 1–9 gives rare unless the first rule applies.
2. With no count, a short set of widely used fuels, gases and industrial liquids starts as uncommon. Entries with exceptional status, explosives, infectious substances and radioactive materials generally start as legendary. Entries with no upper code, only X codes, or in class 4.2, 4.3 or 5.2 generally start as epic. Others start as rare. The resulting baseline in this edition has 10 common, 28 uncommon, 1,460 rare, 414 epic and 439 legendary cards.
3. [Catalogue logic](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/Catalog.kt) counts different local calendar days. At 2, 4, 8 and 15 days the maximum rarity becomes epic, rare, uncommon and common respectively. Repeated entries on one day have no further effect. Undo and corrections recalculate the collection.

The [local SQLite log](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/RoadLog.kt) stores a random ID, time in milliseconds, UN number and optional upper code. It is separate from the garage, vehicle, location history and server. Export and restore a dedicated JSON file in **Voice & log**. Keep the time history private. Export before uninstalling. A restore validates the catalogue. It adds only unseen IDs, keeping the local version when you already edited an event. Demo changes are temporary.

Tap the orange microphone on Home or in the driving view. PitStop uses the Android [speech recognition activity](https://developer.android.com/reference/android/speech/RecognizerIntent#ACTION_RECOGNIZE_SPEECH), or the system recognition service if the activity is missing. It lets the Android provider choose its recognition mode. The provider may use a network service. PitStop keeps no audio. The first valid UN code among the returned alternatives is logged without a confirmation step, even at low confidence. Check the visible result and use **Undo** if needed. Speech input and playback have separate settings.

## Choosing a voice

From **UN numbers → Voice & log**, choose a language and tap the play icon next to a voice. The four previews use the same material, UN 1977, and are included in Italian and English. Tap a row to select that voice. Playback settings are saved separately for each language. Playing a sample never records a sighting.

- **Android voice** uses an installed offline voice and stays available without the optional pack.
- **Natural voices** is an optional 399,520,073-byte download for 64-bit ARM or x86 phones. It contains four voice styles and works in both languages. Selecting **Download voices** uses the current internet connection. Pause and resume from the app. The download includes no sightings or speech. The voice pack and the 2.59 GB photo model are independent.
- [VoicePack](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/data/VoicePack.kt) downloads the unmodified files directly from [Supertone’s Supertonic 3 revision](https://huggingface.co/Supertone/supertonic-3/tree/3cadd1ee6394adea1bd021217a0e650ede09a323), checks their lengths and SHA-256 digests, and stores them outside backups. Download and use of the model are subject to its [OpenRAIL-M licence, including section 5 and Attachment A](https://huggingface.co/Supertone/supertonic-3/blob/3cadd1ee6394adea1bd021217a0e650ede09a323/LICENSE). The repository and APK carry no model weights.
- The eight Ogg samples under `mobile/src/main/res/raw/voice_*` and natural readings in the app are **synthetic speech** generated by [Supertonic 3](https://huggingface.co/Supertone/supertonic-3). Voice IDs are M1, M4, F1 and F4. [NaturalSpeech](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/NaturalSpeech.kt) uses ONNX Runtime on the phone. The optional telemetry provider is removed and the runtime is configured with telemetry off. Android handles playback if the local model cannot start. A synthetic voice can mispronounce unfamiliar names or numbers. The card displays the source text.

## Background reading, pictures and credits

- Text © the **Wikipedia contributors** to each article, distributed under [Creative Commons Attribution–ShareAlike 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Each article opens its source revision and licence. To obtain the list of contributing authors, follow the article's history. Each [language file](../mobile/src/main/assets/adr/wiki) contains its own title, page ID, source revision ID and lead. The permanent link is `https://<language>.wikipedia.org/w/index.php?oldid=<revision>`. The lead is formatted as plain text with adjusted paragraph breaks, whitespace and removed layout markup. Changes to these extracts share the same licence. The rest of each article is excluded. See the [Wikimedia terms of use](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use).
- The snapshot includes 959 English and 647 Italian introductions, **1,606 in all**. The [archived translations](../translations/parked/adr/README.md) live outside the APK. Multiple UN numbers can link to one subject. The lookup used [Wikidata UN numbers](https://www.wikidata.org/wiki/Property:P695), language links and [UN number lists](https://en.wikipedia.org/wiki/Lists_of_UN_numbers) as candidates, then assigned a specific topic or related family. Wikidata structured data is [CC0](https://www.wikidata.org/wiki/Wikidata:Licensing). These links help explain a topic. They do not determine the code, possible upper numbers or hazards.
- **Related topic** marks a broader article. If there is no entry in the selected language, PitStop offers a related article in that language and the English topic where available. To see the revision actually referenced by a `W` summary, open the English article in the source panel.
- The [Wikimedia Commons attribution table](../mobile/src/main/assets/adr/photos.tsv) credits each of the **57 photographs** by file title, author or account, licence, licence URL and original file page. Files were resized and converted to WebP without changing their framing. They keep their individual licences. The image panel shows these credits in the app. Images are examples, shared by 146 cards. [Original collection illustrations](Artwork.md) are available for the whole catalogue.
- In 1.7.0 the introductions, photographs and credits take **1,017,998 bytes** combined. This includes **371,829 bytes** of text, **627,310 bytes** of photographs and **18,859 bytes** for three mapping and credit tables. These compressed payload sizes exclude ZIP directory entries. No extra article or image download runs on first launch.

## Maintaining the data

UTF-8, tab-separated, no headers. Preserve UN keys as strings. All paths below are relative to [mobile/src/main/assets/adr](../mobile/src/main/assets/adr/).

| File | Columns, in order |
| --- | --- |
| `goods.tsv` | UN, English name, Italian name, class, variants, ERG guides, illustration group, status, rarity 1–5, DESTINATION count, A2 count, generic flag, first physical ADR 2025 PDF page |
| `uses.tsv` | UN, English, Italian, comma-separated reference keys, optional industry key |
| `reading.tsv` | UN, zero-based topic row, zero-based family row, related flag, photo key, additional two-letter languages where the association is broader |
| `topics.tsv` | English and Italian titles |
| `wiki/<language>.tsv` | Title, page ID, revision ID, introduction with literal `\n` paragraph separators |
| `photos.tsv` | Local key, original title, author, licence name, licence link, original source page |

A dash represents an absent value. In variants, `|` separates alternatives, a colon separates compatible upper codes from labels, commas separate upper codes and `+` joins simultaneous labels. For instance `-,30,33:3` preserves the absence of an upper code in some entries and the two numbered alternatives for the same hazard label. When updating, check the paired source pages, status flags, per-language credits, title matches, translation lengths and all changed upper codes against the applicable edition.

Run the [Android tests](Build.md#checking-changes), in particular [AdrAssetsTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdrAssetsTest.kt), [AdrTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdrTest.kt) and [AdrSpeechTest](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/AdrSpeechTest.kt). Exercise an update with an existing on-device journal before publishing.

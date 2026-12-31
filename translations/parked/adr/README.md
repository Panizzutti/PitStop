# ADR language data for French and German

These files live outside Android assets. They keep the suspended translations separate from the English and Italian catalogue. All tables are UTF-8 TSV without headers. Preserve all four digits of each UN key.

To reassemble the previous tables in [the active ADR folder](../../../mobile/src/main/assets/adr/), join by key, keep the active row order and retain all other fields. All column positions and row indices below start at zero.

- `goods.tsv` contains UN, French name and German name. Insert the names before the page number at position 12.
- `uses.tsv` contains UN, French and German summaries. Insert the summaries before the source keys at position 3.
- `topics.tsv` contains the original topic row index, French title and German title. Append the two titles to the matching row. Check the original row order before applying to a newer catalogue.
- `reading.tsv` contains UN and the additional language codes for broader topics. Append these codes to field 5 after removing any dash. Keep a single dash for an empty field. Absent keys add nothing.
- `rarity.tsv` contains the Kotlin enum key and the French and German names. Append the two names to each corresponding `Terms` in [Catalog.kt](../../../mobile/src/main/kotlin/io/github/panizzutti/pitstop/adr/Catalog.kt).
- Copy both `wiki/*.tsv` files to the corresponding `wiki/` folder. Restore the matching parsers, language options and speech resources before enabling the languages. Check every topic and reference with the [ADR tests](../../../docs/ADR.md).

The Wikipedia introductions © contributors to each article are distributed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Each row stores the page title, page ID, source revision and a plain-text introduction with adjusted layout and spacing. Read the source and page history at `https://<language>.wikipedia.org/w/index.php?oldid=<revision>` using `fr` or `de` from the filename and the revision in the third column. See [ADR sources and credits](../../../docs/ADR.md) for the other data.

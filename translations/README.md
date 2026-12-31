# PitStop translations

**Active languages** · English and Italian. New work needs these two languages only. Android, the web viewer and the update notes run without this directory.

## Adding text today

1. Put each complete message in an XML file in [values](../mobile/src/main/res/values) with a stable resource name. Add its Italian counterpart in [values-it](../mobile/src/main/res/values-it). Group strings by feature. Format quantities with Android plurals and use positional arguments such as `%1$s` so translators can reorder them. Document unusual terms or units beside the message. Keep database values, paths and sensor identifiers independent of display text.
2. Run `python3 tools/translation_status.py`. It checks active keys, format arguments and plural forms without loading the archived files. Provide `one` and `other` for English. For Italian include `one`, `many` and `other`, even when the last two use the same wording. Build, run the [layout tests](../docs/Build.md#localisation-workflow) and inspect narrow screens. The server keeps both dictionaries in [messages.js](../server/web/messages.js).
3. For UN numbers, maintain the two active columns and the sources described in the [catalogue documentation](../docs/ADR.md). A country feed and its original product names can be available in either interface language.

## Resuming a language

[parked](parked/) is a snapshot from the transition to 1.7.0. It is outside Android source sets, packaged assets, the web server and their test inputs. You can leave it untouched until translation work resumes. The Android XML files keep their standard folder names for importing into translation tools.

```sh
python3 tools/translation_status.py --pending fr
python3 tools/translation_status.py --pending de
```

Run from the repository root. Each report lists missing keys, retired keys, source text changes and argument mismatches. The comparison uses [English fingerprints](parked/android/english-baseline.json) from the day work paused. A key can appear in more than one list. The report covers Android resource strings and plurals. Review other media separately.

| Archived material | How to use it |
| --- | --- |
| [Android resources](parked/android/res/) | Start from the latest English XML and match translations by key. Review changed strings in context. Restore only completed locale folders under `mobile/src/main/res`. |
| [Additional phrases](parked/phrases.json) | Match by English, Italian and context. Locations are hints from the snapshot. Prefer named resources for new UI messages. |
| [UN catalogue](parked/adr/README.md) | Merge by UN key or topic as documented. Verify readings, attribution and sources for each language. |
| [Speech](parked/speech/) | Reference phrases, spoken digits and recognition fixtures. Reapply the relevant cases to the current parser and tests. |
| [Web dictionaries](parked/server/) | Fill gaps against current English keys and check language switching and the station filter. |
| [Old guides and screenshots](parked/docs/) | Historical examples from the earlier interface. Refresh them before linking them publicly. |

Enable a restored language in `Language`, Android `localeFilters`, first-run region selection, the voice selector, the web viewer and release tools once ready. Preserve the existing identifiers for English and Italian. Verify a fresh install, an upgrade, phone rotation, a large font and a real voice engine. Check that the signed APK contains the intended language resources.

The [update manifest tool](../tools/update_manifest.py) still emits English fallback notes for older clients that request French or German. No extra release translations are needed.

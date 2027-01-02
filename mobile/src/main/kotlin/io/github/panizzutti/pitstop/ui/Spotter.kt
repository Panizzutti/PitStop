package io.github.panizzutti.pitstop.ui

import android.net.Uri
import androidx.compose.runtime.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.voiceIds
import io.github.panizzutti.pitstop.i18n.Language
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.*

internal enum class Shelf {
    SEEN,
    LOG,
    ALL,
}

internal enum class PlatePage {
    SHELVES,
    ENTRY,
    DETAIL,
    SETTINGS,
    HELP,
}

internal enum class JingleMode(val key: String, val label: Int) {
    NONE("none", R.string.jingle_none),
    SIMPLE("simple", R.string.jingle_simple),
    MELODY("melody", R.string.jingle_melody);

    fun cue(rank: Rarity): Int? {
        if (this == NONE) return null
        return when (rank) {
            Rarity.COMMON -> if (this == SIMPLE) R.raw.cue_simple_common else R.raw.cue_common
            Rarity.UNCOMMON -> if (this == SIMPLE) R.raw.cue_simple_uncommon else R.raw.cue_uncommon
            Rarity.RARE -> if (this == SIMPLE) R.raw.cue_simple_rare else R.raw.cue_rare
            Rarity.EPIC -> if (this == SIMPLE) R.raw.cue_simple_epic else R.raw.cue_epic
            Rarity.LEGENDARY ->
                if (this == SIMPLE) R.raw.cue_simple_legendary else R.raw.cue_legendary
        }
    }
}

internal data class SpokenText(
    val text: String,
    val language: Language,
    val token: String = UUID.randomUUID().toString(),
    val cue: Int? = null,
)

/**
 * Owned by the Activity's view model. Recognition and synthesis resources belong to the visible UI.
 */
@Stable
internal class Spotter(private val u: GarageUi, private val scope: CoroutineScope) {
    private val app
        get() = u.app

    private val settings
        get() = app.settings

    private val t
        get() = u.t

    internal val interfaceLanguage
        get() = t.language

    internal var voiceEpoch by mutableLongStateOf(0L)
        private set

    private var sample = false
    private var loadedDemo by mutableStateOf<Boolean?>(null)
    private var loading: Job? = null
    var catalog by mutableStateOf<Catalog?>(null)
        private set

    var reading by mutableStateOf<Map<String, Reading>>(emptyMap())
        private set

    var journal by mutableStateOf(Journal(emptyList()))
        private set

    var failed by mutableStateOf(false)
        private set

    var writing by mutableStateOf(false)
        private set

    var page by mutableStateOf(PlatePage.SHELVES)
        private set

    var shelf by mutableStateOf(Shelf.SEEN)
    var selected by mutableStateOf<Plate?>(null)
        private set

    var editing by mutableStateOf<Sighting?>(null)
        private set

    var focused by mutableStateOf<Sighting?>(null)
        private set

    var lastAdded by mutableStateOf<Sighting?>(null)
        private set

    var justRepeated by mutableStateOf(false)
        private set

    var quick by mutableStateOf(false)
        private set

    // A cold catalogue must not delay the microphone or consume the OBD speech window.
    private var pendingPlate by mutableStateOf<List<String>?>(null)
    internal val canDictate
        get() = ready || (quick && pendingPlate == null)

    private var firstTap: Long? = null
    private var voiceAt = 0L
    private var voiceSession = ""

    internal val dualCommand
        get() = quick && !u.demo && u.link.active && u.link.car == u.car?.id

    internal fun startCommand() {
        if (quick) {
            selected = null
            lastAdded = null
            justRepeated = false
        }
        voiceAt = firstTap ?: System.currentTimeMillis()
        if (firstTap == null) voiceSession = app.link.value.session
        firstTap = null
    }

    internal fun spokenIntent() =
        recognitionIntent(readingLanguage).apply {
            if (dualCommand)
                putExtra(
                    android.speech.RecognizerIntent.EXTRA_PROMPT,
                    Lang(app, readingLanguage)(R.string.j_voice),
                )
        }

    var listen by mutableStateOf(false)
    var toRead by mutableStateOf<SpokenText?>(null)
    var issue by mutableStateOf("")
    var restore by mutableStateOf<List<Sighting>?>(null)
        private set

    var voiceLanguage by
        mutableIntStateOf(
            settings.getInt("unVoiceLanguage", 0).takeIf { it in 0..Language.entries.size } ?: 0
        )
        private set

    val readingLanguage
        get() = Language.entries.getOrNull(voiceLanguage - 1) ?: t.language

    var readAloud by mutableStateOf(settings.getBoolean("unRead", true))
        private set

    // The old boolean defaulted to on. Start silent until a style is explicitly chosen.
    private var savedJingle by
        mutableStateOf(
            JingleMode.entries.find { it.key == settings.getString("unJingleMode", null) }
                ?: JingleMode.NONE
        )
    private var demoJingle by mutableStateOf<JingleMode?>(null)
    val jingle
        get() = if (u.demo) demoJingle ?: savedJingle else savedJingle

    fun setJingle(mode: JingleMode) {
        if (u.demo) {
            demoJingle = mode
            return
        }
        savedJingle = mode
        settings.edit().putString("unJingleMode", mode.key).remove("unChimes").apply()
    }

    var pace by mutableIntStateOf(settings.getInt("unPace", 1).coerceIn(0, 2))
        private set

    val speed
        get() = listOf(.86f, .97f, 1.08f)[pace]

    private fun savedVoices() =
        Language.entries.associateWith { lang ->
            settings.getString("unVoice." + lang.code, "").orEmpty()
        }

    private var preferred by mutableStateOf(savedVoices())
    val preferredVoice
        get() = preferred[readingLanguage].orEmpty()

    val voicePack
        get() = app.voices

    // Before 1.7.5 a download could set unAndroid=false without an explicit choice.
    // Keep the remembered timbre, but only use it after opting in for this language.
    private data class VoiceChoice(val natural: String, val useNatural: Boolean)

    private fun savedStyles() =
        Language.entries.associateWith { lang ->
            val saved = settings.getString("unStyle." + lang.code, voiceIds.first()).orEmpty()
            VoiceChoice(
                saved.takeIf { it in voiceIds } ?: voiceIds.first(),
                settings.getBoolean("unUseNatural." + lang.code, false),
            )
        }

    private var styles by mutableStateOf(savedStyles())
    val naturalStyle
        get() = styles.getValue(readingLanguage).natural

    val style
        get() = if (styles.getValue(readingLanguage).useNatural) naturalStyle else ""

    fun style(id: String) {
        require(id.isEmpty() || id in voiceIds)
        val choice = VoiceChoice(id.ifEmpty { naturalStyle }, id.isNotEmpty())
        styles = styles + (readingLanguage to choice)
        if (!sample)
            settings
                .edit()
                .putString("unStyle." + readingLanguage.code, choice.natural)
                .putBoolean("unUseNatural." + readingLanguage.code, choice.useNatural)
                .apply()
    }

    fun language(index: Int) {
        voiceLanguage = index
        if (!sample) settings.edit().putInt("unVoiceLanguage", index).apply()
    }

    fun rate(index: Int) {
        pace = index
        if (!sample) settings.edit().putInt("unPace", index).apply()
    }

    fun voice(name: String) {
        preferred = preferred + (readingLanguage to name)
        if (!sample) settings.edit().putString("unVoice." + readingLanguage.code, name).apply()
    }

    fun autoRead(on: Boolean) {
        readAloud = on
        if (!sample) settings.edit().putBoolean("unRead", on).apply()
    }

    private fun demoLog(): Journal {
        val now = System.currentTimeMillis()
        return Journal(
            listOf(
                    "1203" to "33",
                    "1977" to "22",
                    "3082" to "90",
                    "1993" to "30",
                    "1402" to "X423",
                    "1202" to "30",
                    "1203" to "33",
                    "1965" to "23",
                    "1202" to "30",
                )
                .mapIndexed { i, (n, h) ->
                    freshSighting(Plate(n, h), now - (i * 17L + 1) * 3600000)
                }
        )
    }

    val ready
        get() = catalog != null && loadedDemo == sample

    private fun load() {
        if (ready || loading?.isActive == true) return
        failed = false
        loading = scope.launch {
            try {
                if (catalog == null)
                    catalog =
                        withContext(Dispatchers.IO) {
                            app.assets.open("adr/uses.tsv").bufferedReader().use { uses ->
                                app.assets.open("adr/goods.tsv").bufferedReader().use { entries ->
                                    Catalog.read(uses, entries)
                                }
                            }
                        }
                if (reading.isEmpty())
                    reading =
                        withContext(Dispatchers.IO) {
                            try {
                                app.assets.open("adr/topics.tsv").bufferedReader().use { titles ->
                                    app.assets.open("adr/photos.tsv").bufferedReader().use { photos
                                        ->
                                        app.assets.open("adr/reading.tsv").bufferedReader().use {
                                            links ->
                                            Reading.read(titles, photos, links)
                                        }
                                    }
                                }
                            } catch (_: java.io.IOException) {
                                emptyMap()
                            } catch (_: IllegalArgumentException) {
                                emptyMap()
                            } catch (_: NoSuchElementException) {
                                emptyMap()
                            } catch (_: IndexOutOfBoundsException) {
                                emptyMap()
                            }
                        }
                while (loadedDemo != sample) {
                    val wanted = sample
                    val next = if (wanted) demoLog() else app.roadLog.open()
                    if (wanted == sample) {
                        journal = next
                        loadedDemo = wanted
                    }
                }
                // A dismissed panel clears the pending result before the I/O can finish.
                val pending = pendingPlate
                pendingPlate = null
                if (quick && pending != null && ready) interpret(pending)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                pendingPlate = null
                failed = true
                listen = false
            }
        }
    }

    fun enter(quickVoice: Boolean = false, requestVoice: Boolean = false) {
        if (u.demo != sample) {
            sample = u.demo
            journal = Journal(emptyList())
            loadedDemo = null
            voiceLanguage =
                settings.getInt("unVoiceLanguage", 0).takeIf { it in 0..Language.entries.size } ?: 0
            pace = settings.getInt("unPace", 1).coerceIn(0, 2)
            readAloud = settings.getBoolean("unRead", true)
            preferred = savedVoices()
            styles = savedStyles()
            if (!sample) demoJingle = null
        }
        quick = quickVoice
        firstTap = if (quickVoice) System.currentTimeMillis() else null
        voiceSession = app.link.value.session
        selected = null
        focused = null
        shelf = Shelf.SEEN
        lastAdded = null
        justRepeated = false
        clearMessages()
        page = PlatePage.SHELVES
        listen = requestVoice || quickVoice
        if (quickVoice) failed = false else load()
    }

    fun retry() = load()

    var enteredHin = ""

    private fun clearMessages() {
        voiceEpoch++
        pendingPlate = null
        enteredHin = ""
        issue = ""
        toRead = null
        editing = null
        restore = null
        listen = false
    }

    fun closeQuick() {
        clearMessages()
        quick = false
    }

    fun navigate(next: PlatePage) {
        clearMessages()
        page = next
    }

    fun entry(edit: Sighting? = null) {
        navigate(PlatePage.ENTRY)
        editing = edit
    }

    fun view(plate: Plate, hit: Sighting? = null) {
        focused = hit
        clearMessages()
        selected = plate
        justRepeated = false
        lastAdded = null
        page = PlatePage.DETAIL
    }

    fun back(): Boolean {
        if (writing) return true
        if (quick) {
            closeQuick()
            return true
        }
        if (page != PlatePage.SHELVES) {
            val detail =
                selected != null &&
                    ((page == PlatePage.ENTRY && editing != null) || page == PlatePage.SETTINGS)
            navigate(if (detail) PlatePage.DETAIL else PlatePage.SHELVES)
            if (!detail) selected = null
            return true
        }
        if (shelf != Shelf.SEEN) {
            shelf = Shelf.SEEN
            return true
        }
        clearMessages()
        return false
    }

    private fun edit(action: suspend () -> Journal, success: () -> Unit) {
        if (writing || !ready) return
        writing = true
        val demo = sample
        scope.launch {
            try {
                val next = action()
                if (demo == sample && u.demo == demo) {
                    journal = next
                    success()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                issue = t(R.string.ps_could_not_save_your_existing_log_is)
            } finally {
                writing = false
            }
        }
    }

    fun read(text: String) {
        toRead = SpokenText(text, readingLanguage)
    }

    fun announce(plate: Plate) {
        val item = catalog?.get(plate.un) ?: return
        if (!item.accepts(plate.hin)) return
        toRead =
            SpokenText(
                item.narrate(plate.hin, readingLanguage),
                readingLanguage,
                cue = jingle.cue(journal.rank(item)),
            )
    }

    fun interpret(alternatives: List<String>) {
        if (
            quick &&
                io.github.panizzutti.pitstop.journal.momentCommand(
                    alternatives.firstOrNull().orEmpty()
                )
        ) {
            u.markMoment(voiceAt, voiceSession)
            closeQuick()
            return
        }
        if (quick && !ready) {
            if (pendingPlate == null) {
                pendingPlate = alternatives.take(5)
                load()
            }
            return
        }
        val c = catalog ?: return
        val match = PlateReader.interpret(c, alternatives, enteredHin)
        if (match != null) {
            record(match, spoken = true)
            return
        }
        val first = alternatives.firstOrNull()?.let(PlateReader::read)
        val inaudible =
            when {
                first != null && c[first.un] != null ->
                    Terms(
                        "The two rows do not match. Repeat the bottom four digits.",
                        "Le due righe non corrispondono. Ripeti le quattro cifre in basso.",
                    )
                first != null ->
                    Terms(
                        "Unknown number. Nothing saved.",
                        "Numero sconosciuto. Nessun salvataggio.",
                    )
                else ->
                    Terms(
                        "Please repeat the four digits one at a time.",
                        "Ripeti le quattro cifre, una alla volta.",
                    )
            }
        issue = inaudible(t.language)
        if (readAloud) read(inaudible(readingLanguage))
    }

    fun record(plate: Plate, spoken: Boolean = false, another: Boolean = false) {
        val c = catalog ?: return
        if (!ready || writing) return
        if (!c.matches(plate)) {
            issue =
                if (c[plate.un] == null) t(R.string.ps_unknown_un_number)
                else t(R.string.ps_check_the_two_rows)
            return
        }
        val target = editing
        val hit = target?.copy(plate = plate) ?: freshSighting(plate)
        val prior =
            journal.seen[plate.un]?.items?.firstOrNull {
                it.plate == plate && hit.at - it.at in 0L..20_000L
            }
        fun show(duplicate: Boolean) {
            view(plate, if (duplicate) prior else hit)
            lastAdded = hit.takeIf { !duplicate && target == null }
            justRepeated = duplicate
            if (spoken && readAloud) announce(plate)
        }
        if (target == null && prior != null && !another) {
            show(true)
            return
        }
        edit({
            when {
                sample -> Journal(listOf(hit) + journal.history.filterNot { it.id == hit.id })
                target != null -> app.roadLog.replace(hit, c)
                else -> app.roadLog.add(hit, c)
            }
        }) {
            show(false)
        }
    }

    fun remove(hit: Sighting, undo: Boolean = false) {
        edit({
            if (sample) Journal(journal.history.filterNot { it.id == hit.id })
            else app.roadLog.remove(hit.id)
        }) {
            if (lastAdded?.id == hit.id) lastAdded = null
            if (focused?.id == hit.id) focused = null
            if (quick) closeQuick()
            else if (undo || selected?.un?.let { it !in journal.seen } == true) {
                selected = null
                navigate(PlatePage.SHELVES)
            }
        }
    }

    fun save(uri: Uri) {
        if (sample || !ready || writing) return
        val copy = journal
        writing = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = SightingsBackup.encode(copy).encodeToByteArray()
                    check(data.size <= SightingsBackup.LIMIT)
                    checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(data)
                    }
                }
                u.message(t(R.string.ps_sightings_exported))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                issue = t(R.string.ps_could_not_export_sightings)
            } finally {
                writing = false
            }
        }
    }

    fun inspect(uri: Uri) {
        if (sample || !ready || writing) return
        val c = catalog ?: return
        writing = true
        scope.launch {
            try {
                val hits =
                    withContext(Dispatchers.IO) {
                        checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                require(n > 0 && out.size() + n <= SightingsBackup.LIMIT)
                                out.write(buf, 0, n)
                            }
                            SightingsBackup.decode(out.toByteArray().decodeToString(), c)
                        }
                    }
                val existing = journal.history.associateBy { it.id }
                val fresh = hits.filterNot { it.id in existing }
                if (fresh.isEmpty()) u.message(t(R.string.ps_no_new_sightings)) else restore = fresh
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                issue = t(R.string.ps_choose_a_valid_pitstop_sightings_file)
            } finally {
                writing = false
            }
        }
    }

    fun dismissImport() {
        restore = null
    }

    fun merge(rows: List<Sighting>) {
        restore = null
        if (!sample) {
            val c = catalog ?: return
            edit({ app.roadLog.merge(rows, c) }) {
                issue = ""
                u.message(t(R.string.ps_sightings_imported))
            }
        }
    }
}

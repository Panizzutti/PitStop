package io.github.panizzutti.pitstop.stops

import android.net.Uri
import com.google.mlkit.genai.common.FeatureStatus
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.*
import kotlin.math.abs
import kotlinx.coroutines.*

internal data class ScanProgress(
    val current: Int,
    val total: Int,
    val engine: Engine? = null,
    val match: PhotoMatch? = null,
    val station: String? = null,
)

internal data class ScanReport(
    val drafts: List<StopBatch>,
    val count: Int,
    val errors: Int,
    val noStation: Boolean = false,
    val saved: Int = 0,
    val day: DayRead? = null,
)

internal typealias PhotoReader =
    suspend (
        List<CameraPhoto>,
        PhotoContext,
        Engine?,
        (Engine?) -> Unit,
        suspend (PhotoOutcome) -> Unit,
    ) -> Unit

/** Decide which files belong to a stop before opening any full-size bitmap or running a model. */
internal class RecentPhotos(
    private val app: GarageApp,
    private val reader: PhotoReader? = null,
) {
    private val watch = app.watch

    internal suspend fun inspect(
        photos: List<CameraPhoto>,
        context: PhotoContext,
        engine: Engine?,
        report: (Engine?) -> Unit,
        complete: suspend (PhotoOutcome) -> Unit,
    ) {
        for (batch in photos.chunked(if (engine != null) 3 else 1)) {
            val open = mutableListOf<Pair<CameraPhoto, VisionInput>>()
            try {
                for (photo in batch) {
                    currentCoroutineContext().ensureActive()
                    try {
                        val image = Scanner.photo(app.contentResolver, photo.uri())
                        open.add(photo to VisionInput(image, context, photo.uri()))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        complete(PhotoOutcome(photo, read = false))
                    }
                }
                if (open.isEmpty()) continue
                report(engine)
                val model =
                    if (engine == null) emptyList()
                    else PhotoVision.read(app, open.map { it.second }, PhotoTask.STOP)
                for ((i, pair) in open.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val (photo, input) = pair
                    val result = model.getOrNull(i)
                    val value = result?.receipt
                    val hit =
                        if (value != null) {
                            val confirmed =
                                value.odometer != null &&
                                    (context.beforeKm != null || context.afterKm != null)
                            PhotoHit(value, confirmed, source = photo, engine = result.engine)
                        } else {
                            report(Engine.OCR)
                            try {
                                Scanner.inspectStop(input.bitmap, context)?.let { local ->
                                    PhotoHit(
                                        local.receipt,
                                        local.verifiedOdo,
                                        local.choices.map { it.value },
                                        photo,
                                        local.engine,
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                complete(PhotoOutcome(photo, read = false))
                                continue
                            }
                        }
                    complete(PhotoOutcome(photo, hit))
                }
            } finally {
                open.forEach { it.second.bitmap.recycle() }
            }
        }
    }

    suspend fun find(car: Vehicle, manual: Boolean, report: (ScanProgress) -> Unit): ScanReport =
        find(car, if (manual) PhotoMode.RECENT else PhotoMode.AUTO, emptyList(), report = report)

    suspend fun find(
        car: Vehicle,
        mode: PhotoMode,
        selection: List<Uri>,
        request: DayRequest? = null,
        report: (ScanProgress) -> Unit,
    ): ScanReport =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            var inbox = watch.inbox.value
            val log = app.store.state.value.book.summary(car.id)
            val old = inbox.scan
            if (old != null) {
                if (
                    old.car == car.id &&
                        selection.isEmpty() &&
                        old.valid(now) &&
                        old.mode == mode &&
                        request == null
                ) {
                    val restored =
                        if (old.mode == PhotoMode.PICKED) old
                        else {
                            // Android may expose only a subset of the original selection on the
                            // next visit.
                            val visible =
                                (old.day?.let { app.dayCamera(it, old.at) }
                                        ?: watch.camera(old.at - DAY_MS, old.at))
                                    .toSet()
                            val remaining =
                                old.groups.mapNotNull { group ->
                                    val kept = group.photos.filter { it in visible }
                                    if (kept.isEmpty()) null else group.copy(photos = kept)
                                }
                            old.copy(
                                groups = remaining,
                                done = old.done.filter { it.photo in visible },
                            )
                        }
                    // A reduced gallery permission cannot silently remove a fragment from
                    // a previously started comparison. Keep the last complete preview intact.
                    if (old.day != null && restored.total != old.total) {
                        watch.dropRun(old.id)
                        error("day photos unavailable")
                    }
                    if (restored.total > 0) {
                        if (restored != old) watch.saveRun(restored)
                        return@withContext process(car, restored, inbox, log, report)
                    }
                }
                watch.dropRun(old.id)
            }
            if (mode == PhotoMode.DAY) {
                val day = requireNotNull(request)
                require(day.start <= now && day.end >= day.start)
                val shots = app.dayCamera(day, now)
                val located = PhotoMetadata(app).locate(shots, car.id, log, inbox, now, day = day)
                val groups =
                    planPhotos(located, shots.toSet(), car.id, emptyList(), mode, PICK_LIMIT, now)
                val targets =
                    if (day.focus == null) groups
                    else {
                        val previousDay =
                            inbox.day?.takeIf { it.car == car.id && it.date == day.date }
                                ?: error("stale")
                        val previous = previousDay.visits.single { it.batch.id == day.focus }
                        // Re-match the metadata to include any later photo from this visit.
                        // Never steal a neighbouring visit after a clock or permission change.
                        val matched = groups.single { set ->
                            previous.set.photos.any { oldPhoto ->
                                set.photos.any(oldPhoto::sameShot)
                            }
                        }
                        require(
                            previousDay.visits.none { other ->
                                other != previous &&
                                    other.set.photos.any { oldPhoto ->
                                        matched.photos.any(oldPhoto::sameShot)
                                    }
                            }
                        )
                        listOf(matched)
                    }
                val run =
                    PhotoRun(
                        car.id,
                        mode,
                        targets,
                        now,
                        app.settings.getBoolean("autoFull", true),
                        day = day,
                    )
                ensureActive()
                watch.saveRun(run)
                return@withContext process(car, run, inbox, log, report)
            }
            val picked = mode == PhotoMode.PICKED
            val shots =
                if (picked) app.pickedPhotos(selection, now) else watch.camera(now - DAY_MS, now)
            if (shots.isEmpty()) return@withContext ScanReport(emptyList(), 0, 0)
            val handoff = if (picked && inbox.active != null) watch.handoff(car.id, shots) else null
            if (handoff != null) inbox = watch.inbox.value
            val pending = inbox.pending.flatMap { it.hits }.mapNotNull { it.source }.toSet()
            val retry =
                inbox.pending
                    .filter { it.car == car.id }
                    .flatMap { it.hits }
                    .filter { it.needsModel() }
                    .mapNotNull { it.source }
                    .toSet()
            // An explicit day comparison belongs to the driver until they accept it.
            // Do not later auto-save one of its photos during an unrelated app launch.
            val shown =
                inbox.day
                    ?.takeIf {
                        mode == PhotoMode.AUTO && it.car == car.id && now - it.at in 0..DAY_MS
                    }
                    ?.visits
                    ?.flatMap { it.set.photos }
                    ?.toSet()
                    .orEmpty()
            val new = shots.filter { shot ->
                shot !in shown &&
                    (pending.none { it.sameShot(shot) } || shot in retry) &&
                    (mode != PhotoMode.AUTO ||
                        shot !in inbox.reviewedPhotos ||
                        (app.gemma.ready && shot in inbox.awaitingGemma)) &&
                    inbox.active?.let { shot.at !in (it.started - 180_000)..(it.end + 180_000) } !=
                        false
            }
            val previous =
                if (mode == PhotoMode.AUTO) emptyList()
                else
                    inbox.pending.filter {
                        it.car == car.id &&
                            it.hits.any { h ->
                                h.source?.let { ref -> shots.any(ref::sameShot) } == true
                            }
                    }
            if (new.isEmpty()) return@withContext ScanReport(previous, 0, 0)
            val candidates = new.toMutableSet()
            candidates +=
                inbox.unmatchedOdometers.filter {
                    it in shots && new.any { p -> abs(p.at - it.at) <= WINDOW }
                }
            val nearby = shots.filter {
                it in candidates || pending.any(it::sameShot) || it in inbox.unmatchedOdometers
            }
            val located = PhotoMetadata(app).locate(nearby, car.id, log, inbox, now, handoff)
            val groups =
                planPhotos(
                    located,
                    candidates,
                    car.id,
                    inbox.pending,
                    mode,
                    app.settings.getInt("limit", 10),
                    now,
                )
            if (groups.isEmpty()) return@withContext ScanReport(previous, 0, 0, noStation = true)
            val run =
                PhotoRun(
                    car.id,
                    mode,
                    groups,
                    now,
                    app.settings.getBoolean("autoFull", true),
                    retry.filter { it in candidates },
                    saveVerified =
                        mode == PhotoMode.AUTO &&
                            watch.onOpen.value &&
                            watch.enabled.value != null &&
                            app.settings.getBoolean("autoSave", true),
                )
            ensureActive()
            watch.saveRun(run)
            if (picked) run.photos.forEach(app::keepPickerAccess)
            val result = process(car, run, inbox, log, report)
            if (result.drafts.isNotEmpty() || previous.isEmpty()) result
            else result.copy(drafts = previous.filter { it in watch.inbox.value.pending })
        }

    /** The work list never depends on which composable is visible or the current camera roll. */
    internal suspend fun process(
        car: Vehicle,
        start: PhotoRun,
        inbox: Inbox,
        log: Summary,
        report: (ScanProgress) -> Unit,
    ): ScanReport {
        var run = start
        val reference =
            start.day?.let { day ->
                Summary(log.fills.filterNot { it.date == day.date }, log.costs, log.records)
            } ?: log
        val done = run.done.mapTo(mutableSetOf()) { it.photo }
        report(run.progress(run.groups.firstOrNull { it.photos.any { p -> p !in done } }))
        val model =
            when {
                app.gemma.ready -> Engine.GEMMA
                reader != null -> Engine.GEMMA
                watch.visible && Scanner.status() == FeatureStatus.AVAILABLE -> Engine.NANO
                else -> null
            }
        val proposals = mutableListOf<StopBatch>()
        val unmatched = mutableListOf<CameraPhoto>()
        val revisit = mutableListOf<CameraPhoto>()
        val rechecks = mutableListOf<PhotoHit>()
        val read = reader ?: ::inspect
        for (set in run.groups) {
            currentCoroutineContext().ensureActive()
            val group = set.group()
            val missing = set.photos.filterNot { it in done }
            if (missing.isNotEmpty()) {
                val context = PhotoContext.from(reference, car, group.latest)
                report(run.progress(set, model))
                read(missing, context, model, { report(run.progress(set, it)) }) { item ->
                    currentCoroutineContext().ensureActive()
                    require(item.photo in missing && done.add(item.photo))
                    run = run.copy(done = run.done + item)
                    // Publish the counter only after the outcome is durable, including negatives.
                    watch.saveRun(run)
                    report(run.progress(set, model))
                }
            }
            if (run.day != null) continue
            val results = run.done.filter { it.photo in set.photos }
            val reads = results.mapNotNull { it.hit }
            rechecks += reads.filter { it.source in run.retry }
            if (model != Engine.GEMMA && run.mode != PhotoMode.PICKED)
                revisit +=
                    results
                        .filter {
                            it.read && it.hit?.needsModel() != false && it.photo !in run.retry
                        }
                        .map { it.photo }
            val evidence = reads.filterNot { it.source in run.retry }
            val related = set.extend?.let { id -> inbox.pending.singleOrNull { it.id == id } }
            if (set.extend != null && related == null) continue
            val proposal =
                group.draft(car.id, evidence, run.full, log.fills, related?.refine(rechecks))
            if (proposal != null)
                proposals.add(
                    proposal.copy(
                        photoMatch = set.match,
                        seen =
                            (proposal.seen + related?.seen.orEmpty() + results.map { it.photo.id })
                                .distinct(),
                        needsReview = proposal.needsReview || results.any { !it.read },
                    )
                )
            else
                unmatched +=
                    evidence.filter { it.receipt.odometer != null }.mapNotNull { it.source }
        }
        currentCoroutineContext().ensureActive()
        val checked = run.done.filter { it.read }.map { it.photo }
        if (run.day != null) {
            check(run.done.size == run.total)
            val result = run.dayRead(inbox.day)
            watch.completeDay(run, result)
            return ScanReport(emptyList(), run.total, run.total - checked.size, day = result)
        }
        val saved = mutableSetOf<String>()
        if (run.saveVerified && proposals.isNotEmpty()) {
            app.store.edit { book ->
                val latest = watch.inbox.value
                if (
                    latest.scan?.id != run.id ||
                        latest.active != null ||
                        !watch.onOpen.value ||
                        app.store.state.value.car?.id != car.id ||
                        !app.settings.getBoolean("autoSave", true) ||
                        !app.settings.getBoolean("autoFull", true)
                )
                    return@edit book
                var next = book
                for (proposal in proposals.sortedBy { it.started }) {
                    if (
                        latest.pending.any {
                            it.car == car.id &&
                                kotlin.math.abs(it.started - proposal.started) <= WINDOW
                        }
                    )
                        continue
                    val rows = proposal.verifiedRecovery(next, run) ?: continue
                    next = next.copy(fills = next.fills + rows)
                    saved.add(proposal.id)
                }
                next
            }
        }
        val drafts =
            watch.recover(
                proposals.filterNot { it.id in saved },
                checked,
                car.id,
                inbox,
                unmatched,
                revisit,
                rechecks,
                run.id,
            )
        return ScanReport(drafts, run.total, run.total - checked.size, saved = saved.size)
    }
}

package io.github.panizzutti.pitstop.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.net.toUri
import io.github.panizzutti.pitstop.BuildConfig
import io.github.panizzutti.pitstop.updates.*
import kotlinx.coroutines.launch

@Composable
fun UpdateScreen() {
    val t = LocalLang.current
    val u = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updates = u.app.updates
    val info = updates.release
    val phase = updates.phase
    val recording = u.link.active || u.gps.car.isNotEmpty() || u.inbox.active != null
    var launching by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            warning =
                t(
                    "Could not open the installer. Use the GitHub link below.",
                    "Impossibile aprire il programma di installazione. Usa il link GitHub qui sotto.",
                )
        }
    }
    fun install() {
        if (recording || launching || u.busy) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            warning =
                t(
                    "Allow installation from PitStop to update here.",
                    "Consenti a PitStop di installare app per aggiornare da qui.",
                )
            return
        }
        launching = true
        scope.launch {
            try {
                updates.installation()?.let { open(it) }
            } finally {
                launching = false
            }
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            install()
        }

    Screen {
        Tile {
            Caption(t("Installed", "Versione installata"), Mint)
            Txt("PitStop " + BuildConfig.VERSION_NAME, 24, White, FontWeight.ExtraBold)
            if (updates.checkedAt > 0)
                Hint(t("Last check", "Ultimo controllo") + " · " + t.time(updates.checkedAt))
            when (phase) {
                UpdatePhase.CURRENT ->
                    Hint(t("You’re up to date.", "Hai già l’ultima versione."), Mint)
                UpdatePhase.CHECKING ->
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
                UpdatePhase.OFFLINE ->
                    Hint(
                        t(
                            "GitHub download failed. Check your connection and free space, then retry.",
                            "Download da GitHub non riuscito. Controlla rete e spazio libero, poi riprova.",
                        ),
                        Coral,
                    )
                UpdatePhase.INVALID ->
                    Hint(
                        t(
                            "Verification failed. Installation stopped. Check for updates again.",
                            "Verifica fallita. Installazione bloccata. Controlla di nuovo gli aggiornamenti.",
                        ),
                        Danger,
                    )
                else -> Unit
            }
            if (info == null)
                Primary(
                    t("Check for updates", "Controlla aggiornamenti"),
                    Icons.Rounded.Refresh,
                    enabled = !updates.working,
                ) {
                    updates.check()
                }
        }
        if (info != null) {
            Tile(tone = Deep) {
                Caption(t("Update available", "Aggiornamento disponibile"), Mint)
                Txt("PitStop " + info.versionName, 22, White, FontWeight.ExtraBold)
                val notes = t(info.en, info.it)
                if (notes.isNotBlank()) Hint(notes, White)
                Hint("GitHub  ·  " + t.num(info.bytes / 1e6, 1) + " MB")
                when {
                    Build.VERSION.SDK_INT < info.minSdk ->
                        Hint(
                            t("Requires Android API ", "Richiede Android API ") + info.minSdk,
                            Coral,
                        )
                    BuildConfig.APPLICATION_ID != info.applicationId ->
                        Hint(
                            t(
                                "This build uses a different application ID.",
                                "Questa build usa un identificativo diverso.",
                            ),
                            Coral,
                        )
                    phase == UpdatePhase.DOWNLOADING -> {
                        LinearProgressIndicator(
                            progress = { updates.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = Mint,
                        )
                        Hint(
                            if (updates.percent == 100) t("Verifying…", "Verifica in corso…")
                            else t("Downloading", "Download") + " · " + updates.percent + "%"
                        )
                    }
                    phase == UpdatePhase.READY -> {
                        Hint(
                            t("Download and signature verified.", "Download e firma verificati."),
                            Mint,
                        )
                        Hint(
                            t(
                                "Android will ask you to confirm. The first time, allow installation from PitStop and return here.",
                                "Android ti chiederà conferma. La prima volta consenti l’installazione da PitStop e torna qui.",
                            )
                        )
                        if (recording)
                            Hint(
                                t(
                                    "Finish the current recording before installing.",
                                    "Termina la registrazione in corso prima di installare.",
                                ),
                                Coral,
                            )
                        Primary(
                            t("Install update", "Installa aggiornamento"),
                            Icons.Rounded.SystemUpdate,
                            enabled = !launching && !u.busy && !recording,
                        ) {
                            warning = ""
                            if (context.packageManager.canRequestPackageInstalls()) install()
                            else
                                try {
                                    permission.launch(
                                        Intent(
                                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.fromParts("package", context.packageName, null),
                                        )
                                    )
                                } catch (_: Exception) {
                                    warning =
                                        t(
                                            "Open Android settings and allow installation from PitStop.",
                                            "Apri le impostazioni Android e consenti l’installazione da PitStop.",
                                        )
                                }
                        }
                    }
                    phase != UpdatePhase.INVALID ->
                        Primary(
                            t("Download update", "Scarica aggiornamento"),
                            Icons.Rounded.Download,
                            enabled = !updates.working,
                        ) {
                            warning = ""
                            updates.download()
                        }
                }
                Secondary(
                    t("Check again", "Ricontrolla"),
                    Icons.Rounded.Refresh,
                    Modifier.fillMaxWidth(),
                    enabled = !updates.working && !launching,
                ) {
                    warning = ""
                    updates.check()
                }
            }
        }
        Tile {
            Setting(
                t("Check on launch", "Controlla all’apertura"),
                t(
                    "At most once a day. Downloads start only when you choose.",
                    "Al massimo una volta al giorno. Decidi tu quando scaricare.",
                ),
                updates.automatic,
            ) {
                updates.enable(it)
            }
            Hint(
                t(
                    "PitStop checks a public file on GitHub. Your logbook, location and photos stay on this phone.",
                    "PitStop controlla un file pubblico su GitHub. Registro, posizione e foto restano sul telefono.",
                )
            )
        }
        if (warning.isNotBlank()) Hint(warning, Coral)
        if (phase != UpdatePhase.INVALID && !recording && !updates.working) {
            TextButton({ open(Intent(Intent.ACTION_VIEW, MANUAL_APK.toUri())) }) {
                Text(t("Download APK in browser", "Scarica APK nel browser"))
            }
        }
    }
}

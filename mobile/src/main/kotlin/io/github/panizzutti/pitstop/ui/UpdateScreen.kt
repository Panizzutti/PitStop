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
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.updates.*
import kotlinx.coroutines.launch

@Composable
fun UpdateScreen() {
    val t = LocalLang.current
    val u = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updates = u.updates
    val info = updates.release
    val phase = updates.phase
    val recording = u.link.active || u.gps.car.isNotEmpty() || u.inbox.active != null
    var launching by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            warning = t(R.string.ps_could_not_open_the_installer_use_the)
        }
    }
    fun install() {
        if (recording || launching || u.busy) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            warning = t(R.string.ps_allow_installation_from_pitstop_to_update_here)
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
            Caption(t(R.string.ps_installed), Mint)
            Txt("PitStop " + BuildConfig.VERSION_NAME, 24, White, FontWeight.ExtraBold)
            if (updates.checkedAt > 0)
                Hint(t(R.string.ps_last_check) + " · " + t.time(updates.checkedAt))
            when (phase) {
                UpdatePhase.CURRENT -> Hint(t(R.string.ps_youre_up_to_date), Mint)
                UpdatePhase.CHECKING ->
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
                UpdatePhase.OFFLINE ->
                    Hint(
                        t(R.string.ps_github_download_failed_check_your_connection_and),
                        Coral,
                    )
                UpdatePhase.INVALID ->
                    Hint(
                        t(R.string.ps_verification_failed_installation_stopped_check_for_updates),
                        Danger,
                    )
                else -> Unit
            }
            if (info == null)
                Primary(
                    t(R.string.ps_check_for_updates),
                    Icons.Rounded.Refresh,
                    enabled = !updates.working,
                ) {
                    updates.check()
                }
        }
        if (info != null) {
            Tile(tone = Deep) {
                Caption(t(R.string.ps_update_available), Mint)
                Txt("PitStop " + info.versionName, 22, White, FontWeight.ExtraBold)
                val notes = info.summary(t.language, updates.translations)
                if (notes.isNotBlank()) Hint(notes, White)
                Hint("GitHub  ·  " + t.num(info.bytes / 1e6, 1) + " MB")
                when {
                    Build.VERSION.SDK_INT < info.minSdk ->
                        Hint(
                            t(R.string.ps_requires_android_api) + info.minSdk,
                            Coral,
                        )
                    updates.installedPackage != info.applicationId ->
                        Hint(
                            t(R.string.ps_this_build_uses_a_different_application_id),
                            Coral,
                        )
                    phase == UpdatePhase.DOWNLOADING -> {
                        LinearProgressIndicator(
                            progress = { updates.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = Mint,
                        )
                        Hint(
                            if (updates.percent == 100) t(R.string.ps_verifying)
                            else t(R.string.ps_downloading) + " · " + updates.percent + "%"
                        )
                    }
                    phase == UpdatePhase.READY -> {
                        Hint(
                            t(R.string.ps_download_and_signature_verified),
                            Mint,
                        )
                        Hint(t(R.string.ps_android_will_ask_you_to_confirm_the))
                        if (recording)
                            Hint(
                                t(R.string.ps_finish_the_current_recording_before_installing),
                                Coral,
                            )
                        Primary(
                            t(R.string.ps_install_update),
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
                                            R.string
                                                .ps_open_android_settings_and_allow_installation_from
                                        )
                                }
                        }
                    }
                    phase != UpdatePhase.INVALID ->
                        Primary(
                            t(R.string.ps_download_update),
                            Icons.Rounded.Download,
                            enabled = !updates.working,
                        ) {
                            warning = ""
                            updates.download()
                        }
                }
                Secondary(
                    t(R.string.ps_check_again),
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
                t(R.string.ps_check_on_launch),
                t(R.string.ps_at_most_once_a_day_downloads_start),
                updates.automatic,
            ) {
                updates.enable(it)
            }
            Hint(t(R.string.ps_pitstop_checks_a_public_file_on_github))
        }
        if (warning.isNotBlank()) Hint(warning, Coral)
        if (phase != UpdatePhase.INVALID && !recording && !updates.working) {
            TextButton({ open(Intent(Intent.ACTION_VIEW, MANUAL_APK.toUri())) }) {
                Text(t(R.string.ps_download_apk_in_browser))
            }
        }
    }
}

package com.zaryif.minimalos.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.zaryif.minimalos.BuildConfig
import com.zaryif.minimalos.domain.update.Release
import com.zaryif.minimalos.domain.update.UpdateChecker
import com.zaryif.minimalos.ui.theme.MinimalCardBg
import com.zaryif.minimalos.ui.theme.MinimalDarkGray
import com.zaryif.minimalos.ui.theme.MinimalGray
import com.zaryif.minimalos.ui.theme.MinimalRed
import com.zaryif.minimalos.ui.theme.MinimalWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Opens the update window over any screen whenever [UpdateChecker.promptRequests]
 * is bumped (the update notification, or Settings › Updates).
 */
@Composable
fun UpdatePromptHost() {
    val context = LocalContext.current
    val requests = UpdateChecker.promptRequests.intValue
    var shown by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(requests) {
        if (requests > 0) shown = UpdateChecker.availableUpdate(context)
    }
    shown?.let { UpdateDialog(it, onDismiss = { shown = null }) }
}

@Composable
fun UpdateDialog(update: Release, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun installOrAskPermission(apk: File) {
        if (UpdateChecker.canInstall(context)) {
            UpdateChecker.clearNotification(context)
            UpdateChecker.install(context, apk)
        } else {
            // Android asks once whether Tilde may install updates; come back and tap again.
            UpdateChecker.openInstallPermission(context)
        }
    }

    Dialog(onDismissRequest = { if (progress == null || downloaded != null) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MinimalCardBg)
                .border(1.dp, MinimalDarkGray, RoundedCornerShape(14.dp))
                .padding(16.dp)
        ) {
            Text("update available", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MinimalGray)
            Spacer(Modifier.height(4.dp))
            Text(
                "${BuildConfig.VERSION_NAME} → ${update.version}",
                fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = MinimalWhite
            )
            if (update.notes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    update.notes.replace("\r", ""),
                    fontSize = 13.sp, color = MinimalGray,
                    modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                )
            }
            if (update.apkUrl == null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Your build has extra features that aren't in the public download, so update it from your own builds. The release page has the details.",
                    fontSize = 12.sp, color = MinimalGray
                )
            }
            progress?.let { p ->
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { p },
                    color = MinimalRed,
                    trackColor = MinimalDarkGray,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = 12.sp, color = MinimalRed)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogButton("LATER", MinimalGray, enabled = progress == null || downloaded != null) { onDismiss() }
                Spacer(Modifier.width(8.dp))
                when {
                    update.apkUrl == null -> DialogButton("RELEASE PAGE", MinimalRed) {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(update.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        onDismiss()
                    }
                    downloaded != null -> DialogButton("INSTALL", MinimalRed) { installOrAskPermission(downloaded!!) }
                    progress != null -> Text(
                        "${((progress ?: 0f) * 100).toInt()}%",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                        color = MinimalGray, modifier = Modifier.padding(8.dp)
                    )
                    else -> DialogButton("DOWNLOAD & INSTALL", MinimalRed) {
                        error = null
                        progress = 0f
                        scope.launch {
                            try {
                                val apk = withContext(Dispatchers.IO) {
                                    UpdateChecker.download(context, update) { p -> progress = p }
                                }
                                progress = 1f
                                downloaded = apk
                                installOrAskPermission(apk)
                            } catch (e: Exception) {
                                progress = null
                                error = "Couldn't download the update. Check your connection and try again."
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogButton(text: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 12.sp, fontWeight = FontWeight.Bold,
        color = if (enabled) color else MinimalDarkGray,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(8.dp)
    )
}

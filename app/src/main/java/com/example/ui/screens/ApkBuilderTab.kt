package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.coding.ApkBuildConfig
import com.example.coding.ApkProjectBuilder
import com.example.viewmodel.ArfinWorkspaceViewModel

@Composable
fun ApkBuilderTab(
    viewModel: ArfinWorkspaceViewModel,
    initialCode: String,
    initialLanguage: String,
    onPreviewHtml: (String) -> Unit
) {
    val context = LocalContext.current
    val htmlCode by viewModel.generatedHtml.collectAsStateWithLifecycle()
    val codeOutput by viewModel.generatedCodeOutput.collectAsStateWithLifecycle()
    val apkBusy by viewModel.apkBusy.collectAsStateWithLifecycle()
    val apkProgress by viewModel.apkProgress.collectAsStateWithLifecycle()
    val apkStatus by viewModel.apkStatusMessage.collectAsStateWithLifecycle()
    val apkFilePath by viewModel.apkExportedFilePath.collectAsStateWithLifecycle()
    val workflowUrl by viewModel.apkWorkflowUrl.collectAsStateWithLifecycle()
    val lastRepo by viewModel.apkLastRepoFullName.collectAsStateWithLifecycle()
    val fileCount by viewModel.apkGeneratedFileCount.collectAsStateWithLifecycle()

    var sourceCode by remember { mutableStateOf(initialCode.ifBlank { htmlCode }) }
    var appName by remember { mutableStateOf("My TURFA App") }
    var packageName by remember { mutableStateOf("com.arfin.app.myapp") }
    var versionName by remember { mutableStateOf("1.0.0") }
    var orientation by remember { mutableStateOf("Portrait") }
    var repoName by remember { mutableStateOf("arfin-apk-my-app") }
    var enableInternet by remember { mutableStateOf(true) }
    var enableCamera by remember { mutableStateOf(false) }
    var enableMic by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }

    val detectedLang = remember(sourceCode, initialLanguage) {
        ApkProjectBuilder.detectCodeLanguage(
            ApkProjectBuilder.extractBestCodeBlock(sourceCode, initialLanguage),
            initialLanguage
        )
    }

    val currentConfig = remember(appName, packageName, versionName, orientation, enableInternet, enableCamera, enableMic, fullscreen) {
        ApkBuildConfig(
            appName = appName,
            packageName = packageName,
            versionName = versionName,
            enableInternet = enableInternet,
            enableCamera = enableCamera,
            enableMic = enableMic,
            fullscreen = fullscreen,
            orientation = orientation
        )
    }

    val hasGitHubToken = remember(apkBusy, apkStatus) { viewModel.hasGitHubToken() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        // Header banner card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.Android,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "যেকোনো কোড → আসল Android APK",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "HTML/CSS/JS, Kotlin, Java বা Python কোড পেস্ট করো বা AI থেকে লোড করো।",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Source Code Box + Quick Load Buttons
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Source Code", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        AssistChip(
                            onClick = {},
                            label = { Text("Auto: $detectedLang") },
                            leadingIcon = {
                                Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }

                    OutlinedTextField(
                        value = sourceCode,
                        onValueChange = { sourceCode = it },
                        placeholder = { Text("এখানে HTML, CSS/JS, Kotlin, Java বা Python কোড পেস্ট করো...") },
                        textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apk_source_code_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val loaded = if (initialLanguage == "HTML/CSS/JS" && htmlCode.isNotBlank()) htmlCode
                                else codeOutput.ifBlank { htmlCode }
                                sourceCode = loaded
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("apk_load_ai_code_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI কোড লোড")
                        }
                        if (detectedLang == "HTML/CSS/JS") {
                            OutlinedButton(
                                onClick = {
                                    val clean = ApkProjectBuilder.extractBestCodeBlock(sourceCode, "HTML/CSS/JS")
                                    onPreviewHtml(clean)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("apk_preview_html_button")
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Preview")
                            }
                        }
                    }
                }
            }
        }

        // App Configuration Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("APK App Settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    OutlinedTextField(
                        value = appName,
                        onValueChange = { next ->
                            appName = next
                            val sanitized = ApkProjectBuilder.sanitizePackageName("", next)
                            packageName = sanitized
                            repoName = ApkProjectBuilder.sanitizeRepoSlug(next)
                        },
                        label = { Text("App Name (অ্যাপের নাম)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apk_app_name_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = packageName,
                            onValueChange = { packageName = it },
                            label = { Text("Package ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1.7f)
                        )
                        OutlinedTextField(
                            value = versionName,
                            onValueChange = { versionName = it },
                            label = { Text("Version") },
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    Text("Screen Orientation", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("Portrait", "Landscape", "Auto")) { opt ->
                            FilterChip(
                                selected = orientation == opt,
                                onClick = { orientation = opt },
                                label = { Text(opt) }
                            )
                        }
                    }

                    Text("Permissions & Display", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = enableInternet,
                                onClick = { enableInternet = !enableInternet },
                                label = { Text("Internet") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = enableCamera,
                                onClick = { enableCamera = !enableCamera },
                                label = { Text("Camera") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = enableMic,
                                onClick = { enableMic = !enableMic },
                                label = { Text("Mic") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = fullscreen,
                                onClick = { fullscreen = !fullscreen },
                                label = { Text("Fullscreen") }
                            )
                        }
                    }
                }
            }
        }

        // Progress & Status Panel
        item {
            AnimatedVisibility(visible = apkBusy || !apkStatus.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (apkBusy) {
                            LinearProgressIndicator(
                                progress = { apkProgress.coerceIn(0.05f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                        }
                        apkStatus?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (fileCount > 0) {
                            Text(
                                "Generated Android files: $fileCount (Gradle + Manifest + Icons + GitHub Actions CI)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            apkFilePath?.let { path ->
                                Button(
                                    onClick = { viewModel.shareExportedApkOrZip(path) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("apk_share_output_button")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (path.endsWith(".apk", true)) "Install / Share APK" else "Share ZIP")
                                }
                            }
                            workflowUrl?.let { url ->
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Actions Log")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Conversion Action 1: Instant Offline APK Project (.ZIP)
        item {
            Button(
                onClick = { viewModel.exportApkProjectZip(sourceCode, currentConfig) },
                enabled = !apkBusy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("apk_export_project_zip_button")
            ) {
                Icon(Icons.Default.FolderZip, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("১. APK Project (.ZIP) তৈরি করো (টোকেন ছাড়াই)", fontWeight = FontWeight.Bold)
            }
        }

        // Conversion Action 2: Real Cloud APK Build via GitHub Actions
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("২. Cloud এ আসল .APK তৈরি করো", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                if (hasGitHubToken) {
                                    "GitHub Token পাওয়া গেছে • অটো বিল্ড হয়ে সরাসরি .apk ডাউনলোড হবে"
                                } else {
                                    "Settings → Section N এ GitHub Token যোগ করলে ১ ক্লিকেই আসল .apk তৈরি হবে"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = repoName,
                        onValueChange = { repoName = it },
                        label = { Text("GitHub Repo Name (অটো তৈরি হবে)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.buildRealApkOnCloud(sourceCode, currentConfig, repoName) },
                            enabled = !apkBusy,
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("apk_build_cloud_button")
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Build Real APK")
                        }
                        if (!lastRepo.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = { viewModel.checkCloudApkBuildStatus(lastRepo.orEmpty(), appName) },
                                enabled = !apkBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("apk_check_status_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Check")
                            }
                        }
                    }
                }
            }
        }
    }
}

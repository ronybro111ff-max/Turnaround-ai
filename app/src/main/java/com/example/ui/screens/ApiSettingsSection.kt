package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ApiSlotConfig
import com.example.core.ApiSlotManager
import com.example.core.ApiSlotType
import com.example.core.SavedBotFile
import com.example.viewmodel.ArfinMainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiSettingsScreen(
    mainViewModel: ArfinMainViewModel,
    onBack: () -> Unit
) {
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    var statusNotice by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("API File Upload") },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("api_screen_back_button")) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back")
                }
            }
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            statusNotice?.let { msg ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(msg, modifier = Modifier.padding(12.dp))
                    }
                }
            }
            item {
                ApiManagerSettingsContent(
                    mainViewModel = mainViewModel,
                    activeApiSlotId = settings.activeApiSlotId,
                    onStatus = { statusNotice = it }
                )
            }
        }
    }
}

@Composable
fun ApiManagerSettingsContent(
    mainViewModel: ArfinMainViewModel,
    activeApiSlotId: String,
    onStatus: (String) -> Unit
) {
    val savedSlots by mainViewModel.apiSlotManager.slots.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val activeLabel = remember(activeApiSlotId, savedSlots) {
        if (activeApiSlotId == ApiSlotManager.DEFAULT_CLOUD_ID) {
            "Default TURFA Cloud"
        } else {
            savedSlots.firstOrNull { it.id == activeApiSlotId }?.let {
                if (it.isConfigured()) it.effectiveLabel() else "${it.effectiveLabel()} (Not configured)"
            } ?: "Default TURFA Cloud"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Active API Switcher Banner
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Api, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "এখন চালু আছে: $activeLabel",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "যেকোনো API সেভ করলে তা এখানে সবসময় সেভ থাকবে। যেটা সিলেক্ট করবে, সেটি দিয়েই TURFA চলবে।",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = activeApiSlotId == ApiSlotManager.DEFAULT_CLOUD_ID,
                            onClick = {
                                mainViewModel.selectActiveApiSlot(ApiSlotManager.DEFAULT_CLOUD_ID)
                                onStatus("Default TURFA Cloud চালু করা হয়েছে।")
                            },
                            label = { Text("Default Cloud") },
                            modifier = Modifier.testTag("api_select_default")
                        )
                    }
                    items(savedSlots, key = { it.id }) { slot ->
                        FilterChip(
                            selected = activeApiSlotId == slot.id,
                            onClick = {
                                if (slot.isConfigured()) {
                                    mainViewModel.selectActiveApiSlot(slot.id)
                                    onStatus("${slot.effectiveLabel()} চালু করা হয়েছে।")
                                } else {
                                    onStatus("${slot.displayTitle} আগে নিচে সেভ করো।")
                                }
                            },
                            label = {
                                Text(
                                    if (slot.isConfigured()) "✓ ${slot.effectiveLabel()}" else slot.displayTitle,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.testTag("api_select_${slot.id}")
                        )
                    }
                }
            }
        }

        // Security & policy clarity note
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "নোট: সকল API Key ও URL Android Keystore-এ এনক্রিপ্ট হয়ে সেভ থাকে। শুধু তোমার বৈধ API Key বা নিজস্ব REST সার্ভার ব্যবহার করো।",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp)
            )
        }

        // Saved Bot Files & API Config Import Card
        SavedBotFilesCard(
            mainViewModel = mainViewModel,
            onStatus = onStatus
        )

        // 3 Persistent Editable API Slot Cards
        savedSlots.forEach { savedSlot ->
            ApiSlotEditorCard(
                savedSlot = savedSlot,
                isActive = activeApiSlotId == savedSlot.id,
                onSave = { updated, setActive ->
                    mainViewModel.saveApiSlot(updated, setActive = setActive)
                    onStatus(
                        if (setActive) "${updated.effectiveLabel()} সেভ ও চালু করা হয়েছে!"
                        else "${updated.effectiveLabel()} সেভ করা হয়েছে।"
                    )
                },
                onClear = {
                    mainViewModel.clearApiSlot(savedSlot.id)
                    onStatus("${savedSlot.displayTitle} মুছে ফেলা হয়েছে।")
                },
                onTest = { draft ->
                    scope.launch {
                        onStatus("${draft.effectiveLabel()} টেস্ট করা হচ্ছে...")
                        val res = mainViewModel.testApiSlot(draft)
                        res.onSuccess { reply ->
                            onStatus("✅ ${draft.effectiveLabel()} কাজ করছে: ${reply.take(80)}")
                        }.onFailure { err ->
                            onStatus("⚠️ টেস্ট ব্যর্থ: ${err.message}")
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun SavedBotFilesCard(
    mainViewModel: ArfinMainViewModel,
    onStatus: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val savedFiles by mainViewModel.botFileManager.savedFiles.collectAsStateWithLifecycle()
    val activeFileId by mainViewModel.botFileManager.activeKnowledgeFileId.collectAsStateWithLifecycle()
    var isImporting by remember { mutableStateOf(false) }
    var targetSlotId by remember { mutableStateOf(ApiSlotManager.SLOT_1) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            isImporting = true
            scope.launch {
                runCatching { mainViewModel.botFileManager.importUri(uri) }
                    .onSuccess { result -> onStatus(result.notice) }
                    .onFailure { err -> onStatus("ফাইল আপলোড এরর: ${err.message}") }
                isImporting = false
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.FolderZip, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "API File Upload (ZIP / আনজিপ)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "যেকোনো .zip বা আনজিপ (.json, .env, .txt, .md, .yaml, .csv) API ফাইল আপলোড করো। ZIP নিজে থেকেই আনজিপ হয়ে নিরাপদ কনফিগ ও বট ফাইল সেভ হবে।",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Target slot choice for 1-tap Load API
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "লোড স্লট:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf(
                    ApiSlotManager.SLOT_1 to "Slot 1",
                    ApiSlotManager.SLOT_2 to "Slot 2",
                    ApiSlotManager.SLOT_3 to "Slot 3"
                ).forEach { (slotId, label) ->
                    FilterChip(
                        selected = targetSlotId == slotId,
                        onClick = { targetSlotId = slotId },
                        label = { Text(label) },
                        modifier = Modifier.testTag("api_upload_target_$slotId")
                    )
                }
            }

            Button(
                onClick = { filePicker.launch(arrayOf("*/*")) },
                enabled = !isImporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("api_import_bot_file_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isImporting) "আপলোড ও প্রসেস হচ্ছে..." else "ZIP বা আনজিপ API ফাইল আপলোড করো")
            }

            if (isImporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Text(
                text = "নিরাপত্তা নোট: ZIP বা আনজিপ থেকে কনফিগ/ডেটা ফাইল নিরাপদে পড়া হয়; সরাসরি স্ক্রিপ্ট কোড (.js/.py/.dex/.apk) ডিভাইসে রান করা হয় না।",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (savedFiles.isEmpty()) {
                Text(
                    text = "এখনো কোনো API বা ZIP ফাইল আপলোড করা নেই।",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                savedFiles.forEach { file: SavedBotFile ->
                    val isActiveRef = activeFileId == file.id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    val metaParts = buildList {
                                        add(file.kind)
                                        add("${(file.sizeBytes / 1024).coerceAtLeast(1)} KB")
                                        if (file.sourceArchive.isNotBlank()) add("from ZIP")
                                        if (file.extractedUrl.isNotBlank()) add("URL")
                                        if (file.extractedKey.isNotBlank()) add("KEY")
                                    }
                                    Text(
                                        metaParts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        mainViewModel.botFileManager.deleteFile(file.id)
                                        onStatus("'${file.fileName}' মুছে ফেলা হয়েছে।")
                                    }
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete saved file", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!file.hasExecutableCode && (file.extractedUrl.isNotBlank() || file.extractedKey.isNotBlank())) {
                                    Button(
                                        onClick = {
                                            val draft = mainViewModel.botFileManager.toApiSlotDraft(file, targetSlotId)
                                            mainViewModel.saveApiSlot(draft, setActive = draft.isConfigured())
                                            val slotLabel = "Slot ${targetSlotId.substringAfter("_", "1")}"
                                            onStatus("'${file.fileName}' থেকে API $slotLabel লোড ও চালু করা হয়েছে!")
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) {
                                        Text("Load API")
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val nextId = if (isActiveRef) "" else file.id
                                        mainViewModel.botFileManager.setActiveKnowledgeFile(nextId)
                                        onStatus(
                                            if (nextId.isNotBlank()) "'${file.fileName}' এখন অ্যাক্টিভ বট ফাইল!"
                                            else "বট ফাইল রেফারেন্স বন্ধ করা হয়েছে।"
                                        )
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text(if (isActiveRef) "✓ Active File" else "Use as Bot File")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiSlotEditorCard(
    savedSlot: ApiSlotConfig,
    isActive: Boolean,
    onSave: (ApiSlotConfig, Boolean) -> Unit,
    onClear: () -> Unit,
    onTest: (ApiSlotConfig) -> Unit
) {
    val context = LocalContext.current
    var name by remember(savedSlot) { mutableStateOf(savedSlot.name) }
    var type by remember(savedSlot) { mutableStateOf(savedSlot.type) }
    var endpointUrl by remember(savedSlot) { mutableStateOf(savedSlot.endpointUrl) }
    var apiKey by remember(savedSlot) { mutableStateOf(savedSlot.apiKey) }
    var modelName by remember(savedSlot) { mutableStateOf(savedSlot.modelName) }
    var showKey by remember { mutableStateOf(false) }

    val draft = ApiSlotConfig(
        id = savedSlot.id,
        displayTitle = savedSlot.displayTitle,
        name = name,
        type = type,
        endpointUrl = endpointUrl,
        apiKey = apiKey,
        modelName = modelName
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("api_slot_card_${savedSlot.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = savedSlot.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        savedSlot.isConfigured() -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when {
                            isActive -> "ACTIVE"
                            savedSlot.isConfigured() -> "SAVED"
                            else -> "EMPTY"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Provider Type Chips: Gemini API, OpenAI API, Grok API only
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ApiSlotType.selectableTypes) { opt ->
                    FilterChip(
                        selected = type == opt,
                        onClick = {
                            type = opt
                            if (opt == ApiSlotType.GROK_API && endpointUrl.isBlank()) {
                                endpointUrl = "https://api.x.ai/v1"
                                if (modelName.isBlank()) modelName = "grok-2-latest"
                            } else if (opt == ApiSlotType.OPENAI_COMPAT && endpointUrl.isBlank()) {
                                endpointUrl = "https://api.openai.com/v1"
                                if (modelName.isBlank()) modelName = "gpt-4o-mini"
                            }
                        },
                        label = { Text(opt.label, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("api_provider_chip_${opt.name.lowercase()}")
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("API Name (যেমন: ${type.label})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (type == ApiSlotType.OPENAI_COMPAT || type == ApiSlotType.GROK_API) {
                OutlinedTextField(
                    value = endpointUrl,
                    onValueChange = { endpointUrl = it },
                    label = {
                        Text(
                            if (type == ApiSlotType.GROK_API) "Base URL (Default: https://api.x.ai/v1)"
                            else "Base URL (Default: https://api.openai.com/v1)"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("api_url_input_${savedSlot.id}")
                )
                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = {
                        Text(
                            if (type == ApiSlotType.GROK_API) "Model (Default: grok-2-latest)"
                            else "Model (Default: gpt-4o-mini)"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("${type.label} Key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Row {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle key visibility"
                            )
                        }
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                            if (clip.isNotBlank()) apiKey = clip
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste API Key")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("api_key_input_${savedSlot.id}")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onTest(draft) },
                    enabled = draft.isConfigured(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Test")
                }
                TextButton(
                    onClick = {
                        name = ""
                        endpointUrl = ""
                        apiKey = ""
                        modelName = ""
                        onClear()
                    },
                    modifier = Modifier.weight(0.8f).heightIn(min = 48.dp)
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            }

            // Prominent Save buttons at the bottom of the API card
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onSave(draft, true) },
                    enabled = draft.isConfigured(),
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp)
                        .testTag("api_save_activate_${savedSlot.id}")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save & Use")
                }
                OutlinedButton(
                    onClick = { onSave(draft, false) },
                    modifier = Modifier
                        .weight(0.7f)
                        .heightIn(min = 48.dp)
                        .testTag("api_save_only_${savedSlot.id}")
                ) {
                    Text("Save")
                }
            }
        }
    }
}

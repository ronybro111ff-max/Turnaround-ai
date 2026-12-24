package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

data class SavedBotFile(
    val id: String,
    val fileName: String,
    val kind: String, // "API Config", "ZIP Bundle", "Knowledge", "Reference"
    val sizeBytes: Long,
    val extractedUrl: String = "",
    val extractedKey: String = "",
    val extractedModel: String = "",
    val extractedType: ApiSlotType = ApiSlotType.CUSTOM_REST,
    val hasExecutableCode: Boolean = false,
    val sourceArchive: String = ""
)

data class BotFileImportResult(
    val files: List<SavedBotFile>,
    val primaryFile: SavedBotFile?,
    val notice: String
)

/**
 * Safely imports user-selected local files — both ZIP (.zip) archives and unzipped files
 * (.json, .env, .txt, .md, .csv, .yaml, .yml, .xml, .properties, etc.) — into app-private storage.
 *
 * Capabilities:
 *  1) Safe ZIP extraction with Zip Slip and Zip Bomb protections.
 *  2) Auto-extracts legitimate API config metadata (URL, model, key) for 1-tap loading into an API slot.
 *  3) Activates any saved file (or extracted ZIP knowledge bundle) as context for ARFIN replies.
 *
 * SECURITY (Google Play DCL Policy): Never executes arbitrary JS/PY/DEX/JAR/SO/SH/APK scripts on-device.
 */
class BotFileManager(private val context: Context) {

    private val botFilesDir: File by lazy {
        File(context.filesDir, "arfin_bot_files").apply { if (!exists()) mkdirs() }
    }
    private val prefs by lazy {
        context.getSharedPreferences("arfin_bot_files_meta", Context.MODE_PRIVATE)
    }

    private val _savedFiles = MutableStateFlow<List<SavedBotFile>>(emptyList())
    val savedFiles: StateFlow<List<SavedBotFile>> = _savedFiles.asStateFlow()

    private val _activeKnowledgeFileId = MutableStateFlow(prefs.getString(KEY_ACTIVE_FILE_ID, "") ?: "")
    val activeKnowledgeFileId: StateFlow<String> = _activeKnowledgeFileId.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        val list = botFilesDir.listFiles().orEmpty()
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val content = runCatching { file.readText().take(24_000) }.getOrDefault("")
                val sourceZip = prefs.getString(sourceZipKey(file.name), "") ?: ""
                analyzeFile(
                    id = file.name,
                    name = file.name,
                    sizeBytes = file.length(),
                    content = content,
                    sourceArchive = sourceZip
                )
            }
        _savedFiles.value = list
    }

    suspend fun importUri(uri: Uri): BotFileImportResult = withContext(Dispatchers.IO) {
        val originalName = resolveDisplayName(uri) ?: "api_file_${System.currentTimeMillis()}.txt"
        val safeName = sanitizeFileName(originalName)

        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            readBounded(stream, MAX_UPLOAD_BYTES)
        } ?: throw IllegalStateException("ফাইল পড়া যায়নি।")

        val isZip = safeName.lowercase(Locale.ROOT).endsWith(".zip") || hasZipMagicBytes(bytes)
        if (isZip) {
            importZipArchive(safeName, bytes)
        } else {
            importSingleFile(safeName, bytes)
        }
    }

    private fun importSingleFile(safeName: String, bytes: ByteArray): BotFileImportResult {
        if (bytes.size > MAX_SINGLE_FILE_BYTES) {
            throw IllegalStateException("ফাইলটি খুব বড় (সর্বোচ্চ 1 MB সাপোর্ট করে)।")
        }
        val ext = safeName.substringAfterLast(".", "").lowercase(Locale.ROOT)
        if (ext in BINARY_EXECUTABLE_EXTENSIONS) {
            throw IllegalStateException("নিরাপত্তার কারণে .$ext বাইনারি/এক্সিকিউটেবল ফাইল সেভ বা রান করা হয় না। .json, .env, .txt, .md বা .zip কনফিগ ফাইল আপলোড করো।")
        }

        val targetFile = File(botFilesDir, safeName)
        targetFile.writeBytes(bytes)
        prefs.edit().remove(sourceZipKey(safeName)).apply()

        val text = bytes.toString(Charsets.UTF_8)
        val analyzed = analyzeFile(targetFile.name, safeName, targetFile.length(), text)
        refresh()

        val notice = when {
            analyzed.hasExecutableCode -> {
                "ফাইল '$safeName' সেভ হয়েছে। নিরাপত্তার কারণে স্ক্রিপ্ট সরাসরি রান করা হয় না; শুধু নিরাপদ কনফিগ/রেফারেন্স পড়া হয়েছে।"
            }
            analyzed.extractedUrl.isNotBlank() || analyzed.extractedKey.isNotBlank() -> {
                "API কনফিগ ফাইল '$safeName' সেভ হয়েছে! 'Load API' চাপলে সাথে সাথে API স্লটে বসে যাবে।"
            }
            else -> {
                "ফাইল '$safeName' সেভ হয়েছে! 'Use as Bot File' চাপলে ARFIN এই ফাইলের তথ্য দিয়ে উত্তর দেবে।"
            }
        }
        return BotFileImportResult(listOf(analyzed), analyzed, notice)
    }

    private fun importZipArchive(zipName: String, zipBytes: ByteArray): BotFileImportResult {
        val basePrefix = zipName.substringBeforeLast(".").take(24).ifBlank { "zip" }
        val importedFiles = mutableListOf<SavedBotFile>()
        val skippedScripts = mutableListOf<String>()
        val skippedOther = mutableListOf<String>()
        val bundleBuilder = StringBuilder()

        var entryCount = 0
        var totalExtractedBytes = 0L

        val canonicalBase = botFilesDir.canonicalPath + File.separator

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) break

                val rawEntryName = entry.name
                if (entry.isDirectory || rawEntryName.contains("__MACOSX")) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                // Zip Slip protection: reject traversal or absolute paths
                if (rawEntryName.contains("..") || rawEntryName.startsWith("/") || rawEntryName.startsWith("\\")) {
                    skippedOther.add(rawEntryName.take(40))
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                val leafName = rawEntryName.substringAfterLast('/').substringAfterLast('\\')
                val safeLeaf = sanitizeFileName(leafName)
                val ext = safeLeaf.substringAfterLast(".", "").lowercase(Locale.ROOT)

                when {
                    ext in SCRIPT_OR_EXEC_EXTENSIONS -> {
                        skippedScripts.add(safeLeaf)
                    }
                    ext in SAFE_CONFIG_AND_TEXT_EXTENSIONS || isExtensionlessConfig(safeLeaf) -> {
                        val remaining = (MAX_TOTAL_EXTRACTED_BYTES - totalExtractedBytes).coerceAtLeast(0L)
                        val maxForEntry = minOf(MAX_SINGLE_FILE_BYTES.toLong(), remaining).toInt()
                        if (maxForEntry <= 0) break

                        val entryBytes = runCatching { readBounded(zis, maxForEntry) }.getOrNull()
                        if (entryBytes != null && entryBytes.isNotEmpty()) {
                            totalExtractedBytes += entryBytes.size
                            val storedName = sanitizeFileName("${basePrefix}_$safeLeaf")
                            val targetFile = File(botFilesDir, storedName)
                            if (targetFile.canonicalPath.startsWith(canonicalBase)) {
                                targetFile.writeBytes(entryBytes)
                                prefs.edit().putString(sourceZipKey(storedName), zipName).apply()
                                val text = entryBytes.toString(Charsets.UTF_8)
                                val analyzed = analyzeFile(
                                    id = storedName,
                                    name = storedName,
                                    sizeBytes = targetFile.length(),
                                    content = text,
                                    sourceArchive = zipName
                                )
                                importedFiles.add(analyzed)

                                if (bundleBuilder.length < MAX_BUNDLE_CHARS && text.isNotBlank()) {
                                    bundleBuilder.append("\n--- ").append(safeLeaf).append(" ---\n")
                                    bundleBuilder.append(text.take(4_000))
                                    bundleBuilder.append("\n")
                                }
                            }
                        }
                    }
                    else -> {
                        skippedOther.add(safeLeaf)
                    }
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Create a combined knowledge bundle when a ZIP has multiple safe files
        if (importedFiles.size > 1 && bundleBuilder.isNotBlank()) {
            val bundleName = sanitizeFileName("${basePrefix}_bundle.txt")
            val bundleFile = File(botFilesDir, bundleName)
            if (bundleFile.canonicalPath.startsWith(canonicalBase)) {
                val bundleContent = "ZIP Archive: $zipName\nFiles: ${importedFiles.size}\n$bundleBuilder"
                bundleFile.writeText(bundleContent.take(MAX_BUNDLE_CHARS))
                prefs.edit().putString(sourceZipKey(bundleName), zipName).apply()
                importedFiles.add(
                    0,
                    analyzeFile(
                        id = bundleName,
                        name = bundleName,
                        sizeBytes = bundleFile.length(),
                        content = bundleContent,
                        sourceArchive = zipName,
                        forceBundleKind = true
                    )
                )
            }
        }

        refresh()

        if (importedFiles.isEmpty()) {
            val detail = if (skippedScripts.isNotEmpty()) {
                "এই ZIP-এ শুধু স্ক্রিপ্ট/কোড ফাইল (${skippedScripts.take(3).joinToString()}) পাওয়া গেছে। নিরাপত্তার কারণে স্ক্রিপ্ট সরাসরি রান করা হয় না। একটি .json, .env, .txt বা .md API কনফিগ ফাইল যোগ করো।"
            } else {
                "এই ZIP ফাইলে কোনো পড়ার মতো কনফিগ বা টেক্সট ফাইল (.json, .env, .txt, .md) পাওয়া যায়নি।"
            }
            throw IllegalStateException(detail)
        }

        val apiConfigCount = importedFiles.count { it.extractedUrl.isNotBlank() || it.extractedKey.isNotBlank() }
        val noticeParts = mutableListOf(
            "ZIP '$zipName' আনজিপ হয়েছে: ${importedFiles.size}টি নিরাপদ ফাইল সেভ হয়েছে"
        )
        if (apiConfigCount > 0) {
            noticeParts.add("API কনফিগ পাওয়া গেছে — 'Load API' চাপলেই স্লটে বসে যাবে")
        }
        if (skippedScripts.isNotEmpty()) {
            noticeParts.add("নিরাপত্তার কারণে ${skippedScripts.size}টি স্ক্রিপ্ট ফাইল স্কিপ করা হয়েছে")
        }

        return BotFileImportResult(
            files = importedFiles,
            primaryFile = importedFiles.firstOrNull(),
            notice = noticeParts.joinToString(" • ") + "."
        )
    }

    fun setActiveKnowledgeFile(fileId: String) {
        prefs.edit().putString(KEY_ACTIVE_FILE_ID, fileId).apply()
        _activeKnowledgeFileId.value = fileId
    }

    fun deleteFile(fileId: String) {
        val target = File(botFilesDir, fileId)
        if (target.exists()) target.delete()
        prefs.edit().remove(sourceZipKey(fileId)).apply()
        if (_activeKnowledgeFileId.value == fileId) {
            setActiveKnowledgeFile("")
        }
        refresh()
    }

    fun getActiveKnowledgeContext(): String {
        val id = _activeKnowledgeFileId.value
        if (id.isBlank()) return ""
        val target = File(botFilesDir, id)
        if (!target.exists() || !target.isFile) return ""
        val raw = runCatching { target.readText().take(6000) }.getOrDefault("")
        if (raw.isBlank()) return ""
        return "Active Saved Bot Reference File (${target.name}):\n$raw"
    }

    fun toApiSlotDraft(file: SavedBotFile, slotId: String): ApiSlotConfig =
        ApiSlotConfig(
            id = slotId,
            displayTitle = "API Slot ${slotId.substringAfter("_", "1")}",
            name = file.fileName.substringBeforeLast(".").take(24),
            type = file.extractedType,
            endpointUrl = file.extractedUrl,
            apiKey = file.extractedKey,
            modelName = file.extractedModel
        )

    private fun analyzeFile(
        id: String,
        name: String,
        sizeBytes: Long,
        content: String,
        sourceArchive: String = "",
        forceBundleKind: Boolean = false
    ): SavedBotFile {
        val ext = name.substringAfterLast(".", "").lowercase(Locale.ROOT)
        val hasExec = ext in SCRIPT_OR_EXEC_EXTENSIONS &&
            (content.contains("require(") || content.contains("express(") ||
                content.contains("app.listen") || content.contains("import "))

        var url = ""
        var key = ""
        var model = ""
        var type = ApiSlotType.CUSTOM_REST

        if (ext == "json") {
            runCatching {
                val o = JSONObject(content)
                url = listOf("endpoint", "endpointUrl", "baseUrl", "base_url", "url", "api_url")
                    .firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.startsWith("http") } }
                    .orEmpty()
                key = listOf("apiKey", "api_key", "key", "token", "bearer")
                    .firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() } }
                    .orEmpty()
                model = listOf("model", "modelName", "model_name")
                    .firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() } }
                    .orEmpty()
                val rawType = o.optString("type", "").lowercase(Locale.ROOT)
                type = when {
                    rawType.contains("grok") || url.contains("x.ai") -> ApiSlotType.GROK_API
                    rawType.contains("gemini") -> ApiSlotType.GEMINI_KEY
                    rawType.contains("openai") || url.contains("openai.com") || url.contains("/v1") -> ApiSlotType.OPENAI_COMPAT
                    else -> ApiSlotType.CUSTOM_REST
                }
            }
        } else {
            // Parse KEY=VALUE or KEY: VALUE (.env / .properties / .yaml / config text)
            content.lines().forEach { line ->
                val clean = line.trim()
                if (clean.startsWith("#") || clean.startsWith("//")) return@forEach
                val sepIdx = when {
                    clean.contains("=") -> clean.indexOf('=')
                    clean.contains(":") && (ext == "yaml" || ext == "yml") -> clean.indexOf(':')
                    else -> -1
                }
                if (sepIdx <= 0) return@forEach
                val k = clean.substring(0, sepIdx).trim().uppercase(Locale.ROOT)
                val v = clean.substring(sepIdx + 1).trim().trim('"', '\'')
                if (v.isBlank()) return@forEach
                when (k) {
                    "API_URL", "ENDPOINT", "ENDPOINT_URL", "BASE_URL", "OPENAI_BASE_URL", "URL" -> {
                        if (v.startsWith("http")) url = v
                    }
                    "API_KEY", "KEY", "TOKEN", "OPENAI_API_KEY", "GROK_API_KEY", "XAI_API_KEY", "BEARER_TOKEN", "APIKEY" -> {
                        key = v
                        if (k == "OPENAI_API_KEY") type = ApiSlotType.OPENAI_COMPAT
                        if (k == "GROK_API_KEY" || k == "XAI_API_KEY") type = ApiSlotType.GROK_API
                    }
                    "GEMINI_API_KEY" -> {
                        key = v
                        type = ApiSlotType.GEMINI_KEY
                    }
                    "MODEL", "MODEL_NAME", "MODELNAME" -> model = v
                }
            }
            if (url.isBlank() && !hasExec) {
                url = Regex("https://[a-zA-Z0-9.-]+(?:/[a-zA-Z0-9._~:/?#\\[\\]@!$&'()*+,;=-]*)?")
                    .find(content)?.value.orEmpty()
            }
        }

        val kind = when {
            forceBundleKind -> "ZIP Bundle"
            hasExec -> "Reference"
            url.isNotBlank() || key.isNotBlank() -> "API Config"
            else -> "Knowledge"
        }

        return SavedBotFile(
            id = id,
            fileName = name,
            kind = kind,
            sizeBytes = sizeBytes,
            extractedUrl = url,
            extractedKey = key,
            extractedModel = model,
            extractedType = type,
            hasExecutableCode = hasExec,
            sourceArchive = sourceArchive
        )
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalStateException("ফাইলের সাইজ সীমা ছাড়িয়ে গেছে (সর্বোচ্চ ${maxBytes / (1024 * 1024)} MB)।")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun hasZipMagicBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())

    private fun sanitizeFileName(raw: String): String {
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
        return leaf.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('.')
            .take(64)
            .ifBlank { "api_file_${System.currentTimeMillis()}.txt" }
    }

    private fun isExtensionlessConfig(name: String): Boolean {
        val upper = name.uppercase(Locale.ROOT)
        return upper == "ENV" || upper == "CONFIG" || upper == "README" || upper.startsWith(".ENV")
    }

    private fun sourceZipKey(fileId: String) = "src_zip_$fileId"

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        private const val KEY_ACTIVE_FILE_ID = "active_bot_knowledge_file_id"
        private const val MAX_UPLOAD_BYTES = 15 * 1024 * 1024 // 15 MB max ZIP
        private const val MAX_SINGLE_FILE_BYTES = 1 * 1024 * 1024 // 1 MB per extracted file
        private const val MAX_TOTAL_EXTRACTED_BYTES = 5 * 1024 * 1024 // 5 MB total extracted
        private const val MAX_ZIP_ENTRIES = 50
        private const val MAX_BUNDLE_CHARS = 24_000

        private val SAFE_CONFIG_AND_TEXT_EXTENSIONS = setOf(
            "json", "env", "txt", "md", "csv", "yaml", "yml",
            "properties", "xml", "toml", "ini", "conf", "cfg", "log"
        )
        private val BINARY_EXECUTABLE_EXTENSIONS = setOf(
            "dex", "jar", "so", "apk", "aab", "exe", "dll", "bin"
        )
        private val SCRIPT_OR_EXEC_EXTENSIONS = setOf(
            "js", "mjs", "cjs", "ts", "py", "sh", "bat", "cmd", "ps1",
            "dex", "jar", "so", "apk", "aab", "exe", "dll"
        )
    }
}

package com.example.coding

import java.util.Locale

data class ApkBuildConfig(
    val appName: String = "My ARFIN App",
    val packageName: String = "com.arfin.generated.app",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val minSdk: Int = 24,
    val enableInternet: Boolean = true,
    val enableCamera: Boolean = false,
    val enableMic: Boolean = false,
    val fullscreen: Boolean = false,
    val orientation: String = "Portrait", // Portrait, Landscape, Auto
    val themeColorHex: String = "#00ADB5"
)

data class ApkProjectBundle(
    val config: ApkBuildConfig,
    val detectedLanguage: String,
    val files: Map<String, String>
)

/**
 * Converts ANY code (HTML/CSS/JS, Kotlin/Android, Java, Python, or JS snippet)
 * into a complete, valid, Gradle-ready Android project with an automated
 * GitHub Actions workflow (.github/workflows/build-apk.yml) that compiles a real
 * installable app-debug.apk in the cloud.
 */
object ApkProjectBuilder {

    fun detectCodeLanguage(rawCode: String, hintLanguage: String = ""): String {
        val code = rawCode.trim()
        if (code.isBlank()) {
            return when {
                hintLanguage.contains("Python", ignoreCase = true) -> "Python"
                hintLanguage.contains("Kotlin", ignoreCase = true) -> "Kotlin / Android"
                hintLanguage.contains("Java", ignoreCase = true) -> "Java"
                else -> "HTML/CSS/JS"
            }
        }
        val lower = code.lowercase(Locale.ROOT)
        return when {
            lower.contains("<!doctype html") ||
                lower.contains("<html") ||
                lower.contains("<body") ||
                (lower.contains("<div") && lower.contains("</div>")) ||
                (lower.contains("<script") && lower.contains("</script>")) ||
                (lower.contains("<style") && lower.contains("</style>")) -> "HTML/CSS/JS"
            code.contains("@Composable") ||
                (code.contains("fun ") && (code.contains("setContent") || code.contains("ComponentActivity") || code.contains("println(") || code.contains("val "))) -> "Kotlin / Android"
            code.contains("public class ") && code.contains("void ") -> "Java"
            Regex("(^|\\n)\\s*(def |import |from .+ import |print\\()").containsMatchIn(code) -> "Python"
            hintLanguage.isNotBlank() -> hintLanguage
            else -> "HTML/CSS/JS"
        }
    }

    /** Extract raw code from markdown code fences (```html ... ```) if user pasted AI output. */
    fun extractBestCodeBlock(rawInput: String, targetLang: String): String {
        val trimmed = rawInput.trim()
        if (!trimmed.contains("```")) return trimmed
        val fenceRegex = Regex("```([a-zA-Z0-9_+-]*)\\s*\\n([\\s\\S]*?)```")
        val blocks = fenceRegex.findAll(trimmed).map { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2].trim() }.toList()
        if (blocks.isEmpty()) return trimmed

        val preferred = when {
            targetLang.contains("HTML", ignoreCase = true) -> blocks.firstOrNull { it.first in listOf("html", "htm", "xml", "svg") }
            targetLang.contains("Kotlin", ignoreCase = true) -> blocks.firstOrNull { it.first in listOf("kotlin", "kt") }
            targetLang.contains("Java", ignoreCase = true) -> blocks.firstOrNull { it.first == "java" }
            targetLang.contains("Python", ignoreCase = true) -> blocks.firstOrNull { it.first in listOf("python", "py") }
            else -> null
        }
        return (preferred ?: blocks.maxByOrNull { it.second.length })?.second ?: trimmed
    }

    fun sanitizeAppName(raw: String): String =
        raw.trim().replace(Regex("[<>\"'&]"), "").take(30).ifBlank { "My ARFIN App" }

    fun sanitizePackageName(raw: String, fallbackAppName: String = "myapp"): String {
        val cleaned = raw.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9._]"), "")
            .replace(Regex("\\.+"), ".")
            .trim('.')
        val pkgRegex = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
        if (pkgRegex.matches(cleaned)) return cleaned
        val slug = fallbackAppName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
            .take(18)
            .ifBlank { "myapp" }
            .let { if (it.firstOrNull()?.isDigit() == true) "app$it" else it }
        return "com.arfin.app.$slug"
    }

    fun sanitizeRepoSlug(appName: String): String {
        val slug = appName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(32)
            .ifBlank { "my-app" }
        return "arfin-apk-$slug"
    }

    fun buildCompleteProject(
        rawInput: String,
        hintLanguage: String,
        inputConfig: ApkBuildConfig
    ): ApkProjectBundle {
        val safeAppName = sanitizeAppName(inputConfig.appName)
        val safePkg = sanitizePackageName(inputConfig.packageName, safeAppName)
        val safeHex = if (Regex("^#[0-9A-Fa-f]{6}$").matches(inputConfig.themeColorHex.trim())) {
            inputConfig.themeColorHex.trim()
        } else "#00ADB5"
        val config = inputConfig.copy(
            appName = safeAppName,
            packageName = safePkg,
            versionName = inputConfig.versionName.trim().ifBlank { "1.0.0" },
            versionCode = inputConfig.versionCode.coerceAtLeast(1),
            minSdk = inputConfig.minSdk.coerceIn(21, 34),
            themeColorHex = safeHex
        )

        val cleanedCode = extractBestCodeBlock(rawInput, hintLanguage)
        val detectedLang = detectCodeLanguage(cleanedCode, hintLanguage)
        val pkgPath = config.packageName.replace('.', '/')
        val useCompose = detectedLang == "Kotlin / Android" &&
            (cleanedCode.contains("@Composable") || cleanedCode.contains("setContent") || cleanedCode.contains("ComponentActivity"))

        val files = linkedMapOf<String, String>()

        // 1. Root Gradle files (clean, JDK-17 & GitHub Actions compatible)
        files["settings.gradle.kts"] = """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "${escapeKotlin(config.appName)}"
            include(":app")
        """.trimIndent()

        files["build.gradle.kts"] = if (useCompose) {
            """
            plugins {
                id("com.android.application") version "8.7.3" apply false
                id("org.jetbrains.kotlin.android") version "2.0.21" apply false
                id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
            }
            """.trimIndent()
        } else {
            """
            plugins {
                id("com.android.application") version "8.7.3" apply false
                id("org.jetbrains.kotlin.android") version "2.0.21" apply false
            }
            """.trimIndent()
        }

        files["gradle.properties"] = """
            org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
            android.useAndroidX=true
            android.nonTransitiveRClass=true
            kotlin.code.style=official
        """.trimIndent()

        files["app/build.gradle.kts"] = buildAppGradle(config, useCompose)
        files["app/proguard-rules.pro"] = "# ProGuard rules generated by ARFIN AI APK Builder\n"

        // 2. AndroidManifest.xml
        files["app/src/main/AndroidManifest.xml"] = buildManifest(config)

        // 3. Resources (strings, colors, theme, adaptive launcher icon)
        files["app/src/main/res/values/strings.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">${escapeXml(config.appName)}</string>
            </resources>
        """.trimIndent()

        files["app/src/main/res/values/colors.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <color name="arfin_brand">${config.themeColorHex}</color>
                <color name="arfin_bg">#0D1321</color>
            </resources>
        """.trimIndent()

        val parentTheme = if (config.fullscreen) {
            "android:Theme.DeviceDefault.NoActionBar.Fullscreen"
        } else {
            "android:Theme.DeviceDefault.NoActionBar"
        }
        files["app/src/main/res/values/themes.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <style name="Theme.GeneratedApp" parent="$parentTheme" />
            </resources>
        """.trimIndent()

        files["app/src/main/res/drawable/ic_launcher_background.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                android:width="108dp"
                android:height="108dp"
                android:viewportWidth="108"
                android:viewportHeight="108">
                <path android:fillColor="${config.themeColorHex}" android:pathData="M0,0h108v108h-108z" />
            </vector>
        """.trimIndent()

        files["app/src/main/res/drawable/ic_launcher_foreground.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                android:width="108dp"
                android:height="108dp"
                android:viewportWidth="108"
                android:viewportHeight="108">
                <path
                    android:fillColor="#FFFFFF"
                    android:pathData="M54,28 L76,76 L66,76 L61,64 L47,64 L42,76 L32,76 Z M54,42 L49.5,55 L58.5,55 Z" />
            </vector>
        """.trimIndent()

        files["app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml"] = """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@drawable/ic_launcher_background" />
                <foreground android:drawable="@drawable/ic_launcher_foreground" />
            </adaptive-icon>
        """.trimIndent()

        // 4. Language-specific app source & assets
        when (detectedLang) {
            "Kotlin / Android" -> {
                if (useCompose) {
                    files["app/src/main/java/$pkgPath/MainActivity.kt"] = wrapKotlinCompose(cleanedCode, config)
                } else {
                    files["app/src/main/java/$pkgPath/MainActivity.kt"] = wrapKotlinConsole(cleanedCode, config)
                }
            }
            "Java" -> {
                files["app/src/main/java/$pkgPath/MainActivity.java"] = wrapJavaActivity(cleanedCode, config)
            }
            "Python" -> {
                files["app/src/main/assets/main.py"] = cleanedCode.ifBlank { "print('Hello from ARFIN APK!')" }
                files["app/src/main/assets/index.html"] = buildPythonRunnerHtml(config)
                files["app/src/main/java/$pkgPath/MainActivity.kt"] = buildWebViewMainActivity(config)
            }
            else -> {
                // HTML/CSS/JS (or arbitrary web snippet wrapped into a full HTML5 document)
                val finalHtml = ensureFullHtmlDocument(cleanedCode, config)
                files["app/src/main/assets/index.html"] = finalHtml
                files["app/src/main/java/$pkgPath/MainActivity.kt"] = buildWebViewMainActivity(config)
            }
        }

        // 5. Real GitHub Actions Workflow to compile app-debug.apk in the cloud
        files[".github/workflows/build-apk.yml"] = buildGitHubWorkflowYaml(config)

        // 6. Bilingual Guide
        files["README.md"] = """
            # ${config.appName}

            Generated by **ARFIN AI Coding & APK Studio** (`$detectedLang` → Android APK).

            ## Package Info
            - **App Name:** ${config.appName}
            - **Package Name:** `${config.packageName}`
            - **Version:** `${config.versionName}` (${config.versionCode})
            - **Min SDK:** ${config.minSdk}

            ## How to Build Real Installable APK
            ### Option 1: Automatic Cloud Build (GitHub Actions)
            This repository already includes `.github/workflows/build-apk.yml`.
            1. Open **Actions** tab on GitHub.
            2. Wait ~2-3 minutes for **Build Android APK** to complete.
            3. Download **arfin-generated-apk** (`app-debug.apk`) and install on your Android phone!

            ### Option 2: Android Studio / Terminal
            Open this unzipped folder in Android Studio or run:
            ```bash
            gradle assembleDebug
            ```
            Output APK: `app/build/outputs/apk/debug/app-debug.apk`
        """.trimIndent()

        return ApkProjectBundle(config, detectedLang, files)
    }

    private fun buildAppGradle(config: ApkBuildConfig, useCompose: Boolean): String {
        val composePlugin = if (useCompose) "    id(\"org.jetbrains.kotlin.plugin.compose\")\n" else ""
        val composeFeature = if (useCompose) "    buildFeatures {\n        compose = true\n    }\n" else ""
        val deps = if (useCompose) {
            """
            dependencies {
                implementation(platform("androidx.compose:compose-bom:2024.09.00"))
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("androidx.activity:activity-compose:1.9.2")
                implementation("androidx.compose.ui:ui")
                implementation("androidx.compose.ui:ui-graphics")
                implementation("androidx.compose.material3:material3")
                implementation("androidx.compose.material:material-icons-extended")
            }
            """.trimIndent()
        } else {
            """
            dependencies {
                implementation("androidx.core:core-ktx:1.13.1")
            }
            """.trimIndent()
        }

        return """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
            $composePlugin}

            android {
                namespace = "${config.packageName}"
                compileSdk = 35

                defaultConfig {
                    applicationId = "${config.packageName}"
                    minSdk = ${config.minSdk}
                    targetSdk = 35
                    versionCode = ${config.versionCode}
                    versionName = "${escapeKotlin(config.versionName)}"
                }

                buildTypes {
                    release {
                        isMinifyEnabled = false
                        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                    }
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlinOptions {
                    jvmTarget = "17"
                }
            $composeFeature}

            $deps
        """.trimIndent()
    }

    private fun buildManifest(config: ApkBuildConfig): String {
        val perms = buildString {
            if (config.enableInternet) append("    <uses-permission android:name=\"android.permission.INTERNET\" />\n")
            if (config.enableCamera) append("    <uses-permission android:name=\"android.permission.CAMERA\" />\n")
            if (config.enableMic) append("    <uses-permission android:name=\"android.permission.RECORD_AUDIO\" />\n")
        }
        val orientationAttr = when (config.orientation) {
            "Landscape" -> "\n            android:screenOrientation=\"landscape\""
            "Auto" -> "\n            android:screenOrientation=\"unspecified\""
            else -> "\n            android:screenOrientation=\"portrait\""
        }
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">

            $perms
                <application
                    android:allowBackup="true"
                    android:icon="@mipmap/ic_launcher"
                    android:roundIcon="@mipmap/ic_launcher"
                    android:label="@string/app_name"
                    android:supportsRtl="true"
                    android:usesCleartextTraffic="true"
                    android:theme="@style/Theme.GeneratedApp">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true"
                        android:configChanges="orientation|screenSize|keyboardHidden"$orientationAttr>
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent()
    }

    private fun buildWebViewMainActivity(config: ApkBuildConfig): String = """
        package ${config.packageName}

        import android.annotation.SuppressLint
        import android.app.Activity
        import android.content.Intent
        import android.graphics.Color
        import android.net.Uri
        import android.os.Bundle
        import android.webkit.JsResult
        import android.webkit.PermissionRequest
        import android.webkit.ValueCallback
        import android.webkit.WebChromeClient
        import android.webkit.WebResourceRequest
        import android.webkit.WebSettings
        import android.webkit.WebView
        import android.webkit.WebViewClient
        import android.widget.Toast

        class MainActivity : Activity() {
            private lateinit var webView: WebView
            private var fileCallback: ValueCallback<Array<Uri>>? = null

            @SuppressLint("SetJavaScriptEnabled")
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)

                webView = WebView(this).apply {
                    setBackgroundColor(Color.parseColor("#0D1321"))
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = true
                        allowContentAccess = true
                        databaseEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = false
                        displayZoomControls = false
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return false
                            val scheme = uri.scheme?.lowercase() ?: ""
                            if (scheme == "http" || scheme == "https" || scheme == "file") {
                                return false
                            }
                            return try {
                                startActivity(Intent(Intent.ACTION_VIEW, uri))
                                true
                            } catch (_: Exception) {
                                false
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            request?.grant(request.resources)
                        }

                        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                            Toast.makeText(this@MainActivity, message.orEmpty(), Toast.LENGTH_LONG).show()
                            result?.confirm()
                            return true
                        }
                    }

                    loadUrl("file:///android_asset/index.html")
                }

                setContentView(webView)
            }

            @Deprecated("Deprecated in Java")
            override fun onBackPressed() {
                if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    super.onBackPressed()
                }
            }

            override fun onDestroy() {
                if (::webView.isInitialized) {
                    webView.destroy()
                }
                super.onDestroy()
            }
        }
    """.trimIndent()

    private fun ensureFullHtmlDocument(code: String, config: ApkBuildConfig): String {
        val trimmed = code.trim()
        if (trimmed.isBlank()) {
            return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width,initial-scale=1.0" />
                  <title>${escapeXml(config.appName)}</title>
                  <style>
                    body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0d1321;color:#f1f5f9;font-family:sans-serif}
                    .card{padding:28px;border-radius:20px;background:#1e293b;border:1px solid ${config.themeColorHex};text-align:center}
                    h1{color:${config.themeColorHex};margin:0 0 8px}
                  </style>
                </head>
                <body><div class="card"><h1>${escapeXml(config.appName)}</h1><p>Built with ARFIN AI APK Studio</p></div></body>
                </html>
            """.trimIndent()
        }
        if (trimmed.contains("<html", ignoreCase = true) || trimmed.contains("<!doctype", ignoreCase = true)) {
            return trimmed
        }
        // Wrap JS/CSS/HTML snippet cleanly
        val isPureCss = trimmed.contains("{") && trimmed.contains(":") && !trimmed.contains("<") && !trimmed.contains("function ")
        val isPureJs = !trimmed.contains("<") && (trimmed.contains("function ") || trimmed.contains("const ") || trimmed.contains("console.log") || trimmed.contains("document."))
        val bodyBlock = when {
            isPureCss -> "<div class='card'><h1>${escapeXml(config.appName)}</h1><p>Styled CSS Preview</p></div><style>$trimmed</style>"
            isPureJs -> "<div id='app' style='padding:20px;font-family:monospace;white-space:pre-wrap;'></div><script>const out=document.getElementById('app');const _log=console.log;console.log=(...a)=>{out.textContent+=a.join(' ')+'\\n';_log(...a);};try{\n$trimmed\n}catch(e){out.textContent+='Error: '+e.message;}</script>"
            else -> trimmed
        }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1.0" />
              <title>${escapeXml(config.appName)}</title>
              <style>
                body{margin:0;padding:16px;min-height:100vh;box-sizing:border-box;background:#0d1321;color:#f1f5f9;font-family:sans-serif}
              </style>
            </head>
            <body>
            $bodyBlock
            </body>
            </html>
        """.trimIndent()
    }

    private fun wrapKotlinCompose(code: String, config: ApkBuildConfig): String {
        val trimmed = code.trim()
        if (trimmed.contains("class MainActivity")) {
            // Rewrite package declaration to match generated namespace
            val withoutPkg = trimmed.replace(Regex("^package\\s+[a-zA-Z0-9_.]+\\s*"), "")
            return "package ${config.packageName}\n\n$withoutPkg"
        }
        val firstComposableName = Regex("@Composable\\s+fun\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(")
            .find(trimmed)?.groupValues?.getOrNull(1)
        val hasImports = trimmed.lines().any { it.trim().startsWith("import ") }
        val userBody = if (hasImports) {
            trimmed.lines().filterNot { it.trim().startsWith("package ") }.joinToString("\n")
        } else trimmed

        val entryCall = if (firstComposableName != null) {
            "$firstComposableName()"
        } else {
            """
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("${escapeKotlin(config.appName)}", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(10.dp))
                Text("Generated by ARFIN AI APK Studio", style = MaterialTheme.typography.bodyMedium)
            }
            """.trimIndent()
        }

        return """
            package ${config.packageName}

            import android.os.Bundle
            import androidx.activity.ComponentActivity
            import androidx.activity.compose.setContent
            import androidx.compose.foundation.layout.*
            import androidx.compose.material3.*
            import androidx.compose.runtime.*
            import androidx.compose.ui.Alignment
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.unit.dp

            class MainActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContent {
                        MaterialTheme {
                            Surface(modifier = Modifier.fillMaxSize()) {
                                $entryCall
                            }
                        }
                    }
                }
            }

            $userBody
        """.trimIndent()
    }

    private fun wrapKotlinConsole(code: String, config: ApkBuildConfig): String {
        val escaped = escapeKotlin(code.take(15000))
        return """
            package ${config.packageName}

            import android.app.Activity
            import android.graphics.Color
            import android.graphics.Typeface
            import android.os.Bundle
            import android.widget.LinearLayout
            import android.widget.ScrollView
            import android.widget.TextView

            class MainActivity : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    val root = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundColor(Color.parseColor("#0D1321"))
                        setPadding(40, 60, 40, 40)
                    }
                    val title = TextView(this).apply {
                        text = "${escapeKotlin(config.appName)}"
                        textSize = 22f
                        setTextColor(Color.parseColor("${config.themeColorHex}"))
                        setTypeface(null, Typeface.BOLD)
                    }
                    val sub = TextView(this).apply {
                        text = "Kotlin Source • Built by ARFIN AI APK Studio"
                        textSize = 13f
                        setTextColor(Color.LTGRAY)
                        setPadding(0, 8, 0, 24)
                    }
                    val codeView = TextView(this).apply {
                        text = "$escaped"
                        textSize = 12f
                        typeface = Typeface.MONOSPACE
                        setTextColor(Color.parseColor("#E2E8F0"))
                    }
                    val scroll = ScrollView(this).apply { addView(codeView) }
                    root.addView(title)
                    root.addView(sub)
                    root.addView(scroll)
                    setContentView(root)
                }
            }
        """.trimIndent()
    }

    private fun wrapJavaActivity(code: String, config: ApkBuildConfig): String {
        val trimmed = code.trim()
        if (trimmed.contains("class MainActivity")) {
            val withoutPkg = trimmed.replace(Regex("^package\\s+[a-zA-Z0-9_.]+;\\s*"), "")
            return "package ${config.packageName};\n\n$withoutPkg"
        }
        val escaped = escapeKotlin(trimmed.take(15000))
        return """
            package ${config.packageName};

            import android.app.Activity;
            import android.graphics.Color;
            import android.graphics.Typeface;
            import android.os.Bundle;
            import android.widget.LinearLayout;
            import android.widget.ScrollView;
            import android.widget.TextView;

            public class MainActivity extends Activity {
                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    LinearLayout root = new LinearLayout(this);
                    root.setOrientation(LinearLayout.VERTICAL);
                    root.setBackgroundColor(Color.parseColor("#0D1321"));
                    root.setPadding(40, 60, 40, 40);

                    TextView title = new TextView(this);
                    title.setText("${escapeKotlin(config.appName)}");
                    title.setTextSize(22f);
                    title.setTextColor(Color.parseColor("${config.themeColorHex}"));
                    title.setTypeface(null, Typeface.BOLD);

                    TextView codeView = new TextView(this);
                    codeView.setText("$escaped");
                    codeView.setTextSize(12f);
                    codeView.setTypeface(Typeface.MONOSPACE);
                    codeView.setTextColor(Color.parseColor("#E2E8F0"));

                    ScrollView scroll = new ScrollView(this);
                    scroll.addView(codeView);
                    root.addView(title);
                    root.addView(scroll);
                    setContentView(root);
                }
            }
        """.trimIndent()
    }

    private fun buildPythonRunnerHtml(config: ApkBuildConfig): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1.0" />
          <title>${escapeXml(config.appName)}</title>
          <style>
            body{margin:0;padding:16px;background:#0d1321;color:#e2e8f0;font-family:sans-serif}
            h2{color:${config.themeColorHex};margin:0 0 8px}
            button{background:${config.themeColorHex};color:#06121b;border:none;border-radius:10px;padding:10px 18px;font-weight:bold;margin:8px 0}
            pre{background:#111827;border:1px solid #334155;border-radius:12px;padding:12px;overflow:auto;font-size:12px}
            #out{border-color:${config.themeColorHex}}
          </style>
        </head>
        <body>
          <h2>${escapeXml(config.appName)}</h2>
          <div style="font-size:12px;opacity:.75;margin-bottom:8px;">Python APK Runner (Pyodide)</div>
          <button onclick="runPy()">▶ Run Python</button>
          <pre id="out">Output will appear here...</pre>
          <pre id="src"></pre>
          <script src="https://cdn.jsdelivr.net/pyodide/v0.26.4/full/pyodide.js"></script>
          <script>
            let pyCode = "";
            let pyodideReady = null;
            fetch("main.py").then(r => r.text()).then(t => {
              pyCode = t;
              document.getElementById("src").textContent = t;
            });
            async function runPy(){
              const out = document.getElementById("out");
              out.textContent = "Loading Python runtime...";
              try {
                if(!pyodideReady) pyodideReady = loadPyodide();
                const py = await pyodideReady;
                let logs = "";
                py.setStdout({batched: (s) => { logs += s + "\\n"; }});
                await py.runPythonAsync(pyCode);
                out.textContent = logs || "(Finished with no output)";
              } catch(e) {
                out.textContent = "Error: " + e;
              }
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun buildGitHubWorkflowYaml(config: ApkBuildConfig): String = """
        name: Build Android APK

        on:
          push:
            branches: [ main, master ]
          workflow_dispatch:

        jobs:
          build-apk:
            runs-on: ubuntu-latest
            steps:
              - name: Checkout repository
                uses: actions/checkout@v4

              - name: Set up JDK 17
                uses: actions/setup-java@v4
                with:
                  distribution: 'temurin'
                  java-version: '17'

              - name: Setup Gradle
                uses: gradle/actions/setup-gradle@v4
                with:
                  gradle-version: '8.9'

              - name: Build Debug APK
                run: gradle assembleDebug --no-daemon --stacktrace

              - name: Upload APK Artifact
                uses: actions/upload-artifact@v4
                with:
                  name: arfin-generated-apk
                  path: app/build/outputs/apk/debug/app-debug.apk
                  if-no-files-found: error
    """.trimIndent()

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun escapeKotlin(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
            .replace("\$", "\\\$")
}

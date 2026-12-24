package com.example.ui.screens

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.SecureCredentialStore
import com.example.service.ArfinAccessibilityService
import com.example.service.ArfinNotificationListenerService
import com.example.ui.components.ArfinAnimatedOrb
import com.example.ui.components.NeumorphicSurface
import com.example.ui.theme.ArfinEmerald
import com.example.ui.theme.MayaIceBottom
import com.example.ui.theme.MayaIceMid
import com.example.ui.theme.MayaIceTop
import com.example.ui.theme.MayaSkyBlue
import com.example.ui.theme.MayaSkyBlueEnd
import com.example.viewmodel.ArfinMainViewModel
import com.example.voice.VoiceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ArfinOnboardingFlow(
    mainViewModel: ArfinMainViewModel,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    var step by remember { mutableIntStateOf(0) } // 0 = Gemini API Key, 1 = Permissions Auto-Check
    var aiApiKey by remember {
        mutableStateOf(mainViewModel.credentialStore.getSecret(SecureCredentialStore.KEY_CUSTOM_GEMINI_API_KEY))
    }
    var showKeyPlain by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        com.example.ui.theme.MayaDeepBlack,
                        com.example.ui.theme.MayaDeepNavy,
                        com.example.ui.theme.MayaMidNavy
                    )
                )
            )
            .systemBarsPadding()
    ) {
        when (step) {
            0 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ধাপ ১ / ২ • Gemini API",
                            style = MaterialTheme.typography.labelLarge,
                            color = com.example.ui.theme.MayaElectricCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = com.example.ui.theme.MayaCardDarkNavy,
                        border = BorderStroke(1.dp, com.example.ui.theme.MayaCardBorderBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(com.example.ui.theme.MayaGlowBlue.copy(alpha = 0.24f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = com.example.ui.theme.MayaElectricCyan)
                                }
                                Column {
                                    Text(
                                        text = "Google Gemini API Key",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "একটা ফ্রি API Key দরকার",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = com.example.ui.theme.MayaElectricCyan
                                    )
                                }
                            }

                            Text(
                                text = "এখন আমার মস্তিষ্ক যুক্ত করি: Google Gemini — একটা ফ্রি API Key দরকার।",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = com.example.ui.theme.MayaDeepBlack.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, com.example.ui.theme.MayaCardBorderBlue.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    listOf(
                                        "১. নিচের 'Free API Key নাও' বাটনে চাপ দাও।",
                                        "২. Google AI Studio খুলে 'Create API Key' ক্লিক করো।",
                                        "৩. তৈরি হওয়া Key-টা কপি করো।",
                                        "৪. এখানে ফিরে এসে Paste করো ও সেভ করো।"
                                    ).forEach { stepLine ->
                                        Text(
                                            text = stepLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = com.example.ui.theme.MayaSoftStar
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse("https://aistudio.google.com/app/apikey")
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(intent) }
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = com.example.ui.theme.MayaElectricCyan,
                                    contentColor = com.example.ui.theme.MayaDeepBlack
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("onboarding_get_free_api_button")
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Free API Key নাও", fontWeight = FontWeight.ExtraBold)
                            }

                            OutlinedTextField(
                                value = aiApiKey,
                                onValueChange = { aiApiKey = it },
                                label = { Text("Gemini API Key এখানে বসাও", color = com.example.ui.theme.MayaSoftStar) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = com.example.ui.theme.MayaElectricCyan,
                                    unfocusedBorderColor = com.example.ui.theme.MayaCardBorderBlue,
                                    cursorColor = com.example.ui.theme.MayaElectricCyan
                                ),
                                visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Row {
                                        IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                                            Icon(
                                                if (showKeyPlain) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = "Toggle visibility",
                                                tint = com.example.ui.theme.MayaSoftStar
                                            )
                                        }
                                        TextButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                                            if (clip.isNotBlank()) aiApiKey = clip
                                        }) {
                                            Text("Paste করো", color = com.example.ui.theme.MayaElectricCyan, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("onboarding_gemini_key_input")
                            )

                            Surface(
                                color = ArfinEmerald.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "তোমার Key সরাসরি ফোনের এনক্রিপ্টেড Keystore-এ নিরাপদে সেভ থাকবে।",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = com.example.ui.theme.MayaSoftStar,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val trimmed = aiApiKey.trim()
                            if (trimmed.isNotBlank()) {
                                mainViewModel.saveCustomGeminiApiKey(trimmed)
                                mainViewModel.speakText("তুরফা এখন ভাবতে পারছে! তোমাকে অনেক ধন্যবাদ তুরফাকে সব সেটআপ করে দেওয়ার জন্য।")
                                step = 1
                            }
                        },
                        enabled = aiApiKey.trim().isNotBlank(),
                        shape = RoundedCornerShape(22.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = com.example.ui.theme.MayaGlowBlue,
                            contentColor = Color.White,
                            disabledContainerColor = com.example.ui.theme.MayaMidNavy,
                            disabledContentColor = com.example.ui.theme.MayaSoftStar.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_save_key_button")
                    ) {
                        Text("সেভ করে এগিয়ে যাও →", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            else -> {
                ArfinPermissionsAutoCheckContent(
                    isOnboarding = true,
                    mainViewModel = mainViewModel,
                    onBack = { step = 0 },
                    onDone = onFinish
                )
            }
        }
    }
}

private enum class SmartPermStatus(val label: String) {
    ALLOWED("চালু ✓"),
    DENIED("বাকি আছে"),
    PERMANENTLY_DENIED("App Info খোলো"),
    NOT_REQUESTED("বাকি আছে"),
    REQUIRED_NOT_SET("বাকি আছে"),
    SPECIAL_ACCESS("বাকি আছে"),
    ZERO_PERM_READY("চালু ✓"),
    NOT_REQUIRED("নিরাপদ মোড")
}

private data class SmartPermissionItem(
    val id: String,
    val title: String,
    val reason: String,
    val instructions: String = "",
    val icon: ImageVector,
    val isRequired: Boolean = false,
    val status: SmartPermStatus,
    val onAllowOrRetry: (() -> Unit)? = null,
    val onOpenSettings: (() -> Unit)? = null,
    val actionLabel: String = "Allow"
)

private fun findActivity(context: Context): android.app.Activity? {
    var ctx = context
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArfinPermissionsScreen(
    mainViewModel: ArfinMainViewModel,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        com.example.ui.theme.MayaDeepBlack,
                        com.example.ui.theme.MayaDeepNavy,
                        com.example.ui.theme.MayaMidNavy
                    )
                )
            )
    ) {
        TopAppBar(
            title = { Text("Smart Permission Setup", color = Color.White, fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                navigationIconContentColor = com.example.ui.theme.MayaElectricCyan
            ),
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("permissions_back_button")) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back")
                }
            }
        )
        ArfinPermissionsAutoCheckContent(
            isOnboarding = false,
            mainViewModel = mainViewModel,
            onBack = onBack,
            onDone = onBack
        )
    }
}

@Composable
private fun ArfinPermissionsAutoCheckContent(
    isOnboarding: Boolean,
    mainViewModel: ArfinMainViewModel,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { findActivity(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val accConnected by ArfinAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val notifConnected by ArfinNotificationListenerService.isConnected.collectAsStateWithLifecycle()
    val permPrefs = remember(context) {
        context.getSharedPreferences("arfin_perm_history", Context.MODE_PRIVATE)
    }

    var checkTick by remember { mutableIntStateOf(0) }
    var mediaTestNotice by remember { mutableStateOf<String?>(null) }
    var showCompletionCelebration by remember { mutableStateOf(false) }
    var showRestrictedGuide by remember { mutableStateOf(true) }

    // Re-check real OS permission state on ON_RESUME and every 900ms while open
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) checkTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(900L)
            checkTick++
        }
    }

    fun markRequested(perm: String) {
        permPrefs.edit().putBoolean("asked_$perm", true).apply()
    }

    fun computeRuntimeStatus(perm: String, required: Boolean = false): SmartPermStatus {
        val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        if (granted) return SmartPermStatus.ALLOWED
        val wasAsked = permPrefs.getBoolean("asked_$perm", false)
        if (!wasAsked) return if (required) SmartPermStatus.REQUIRED_NOT_SET else SmartPermStatus.NOT_REQUESTED
        val canRationale = activity?.let {
            androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(it, perm)
        } ?: true
        return if (canRationale) SmartPermStatus.DENIED else SmartPermStatus.PERMANENTLY_DENIED
    }

    val singlePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checkTick++
    }
    val multiPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        checkTick++
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        mediaTestNotice = if (uri != null) {
            "Photo Picker কাজ করছে! কোনো broad storage permission ছাড়াই মিডিয়া সিলেক্ট হয়েছে।"
        } else {
            "Photo Picker বন্ধ করা হয়েছে (কোনো অতিরিক্ত পারমিশন লাগে না)।"
        }
    }

    val micStatus = remember(checkTick) { computeRuntimeStatus(Manifest.permission.RECORD_AUDIO, required = true) }
    val notifStatus = remember(checkTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            computeRuntimeStatus(Manifest.permission.POST_NOTIFICATIONS)
        } else SmartPermStatus.ALLOWED
    }
    val contactsStatus = remember(checkTick) { computeRuntimeStatus(Manifest.permission.READ_CONTACTS) }
    val cameraStatus = remember(checkTick) { computeRuntimeStatus(Manifest.permission.CAMERA) }
    val locationStatus = remember(checkTick) { computeRuntimeStatus(Manifest.permission.ACCESS_COARSE_LOCATION) }
    val bluetoothStatus = remember(checkTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            computeRuntimeStatus(Manifest.permission.BLUETOOTH_CONNECT)
        } else SmartPermStatus.ALLOWED
    }
    val phoneStatus = remember(checkTick) { computeRuntimeStatus(Manifest.permission.CALL_PHONE) }
    val overlayGranted = remember(checkTick) { Settings.canDrawOverlays(context) }

    LaunchedEffect(micStatus) {
        if (micStatus == SmartPermStatus.ALLOWED) {
            showCompletionCelebration = true
        }
    }

    val openAppSettings = { mainViewModel.phoneControl.openAppDetailsSettings() }

    val items = listOf(
        SmartPermissionItem(
            id = "mic",
            title = "1. Microphone • মাইক্রোফোন",
            reason = "TURFA AI-এর সাথে সরাসরি বাংলা ও ইংরেজি ভয়েস কথোপকথন এবং Voice Studio রেকর্ডিংয়ের জন্য আবশ্যক।",
            instructions = "স্থায়ীভাবে Deny হলে Open App Settings > Permissions > Microphone > Allow চালু করুন।",
            icon = Icons.Default.Mic,
            isRequired = true,
            status = micStatus,
            onAllowOrRetry = {
                markRequested(Manifest.permission.RECORD_AUDIO)
                singlePermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onOpenSettings = openAppSettings,
            actionLabel = if (micStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "notif_post",
            title = "2. Notifications • নোটিফিকেশন",
            reason = "অ্যালার্ম, রিমাইন্ডার, ভয়েস স্ট্যান্ডবাই এবং ফিলিং সার্ভিস স্ট্যাটাস দেখানোর জন্য।",
            instructions = "Open App Settings > Notifications চালু করুন।",
            icon = Icons.Default.NotificationsActive,
            status = notifStatus,
            onAllowOrRetry = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                {
                    markRequested(Manifest.permission.POST_NOTIFICATIONS)
                    singlePermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else null,
            onOpenSettings = openAppSettings,
            actionLabel = if (notifStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "contacts",
            title = "3. Contacts • কন্টাক্টস",
            reason = "ভয়েস কমান্ড দিয়ে নাম ধরে কল বা WhatsApp মেসেজ করতে (ঐচ্ছিক)।",
            instructions = "Open App Settings > Permissions > Contacts থেকে Allow করুন।",
            icon = Icons.Default.Contacts,
            status = contactsStatus,
            onAllowOrRetry = {
                markRequested(Manifest.permission.READ_CONTACTS)
                singlePermLauncher.launch(Manifest.permission.READ_CONTACTS)
            },
            onOpenSettings = openAppSettings,
            actionLabel = if (contactsStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "camera",
            title = "4. Camera • ক্যামেরা",
            reason = "AI Vision স্ক্যান, ডকুমেন্ট/বই পড়া ও ফটো বিশ্লেষণের জন্য (ঐচ্ছিক)।",
            instructions = "Open App Settings > Permissions > Camera চালু করুন।",
            icon = Icons.Default.CameraAlt,
            status = cameraStatus,
            onAllowOrRetry = {
                markRequested(Manifest.permission.CAMERA)
                singlePermLauncher.launch(Manifest.permission.CAMERA)
            },
            onOpenSettings = openAppSettings,
            actionLabel = if (cameraStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "photos",
            title = "5. Photos & Videos • ছবি ও ভিডিও",
            reason = "TURFA নিরাপদ Android Photo Picker ব্যবহার করে — আলাদা কোনো broad storage permission ছাড়াই শুধু আপনার নির্বাচিত ফটো/ভিডিও শেয়ার হবে।",
            icon = Icons.Default.PhotoLibrary,
            status = SmartPermStatus.ZERO_PERM_READY,
            onAllowOrRetry = {
                photoPickerLauncher.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    )
                )
            },
            actionLabel = "Test Picker"
        ),
        SmartPermissionItem(
            id = "location",
            title = "6. Location • লোকেশন (Approximate)",
            reason = "আপনার এলাকার লাইভ আবহাওয়া ও স্থানীয় তথ্যের জন্য (ঐচ্ছিক, শুধু আনুমানিক লোকেশন)।",
            instructions = "Open App Settings > Permissions > Location থেকে চালু করুন।",
            icon = Icons.Default.LocationOn,
            status = locationStatus,
            onAllowOrRetry = {
                markRequested(Manifest.permission.ACCESS_COARSE_LOCATION)
                singlePermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            onOpenSettings = openAppSettings,
            actionLabel = if (locationStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "bluetooth",
            title = "7. Bluetooth • ব্লুটুথ অডিও",
            reason = "ব্লুটুথ হেডসেট বা স্পিকারের মাধ্যমে ভয়েস আউটপুট ও মাইক সংযোগের জন্য (ঐচ্ছিক)।",
            instructions = "Open App Settings > Permissions > Nearby Devices চালু করুন।",
            icon = Icons.Default.Bluetooth,
            status = bluetoothStatus,
            onAllowOrRetry = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                {
                    markRequested(Manifest.permission.BLUETOOTH_CONNECT)
                    singlePermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            } else null,
            onOpenSettings = openAppSettings,
            actionLabel = if (bluetoothStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "phone",
            title = "8. Phone Call • ফোন কল",
            reason = "ভয়েস নির্দেশে সরাসরি কল করার জন্য (ঐচ্ছিক — না দিলেও Phone Dialer কাজ করবে)।",
            instructions = "Open App Settings > Permissions > Phone চালু করুন।",
            icon = Icons.Default.Call,
            status = phoneStatus,
            onAllowOrRetry = {
                markRequested(Manifest.permission.CALL_PHONE)
                singlePermLauncher.launch(Manifest.permission.CALL_PHONE)
            },
            onOpenSettings = openAppSettings,
            actionLabel = if (phoneStatus == SmartPermStatus.DENIED) "Retry" else "Allow"
        ),
        SmartPermissionItem(
            id = "sms",
            title = "9. SMS • মেসেজ (নিরাপদ মোড)",
            reason = "Google Play ও প্রাইভেসি নীতিমালা অনুযায়ী TURFA অপ্রয়োজনীয় SMS পারমিশন চায় না। প্রয়োজনে আপনার ডিফল্ট মেসেজ অ্যাপে খসড়া খুলে দেয়।",
            icon = Icons.Default.Sms,
            status = SmartPermStatus.NOT_REQUIRED
        ),
        SmartPermissionItem(
            id = "overlay",
            title = "10a. Special Access: Display Overlay",
            reason = "অন্য অ্যাপের উপর ভাসমান TURFA অর্ব ব্যবহারের জন্য (ঐচ্ছিক)।",
            instructions = "সিস্টেম সেটিংসে গিয়ে TURFA AI সিলেক্ট করে 'Allow display over other apps' অন করুন।",
            icon = Icons.Default.Layers,
            status = if (overlayGranted) SmartPermStatus.ALLOWED else SmartPermStatus.SPECIAL_ACCESS,
            onAllowOrRetry = { mainViewModel.phoneControl.openOverlayPermissionSettings() },
            actionLabel = "Open Setting"
        ),
        SmartPermissionItem(
            id = "accessibility",
            title = "10b. Special Access: Accessibility",
            reason = "শুধুমাত্র আপনার অনুমোদিত স্ক্রিন অটোমেশন কমান্ড চালানোর জন্য (ঐচ্ছিক)।",
            instructions = "Accessibility > Downloaded apps > TURFA AI চালু করুন।",
            icon = Icons.Default.AccessibilityNew,
            status = if (accConnected) SmartPermStatus.ALLOWED else SmartPermStatus.SPECIAL_ACCESS,
            onAllowOrRetry = { mainViewModel.phoneControl.openAccessibilitySettings() },
            actionLabel = "Open Setting"
        ),
        SmartPermissionItem(
            id = "notif_listener",
            title = "10c. Special Access: Notification Access",
            reason = "আগত নোটিফিকেশন পড়ে শোনানোর জন্য (ঐচ্ছিক)।",
            instructions = "Notification access তালিকা থেকে TURFA AI অনুমোদন করুন।",
            icon = Icons.Default.MarkChatRead,
            status = if (notifConnected) SmartPermStatus.ALLOWED else SmartPermStatus.SPECIAL_ACCESS,
            onAllowOrRetry = { mainViewModel.phoneControl.openNotificationListenerSettings() },
            actionLabel = "Open Setting"
        )
    )

    val grantedCount = items.count {
        it.status == SmartPermStatus.ALLOWED ||
            it.status == SmartPermStatus.ZERO_PERM_READY ||
            it.status == SmartPermStatus.NOT_REQUIRED
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        com.example.ui.theme.MayaDeepBlack,
                        com.example.ui.theme.MayaDeepNavy,
                        com.example.ui.theme.MayaMidNavy
                    )
                )
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isOnboarding) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = null, tint = com.example.ui.theme.MayaElectricCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Back", color = com.example.ui.theme.MayaElectricCyan)
                }
                Text(
                    text = "Step 2 of 2",
                    style = MaterialTheme.typography.labelLarge,
                    color = com.example.ui.theme.MayaElectricCyan,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Celebratory Banner when required Microphone permission is granted
        androidx.compose.animation.AnimatedVisibility(visible = showCompletionCelebration) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ArfinEmerald.copy(alpha = 0.16f),
                border = BorderStroke(1.2.dp, ArfinEmerald.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth().testTag("permission_ready_banner")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Ready",
                        tint = ArfinEmerald,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TURFA AI প্রস্তুত!",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Text(
                            text = "প্রয়োজনীয় পারমিশন চালু হয়েছে। ঐচ্ছিক পারমিশন ছাড়াই এগিয়ে যেতে পারো।",
                            style = MaterialTheme.typography.bodySmall,
                            color = com.example.ui.theme.MayaSoftStar
                        )
                    }
                }
            }
        }

        mediaTestNotice?.let { notice ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = com.example.ui.theme.MayaCardDarkNavy,
                border = BorderStroke(1.dp, com.example.ui.theme.MayaElectricCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    notice,
                    color = com.example.ui.theme.MayaSoftStar,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Progress Overview Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = com.example.ui.theme.MayaCardDarkNavy,
            border = BorderStroke(1.dp, com.example.ui.theme.MayaCardBorderBlue),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smart Permissions",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Text(
                            text = "কোনো জোর নেই — শুধু প্রয়োজনীয় পারমিশন বুঝে Allow করো।",
                            style = MaterialTheme.typography.bodySmall,
                            color = com.example.ui.theme.MayaSoftStar.copy(alpha = 0.85f)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = com.example.ui.theme.MayaGlowBlue.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = "$grantedCount / ${items.size}",
                            color = com.example.ui.theme.MayaElectricCyan,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { grantedCount.toFloat() / items.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(6.dp)),
                    color = com.example.ui.theme.MayaElectricCyan,
                    trackColor = com.example.ui.theme.MayaMidNavy
                )
                Button(
                    onClick = {
                        val requested = mutableListOf(
                            Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.CAMERA,
                            Manifest.permission.READ_CONTACTS,
                            Manifest.permission.CALL_PHONE,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            requested.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            requested.add(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                        val missing = requested.filter {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        missing.forEach { markRequested(it) }
                        if (missing.isNotEmpty()) {
                            multiPermLauncher.launch(missing.toTypedArray())
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.MayaGlowBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("permissions_allow_all_button")
                ) {
                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("সব Allow করো", fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        // Futuristic Permission Cards List
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 10.dp)
        ) {
            // SMS / Restricted Setting Guidance Card matching video 01:05–01:26
            item(key = "restricted_guide_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF2B2111),
                    border = BorderStroke(1.dp, Color(0xFFFFC14D).copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().testTag("restricted_settings_guide_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFFFFC14D))
                                Text(
                                    text = "সুইচ ধূসর বা ব্লক দেখাচ্ছে?",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFFFFE082)
                                )
                            }
                            TextButton(onClick = { showRestrictedGuide = !showRestrictedGuide }) {
                                Text(
                                    if (showRestrictedGuide) "লুকাও" else "দেখো",
                                    color = Color(0xFFFFC14D),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(visible = showRestrictedGuide) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "SMS রিডার বা Accessibility/Notification সুইচ ব্লক থাকলে Android-এ এভাবে আনলক করো:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = com.example.ui.theme.MayaSoftStar
                                )
                                listOf(
                                    "১. App Info খোলো",
                                    "২. উপরের তিন ডট (⋮) মেনুতে ট্যাপ করো",
                                    "৩. Allow restricted settings চালু করো",
                                    "৪. ফিরে এসে সুইচটা অন করো"
                                ).forEach { stepText ->
                                    Text(
                                        text = stepText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                                Button(
                                    onClick = openAppSettings,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFFC14D),
                                        contentColor = Color(0xFF1B1406)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("restricted_open_app_info_button")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("App Info খোলো", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }

            items(items, key = { it.id }) { item ->
                val badgeColor = when (item.status) {
                    SmartPermStatus.ALLOWED, SmartPermStatus.ZERO_PERM_READY -> ArfinEmerald
                    SmartPermStatus.PERMANENTLY_DENIED -> Color(0xFFFF7B7B)
                    SmartPermStatus.DENIED,
                    SmartPermStatus.NOT_REQUESTED,
                    SmartPermStatus.REQUIRED_NOT_SET -> Color(0xFFFFC14D)
                    SmartPermStatus.SPECIAL_ACCESS -> Color(0xFFFFC14D)
                    SmartPermStatus.NOT_REQUIRED -> com.example.ui.theme.MayaElectricCyan
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = com.example.ui.theme.MayaCardDarkNavy.copy(alpha = 0.94f),
                    border = BorderStroke(
                        1.dp,
                        if (item.status == SmartPermStatus.ALLOWED) ArfinEmerald.copy(alpha = 0.45f)
                        else com.example.ui.theme.MayaCardBorderBlue
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("perm_row_${item.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (item.status == SmartPermStatus.ALLOWED) Icons.Default.CheckCircle else item.icon,
                                    contentDescription = item.title,
                                    tint = badgeColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = item.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = com.example.ui.theme.MayaSoftStar.copy(alpha = 0.85f)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = badgeColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = item.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if ((item.status == SmartPermStatus.DENIED ||
                                item.status == SmartPermStatus.PERMANENTLY_DENIED ||
                                item.status == SmartPermStatus.SPECIAL_ACCESS) &&
                            item.instructions.isNotBlank()
                        ) {
                            Text(
                                text = "নির্দেশনা: ${item.instructions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF93C5FD)
                            )
                        }

                        if (item.status != SmartPermStatus.ALLOWED && item.status != SmartPermStatus.NOT_REQUIRED) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (item.status != SmartPermStatus.PERMANENTLY_DENIED && item.onAllowOrRetry != null) {
                                    Button(
                                        onClick = item.onAllowOrRetry,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = com.example.ui.theme.MayaGlowBlue,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) {
                                        Text(item.actionLabel, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if ((item.status == SmartPermStatus.PERMANENTLY_DENIED || item.status == SmartPermStatus.DENIED) && item.onOpenSettings != null) {
                                    OutlinedButton(
                                        onClick = item.onOpenSettings,
                                        border = BorderStroke(1.dp, com.example.ui.theme.MayaElectricCyan.copy(alpha = 0.6f)),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) {
                                        Text("Open App Settings", color = com.example.ui.theme.MayaElectricCyan, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = onDone,
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (showCompletionCelebration) ArfinEmerald else com.example.ui.theme.MayaGlowBlue,
                contentColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("onboarding_finish_button")
        ) {
            Text(
                when {
                    !isOnboarding -> "Done"
                    showCompletionCelebration -> "TURFA AI প্রস্তুত! • Enter"
                    else -> "Continue Without Optional Permissions"
                },
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}


package com.example.control

import android.util.Log
import com.example.ai.ArfinAiEngine
import com.example.ai.ScreenActionStep
import com.example.data.local.ArfinSettings
import com.example.service.ArfinAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val TAG = "ArfinScreenAction"

class ArfinScreenActionEngine(
    private val phoneControl: PhoneControlEngine,
    private val aiEngine: ArfinAiEngine
) {

    private val actionKeywords = listOf(
        "খোলো", "খুলে", "খুল", "ওপেন", "open", "launch",
        "ক্লিক", "ট্যাপ", "চাপো", "চাপ", "click", "tap", "press",
        "টাইপ", "লিখো", "লিখে", "type", "write",
        "সার্চ", "খুঁজো", "খোঁজ", "খোজ", "search",
        "স্ক্রল", "scroll", "swipe", "সোয়াইপ", "সোয়াইপ",
        "পরের ভিডিও", "আগের ভিডিও", "next video", "previous video",
        "ব্যাক", "হোম", "হোমে", "রিসেন্ট", "back", "home", "recents",
        "স্ক্রিনশট", "screenshot", "নোটিফিকেশন", "notification",
        "ভলিউম", "সাউন্ড", "volume", "ব্রাইটনেস", "আলো", "brightness",
        "ফ্ল্যাশ", "টর্চ", "flashlight", "torch",
        "কল করো", "ফোন করো", "call ", "ডায়াল", "dial",
        "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "whatsapp",
        "টিকটক", "tiktok", "ইনবক্স", "inbox", "ডিএম", "dm ",
        "ওয়াইফাই", "ওয়াইফাই", "wifi", "wi-fi", "ব্লুটুথ", "bluetooth",
        "মোবাইল ডাটা", "mobile data", "ইন্টারনেট", "internet",
        "এসএমএস", "sms", "মেসেজ", "message", "পাঠাও", "পাঠিয়ে", "পাঠিয়ে", "সেন্ড", "send",
        "অ্যালার্ম", "alarm", "টাইমার", "timer",
        "ইউটিউব", "youtube", "চালাও", "প্লে", "play", "বন্ধ করো"
    )

    private val multiStepHints = listOf(
        "তারপর", "এরপর", "তার পর", "এবং", "আর ", "দিয়ে", "দিয়ে", "করে ", "লিখে ", "গিয়ে", "গিয়ে", "then", " and "
    )

    fun looksLikeActionCommand(command: String): Boolean {
        val lower = command.lowercase().trim()
        return actionKeywords.any { it in lower }
    }

    suspend fun tryExecuteCommand(
        rawCommand: String,
        settings: ArfinSettings,
        forceCheckPlanner: Boolean = false,
        onStepProgress: (String) -> Unit = {}
    ): Pair<Boolean, String> {
        val cmd = rawCommand.trim()
        if (cmd.isBlank()) return false to ""

        // 1. Dedicated closed-loop handlers for TikTok Inbox DM, TikTok Scroll, and Wi-Fi/Bluetooth toggles
        tryTikTokInboxMessage(cmd, onStepProgress)?.let { return true to it }
        tryTikTokScrollOrOpen(cmd, onStepProgress)?.let { return true to it }
        tryWifiOrBluetoothToggle(cmd, onStepProgress)?.let { return true to it }

        // 2. Fast deterministic path for unmistakable single-step commands
        if (multiStepHints.none { it in cmd.lowercase() }) {
            tryFastSingleCommand(cmd, onStepProgress)?.let { fastReply ->
                return true to fastReply
            }
        }

        // 3. Closed-loop AI Screen Action Planner (observes live UI + retries + 1 adaptive re-plan on failure)
        if (!forceCheckPlanner && !looksLikeActionCommand(cmd)) {
            return false to ""
        }

        return try {
            val acc = ArfinAccessibilityService.instance
            val snapshot = acc?.captureInteractiveSnapshot(60)
                ?: "Accessibility Service NOT connected (can still open apps, YouTube search, calls, WhatsApp, SMS compose, alarms, volume, brightness, flashlight)."
            val appNames = phoneControl.listInstalledApps().map { it.appName }

            onStepProgress("কাজ পরিকল্পনা করছি...")
            val plan = aiEngine.planScreenActions(
                command = cmd,
                screenSnapshot = snapshot,
                installedAppNames = appNames,
                settings = settings
            )

            if (!plan.isDeviceAction || plan.steps.isEmpty()) {
                return false to ""
            }

            val (completedReply, failedStep, needsAccessibilityHint) = executePlanLoop(plan.steps, onStepProgress)
            if (completedReply != null) {
                return true to completedReply
            }

            // Adaptive re-plan once using the FRESH live screen snapshot after the previous steps opened the target app
            if (failedStep != null && acc != null && !needsAccessibilityHint) {
                delay(550L)
                val freshSnapshot = acc.captureInteractiveSnapshot(65)
                onStepProgress("নতুন স্ক্রিন দেখে ফাইনাল স্টেপ করছি...")
                val rePlan = aiEngine.planScreenActions(
                    command = "Complete the remaining part of this user command (especially any final Send/Save/Confirm/Toggle tap) based strictly on the CURRENT screen UI tree: \"$cmd\". Failed previous step was: ${failedStep.action} (${failedStep.target}).",
                    screenSnapshot = freshSnapshot,
                    installedAppNames = appNames,
                    settings = settings
                )
                if (rePlan.isDeviceAction && rePlan.steps.isNotEmpty()) {
                    val (reCompleted, reFailed, _) = executePlanLoop(rePlan.steps, onStepProgress)
                    if (reCompleted != null) return true to reCompleted
                    if (reFailed == null) return true to rePlan.replyBengali
                    return true to "${rePlan.replyBengali} (তবে \"${reFailed.target.ifBlank { reFailed.action }}\" স্টেপটি স্ক্রিনে খুঁজে পাওয়া যায়নি।)"
                }
            }

            val finalReply = when {
                needsAccessibilityHint -> "${plan.replyBengali} (ফাইনাল ট্যাপ ও অটো-কন্ট্রোলের জন্য ফোনের Accessibility সেটিংসে TURFA চালু করে দাও।)"
                failedStep != null -> "${plan.replyBengali} (তবে \"${failedStep.target.ifBlank { failedStep.action }}\" স্টেপটি সম্পন্ন করা যায়নি।)"
                else -> plan.replyBengali
            }
            true to finalReply
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AI screen planner fallback failed: ${e.message}")
            tryFastSingleCommand(cmd, onStepProgress)?.let { return true to it }
            false to ""
        }
    }

    private suspend fun executePlanLoop(
        steps: List<ScreenActionStep>,
        onStepProgress: (String) -> Unit
    ): Triple<String?, ScreenActionStep?, Boolean> {
        var needsAccessibilityHint = false
        var failedStep: ScreenActionStep? = null
        var overrideReply: String? = null

        for ((index, step) in steps.withIndex()) {
            val outcome = executeAtomicStep(step, index + 1, steps.size, onStepProgress)
            if (!outcome.ok) {
                if (stepRequiresAccessibility(step.action) && ArfinAccessibilityService.instance == null) {
                    needsAccessibilityHint = true
                }
                failedStep = step
                if (outcome.message != null) overrideReply = outcome.message
                // Stop sequential blind execution on hard failure so caller can re-plan on live screen
                if (index < steps.lastIndex && step.action.uppercase() !in setOf("WAIT")) {
                    break
                }
            } else if (outcome.message != null && index == steps.lastIndex) {
                overrideReply = outcome.message
            }
            if (index < steps.lastIndex) {
                delay(step.delayMs.coerceIn(250L, 1800L))
            }
        }
        return Triple(overrideReply, failedStep, needsAccessibilityHint)
    }

    private data class StepOutcome(val ok: Boolean, val message: String? = null)

    private fun normalizeDigits(input: String): String {
        val map = mapOf(
            '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
            '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
        )
        return buildString(input.length) {
            for (ch in input) append(map[ch] ?: ch)
        }
    }

    private fun parseScrollCount(cmd: String): Int {
        val normalized = normalizeDigits(cmd.lowercase())
        val regex = Regex("""(\d+)\s*(বার|bar|times?|ta|টি|video|ভিডিও)""")
        val m = regex.find(normalized)
        val count = m?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("""\b(\d+)\b""").find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: 1
        return count.coerceIn(1, 20)
    }

    private suspend fun tryTikTokInboxMessage(
        cmd: String,
        onStepProgress: (String) -> Unit
    ): String? {
        val lower = cmd.lowercase()
        val mentionsTikTok = "টিকটক" in lower || "tiktok" in lower || "tik tok" in lower
        val mentionsInboxOrMsg = listOf("ইনবক্স", "inbox", "ডিএম", "dm", "মেসেজ", "message", "msg", "পাঠা", "send")
            .any { it in lower }
        if (!mentionsTikTok || !mentionsInboxOrMsg) return null

        val patterns = listOf(
            // Bengali: টিকটক ওপেন করে ইনবক্সে রহিমকে হাই মেসেজ দাও
            Regex("""(?:ইনবক্সে|ইনবক্স|inbox\s*e|inbox\s*এ|dm\s*e|ডিএম\s*এ)\s+([^\s,]+(?:\s+[^\s,]+)?)\s*(?:কে|ke)\s+(.+?)\s*(?:মেসেজ|ম্যাসেজ|message|msg)?\s*(?:দাও|পাঠাও|পাঠা|সেন্ড করো|send করো|লেখো|লিখে পাঠাও|dao|pathao)\s*$""", RegexOption.IGNORE_CASE),
            // Bengali without explicit "ইনবক্স": টিকটকে রনিকে হ্যালো পাঠাও
            Regex("""(?:টিকটকে|টিকটক|tiktok\s*e|tiktok)\s+([^\s,]+(?:\s+[^\s,]+)?)\s*(?:কে|ke)\s+(.+?)\s*(?:মেসেজ|ম্যাসেজ|message|msg)?\s*(?:দাও|পাঠাও|পাঠা|সেন্ড করো|send করো|dao|pathao)\s*$""", RegexOption.IGNORE_CASE),
            // English: send tiktok message to Roni saying hello
            Regex("""(?:to|dm|message)\s+([a-zA-Z0-9._-]+(?:\s+[a-zA-Z0-9._-]+)?)\s+(?:saying|text|that|:)\s+(.+)$""", RegexOption.IGNORE_CASE)
        )

        val match = patterns.firstNotNullOfOrNull { it.find(cmd.trim()) } ?: return null
        val recipient = match.groupValues.getOrNull(1)?.trim()
            ?.removeSuffix("কে")?.removeSuffix("ke")?.trim().orEmpty()
        val message = match.groupValues.getOrNull(2)?.trim()
            ?.trim('"', '\'', '“', '”').orEmpty()
        if (recipient.isBlank() || message.isBlank()) return null

        return executeTikTokMessageFlow(recipient, message, onStepProgress).second
    }

    private suspend fun executeTikTokMessageFlow(
        recipient: String,
        message: String,
        onStepProgress: (String) -> Unit
    ): Pair<Boolean, String> {
        val acc = ArfinAccessibilityService.instance
        onStepProgress("TikTok চালু করা হচ্ছে...")
        val launched = phoneControl.openTikTokApp()
        if (!launched) {
            return false to "ফোনে TikTok অ্যাপটি খুঁজে পাওয়া যায়নি।"
        }
        if (acc == null) {
            return false to "TikTok খুলে দিয়েছি। ইনবক্সে ঢুকে \"$recipient\"-কে অটো-মেসেজ পাঠানোর জন্য ফোনের Accessibility সেটিংসে TURFA চালু করে দাও।"
        }

        val tikTokSet = phoneControl.tikTokPackages.toSet()
        acc.waitForPackage(tikTokSet, timeoutMs = 6000L)
        delay(650L)

        // Step 2: Open Inbox tab
        onStepProgress("TikTok Inbox খোলা হচ্ছে...")
        val inboxFound = acc.waitForNode("inbox", timeoutMs = 3000L)
        var inboxClicked = if (inboxFound) {
            acc.clickByTextOrDesc("inbox") || acc.clickByTextOrDesc("ইনবক্স") || acc.clickByTextOrDesc("messages")
        } else {
            acc.clickByTextOrDesc("inbox") || acc.clickByTextOrDesc("ইনবক্স")
        }
        if (!inboxClicked && acc.getActivePackageName() in tikTokSet) {
            // TikTok standard bottom navigation Inbox tab position fallback (4th of 5 tabs)
            inboxClicked = acc.clickAtPercent(0.70f, 0.94f)
        }
        delay(1100L)

        // Step 3: Find & open recipient conversation
        onStepProgress("ইনবক্সে \"$recipient\" খোঁজা হচ্ছে...")
        var chatOpened = acc.clickByTextOrDesc(recipient)
        if (!chatOpened) {
            chatOpened = acc.scrollAndClickByText(recipient, maxScrolls = 2)
        }
        if (!chatOpened) {
            // Try Inbox Search icon
            if (acc.clickByTextOrDesc("search") || acc.clickByTextOrDesc("খোঁজ")) {
                delay(600L)
                acc.typeTextSmart(recipient, targetHint = "search", submitAction = true)
                delay(1100L)
                chatOpened = acc.clickByTextOrDesc(recipient)
            }
        }
        if (!chatOpened) {
            return false to "TikTok ইনবক্স খুলেছি, কিন্তু \"$recipient\" নামটি খুঁজে পাইনি।"
        }

        // Step 4: Wait for message input, type message, wait for Send icon swap, tap Send
        onStepProgress("মেসেজ লিখে পাঠানো হচ্ছে...")
        val editableReady = acc.waitForEditable(timeoutMs = 3500L)
        if (!editableReady) {
            return false to "TikTok-এ \"$recipient\"-এর চ্যাট খুলেছি, কিন্তু মেসেজ বক্স পাওয়া যায়নি।"
        }

        val (typed, sent) = acc.typeTextAndSubmit(message, targetHint = "message")
        return when {
            typed && sent -> true to "TikTok ইনবক্সে \"$recipient\"-কে \"$message\" পাঠিয়ে দিয়েছি।"
            typed && !sent -> false to "TikTok ইনবক্সে \"$recipient\"-এর চ্যাটে মেসেজটি লিখে দিয়েছি, তবে Send বাটনটি অটো-ট্যাপ করা যায়নি।"
            else -> false to "TikTok ইনবক্সে \"$recipient\"-এর চ্যাটে মেসেজ লেখা যায়নি।"
        }
    }

    private suspend fun tryTikTokScrollOrOpen(
        cmd: String,
        onStepProgress: (String) -> Unit
    ): String? {
        val lower = cmd.lowercase().trim()
        val mentionsTikTok = "টিকটক" in lower || "tiktok" in lower || "tik tok" in lower
        val mentionsNextVideo = "পরের ভিডিও" in lower || "next video" in lower
        val mentionsPrevVideo = "আগের ভিডিও" in lower || "previous video" in lower
        val mentionsScroll = "স্ক্রল" in lower || "scroll" in lower || "swipe" in lower || "সোয়াইপ" in lower || "সোয়াইপ" in lower

        if (mentionsNextVideo || mentionsPrevVideo) {
            val next = !mentionsPrevVideo
            val count = parseScrollCount(cmd)
            return executeTikTokScrollFlow(count = count, next = next, openFirst = mentionsTikTok, onStepProgress = onStepProgress).second
        }

        if (!mentionsTikTok) return null

        if (mentionsScroll) {
            val up = "উপরে" in lower || "উপর" in lower || "up" in lower || "আগের" in lower || "prev" in lower
            val count = parseScrollCount(cmd)
            return executeTikTokScrollFlow(count = count, next = !up, openFirst = true, onStepProgress = onStepProgress).second
        }

        // Plain open TikTok
        if (lower in listOf(
                "টিকটক খোলো", "টিকটক ওপেন করো", "টিকটক খুলে দাও", "টিকটক চালু করো",
                "open tiktok", "tiktok open", "launch tiktok", "open tik tok"
            )
        ) {
            onStepProgress("TikTok খোলা হচ্ছে...")
            val ok = phoneControl.openTikTokApp()
            return if (ok) "TikTok চালু করেছি।" else "ফোনে TikTok অ্যাপটি খুঁজে পাওয়া যায়নি।"
        }

        return null
    }

    private suspend fun executeTikTokScrollFlow(
        count: Int,
        next: Boolean,
        openFirst: Boolean,
        onStepProgress: (String) -> Unit
    ): Pair<Boolean, String> {
        val acc = ArfinAccessibilityService.instance
        val tikTokSet = phoneControl.tikTokPackages.toSet()
        val needOpen = openFirst && (acc == null || acc.getActivePackageName() !in tikTokSet)

        if (needOpen) {
            onStepProgress("TikTok খোলা হচ্ছে...")
            if (!phoneControl.openTikTokApp()) {
                return false to "ফোনে TikTok অ্যাপটি খুঁজে পাওয়া যায়নি।"
            }
            if (acc != null) {
                acc.waitForPackage(tikTokSet, timeoutMs = 5500L)
                delay(900L)
            }
        }

        if (acc == null) {
            return false to "TikTok খুলে দিয়েছি। অটো-স্ক্রল করতে ফোনের Accessibility সেটিংসে TURFA চালু করে দাও।"
        }

        val safeCount = count.coerceIn(1, 20)
        var succeeded = 0
        for (i in 1..safeCount) {
            onStepProgress(if (next) "[$i/$safeCount] পরের ভিডিও..." else "[$i/$safeCount] আগের ভিডিও...")
            val ok = acc.performTikTokSwipe(next = next)
            if (ok) succeeded++
            if (i < safeCount) delay(1250L)
        }
        return if (succeeded > 0) {
            val dirText = if (next) "নিচে (পরের ভিডিও)" else "উপরে (আগের ভিডিও)"
            true to "TikTok-এ $succeeded বার $dirText স্ক্রল করেছি।"
        } else {
            false to "TikTok-এ স্ক্রল করা যায়নি।"
        }
    }

    private suspend fun tryWifiOrBluetoothToggle(
        cmd: String,
        onStepProgress: (String) -> Unit
    ): String? {
        val lower = cmd.lowercase()
        val wantsOn = listOf("অন", "চালু", "on", "enable", "খোলো").any { it in lower }
        val wantsOff = listOf("অফ", "বন্ধ", "off", "disable").any { it in lower }
        if (wantsOn == wantsOff) return null
        val targetOn = wantsOn

        val isWifi = listOf("wifi", "wi-fi", "ওয়াইফাই", "ওয়াইফাই").any { it in lower }
        val isBt = listOf("bluetooth", "ব্লুটুথ").any { it in lower }
        if (!isWifi && !isBt) return null

        return if (isWifi) {
            executeSettingsToggle(isWifi = true, targetOn = targetOn, onStepProgress = onStepProgress).second
        } else {
            executeSettingsToggle(isWifi = false, targetOn = targetOn, onStepProgress = onStepProgress).second
        }
    }

    private suspend fun executeSettingsToggle(
        isWifi: Boolean,
        targetOn: Boolean,
        onStepProgress: (String) -> Unit
    ): Pair<Boolean, String> {
        val nameBn = if (isWifi) "Wi-Fi" else "Bluetooth"
        val stateBn = if (targetOn) "অন" else "অফ"
        onStepProgress("$nameBn প্যানেল খোলা হচ্ছে...")
        val acc = ArfinAccessibilityService.instance
        val prevPkg = acc?.getActivePackageName().orEmpty()
        if (isWifi) phoneControl.openWifiPanel() else phoneControl.openBluetoothSettings()

        if (acc == null) {
            return false to "$nameBn সেটিংস খুলে দিয়েছি। সুইচটি অটো-ট্যাপ করতে Accessibility সেটিংসে TURFA চালু করে দাও।"
        }
        acc.waitForPackageChange(prevPkg, timeoutMs = 3500L)
        delay(550L)
        val keywords = if (isWifi) listOf("wi-fi", "wifi", "ওয়াইফাই", "ওয়াইফাই") else listOf("bluetooth", "ব্লুটুথ")
        var toggled = acc.clickSwitchByLabel(keywords, targetChecked = targetOn)
        if (!toggled) {
            delay(450L)
            toggled = acc.clickSwitchByLabel(keywords, targetChecked = targetOn)
        }
        return if (toggled) {
            true to "$nameBn $stateBn করে দিয়েছি।"
        } else {
            false to "$nameBn প্যানেল খুলে দিয়েছি, কিন্তু সুইচটি অটো-ট্যাপ করা যায়নি।"
        }
    }

    private suspend fun executeWhatsAppAutoSend(
        query: String,
        message: String,
        onStepProgress: (String) -> Unit
    ): StepOutcome {
        val trimmedQuery = query.trim()
        val number = if (trimmedQuery.count { it.isDigit() } >= 5) {
            trimmedQuery
        } else {
            phoneControl.searchContacts(trimmedQuery).firstOrNull()?.phoneNumber.orEmpty()
        }
        onStepProgress("WhatsApp খোলা হচ্ছে...")
        val opened = phoneControl.openWhatsAppMessage(number, message)
        if (!opened) return StepOutcome(false, "WhatsApp খোলা যায়নি।")

        val acc = ArfinAccessibilityService.instance
        if (message.isBlank() || number.isBlank() || acc == null) {
            val hint = when {
                number.isBlank() && message.isNotBlank() -> "WhatsApp খুলে দিয়েছি; কন্টাক্টটি বেছে নিয়ে পাঠাতে পারো।"
                acc == null && message.isNotBlank() -> "WhatsApp মেসেজ প্রস্তুত করেছি। ফাইনাল Send অটো-ট্যাপ করতে Accessibility চালু করে দাও।"
                else -> null
            }
            return StepOutcome(true, hint)
        }

        acc.waitForPackage(phoneControl.whatsAppPackages.toSet(), timeoutMs = 5500L)
        delay(600L)
        onStepProgress("WhatsApp-এ ফাইনাল Send ট্যাপ করা হচ্ছে...")
        var sent = acc.clickSendButton()
        if (!sent) {
            delay(450L)
            sent = acc.clickSendButton()
        }
        return if (sent) {
            StepOutcome(true, "WhatsApp-এ মেসেজটি পাঠিয়ে দিয়েছি।")
        } else {
            StepOutcome(false, "WhatsApp চ্যাট খুলে মেসেজ লিখেছি, কিন্তু Send বাটনটি অটো-ট্যাপ করা যায়নি।")
        }
    }

    private suspend fun executeSmsAutoSend(
        query: String,
        message: String,
        onStepProgress: (String) -> Unit
    ): StepOutcome {
        val trimmedQuery = query.trim()
        val number = if (trimmedQuery.count { it.isDigit() } >= 5) {
            trimmedQuery
        } else {
            phoneControl.searchContacts(trimmedQuery).firstOrNull()?.phoneNumber.orEmpty()
        }
        val acc = ArfinAccessibilityService.instance
        val prevPkg = acc?.getActivePackageName().orEmpty()
        onStepProgress("SMS খোলা হচ্ছে...")
        phoneControl.prepareSms(number, message)

        if (message.isBlank() || number.isBlank() || acc == null) {
            return StepOutcome(
                ok = true,
                message = if (acc == null && message.isNotBlank()) "SMS প্রস্তুত করেছি। ফাইনাল Send অটো-ট্যাপ করতে Accessibility চালু করে দাও।" else null
            )
        }

        acc.waitForPackageChange(prevPkg, timeoutMs = 5000L)
        delay(550L)
        onStepProgress("SMS Send ট্যাপ করা হচ্ছে...")
        var sent = acc.clickSendButton()
        if (!sent) {
            delay(450L)
            sent = acc.clickSendButton()
        }
        return if (sent) {
            StepOutcome(true, "SMS-টি পাঠিয়ে দিয়েছি।")
        } else {
            StepOutcome(false, "SMS লিখে রেখেছি, কিন্তু Send বাটনটি অটো-ট্যাপ করা যায়নি।")
        }
    }

    private suspend fun tryFastSingleCommand(
        cmd: String,
        onStepProgress: (String) -> Unit
    ): String? {
        val lower = cmd.lowercase().trim()

        if (lower.contains("flashlight on") || lower.contains("torch on") ||
            lower.contains("টর্চ অন") || lower.contains("ফ্ল্যাশলাইট অন") || lower.contains("লাইট জ্বালাও") || lower.contains("টর্চ জ্বালাও")
        ) {
            val res = phoneControl.toggleFlashlight(true)
            onStepProgress("ফ্ল্যাশলাইট অন")
            return if (res.isSuccess) "ফ্ল্যাশলাইট অন করে দিয়েছি।" else "ফ্ল্যাশলাইট অন করা যায়নি: ${res.exceptionOrNull()?.message}"
        }

        if (lower.contains("flashlight off") || lower.contains("torch off") ||
            lower.contains("টর্চ অফ") || lower.contains("ফ্ল্যাশলাইট অফ") || lower.contains("লাইট বন্ধ") || lower.contains("টর্চ বন্ধ")
        ) {
            val res = phoneControl.toggleFlashlight(false)
            onStepProgress("ফ্ল্যাশলাইট অফ")
            return if (res.isSuccess) "ফ্ল্যাশলাইট বন্ধ করে দিয়েছি।" else "ফ্ল্যাশলাইট বন্ধ করা যায়নি।"
        }

        if (lower in listOf("back", "go back", "ব্যাক", "ব্যাক যাও", "পিছনে যাও", "আগের পেজে যাও")) {
            val ok = ArfinAccessibilityService.instance?.navigateBack() == true
            onStepProgress("Back")
            return if (ok) "পিছনে ফিরেছি।" else "স্ক্রিন ব্যাক করতে Accessibility চালু করে দাও।"
        }

        if (lower in listOf("home", "go home", "হোম", "হোমে যাও", "হোম স্ক্রিন")) {
            val ok = ArfinAccessibilityService.instance?.navigateHome() == true
            onStepProgress("Home")
            return if (ok) "হোম স্ক্রিনে চলে এসেছি।" else "হোমে যেতে Accessibility চালু করে দাও।"
        }

        if (lower in listOf("scroll down", "নিচে নামো", "নিচে স্ক্রল করো", "স্ক্রল ডাউন", "নিচে যাও")) {
            val acc = ArfinAccessibilityService.instance
            val isTikTok = acc?.getActivePackageName() in phoneControl.tikTokPackages
            val ok = if (isTikTok) acc?.performTikTokSwipe(next = true) == true else acc?.performScrollDown() == true
            onStepProgress("Scroll Down")
            return if (ok) "নিচে স্ক্রল করেছি।" else "স্ক্রল করতে Accessibility চালু করে দাও।"
        }

        if (lower in listOf("scroll up", "উপরে ওঠো", "উপরে স্ক্রল করো", "স্ক্রল আপ", "উপরে যাও")) {
            val acc = ArfinAccessibilityService.instance
            val isTikTok = acc?.getActivePackageName() in phoneControl.tikTokPackages
            val ok = if (isTikTok) acc?.performTikTokSwipe(next = false) == true else acc?.performScrollUp() == true
            onStepProgress("Scroll Up")
            return if (ok) "উপরে স্ক্রল করেছি।" else "স্ক্রল করতে Accessibility চালু করে দাও।"
        }

        if (lower.contains("screenshot") || lower.contains("স্ক্রিনশট")) {
            val ok = ArfinAccessibilityService.instance?.takeSystemScreenshot() == true
            onStepProgress("Screenshot")
            return if (ok) "স্ক্রিনশট নিয়েছি।" else "স্ক্রিনশট নিতে Accessibility চালু করে দাও।"
        }

        if (lower == "volume up" || lower == "ভলিউম বাড়াও" || lower == "ভলিউম বাড়াও" || lower == "সাউন্ড বাড়াও") {
            val next = (phoneControl.getMediaVolumePercent() + 20).coerceAtMost(100)
            phoneControl.setMediaVolumePercent(next)
            onStepProgress("Volume $next%")
            return "মিডিয়া ভলিউম $next% করেছি।"
        }

        if (lower == "volume down" || lower == "ভলিউম কমাও" || lower == "সাউন্ড কমাও") {
            val next = (phoneControl.getMediaVolumePercent() - 20).coerceAtLeast(0)
            phoneControl.setMediaVolumePercent(next)
            onStepProgress("Volume $next%")
            return "মিডিয়া ভলিউম $next% করেছি।"
        }

        if (lower.startsWith("open ") && !lower.contains(" and ") && !lower.contains(" then ")) {
            val appQuery = cmd.substringAfter(" ", "").trim()
            if (appQuery.isNotBlank()) {
                val ok = phoneControl.launchAppByNameOrPackage(appQuery)
                onStepProgress("Open $appQuery")
                return if (ok) "$appQuery চালু করেছি।" else "\"$appQuery\" অ্যাপটি ফোনে খুঁজে পাইনি।"
            }
        }

        val bnOpenSuffixes = listOf(" খোলো", " খুলে দাও", " ওপেন করো", " চালু করো")
        bnOpenSuffixes.firstOrNull { lower.endsWith(it) }?.let { suffix ->
            val appQuery = cmd.dropLast(suffix.length).trim()
            if (appQuery.isNotBlank()) {
                val ok = phoneControl.launchAppByNameOrPackage(appQuery)
                onStepProgress("Open $appQuery")
                return if (ok) "$appQuery চালু করেছি।" else "\"$appQuery\" অ্যাপটি খুঁজে পাইনি।"
            }
        }

        return null
    }

    private suspend fun executeAtomicStep(
        step: ScreenActionStep,
        stepNum: Int,
        totalSteps: Int,
        onStepProgress: (String) -> Unit
    ): StepOutcome {
        val acc = ArfinAccessibilityService.instance
        val action = step.action.uppercase()
        val label = when (action) {
            "OPEN_APP" -> "[$stepNum/$totalSteps] ${step.target} খোলা হচ্ছে..."
            "TIKTOK_OPEN" -> "[$stepNum/$totalSteps] TikTok খোলা হচ্ছে..."
            "TIKTOK_SCROLL" -> "[$stepNum/$totalSteps] TikTok স্ক্রল..."
            "TIKTOK_MESSAGE" -> "[$stepNum/$totalSteps] TikTok ইনবক্স মেসেজ: ${step.target}"
            "YOUTUBE_SEARCH" -> "[$stepNum/$totalSteps] YouTube সার্চ: ${step.target}"
            "CLICK_TEXT" -> "[$stepNum/$totalSteps] ক্লিক: ${step.target}"
            "CLICK_SEND" -> "[$stepNum/$totalSteps] ফাইনাল Send ট্যাপ..."
            "TAP_PERCENT" -> "[$stepNum/$totalSteps] ট্যাপ করা হচ্ছে..."
            "TYPE_TEXT" -> "[$stepNum/$totalSteps] লেখা হচ্ছে: ${step.text.take(24)}"
            "SCROLL_DOWN" -> "[$stepNum/$totalSteps] নিচে স্ক্রল..."
            "SCROLL_UP" -> "[$stepNum/$totalSteps] উপরে স্ক্রল..."
            "WHATSAPP" -> "[$stepNum/$totalSteps] WhatsApp মেসেজ: ${step.target}"
            "SMS" -> "[$stepNum/$totalSteps] SMS: ${step.target}"
            else -> "[$stepNum/$totalSteps] $action"
        }
        onStepProgress(label)

        return when (action) {
            "OPEN_APP" -> {
                val prev = acc?.getActivePackageName().orEmpty()
                val ok = phoneControl.launchAppByNameOrPackage(step.target)
                if (ok && acc != null) {
                    acc.waitForPackageChange(prev, timeoutMs = 4500L)
                    delay(450L)
                }
                StepOutcome(ok)
            }
            "TIKTOK_OPEN" -> {
                val ok = phoneControl.openTikTokApp()
                if (ok && acc != null) {
                    acc.waitForPackage(phoneControl.tikTokPackages.toSet(), timeoutMs = 5500L)
                    delay(650L)
                }
                StepOutcome(ok)
            }
            "TIKTOK_SCROLL" -> {
                val count = normalizeDigits(step.target).filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 20) ?: 1
                val up = step.text.equals("up", ignoreCase = true) || step.text.equals("previous", ignoreCase = true)
                val (ok, msg) = executeTikTokScrollFlow(count = count, next = !up, openFirst = true, onStepProgress = onStepProgress)
                StepOutcome(ok, msg)
            }
            "TIKTOK_MESSAGE" -> {
                val (ok, msg) = executeTikTokMessageFlow(step.target, step.text, onStepProgress)
                StepOutcome(ok, msg)
            }
            "CLICK_TEXT" -> {
                if (acc == null) return StepOutcome(false)
                var ok = acc.clickByTextOrDesc(step.target)
                if (!ok) {
                    delay(450L)
                    ok = acc.clickByTextOrDesc(step.target)
                }
                StepOutcome(ok)
            }
            "CLICK_SEND" -> {
                if (acc == null) return StepOutcome(false)
                var ok = acc.clickSendButton()
                if (!ok) {
                    delay(450L)
                    ok = acc.clickSendButton()
                }
                StepOutcome(ok)
            }
            "TAP_PERCENT" -> StepOutcome(acc?.clickAtPercent(step.xPct, step.yPct) == true)
            "TYPE_TEXT" -> {
                if (acc == null) return StepOutcome(false)
                val submit = step.target.equals("submit", ignoreCase = true) || step.text.endsWith("\n")
                val hint = if (step.target.equals("submit", ignoreCase = true)) null else step.target.ifBlank { null }
                if (submit) {
                    val (typed, sent) = acc.typeTextAndSubmit(step.text.trim(), hint)
                    StepOutcome(typed && sent)
                } else {
                    var ok = acc.typeTextSmart(step.text.trim(), hint, submitAction = false)
                    if (!ok) {
                        delay(400L)
                        ok = acc.typeTextSmart(step.text.trim(), hint, submitAction = false)
                    }
                    StepOutcome(ok)
                }
            }
            "SCROLL_DOWN" -> {
                val isTikTok = acc?.getActivePackageName() in phoneControl.tikTokPackages
                StepOutcome(if (isTikTok) acc?.performTikTokSwipe(next = true) == true else acc?.performScrollDown() == true)
            }
            "SCROLL_UP" -> {
                val isTikTok = acc?.getActivePackageName() in phoneControl.tikTokPackages
                StepOutcome(if (isTikTok) acc?.performTikTokSwipe(next = false) == true else acc?.performScrollUp() == true)
            }
            "SWIPE_LEFT" -> StepOutcome(acc?.performSwipe("left") == true)
            "SWIPE_RIGHT" -> StepOutcome(acc?.performSwipe("right") == true)
            "BACK" -> StepOutcome(acc?.navigateBack() == true)
            "HOME" -> StepOutcome(acc?.navigateHome() == true)
            "RECENTS" -> StepOutcome(acc?.openRecents() == true)
            "NOTIFICATIONS" -> StepOutcome(acc?.openNotificationsShade() == true)
            "QUICK_SETTINGS" -> StepOutcome(acc?.openQuickSettings() == true)
            "SCREENSHOT" -> StepOutcome(acc?.takeSystemScreenshot() == true)
            "YOUTUBE_SEARCH" -> {
                val prev = acc?.getActivePackageName().orEmpty()
                phoneControl.searchYouTube(step.target)
                if (acc != null) {
                    acc.waitForPackageChange(prev, timeoutMs = 4500L)
                    delay(700L)
                }
                StepOutcome(true)
            }
            "FLASHLIGHT_ON" -> StepOutcome(phoneControl.toggleFlashlight(true).isSuccess)
            "FLASHLIGHT_OFF" -> StepOutcome(phoneControl.toggleFlashlight(false).isSuccess)
            "WIFI_ON" -> {
                val (ok, msg) = executeSettingsToggle(isWifi = true, targetOn = true, onStepProgress = onStepProgress)
                StepOutcome(ok, msg)
            }
            "WIFI_OFF" -> {
                val (ok, msg) = executeSettingsToggle(isWifi = true, targetOn = false, onStepProgress = onStepProgress)
                StepOutcome(ok, msg)
            }
            "BLUETOOTH_ON" -> {
                val (ok, msg) = executeSettingsToggle(isWifi = false, targetOn = true, onStepProgress = onStepProgress)
                StepOutcome(ok, msg)
            }
            "BLUETOOTH_OFF" -> {
                val (ok, msg) = executeSettingsToggle(isWifi = false, targetOn = false, onStepProgress = onStepProgress)
                StepOutcome(ok, msg)
            }
            "VOLUME_PERCENT" -> {
                val pct = normalizeDigits(step.target).filter { it.isDigit() }.toIntOrNull() ?: 70
                phoneControl.setMediaVolumePercent(pct)
                StepOutcome(true)
            }
            "BRIGHTNESS_PERCENT" -> {
                val pct = normalizeDigits(step.target).filter { it.isDigit() }.toIntOrNull() ?: 70
                StepOutcome(phoneControl.setBrightnessPercent(pct))
            }
            "ALARM" -> {
                val parts = normalizeDigits(step.target).split(":")
                val hour = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull() ?: 7
                val minute = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
                phoneControl.setSystemAlarm(hour, minute, step.text.ifBlank { "TURFA Alarm" })
                StepOutcome(true)
            }
            "TIMER" -> {
                val secs = normalizeDigits(step.target).filter { it.isDigit() }.toIntOrNull() ?: 60
                phoneControl.setSystemTimer(secs, step.text.ifBlank { "TURFA Timer" })
                StepOutcome(true)
            }
            "CALL" -> {
                val query = step.target.trim()
                val number = if (query.count { it.isDigit() } >= 5) {
                    query
                } else {
                    phoneControl.searchContacts(query).firstOrNull()?.phoneNumber ?: query
                }
                if (number.isNotBlank()) {
                    phoneControl.initiatePhoneCall(number, directCallIfPermitted = true)
                    StepOutcome(true)
                } else StepOutcome(false)
            }
            "WHATSAPP" -> executeWhatsAppAutoSend(step.target, step.text, onStepProgress)
            "SMS" -> executeSmsAutoSend(step.target, step.text, onStepProgress)
            "WAIT" -> {
                delay(step.delayMs.coerceIn(300L, 2500L))
                StepOutcome(true)
            }
            else -> StepOutcome(false)
        }
    }

    private fun stepRequiresAccessibility(action: String): Boolean = action.uppercase() in setOf(
        "CLICK_TEXT",
        "CLICK_SEND",
        "TAP_PERCENT",
        "TYPE_TEXT",
        "SCROLL_DOWN",
        "SCROLL_UP",
        "TIKTOK_SCROLL",
        "TIKTOK_MESSAGE",
        "SWIPE_LEFT",
        "SWIPE_RIGHT",
        "BACK",
        "HOME",
        "RECENTS",
        "NOTIFICATIONS",
        "QUICK_SETTINGS",
        "SCREENSHOT",
        "WIFI_ON",
        "WIFI_OFF",
        "BLUETOOTH_ON",
        "BLUETOOTH_OFF"
    )
}

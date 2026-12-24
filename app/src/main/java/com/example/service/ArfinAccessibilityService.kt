package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class ScreenNodeSummary(
    val index: Int,
    val text: String,
    val desc: String,
    val resourceId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val centerX: Int,
    val centerY: Int
)

class ArfinAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastCaptureAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        captureActiveScreenText()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val now = System.currentTimeMillis()
        if (now - lastCaptureAtMs < 200L) return
        lastCaptureAtMs = now
        captureActiveScreenText()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        _isConnected.value = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Returns the best active interactive window root, falling back to the top
     * application/settings window when overlays or IME windows temporarily steal rootInActiveWindow.
     */
    fun getActiveRoot(preferNonSelf: Boolean = false): AccessibilityNodeInfo? {
        val direct = runCatching { rootInActiveWindow }.getOrNull()
        val myPkg = packageName
        if (direct != null && (!preferNonSelf || direct.packageName?.toString() != myPkg)) {
            return direct
        }
        val winList = runCatching { windows }.getOrNull().orEmpty()
        val candidates = winList
            .filter { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                    w.type == AccessibilityWindowInfo.TYPE_SYSTEM
            }
            .sortedByDescending { it.layer }
        for (win in candidates) {
            val root = runCatching { win.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            if (preferNonSelf && pkg == myPkg) continue
            if (pkg != "com.android.systemui" || candidates.size == 1) {
                return root
            }
        }
        return direct
    }

    fun getActivePackageName(): String =
        runCatching { getActiveRoot()?.packageName?.toString().orEmpty() }.getOrDefault("")

    suspend fun waitForPackage(packages: Set<String>, timeoutMs: Long = 6000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val cur = getActivePackageName()
            if (cur in packages) return true
            delay(180L)
        }
        return getActivePackageName() in packages
    }

    suspend fun waitForPackageChange(previousPkg: String, timeoutMs: Long = 4500L): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val cur = getActivePackageName()
            if (cur.isNotBlank() && cur != previousPkg && cur != packageName) {
                return cur
            }
            delay(180L)
        }
        val cur = getActivePackageName()
        return cur.takeIf { it.isNotBlank() && it != previousPkg }
    }

    suspend fun waitForNode(query: String, timeoutMs: Long = 3500L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (hasNode(query)) return true
            delay(200L)
        }
        return hasNode(query)
    }

    suspend fun waitForEditable(timeoutMs: Long = 3500L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (collectVisibleEditables().isNotEmpty()) return true
            delay(200L)
        }
        return collectVisibleEditables().isNotEmpty()
    }

    fun hasNode(query: String): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return false
        val root = getActiveRoot() ?: return false
        val candidates = expandQueryAliases(clean)
        val allNodes = collectVisibleNodes(root)
        return allNodes.any { nodeMatches(it, candidates, exact = true) } ||
            allNodes.any { nodeMatches(it, candidates, exact = false) }
    }

    fun captureActiveScreenText(): String = runCatching {
        val root = getActiveRoot() ?: return ""
        val sb = StringBuilder()
        collectText(root, sb, 0)
        val text = sb.toString().trim()
        _lastScreenText.value = text
        text
    }.getOrDefault("")

    private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 14) return
        runCatching {
            val txt = node.text?.toString()?.trim()
            val desc = node.contentDescription?.toString()?.trim()
            if (!txt.isNullOrBlank()) sb.appendLine(txt)
            else if (!desc.isNullOrBlank()) sb.appendLine("[$desc]")
            val count = node.childCount
            for (i in 0 until count) {
                collectText(node.getChild(i), sb, depth + 1)
            }
        }
    }

    private fun collectVisibleNodes(root: AccessibilityNodeInfo, maxDepth: Int = 20): List<AccessibilityNodeInfo> {
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        fun collect(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > maxDepth || allNodes.size >= 450) return
            runCatching {
                if (node.isVisibleToUser) allNodes.add(node)
                val count = node.childCount
                for (i in 0 until count) collect(node.getChild(i), depth + 1)
            }
        }
        collect(root, 0)
        return allNodes
    }

    private fun collectVisibleEditables(): List<AccessibilityNodeInfo> {
        val root = getActiveRoot() ?: return emptyList()
        return collectVisibleNodes(root).filter { n ->
            runCatching {
                val cls = n.className?.toString().orEmpty()
                n.isEditable || cls.contains("EditText", ignoreCase = true)
            }.getOrDefault(false)
        }
    }

    fun captureInteractiveNodes(maxNodes: Int = 60): List<ScreenNodeSummary> {
        val root = getActiveRoot() ?: return emptyList()
        val dm = resources.displayMetrics
        val list = mutableListOf<ScreenNodeSummary>()
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20 || list.size >= maxNodes) return
            runCatching {
                node.getBoundsInScreen(rect)
                val txt = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
                val cls = node.className?.toString()?.substringAfterLast(".")?.trim().orEmpty()
                val editable = node.isEditable || cls.contains("EditText", ignoreCase = true)
                val checkable = node.isCheckable || cls.contains("Switch", ignoreCase = true)
                val checked = node.isChecked
                val clickable = node.isClickable || editable || checkable
                val scrollable = node.isScrollable
                val visible = node.isVisibleToUser && rect.width() > 4 && rect.height() > 4 &&
                    rect.centerX() in 0..dm.widthPixels && rect.centerY() in 0..dm.heightPixels

                if (visible && (clickable || editable || scrollable || checkable || txt.isNotBlank() || desc.isNotBlank())) {
                    list.add(
                        ScreenNodeSummary(
                            index = list.size,
                            text = txt.take(80),
                            desc = desc.take(80),
                            resourceId = resId.take(40),
                            className = cls,
                            clickable = clickable,
                            editable = editable,
                            scrollable = scrollable,
                            checkable = checkable,
                            checked = checked,
                            centerX = rect.centerX(),
                            centerY = rect.centerY()
                        )
                    )
                }
                val count = node.childCount
                for (i in 0 until count) {
                    if (list.size >= maxNodes) break
                    traverse(node.getChild(i), depth + 1)
                }
            }
        }
        traverse(root, 0)
        return list
    }

    fun captureInteractiveSnapshot(maxNodes: Int = 60): String {
        val root = getActiveRoot() ?: return "Accessibility connected, but active window root is empty."
        val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
        val dm = resources.displayMetrics
        val nodes = captureInteractiveNodes(maxNodes)
        if (nodes.isEmpty()) return "Package: $pkg (no visible nodes)"
        val sb = StringBuilder()
        sb.appendLine("Package: $pkg (${dm.widthPixels}x${dm.heightPixels})")
        nodes.forEach { n ->
            val flags = buildString {
                if (n.clickable) append("[CLICK]")
                if (n.editable) append("[EDIT]")
                if (n.scrollable) append("[SCROLL]")
                if (n.checkable) append(if (n.checked) "[ON]" else "[OFF]")
            }
            val label = listOf(n.text, n.desc, n.resourceId).filter { it.isNotBlank() }.joinToString(" | ")
            val xPct = ((n.centerX * 100f) / dm.widthPixels.coerceAtLeast(1)).toInt()
            val yPct = ((n.centerY * 100f) / dm.heightPixels.coerceAtLeast(1)).toInt()
            sb.appendLine("#${n.index} $flags @(${xPct}%,${yPct}%) ${n.className}: $label")
        }
        return sb.toString().trim()
    }

    private fun nodeMatches(n: AccessibilityNodeInfo, candidates: List<String>, exact: Boolean): Boolean =
        runCatching {
            val fields = listOf(
                n.text?.toString()?.trim().orEmpty(),
                n.contentDescription?.toString()?.trim().orEmpty(),
                n.hintText?.toString()?.trim().orEmpty(),
                n.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
            )
            candidates.any { cand ->
                fields.any { f ->
                    f.isNotBlank() && if (exact) f.equals(cand, ignoreCase = true) else f.contains(cand, ignoreCase = true)
                }
            }
        }.getOrDefault(false)

    private fun performClickOnNodeOrAncestor(target: AccessibilityNodeInfo): Boolean {
        return runCatching {
            var clickableNode: AccessibilityNodeInfo? = target
            var hops = 0
            while (clickableNode != null && !clickableNode.isClickable && hops < 5) {
                clickableNode = clickableNode.parent
                hops++
            }
            if (clickableNode != null && clickableNode.isClickable && clickableNode.isEnabled) {
                if (clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return@runCatching true
                }
            }
            val rect = Rect()
            target.getBoundsInScreen(rect)
            if (!rect.isEmpty) {
                performTap(rect.centerX().toFloat(), rect.centerY().toFloat())
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun clickByTextOrDesc(query: String, preferClickable: Boolean = true): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return false
        val root = getActiveRoot() ?: return false
        val candidates = expandQueryAliases(clean)
        val allNodes = collectVisibleNodes(root)

        val exactMatches = allNodes.filter { nodeMatches(it, candidates, exact = true) }
        val partialMatches = allNodes.filter { nodeMatches(it, candidates, exact = false) }
        val target = (if (preferClickable) {
            exactMatches.firstOrNull { runCatching { it.isClickable }.getOrDefault(false) }
                ?: exactMatches.firstOrNull()
                ?: partialMatches.firstOrNull { runCatching { it.isClickable }.getOrDefault(false) }
                ?: partialMatches.firstOrNull()
        } else {
            exactMatches.firstOrNull() ?: partialMatches.firstOrNull()
        }) ?: return false

        return performClickOnNodeOrAncestor(target)
    }

    suspend fun scrollAndClickByText(query: String, maxScrolls: Int = 3): Boolean {
        if (clickByTextOrDesc(query)) return true
        repeat(maxScrolls.coerceIn(1, 5)) {
            performSwipeSuspend("down", durationMs = 280L)
            delay(500L)
            if (clickByTextOrDesc(query)) return true
        }
        return false
    }

    /**
     * Reliably taps the final Send button across TikTok, WhatsApp, SMS, Messenger, etc.
     * Falls back to geometric detection of the rightmost clickable button next to the active EditText.
     */
    fun clickSendButton(nearEditText: AccessibilityNodeInfo? = null): Boolean {
        val root = getActiveRoot() ?: return false
        val allNodes = collectVisibleNodes(root)
        val sendKeywords = listOf(
            "send", "send message", "send sms", "পাঠান", "পাঠাও", "সেন্ড",
            "im_send", "send_btn", "send_button", "btn_send", "message_send",
            "sms_send_button", "send_message_button", "btn_im_send", "conversation_send",
            "submit", "post"
        )
        val excludedDesc = listOf("voice", "record", "mic", "audio", "camera", "emoji", "sticker", "attach", "gallery", "gift")

        fun isExcluded(n: AccessibilityNodeInfo): Boolean = runCatching {
            val cls = n.className?.toString().orEmpty()
            if (cls.contains("EditText", ignoreCase = true) || n.isEditable) return@runCatching true
            val combined = "${n.text?.toString().orEmpty()} ${n.contentDescription?.toString().orEmpty()} ${n.viewIdResourceName.orEmpty()}".lowercase()
            excludedDesc.any { ex -> ex in combined && "send" !in combined && "পাঠা" !in combined }
        }.getOrDefault(true)

        val candidates = allNodes.filter { !isExcluded(it) }
        val exact = candidates.firstOrNull { nodeMatches(it, sendKeywords, exact = true) }
            ?: candidates.firstOrNull { nodeMatches(it, sendKeywords, exact = false) }
        if (exact != null && performClickOnNodeOrAncestor(exact)) return true

        // Geometric fallback: rightmost clickable button aligned horizontally with the message EditText
        val dm = resources.displayMetrics
        val editNode = nearEditText ?: collectVisibleEditables().maxByOrNull { n ->
            val r = Rect()
            runCatching { n.getBoundsInScreen(r) }
            r.centerY()
        } ?: return false

        val editRect = Rect()
        runCatching { editNode.getBoundsInScreen(editRect) }
        if (editRect.isEmpty) return false

        val maxVertDelta = maxOf((editRect.height() * 1.2f).toInt(), 76)
        val neighborRect = Rect()
        val rightButton = candidates
            .filter { n ->
                runCatching {
                    n.isClickable && n.isEnabled && run {
                        n.getBoundsInScreen(neighborRect)
                        val horizOk = neighborRect.centerX() >= editRect.left + (editRect.width() * 0.58f) &&
                            neighborRect.centerX() <= dm.widthPixels - 4
                        val vertOk = abs(neighborRect.centerY() - editRect.centerY()) <= maxVertDelta
                        val sizeOk = neighborRect.width() in 24..(dm.widthPixels / 3) && neighborRect.height() in 24..220
                        horizOk && vertOk && sizeOk
                    }
                }.getOrDefault(false)
            }
            .maxByOrNull { n ->
                val r = Rect()
                runCatching { n.getBoundsInScreen(r) }
                r.centerX()
            }

        return if (rightButton != null) performClickOnNodeOrAncestor(rightButton) else false
    }

    /**
     * Finds a toggle/switch node associated with a Settings label (e.g. Wi-Fi, Bluetooth)
     * and clicks it ONLY if it is not already in [targetChecked].
     */
    fun clickSwitchByLabel(labelKeywords: List<String>, targetChecked: Boolean? = null): Boolean {
        val root = getActiveRoot() ?: return false
        val allNodes = collectVisibleNodes(root)
        val expanded = labelKeywords.flatMap { expandQueryAliases(it) }.distinct()

        fun isSwitchLike(n: AccessibilityNodeInfo): Boolean = runCatching {
            val cls = n.className?.toString().orEmpty()
            n.isCheckable || cls.contains("Switch", ignoreCase = true) || cls.contains("ToggleButton", ignoreCase = true)
        }.getOrDefault(false)

        fun toggleIfNeeded(switchNode: AccessibilityNodeInfo): Boolean = runCatching {
            val cur = switchNode.isChecked
            if (targetChecked != null && cur == targetChecked) {
                true // Already in desired state
            } else {
                performClickOnNodeOrAncestor(switchNode)
            }
        }.getOrDefault(false)

        // 1. Direct match where the switch itself carries the label
        val directSwitch = allNodes.firstOrNull { isSwitchLike(it) && nodeMatches(it, expanded, exact = false) }
        if (directSwitch != null) return toggleIfNeeded(directSwitch)

        // 2. Match a label row, then inspect ancestors/siblings for the switch on the same horizontal band
        val labelNode = allNodes.firstOrNull { nodeMatches(it, expanded, exact = true) }
            ?: allNodes.firstOrNull { nodeMatches(it, expanded, exact = false) }

        if (labelNode != null) {
            var ancestor: AccessibilityNodeInfo? = labelNode.parent
            var hops = 0
            while (ancestor != null && hops < 4) {
                val found = collectVisibleNodes(ancestor, maxDepth = 4).firstOrNull { isSwitchLike(it) }
                if (found != null) return toggleIfNeeded(found)
                ancestor = ancestor.parent
                hops++
            }
            val labelRect = Rect()
            runCatching { labelNode.getBoundsInScreen(labelRect) }
            if (!labelRect.isEmpty) {
                val r = Rect()
                val sameRowSwitch = allNodes.firstOrNull { n ->
                    isSwitchLike(n) && runCatching {
                        n.getBoundsInScreen(r)
                        abs(r.centerY() - labelRect.centerY()) <= maxOf(labelRect.height() * 2, 110)
                    }.getOrDefault(false)
                }
                if (sameRowSwitch != null) return toggleIfNeeded(sameRowSwitch)
            }
        }

        // 3. Single prominent switch on a dedicated Settings panel (e.g. Bluetooth main page)
        val switches = allNodes.filter { isSwitchLike(it) }
        if (switches.size == 1) {
            return toggleIfNeeded(switches.first())
        }
        return false
    }

    private fun expandQueryAliases(raw: String): List<String> {
        val lower = raw.lowercase()
        val extras = when {
            lower.contains("ইনবক্স") || lower.contains("inbox") -> listOf("inbox", "ইনবক্স", "messages", "chats", "dm", "activity")
            lower.contains("সার্চ") || lower.contains("খোঁজ") || lower.contains("খোজ") || lower.contains("search") -> listOf("search", "খোঁজ", "সার্চ", "query", "find")
            lower.contains("পাঠা") || lower.contains("সেন্ড") || lower.contains("send") -> listOf("send", "পাঠান", "পাঠাও", "সেন্ড", "submit", "post", "im_send", "send_btn", "send_button")
            lower.contains("লাইক") -> listOf("like", "লাইক")
            lower.contains("সাবস্ক্রাইব") -> listOf("subscribe", "সাবস্ক্রাইব")
            lower.contains("কমেন্ট") -> listOf("comment", "comments", "মন্তব্য")
            lower.contains("শেয়ার") || lower.contains("শেয়ার") -> listOf("share", "শেয়ার", "শেয়ার")
            lower.contains("প্লে") || lower.contains("চালাও") -> listOf("play", "watch", "open")
            lower.contains("পজ") || lower.contains("থামাও") -> listOf("pause", "stop")
            lower.contains("বন্ধ") || lower.contains("ক্লোজ") -> listOf("close", "dismiss", "cancel")
            lower.contains("সেটিংস") -> listOf("settings", "সেটিংস")
            lower.contains("ওয়াইফাই") || lower.contains("ওয়াইফাই") || lower.contains("wifi") || lower.contains("wi-fi") -> listOf("wi-fi", "wifi", "ওয়াইফাই", "ওয়াইফাই", "wireless", "internet")
            lower.contains("ব্লুটুথ") || lower.contains("bluetooth") -> listOf("bluetooth", "ব্লুটুথ", "use bluetooth")
            lower.contains("সেভ") || lower.contains("save") || lower.contains("কনফার্ম") || lower.contains("confirm") -> listOf("save", "ok", "done", "confirm", "set", "allow")
            lower.contains("নেক্সট") || lower.contains("পরের") -> listOf("next", "skip", "forward", "continue")
            lower.contains("আগের") || lower.contains("ব্যাক") || lower.contains("ফিরো") -> listOf("back", "navigate up", "previous")
            else -> emptyList()
        }
        return (listOf(raw) + extras).distinct()
    }

    fun clickAtPercent(xPercent: Float, yPercent: Float): Boolean {
        val dm = resources.displayMetrics
        val x = (xPercent.coerceIn(0.02f, 0.98f) * dm.widthPixels)
        val y = (yPercent.coerceIn(0.02f, 0.98f) * dm.heightPixels)
        return performTap(x, y)
    }

    private fun buildSwipePath(direction: String, isTikTokFeed: Boolean = false): Path {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return Path().apply {
            when (direction.lowercase()) {
                "up" -> {
                    if (isTikTokFeed) {
                        moveTo(w * 0.5f, h * 0.22f)
                        lineTo(w * 0.5f, h * 0.80f)
                    } else {
                        moveTo(w * 0.5f, h * 0.30f)
                        lineTo(w * 0.5f, h * 0.75f)
                    }
                }
                "left" -> {
                    moveTo(w * 0.85f, h * 0.5f)
                    lineTo(w * 0.15f, h * 0.5f)
                }
                "right" -> {
                    moveTo(w * 0.15f, h * 0.5f)
                    lineTo(w * 0.85f, h * 0.5f)
                }
                else -> {
                    if (isTikTokFeed) {
                        moveTo(w * 0.5f, h * 0.80f)
                        lineTo(w * 0.5f, h * 0.18f)
                    } else {
                        moveTo(w * 0.5f, h * 0.74f)
                        lineTo(w * 0.5f, h * 0.26f)
                    }
                }
            }
        }
    }

    fun performSwipe(direction: String): Boolean {
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(buildSwipePath(direction), 0L, 300L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    suspend fun performSwipeSuspend(
        direction: String,
        durationMs: Long = 260L,
        isTikTokFeed: Boolean = false
    ): Boolean = withTimeoutOrNull(durationMs + 1200L) {
        suspendCancellableCoroutine { cont ->
            val path = buildSwipePath(direction, isTikTokFeed)
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(140L, 600L)))
                .build()
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    } ?: false

    suspend fun performTikTokSwipe(next: Boolean = true): Boolean =
        performSwipeSuspend(direction = if (next) "down" else "up", durationMs = 230L, isTikTokFeed = true)

    fun performScrollDown(): Boolean = performSwipe("down")
    fun performScrollUp(): Boolean = performSwipe("up")

    fun performTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 70L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun chooseEditable(targetHint: String?): AccessibilityNodeInfo? {
        val root = getActiveRoot() ?: return null
        val editables = collectVisibleEditables()
        val hintClean = targetHint?.trim().orEmpty()
        return if (hintClean.isNotBlank()) {
            editables.firstOrNull { n ->
                runCatching {
                    val combined = "${n.text?.toString().orEmpty()} ${n.contentDescription?.toString().orEmpty()} ${n.hintText?.toString().orEmpty()} ${n.viewIdResourceName.orEmpty()}"
                    combined.contains(hintClean, ignoreCase = true)
                }.getOrDefault(false)
            } ?: runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: editables.firstOrNull()
        } else {
            runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: editables.lastOrNull()
        }
    }

    fun typeTextSmart(
        text: String,
        targetHint: String? = null,
        submitAction: Boolean = false
    ): Boolean {
        val chosen = chooseEditable(targetHint) ?: return false
        val typed = runCatching {
            chosen.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            chosen.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            chosen.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
        if (typed && submitAction) {
            var submitted = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                submitted = runCatching {
                    chosen.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }.getOrDefault(false)
            }
            if (!submitted) {
                clickSendButton(chosen) || clickByTextOrDesc("search") || clickByTextOrDesc("go")
            }
        }
        return typed
    }

    /**
     * Inserts text into the target field, waits briefly for apps like TikTok/WhatsApp
     * to replace the microphone icon with the Send button, then taps the final Send button.
     */
    suspend fun typeTextAndSubmit(text: String, targetHint: String? = null): Pair<Boolean, Boolean> {
        val chosen = chooseEditable(targetHint) ?: return false to false
        val typed = runCatching {
            chosen.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            chosen.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            chosen.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
        if (!typed) return false to false

        delay(450L)
        val freshEditable = chooseEditable(targetHint) ?: chosen
        var sent = clickSendButton(freshEditable)
        if (!sent) {
            delay(300L)
            sent = clickSendButton(freshEditable)
        }
        if (!sent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sent = runCatching {
                freshEditable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }.getOrDefault(false)
        }
        if (!sent) {
            sent = clickByTextOrDesc("search") || clickByTextOrDesc("go")
        }
        return true to sent
    }

    fun performTypeInFocusedField(text: String): Boolean = typeTextSmart(text)

    fun navigateHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun navigateBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotificationsShade(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun openPowerDialog(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    fun lockScreen(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        else false

    fun takeSystemScreenshot(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        else false

    companion object {
        @Volatile
        var instance: ArfinAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastScreenText = MutableStateFlow("")
        val lastScreenText: StateFlow<String> = _lastScreenText.asStateFlow()
    }
}

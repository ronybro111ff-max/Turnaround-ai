package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MayaDeepBlack
import com.example.ui.theme.MayaDeepNavy
import com.example.ui.theme.MayaElectricCyan
import com.example.ui.theme.MayaGlowBlue
import com.example.ui.theme.MayaMidNavy
import com.example.ui.theme.MayaOrbGold
import com.example.ui.theme.MayaSoftStar
import com.example.voice.VoiceState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class StarPoint(
    val xFrac: Float,
    val yFrac: Float,
    val radius: Float,
    val twinkleSpeed: Float,
    val phase: Float
)

private data class OrbitParticle(
    val angleRad: Float,
    val baseOrbitFrac: Float,
    val speed: Float,
    val size: Float,
    val alpha: Float,
    val burstSpeed: Float,
    val colorMix: Float
)

private data class IntroOrbitFeature(
    val label: String,
    val icon: ImageVector,
    val angleDeg: Float
)

/**
 * Unified Orb stage supporting the 3 selectable Orb styles in Settings -> Orb:
 *  1) "3D Companion" (holographic standing female AI companion with alive speaking motion)
 *  2) "Energy Orb" (pulsing glowing plasma sphere with 140 orbiting particles)
 *  3) "Constellation" (lotus-like glowing blue/gold neural constellation lattice)
 */
@Composable
fun OrbAvatarStage(
    orbStyle: String,
    voiceState: VoiceState,
    rmsLevel: Float,
    animationsEnabled: Boolean = true,
    particlesEnabled: Boolean = true,
    size: Dp = 204.dp,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    when (orbStyle) {
        "Energy Orb" -> MayaEnergyOrb(
            voiceState = voiceState,
            rmsLevel = rmsLevel,
            animationsEnabled = animationsEnabled,
            particlesEnabled = particlesEnabled,
            size = size,
            onClick = onClick,
            modifier = modifier
        )
        "Constellation" -> ConstellationLotusOrb(
            voiceState = voiceState,
            rmsLevel = rmsLevel,
            animationsEnabled = animationsEnabled,
            size = size,
            onClick = onClick,
            modifier = modifier
        )
        else -> Companion3DOrbAvatar(
            voiceState = voiceState,
            rmsLevel = rmsLevel,
            animationsEnabled = animationsEnabled,
            particlesEnabled = particlesEnabled,
            size = size,
            onClick = onClick,
            modifier = modifier
        )
    }
}

/**
 * Realistic 3D-style adult human AI companion avatar with natural breathing motion,
 * gentle head-tilt & shoulder sway, and smooth cross-fading between idle, waving,
 * and open-palm explaining hand-gesture poses synchronized to speech & listening.
 */
@Composable
fun Companion3DOrbAvatar(
    voiceState: VoiceState,
    rmsLevel: Float,
    animationsEnabled: Boolean = true,
    particlesEnabled: Boolean = true,
    size: Dp = 204.dp,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Cycle naturally through realistic hand-gesture poses (0 = idle, 1 = explain, 2 = wave)
    var poseIndex by remember { mutableIntStateOf(0) }
    val isSpeaking = voiceState == VoiceState.SPEAKING
    val isListening = voiceState == VoiceState.LISTENING

    LaunchedEffect(voiceState, animationsEnabled) {
        if (!animationsEnabled) {
            poseIndex = 0
            return@LaunchedEffect
        }
        while (true) {
            poseIndex = when (voiceState) {
                VoiceState.SPEAKING -> if (poseIndex == 1) 2 else 1 // alternate explaining hands & expressive gesture
                VoiceState.LISTENING -> 0
                VoiceState.PROCESSING -> 1
                VoiceState.SLEEPING -> 0
                VoiceState.IDLE -> when (poseIndex) {
                    0 -> 2
                    2 -> 1
                    else -> 0
                }
            }
            val holdMs = when (voiceState) {
                VoiceState.SPEAKING -> 1750L
                VoiceState.PROCESSING -> 2200L
                VoiceState.LISTENING -> 3000L
                else -> 2800L
            }
            delay(holdMs)
        }
    }

    val infinite = rememberInfiniteTransition(label = "companionHuman")
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "breath"
    )
    val gestureSway by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "sway"
    )
    val speakPulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 520, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "speakPulse"
    )

    val auraColor = when (voiceState) {
        VoiceState.LISTENING -> Color(0xFF00E5A0)
        VoiceState.SPEAKING -> MayaElectricCyan
        VoiceState.PROCESSING -> Color(0xFF818CF8)
        VoiceState.SLEEPING -> Color(0xFF475569)
        VoiceState.IDLE -> MayaGlowBlue
    }

    val bobY = if (!animationsEnabled) 0f else when {
        isSpeaking -> -3.5f + speakPulse * 5.5f
        isListening -> -2f + breath * 4f
        else -> -2.5f + breath * 5f
    }
    val swayX = if (!animationsEnabled) 0f else when {
        isSpeaking -> gestureSway * 3.5f
        else -> gestureSway * 1.8f
    }
    val tiltDeg = if (!animationsEnabled) 0f else when {
        isSpeaking -> gestureSway * 1.6f
        else -> gestureSway * 0.7f
    }
    val scaleFactor = if (!animationsEnabled) 1f else when {
        isSpeaking -> 1.0f + speakPulse * 0.025f + (rmsLevel.coerceIn(0f, 1f) * 0.02f)
        isListening -> 1.0f + (rmsLevel.coerceIn(0f, 1f) * 0.03f)
        else -> 0.995f + breath * 0.015f
    }

    val particles = remember {
        val rng = Random(303)
        List(28) {
            OrbitParticle(
                angleRad = (rng.nextFloat() * 2f * PI).toFloat(),
                baseOrbitFrac = 0.78f + rng.nextFloat() * 0.22f,
                speed = (0.25f + rng.nextFloat() * 0.5f) * if (rng.nextBoolean()) 1f else -1f,
                size = 1.6f + rng.nextFloat() * 2.2f,
                alpha = 0.35f + rng.nextFloat() * 0.5f,
                burstSpeed = 1f,
                colorMix = rng.nextFloat()
            )
        }
    }

    val frameHeight = size * 1.28f
    val frameWidth = size * 0.96f

    Box(
        modifier = modifier
            .width(frameWidth + 24.dp)
            .height(frameHeight + 18.dp)
            .clickable(onClick = onClick)
            .testTag("orb_3d_companion_avatar"),
        contentAlignment = Alignment.Center
    ) {
        // Subtle ambient aura & drifting particles around her
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val maxR = this.size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = if (isSpeaking) 0.42f else 0.22f),
                        MayaGlowBlue.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = maxR * 1.15f
                ),
                radius = maxR * 1.15f
            )
            if (particlesEnabled && animationsEnabled) {
                particles.forEach { pt ->
                    val a = pt.angleRad + (gestureSway * 0.18f * pt.speed)
                    val r = maxR * pt.baseOrbitFrac
                    drawCircle(
                        color = (if (pt.colorMix > 0.5f) MayaElectricCyan else MayaGlowBlue)
                            .copy(alpha = pt.alpha),
                        radius = pt.size,
                        center = Offset(cx + cos(a) * r, cy + sin(a) * r)
                    )
                }
            }
        }

        // Tall rounded portrait frame so her face AND expressive gesturing hands are clearly visible
        Box(
            modifier = Modifier
                .width(frameWidth)
                .height(frameHeight)
                .graphicsLayer {
                    translationY = bobY
                    translationX = swayX
                    scaleX = scaleFactor
                    scaleY = scaleFactor
                    rotationZ = tiltDeg
                }
                .clip(RoundedCornerShape(26.dp))
                .border(
                    width = if (isSpeaking) 2.2.dp else 1.4.dp,
                    brush = Brush.linearGradient(listOf(auraColor, MayaGlowBlue, MayaElectricCyan)),
                    shape = RoundedCornerShape(26.dp)
                )
        ) {
            androidx.compose.animation.Crossfade(
                targetState = poseIndex,
                animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
                label = "humanGestureCrossfade"
            ) { currentPose ->
                val resId = when (currentPose) {
                    1 -> R.drawable.img_human_companion_explain_1797851372500
                    2 -> R.drawable.img_human_companion_wave_1797851370209
                    else -> R.drawable.img_human_companion_idle_1797851357217
                }
                Image(
                    painter = painterResource(id = resId),
                    contentDescription = "ARFIN 3D Human Companion",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Soft bottom speaking status shimmer bar
            if (isSpeaking && animationsEnabled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, auraColor.copy(alpha = 0.25f + speakPulse * 0.25f))
                            )
                        )
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MayaDeepBlack.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
            ) {
                Text(
                    text = when (poseIndex) {
                        1 -> "কথা বলছে ও বোঝাচ্ছে"
                        2 -> "হাত নেড়ে অভিবাদন"
                        else -> if (isListening) "মনোযোগ দিয়ে শুনছে" else "প্রস্তুত আছে"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MayaElectricCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * Lotus-like radiating neural constellation orb (inspired by frames 00:13–00:26 of the video).
 */
@Composable
fun ConstellationLotusOrb(
    voiceState: VoiceState,
    rmsLevel: Float,
    animationsEnabled: Boolean = true,
    size: Dp = 216.dp,
    expansion: Float = 1f,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val nodes = remember {
        val list = mutableListOf<Triple<Float, Float, Boolean>>() // angle, radiusFrac, isGold
        val rng = Random(77)
        val rings = listOf(0.24f, 0.42f, 0.60f, 0.78f, 0.94f)
        rings.forEachIndexed { rIdx, rf ->
            val count = 12 + rIdx * 6
            for (i in 0 until count) {
                val a = (i.toFloat() / count) * (2f * PI.toFloat()) + (rIdx * 0.22f)
                val jitter = (rng.nextFloat() - 0.5f) * 0.06f
                list.add(Triple(a, (rf + jitter).coerceIn(0.18f, 0.98f), rng.nextFloat() < 0.10f))
            }
        }
        list.toList()
    }

    val infinite = rememberInfiniteTransition(label = "lotus")
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(26_000, easing = LinearEasing)),
        label = "lotusSpin"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "lotusPulse"
    )
    val activeScale = if (!animationsEnabled) 1f else when (voiceState) {
        VoiceState.LISTENING -> 0.98f + rmsLevel * 0.2f
        VoiceState.SPEAKING -> pulse * 1.04f
        else -> pulse
    }

    Box(
        modifier = modifier
            .size(size)
            .clickable(onClick = onClick)
            .testTag("constellation_lotus_orb"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val maxR = (this.size.minDimension / 2f) * expansion.coerceIn(0.05f, 1.15f)
            val rotRad = if (animationsEnabled) spinDeg * (PI.toFloat() / 180f) else 0f

            // Subtle guide ellipses
            drawCircle(
                color = MayaGlowBlue.copy(alpha = 0.18f),
                radius = maxR * 0.72f,
                style = Stroke(width = 1.2f)
            )
            drawCircle(
                color = MayaElectricCyan.copy(alpha = 0.14f),
                radius = maxR * 0.96f,
                style = Stroke(width = 1.0f)
            )

            val pts = nodes.map { (a, rf, isGold) ->
                val ra = a + rotRad * (if (rf > 0.6f) 0.35f else -0.45f)
                val r = maxR * rf * activeScale.coerceAtMost(1.06f)
                Triple(cx + cos(ra) * r, cy + sin(ra) * r, isGold)
            }

            // Delicate neural edges connecting adjacent lotus nodes
            val thresholdSq = (maxR * 0.29f) * (maxR * 0.29f)
            for (i in pts.indices) {
                val (x1, y1, g1) = pts[i]
                for (j in i + 1 until minOf(pts.size, i + 14)) {
                    val (x2, y2, _) = pts[j]
                    val dx = x1 - x2
                    val dy = y1 - y2
                    val d2 = dx * dx + dy * dy
                    if (d2 < thresholdSq) {
                        val lineAlpha = (1f - (d2 / thresholdSq)) * 0.34f
                        drawLine(
                            color = (if (g1) MayaOrbGold else MayaElectricCyan).copy(alpha = lineAlpha),
                            start = Offset(x1, y1),
                            end = Offset(x2, y2),
                            strokeWidth = 1.1f
                        )
                    }
                }
            }

            pts.forEach { (px, py, isGold) ->
                drawCircle(
                    color = (if (isGold) MayaOrbGold else MayaSoftStar).copy(alpha = if (isGold) 0.9f else 0.72f),
                    radius = if (isGold) 3.1f else 1.9f,
                    center = Offset(px, py)
                )
            }

            // Glowing luminous blue core
            val coreR = maxR * 0.22f * activeScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, MayaElectricCyan, MayaGlowBlue, Color.Transparent),
                    center = Offset(cx, cy),
                    radius = coreR * 2.1f
                ),
                radius = coreR * 2.1f,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color.White,
                radius = coreR * 0.56f,
                center = Offset(cx, cy)
            )
        }
    }
}

/**
 * Reusable Maya-inspired glowing blue energy orb with orbiting tiny blue particles,
 * pulsing core, breathing energy waves, and live reaction to VoiceState & rmsLevel.
 */
@Composable
fun MayaEnergyOrb(
    voiceState: VoiceState,
    rmsLevel: Float,
    animationsEnabled: Boolean = true,
    particlesEnabled: Boolean = true,
    size: Dp = 204.dp,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val particles = remember {
        val rng = Random(2026)
        List(140) {
            OrbitParticle(
                angleRad = (rng.nextFloat() * 2f * PI).toFloat(),
                baseOrbitFrac = 0.24f + rng.nextFloat() * 0.68f,
                speed = (0.18f + rng.nextFloat() * 0.62f) * if (rng.nextBoolean()) 1f else -1f,
                size = 1.2f + rng.nextFloat() * 2.8f,
                alpha = 0.28f + rng.nextFloat() * 0.68f,
                burstSpeed = 0.5f + rng.nextFloat() * 0.7f,
                colorMix = rng.nextFloat()
            )
        }
    }

    val infinite = rememberInfiniteTransition(label = "mayaOrb")
    val timeSec by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 62.8318f,
        animationSpec = infiniteRepeatable(tween(48_000, easing = LinearEasing)),
        label = "orbTime"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.91f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orbBreathe"
    )
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing)),
        label = "orbWave"
    )

    val coreColor = when (voiceState) {
        VoiceState.LISTENING -> Color(0xFF00E5A0)
        VoiceState.PROCESSING -> MayaElectricCyan
        VoiceState.SPEAKING -> MayaGlowBlue
        VoiceState.SLEEPING -> Color(0xFF3E5A88)
        VoiceState.IDLE -> MayaGlowBlue
    }
    val secondaryColor = when (voiceState) {
        VoiceState.LISTENING, VoiceState.SPEAKING -> MayaElectricCyan
        else -> Color(0xFF5FA8FF)
    }

    val effectiveBreathe = if (!animationsEnabled) 1f else when (voiceState) {
        VoiceState.LISTENING -> 0.98f + (rmsLevel.coerceIn(0f, 1f) * 0.24f)
        VoiceState.SPEAKING -> breathe * 1.06f
        VoiceState.PROCESSING -> 1.0f + sin(timeSec * 4f) * 0.06f
        VoiceState.SLEEPING -> 0.88f
        VoiceState.IDLE -> breathe
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("maya_energy_orb"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val maxR = this.size.minDimension / 2f
            val coreR = maxR * 0.34f * effectiveBreathe

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.42f),
                        MayaGlowBlue.copy(alpha = 0.18f),
                        MayaMidNavy.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = maxR
                ),
                radius = maxR
            )

            if (animationsEnabled && voiceState != VoiceState.SLEEPING) {
                for (w in 0 until 2) {
                    val p = (wavePhase + w * 0.5f) % 1f
                    val waveR = coreR + (maxR * 0.62f * p)
                    val waveAlpha = ((1f - p) * if (voiceState == VoiceState.SPEAKING || voiceState == VoiceState.LISTENING) 0.52f else 0.24f)
                    drawCircle(
                        color = secondaryColor.copy(alpha = waveAlpha),
                        radius = waveR,
                        style = Stroke(width = 2.2f * (1f - p) + 0.8f)
                    )
                }
            }

            drawCircle(color = MayaElectricCyan.copy(alpha = 0.22f), radius = maxR * 0.58f, style = Stroke(width = 1.6f))
            drawCircle(color = MayaGlowBlue.copy(alpha = 0.16f), radius = maxR * 0.78f, style = Stroke(width = 1.2f))

            if (animationsEnabled) {
                val arcRadius = maxR * 0.49f
                val sweepBase = if (voiceState == VoiceState.PROCESSING) 110f else 68f
                for (i in 0 until 3) {
                    val startDeg = ((timeSec * 28f * (if (i % 2 == 0) 1f else -0.75f)) + i * 120f) % 360f
                    drawArc(
                        color = (if (i == 0) MayaElectricCyan else coreColor).copy(alpha = 0.68f),
                        startAngle = startDeg,
                        sweepAngle = sweepBase,
                        useCenter = false,
                        topLeft = Offset(cx - arcRadius, cy - arcRadius),
                        size = Size(arcRadius * 2f, arcRadius * 2f),
                        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                    )
                }
            }

            if (particlesEnabled && animationsEnabled) {
                val activeBoost = when (voiceState) {
                    VoiceState.SPEAKING -> 1.12f
                    VoiceState.LISTENING -> 1.05f + rmsLevel * 0.18f
                    else -> 1.0f
                }
                particles.forEach { pt ->
                    val a = pt.angleRad + timeSec * pt.speed * 0.35f
                    val wobble = sin(timeSec * 2.2f + pt.angleRad * 3f) * maxR * 0.035f
                    val r = (maxR * pt.baseOrbitFrac * activeBoost) + wobble
                    drawCircle(
                        color = (if (pt.colorMix > 0.45f) MayaElectricCyan else MayaGlowBlue).copy(alpha = pt.alpha),
                        radius = pt.size,
                        center = Offset(cx + cos(a) * r, cy + sin(a) * r)
                    )
                }
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.96f), secondaryColor.copy(alpha = 0.92f), coreColor.copy(alpha = 0.85f), MayaMidNavy.copy(alpha = 0.65f)),
                    center = Offset(cx - coreR * 0.18f, cy - coreR * 0.18f),
                    radius = coreR * 1.15f
                ),
                radius = coreR,
                center = Offset(cx, cy)
            )
            drawCircle(color = MayaElectricCyan.copy(alpha = 0.72f), radius = coreR, style = Stroke(width = 2.0f))
        }
    }
}

/**
 * Full-screen video-inspired animated startup sequence:
 *  Stage 0: Cozy bedroom splash ("ARFIN AI • এক সেকেন্ড... লোড হচ্ছে")
 *  Stage 1: Starry space + glowing blue orb ("আলোটা ছুঁয়ে দেখো") — tap orb to wake ARFIN
 *  Stage 2: Exploding lotus constellation network ("আমি... জেগে উঠছি।" / "তুমি যা বলবে, আমি মনে রাখবো।")
 *  Stage 3: 6-7 circular orbiting capability icons (Call, WhatsApp, YouTube, Alarm, Phone, Music, Reminders)
 *  Stage 4: ARFIN AI / "তোমার AI. তোমার কণ্ঠ।" + glowing "চলো, শুরু করি →" button
 */
@Composable
fun MayaAnimatedStartupScreen(
    assistantName: String = "TURFA",
    animationsEnabled: Boolean = true,
    particlesEnabled: Boolean = true,
    onSpeakLine: (String) -> Unit = {},
    onPlayWelcomeVoice: () -> Unit = {},
    onStartupComplete: () -> Unit
) {
    var stage by remember { mutableIntStateOf(0) } // 0 cozy, 1 glowing dot, 2 awake constellation, 3 sequential orbit icons, 4 final intro
    var visibleFeatureCount by remember { mutableIntStateOf(0) }
    var activeFeatureLine by remember { mutableStateOf("") }
    var introFinished by remember { mutableStateOf(false) }

    val stars = remember {
        val rng = Random(42)
        List(100) {
            StarPoint(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                radius = 0.8f + rng.nextFloat() * 2.1f,
                twinkleSpeed = 0.8f + rng.nextFloat() * 1.8f,
                phase = rng.nextFloat() * 6.28f
            )
        }
    }

    val orbitFeatures = remember {
        listOf(
            IntroOrbitFeature("Call", Icons.Default.Call, -90f),
            IntroOrbitFeature("Message", Icons.Default.Chat, -38f),
            IntroOrbitFeature("YouTube", Icons.Default.PlayArrow, 12f),
            IntroOrbitFeature("Alarm", Icons.Default.Alarm, 64f),
            IntroOrbitFeature("Phone", Icons.Default.PhoneAndroid, 116f),
            IntroOrbitFeature("Music", Icons.Default.MusicNote, 168f),
            IntroOrbitFeature("Reminders", Icons.Default.NotificationsActive, 220f)
        )
    }
    val orbitVoiceLines = remember {
        listOf(
            "আমি তোমার হয়ে সরাসরি ফোন কল করতে পারি।",
            "মেসেজ ও হোয়াটসঅ্যাপ লিখতে ও পাঠাতে পারি।",
            "ইউটিউবে তোমার পছন্দের ভিডিও খুঁজে চালাতে পারি।",
            "সঠিক সময়ে অ্যালার্ম সেট করে দিতে পারি।",
            "ফোনের সেটিংস ও অ্যাপ কন্ট্রোল করতে পারি।",
            "তোমার পছন্দের গান ও অডিও চালাতে পারি।",
            "তোমার সব জরুরি কাজ মনে করিয়ে দিতে পারি।"
        )
    }

    val infinite = rememberInfiniteTransition(label = "startupStar")
    val starTime by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 62.83f,
        animationSpec = infiniteRepeatable(tween(52_000, easing = LinearEasing)),
        label = "startupStarTime"
    )
    val constellationExpansion by animateFloatAsState(
        targetValue = when (stage) {
            2, 3 -> 1.0f
            4 -> 0.58f
            else -> 0.28f
        },
        animationSpec = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
        label = "expansion"
    )

    // Slow, calm, cinematic auto-progression so each icon & voice line plays sequentially
    LaunchedEffect(stage) {
        when (stage) {
            0 -> {
                delay(3800L)
                stage = 1
            }
            1 -> {
                onSpeakLine("আলোটা ধীরে ধীরে জেগে উঠছে... একটু অপেক্ষা করো।")
                delay(5000L)
                stage = 2
            }
            2 -> {
                onSpeakLine("আমি... জেগে উঠছি। তুমি যা বলবে, আমি সব মনে রাখবো।")
                delay(7600L)
                visibleFeatureCount = 0
                stage = 3
            }
            3 -> {
                for (i in orbitFeatures.indices) {
                    visibleFeatureCount = i + 1
                    activeFeatureLine = orbitVoiceLines[i]
                    if (i == 0) {
                        onSpeakLine("আমি কল, মেসেজ, ইউটিউব আর অ্যালার্ম সেট করতে পারি।")
                    } else if (i == 4) {
                        onSpeakLine("ফোনের সেটিংস, গান আর জরুরি রিমাইন্ডারও আমি সামলে নেবো।")
                    }
                    delay(1250L)
                }
                delay(1800L)
                stage = 4
            }
            4 -> {
                onPlayWelcomeVoice()
                delay(4800L)
                introFinished = true
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(MayaDeepBlack, MayaDeepNavy, MayaMidNavy, MayaDeepBlack)))
            .testTag("arfin_splash_screen")
    ) {
        // Stage 0: Cozy Neon Bedroom Splash (NO tap-to-skip)
        AnimatedVisibility(visible = stage == 0, enter = fadeIn(tween(900)), exit = fadeOut(tween(1100))) {
            Box(modifier = Modifier.fillMaxSize()) {
                Image(
                    painter = painterResource(id = R.drawable.img_arfin_splash_cozy_1797850750299),
                    contentDescription = "TURFA Welcome Backdrop",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Transparent, MayaDeepBlack.copy(alpha = 0.72f), MayaDeepBlack)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 52.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${assistantName.uppercase()} AI",
                        fontSize = 38.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 6.sp,
                        color = Color.White
                    )
                    Text(
                        text = "ধীরে ধীরে শুরু হচ্ছে... অপেক্ষা করো",
                        style = MaterialTheme.typography.titleMedium,
                        color = MayaSoftStar
                    )
                }
            }
        }

        // Stages 1..4: Starry Dark Navy Slow Cinematic Intro Sequence (Unskippable until completely done)
        AnimatedVisibility(visible = stage >= 1, enter = fadeIn(tween(1000))) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Twinkling starfield canvas
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    stars.forEach { st ->
                        val tw = 0.3f + 0.7f * ((sin(starTime * st.twinkleSpeed + st.phase) + 1f) * 0.5f)
                        drawCircle(
                            color = MayaSoftStar.copy(alpha = tw * 0.72f),
                            radius = st.radius,
                            center = Offset(st.xFrac * w, st.yFrac * h)
                        )
                    }
                }

                // Center Orbital Stage + Sequential Pop-Out Capability Icons (No top speaker icon)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-30).dp)
                        .size(310.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ConstellationLotusOrb(
                        voiceState = if (stage >= 2) VoiceState.SPEAKING else VoiceState.IDLE,
                        rmsLevel = if (stage == 3) 0.55f else 0.25f,
                        animationsEnabled = animationsEnabled,
                        size = 276.dp,
                        expansion = constellationExpansion,
                        onClick = {
                            if (introFinished && stage == 4) onStartupComplete()
                        }
                    )

                    if (stage == 3) {
                        orbitFeatures.forEachIndexed { idx, feat ->
                            val rad = Math.toRadians(feat.angleDeg.toDouble())
                            val radiusDp = 122f
                            val ox = (cos(rad) * radiusDp).dp
                            val oy = (sin(rad) * radiusDp).dp
                            val isActive = idx == visibleFeatureCount - 1
                            Box(modifier = Modifier.offset(x = ox, y = oy)) {
                                AnimatedVisibility(
                                    visible = idx < visibleFeatureCount,
                                    enter = fadeIn(tween(380)) + scaleIn(
                                        initialScale = 0.2f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessLow
                                        )
                                    )
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isActive) MayaGlowBlue.copy(alpha = 0.92f) else MayaDeepNavy.copy(alpha = 0.9f),
                                            border = BorderStroke(
                                                if (isActive) 2.dp else 1.2.dp,
                                                if (isActive) MayaOrbGold else MayaElectricCyan.copy(alpha = 0.65f)
                                            ),
                                            modifier = Modifier.size(if (isActive) 48.dp else 44.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    feat.icon,
                                                    contentDescription = feat.label,
                                                    tint = if (isActive) Color.White else MayaSoftStar,
                                                    modifier = Modifier.size(if (isActive) 22.dp else 20.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = feat.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isActive) MayaOrbGold else MayaSoftStar,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Typography & Action Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (stage) {
                        1 -> {
                            Text(
                                text = "আলোটা ধীরে ধীরে জাগছে...",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MayaSoftStar,
                                textAlign = TextAlign.Center
                            )
                        }
                        2 -> {
                            Text(
                                text = "আমি... জেগে উঠছি।",
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "তুমি যা বলবে, আমি মনে রাখবো।",
                                style = MaterialTheme.typography.titleMedium,
                                color = MayaSoftStar.copy(alpha = 0.9f),
                                textAlign = TextAlign.Center
                            )
                        }
                        3 -> {
                            Text(
                                text = activeFeatureLine.ifBlank { "সব কিছু আমি এক এক করে সামলে নেবো।" },
                                style = MaterialTheme.typography.titleMedium,
                                color = MayaSoftStar,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                        else -> {
                            Text(
                                text = "${assistantName.uppercase()} AI",
                                fontSize = 36.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 5.sp,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            AnimatedVisibility(visible = introFinished, enter = fadeIn(tween(800)) + scaleIn()) {
                                Button(
                                    onClick = onStartupComplete,
                                    shape = RoundedCornerShape(28.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MayaGlowBlue,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 320.dp)
                                        .height(52.dp)
                                        .testTag("startup_continue_button")
                                ) {
                                    Text("চলো, শুরু করি", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (!introFinished) {
                                Text(
                                    text = "পরিচিতি চলছে... শেষ হলেই এগিয়ে যাবে",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MayaSoftStar.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }

                    // Bottom step progress indicator dots (exact video vibe!)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        for (dot in 1..4) {
                            Box(
                                modifier = Modifier
                                    .height(6.dp)
                                    .width(if (stage == dot) 18.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (stage == dot) MayaOrbGold
                                        else MayaSoftStar.copy(alpha = 0.28f)
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

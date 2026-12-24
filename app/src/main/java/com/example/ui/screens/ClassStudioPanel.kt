package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class ClassLessonPoint(
    val id: Long,
    val text: String,
    val done: Boolean = false
)

data class ClassStudentRow(
    val id: Long,
    val name: String,
    val present: Boolean = true
)

private const val CLASS_PREFS_NAME = "turfa_class_studio_prefs"

@Composable
fun ClassTeachingStudioSection(
    topic: String,
    onTopicChange: (String) -> Unit,
    onGenerateAiLesson: (String) -> Unit,
    onSpeakText: (String) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(CLASS_PREFS_NAME, Context.MODE_PRIVATE)
    }

    var subject by remember { mutableStateOf(prefs.getString("subject", "") ?: "") }
    var batchName by remember { mutableStateOf(prefs.getString("batch", "") ?: "") }
    var durationMinutes by remember { mutableIntStateOf(prefs.getInt("duration_min", 45)) }
    var remainingSeconds by remember { mutableIntStateOf(durationMinutes * 60) }
    var timerRunning by remember { mutableStateOf(false) }
    var fiveMinWarned by remember { mutableStateOf(false) }

    var newPointText by remember { mutableStateOf("") }
    var points by remember { mutableStateOf(loadLessonPoints(prefs.getString("points_json", null))) }

    var newStudentText by remember { mutableStateOf("") }
    var students by remember { mutableStateOf(loadStudents(prefs.getString("students_json", null))) }

    fun persistPoints(list: List<ClassLessonPoint>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("text", p.text).put("done", p.done))
        }
        prefs.edit().putString("points_json", arr.toString()).apply()
    }

    fun persistStudents(list: List<ClassStudentRow>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("present", s.present))
        }
        prefs.edit().putString("students_json", arr.toString()).apply()
    }

    LaunchedEffect(timerRunning, remainingSeconds) {
        if (!timerRunning) return@LaunchedEffect
        if (remainingSeconds <= 0) {
            timerRunning = false
            onSpeakText("ক্লাসের নির্ধারিত সময় শেষ হয়েছে। সবাইকে ধন্যবাদ!")
            return@LaunchedEffect
        }
        if (remainingSeconds == 300 && !fiveMinWarned) {
            fiveMinWarned = true
            onSpeakText("ক্লাস শেষ হতে আর ৫ মিনিট বাকি আছে।")
        }
        delay(1000L)
        remainingSeconds = (remainingSeconds - 1).coerceAtLeast(0)
    }

    val mm = (remainingSeconds / 60).toString().padStart(2, '0')
    val ss = (remainingSeconds % 60).toString().padStart(2, '0')
    val presentCount = students.count { it.present }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Class Info & AI Outline
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.CoPresent,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "ক্লাস প্রস্তুতি (Teacher Studio)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subject,
                        onValueChange = {
                            subject = it
                            prefs.edit().putString("subject", it).apply()
                        },
                        label = { Text("বিষয় (Subject)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("class_subject_input")
                    )
                    OutlinedTextField(
                        value = batchName,
                        onValueChange = {
                            batchName = it
                            prefs.edit().putString("batch", it).apply()
                        },
                        label = { Text("ক্লাস / ব্যাচ") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("class_batch_input")
                    )
                }

                OutlinedTextField(
                    value = topic,
                    onValueChange = onTopicChange,
                    label = { Text("আজকের টপিক") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("class_topic_input")
                )

                Button(
                    onClick = {
                        val query = listOf(subject, topic).filter { it.isNotBlank() }.joinToString(" - ")
                        onGenerateAiLesson(query.ifBlank { topic })
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("class_ai_outline_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("AI দিয়ে লেসন প্ল্যান বানাও", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 2. Live Class Timer
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ক্লাস টাইমার", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "$mm:$ss",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (remainingSeconds <= 300 && timerRunning) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 45, 60).forEach { mins ->
                        FilterChip(
                            selected = durationMinutes == mins,
                            onClick = {
                                durationMinutes = mins
                                timerRunning = false
                                fiveMinWarned = false
                                remainingSeconds = mins * 60
                                prefs.edit().putInt("duration_min", mins).apply()
                            },
                            label = { Text("${mins} মি.") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (remainingSeconds <= 0) remainingSeconds = durationMinutes * 60
                            timerRunning = !timerRunning
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("class_timer_toggle_button")
                    ) {
                        Icon(
                            if (timerRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (timerRunning) "বিরতি" else "শুরু করো")
                    }
                    OutlinedButton(
                        onClick = {
                            timerRunning = false
                            fiveMinWarned = false
                            remainingSeconds = durationMinutes * 60
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("class_timer_reset_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset Timer", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("রিসেট")
                    }
                }
            }
        }

        // 3. One-Tap Voice Announcements
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("ক্লাস ভয়েস অ্যানাউন্স", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val announcements = listOf(
                    "ক্লাস শুরু" to "সবাইকে স্বাগতম! আজকের ${subject.ifBlank { "ক্লাস" }} শুরু করছি।${if (topic.isNotBlank()) " আজকের বিষয়: $topic।" else ""}",
                    "মনোযোগ দাও" to "সবাই দয়া করে শান্ত হয়ে বোর্ডের দিকে মনোযোগ দাও।",
                    "৫ মিনিট বাকি" to "ক্লাস শেষ হতে আর ৫ মিনিট বাকি আছে, সবাই নোট শেষ করো।",
                    "কুইজ সময়" to "এখন প্রশ্নোত্তর পর্ব। কে উত্তর দিতে পারবে?",
                    "ক্লাস শেষ" to "আজকের ক্লাস এখানেই শেষ। সবাই ভালো থেকো!"
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    announcements.forEach { (label, spokenLine) ->
                        AssistChip(
                            onClick = { onSpeakText(spokenLine) },
                            label = { Text(label) },
                            leadingIcon = {
                                Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        // 4. Teaching Points Checklist
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "পাঠ্য পয়েন্ট চেকলিস্ট (${points.count { it.done }}/${points.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newPointText,
                        onValueChange = { newPointText = it },
                        label = { Text("নতুন পয়েন্ট যোগ করো") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("class_point_input")
                    )
                    Button(
                        onClick = {
                            val trimmed = newPointText.trim()
                            if (trimmed.isNotBlank()) {
                                val updated = points + ClassLessonPoint(System.currentTimeMillis(), trimmed)
                                points = updated
                                persistPoints(updated)
                                newPointText = ""
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("class_add_point_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Point")
                    }
                }
                points.forEach { pt ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = pt.done,
                            onCheckedChange = { checked ->
                                val updated = points.map { if (it.id == pt.id) it.copy(done = checked) else it }
                                points = updated
                                persistPoints(updated)
                            }
                        )
                        Text(
                            text = pt.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = if (pt.done) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val updated = points.filterNot { it.id == pt.id }
                                points = updated
                                persistPoints(updated)
                            }
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Remove point", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // 5. Live Roll Call / Attendance
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "হাজিরা (Roll Call)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "উপস্থিত $presentCount / ${students.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newStudentText,
                        onValueChange = { newStudentText = it },
                        label = { Text("শিক্ষার্থীর নাম / রোল") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("class_student_input")
                    )
                    Button(
                        onClick = {
                            val trimmed = newStudentText.trim()
                            if (trimmed.isNotBlank()) {
                                val updated = students + ClassStudentRow(System.currentTimeMillis(), trimmed, present = true)
                                students = updated
                                persistStudents(updated)
                                newStudentText = ""
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("class_add_student_button")
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Add Student")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (students.isEmpty()) {
                        OutlinedButton(
                            onClick = {
                                val base = System.currentTimeMillis()
                                val seeded = (1..10).map { roll ->
                                    ClassStudentRow(base + roll, "রোল $roll", present = true)
                                }
                                students = seeded
                                persistStudents(seeded)
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("class_seed_rolls_button")
                        ) {
                            Text("দ্রুত রোল ১–১০ যোগ")
                        }
                    } else {
                        TextButton(
                            onClick = {
                                val updated = students.map { it.copy(present = true) }
                                students = updated
                                persistStudents(updated)
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("সবাই উপস্থিত")
                        }
                        TextButton(
                            onClick = {
                                students = emptyList()
                                persistStudents(emptyList())
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("তালিকা মুছো")
                        }
                    }
                }

                students.forEach { st ->
                    Surface(
                        onClick = {
                            val updated = students.map { if (it.id == st.id) it.copy(present = !it.present) else it }
                            students = updated
                            persistStudents(updated)
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (st.present) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(st.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (st.present) "উপস্থিত ✓" else "অনুপস্থিত",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun loadLessonPoints(raw: String?): List<ClassLessonPoint> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            ClassLessonPoint(
                id = obj.optLong("id", i.toLong()),
                text = obj.optString("text"),
                done = obj.optBoolean("done", false)
            )
        }
    }.getOrDefault(emptyList())
}

private fun loadStudents(raw: String?): List<ClassStudentRow> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            ClassStudentRow(
                id = obj.optLong("id", i.toLong()),
                name = obj.optString("name"),
                present = obj.optBoolean("present", true)
            )
        }
    }.getOrDefault(emptyList())
}

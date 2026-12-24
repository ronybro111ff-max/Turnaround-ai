package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.ArfinThemeCatalog
import com.example.viewmodel.ArfinMainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeGalleryScreen(
    mainViewModel: ArfinMainViewModel,
    onBack: () -> Unit
) {
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val themes = remember { ArfinThemeCatalog.allThemes }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember { listOf("All", "Ocean", "Nature", "Neon", "Warm") }

    val filtered = remember(selectedCategory) {
        if (selectedCategory == "All") themes
        else themes.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        "Theme Studio (${themes.size} Themes)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "Mode: ${settings.themeMode} • Active: ${ArfinThemeCatalog.resolve(settings.accentTheme).name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("themes_back_button")) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back")
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Light / Dark / AMOLED Black Mode Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Light" to Icons.Default.WbSunny,
                    "Dark" to Icons.Default.DarkMode,
                    "Black" to Icons.Default.Contrast
                ).forEach { (mode, icon) ->
                    FilterChip(
                        selected = settings.themeMode.equals(mode, ignoreCase = true),
                        onClick = {
                            scope.launch {
                                mainViewModel.settingsStore.updateSettings { it.copy(themeMode = mode) }
                            }
                        },
                        leadingIcon = { Icon(icon, contentDescription = mode, modifier = Modifier.size(16.dp)) },
                        label = { Text(if (mode == "Black") "AMOLED Black" else mode) },
                        modifier = Modifier.weight(1f).testTag("theme_mode_${mode.lowercase()}")
                    )
                }
            }

            // Category Filters
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, maxLines = 1) },
                        modifier = Modifier.heightIn(min = 40.dp)
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(filtered, key = { it.id }) { theme ->
                val isSelected = settings.accentTheme.equals(theme.id, ignoreCase = true)
                val previewBg = when {
                    settings.themeMode.equals("Black", ignoreCase = true) -> Color(0xFF000000)
                    settings.themeMode.equals("Dark", ignoreCase = true) -> theme.bgDark
                    else -> theme.bgLight
                }
                Surface(
                    onClick = {
                        scope.launch {
                            mainViewModel.settingsStore.updateSettings { it.copy(accentTheme = theme.id) }
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (isSelected) 2.2.dp else 1.dp,
                        color = if (isSelected) theme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    ),
                    shadowElevation = if (isSelected) 6.dp else 1.dp,
                    modifier = Modifier.fillMaxWidth().testTag("theme_card_${theme.id.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(listOf(previewBg, theme.primary.copy(alpha = 0.25f)))
                                )
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(theme.primary)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(theme.secondary)
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = theme.primary,
                                    modifier = Modifier.align(Alignment.CenterEnd).size(22.dp)
                                )
                            }
                        }

                        Column {
                            Text(
                                text = theme.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = theme.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

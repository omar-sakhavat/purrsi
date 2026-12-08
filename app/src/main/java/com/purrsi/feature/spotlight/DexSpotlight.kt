package com.purrsi.feature.spotlight

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.purrsi.ui.DexIconClose
import com.purrsi.ui.DexIconGlobe
import com.purrsi.ui.DexIconMic
import com.purrsi.ui.DexIconSearch
import com.purrsi.ui.DexIconSettings
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.glass.GlassFill
import com.purrsi.ui.glass.GlassHighlight
import com.purrsi.ui.glass.GlassShadowEdge
import com.purrsi.ui.glass.GlassSurface
import com.purrsi.ui.glass.GlassTextMuted
import com.purrsi.ui.glass.GlassTextPrimary

/**
 * Purrsi Spotlight — v13.0.0
 *
 * A global command palette / search overlay. Activated from the home screen or
 * a long-press on the floating pill. Provides instant access to:
 *  - Quick AI chat prompts
 *  - Quick settings toggles
 *  - Quick actions (translate, set timer, reminder)
 *  - App shortcuts
 */

data class SpotlightAction(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: @Composable () -> Unit
)

@Composable
fun DexSpotlight(
    visible: Boolean,
    isFa: Boolean,
    onDismiss: () -> Unit,
    onPromptSent: (String) -> Unit,
    onActionSelected: (SpotlightAction) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }

    val allActions = remember(isFa) {
        listOf(
            SpotlightAction("chat", "حصلی پرسش", "با پرسی بپرس", { DexIconSearch() }),
            SpotlightAction("translate", "ترجمه", "متن را ترجمه کن", { DexIconGlobe() }),
            SpotlightAction("timer", "زمان‌بندی", "تایمر بگذار", { DexIconSearch() }),
            SpotlightAction("reminder", "یادآوری", "یادآور بگذار", { DexIconSearch() }),
            SpotlightAction("settings", "تنظیمات", "اشکالات را تغییر ده", { DexIconSettings() })
        )
    }

    val filteredActions = remember(query) {
        if (query.isBlank()) allActions
        else allActions.filter { it.title.contains(query, true) || it.subtitle.contains(query, true) }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xAA000000))
                .clickable(onClick = onDismiss)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 120.dp)
                    .clickable(onClick = {})
            ) {
                GlassSurface(
                    shape = RoundedCornerShape(28.dp),
                    elevation = 3.dp,
                    accentGlow = true,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp)
                ) {
                    // Search field
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(GlassFill)
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(listOf(GlassHighlight.copy(alpha = 0.3f), GlassShadowEdge)),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 16.dp),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = GlassTextPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(DexPurpleBright)
                    ) {
                        Text(
                            text = if (query.isBlank()) {
                                if (isFa) "برای پرسی بنویس..." else "Ask Purrsi..."
                            } else query,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (query.isBlank()) GlassTextMuted else GlassTextPrimary
                        )
                    }

                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(12.dp))

                    // Quick action shortcuts
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredActions, key = { it.id }, contentType = { "SpotlightAction" }) { action ->
                            SpotlightActionRow(
                                action = action,
                                isFa = isFa,
                                onClick = {
                                    onActionSelected(action)
                                    onDismiss()
                                }
                            )
                        }
                    }

                    // AI quick prompt
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(12.dp))
                    GlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        elevation = 1.dp,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DexPurpleBright.copy(alpha = 0.15f))
                            ) {
                                DexIconMic()
                            }
                            Text(
                                text = if (isFa) "برای پرسی بنویس..." else "Ask Purrsi...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = GlassTextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightActionRow(
    action: SpotlightAction,
    isFa: Boolean,
    onClick: () -> Unit
) {
    GlassSurface(
        shape = RoundedCornerShape(16.dp),
        elevation = 1.dp,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(DexPurpleBright.copy(alpha = 0.12f))
                    .clickable(onClick = onClick)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    action.icon()
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = action.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GlassTextPrimary
                )
                Text(
                    text = action.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = GlassTextMuted
                )
            }
        }
    }
}

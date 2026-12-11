package com.purrsi.ui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexStroke

@Composable
internal fun CompactClassicToolbar(
    isFa: Boolean,
    hasAnyKey: Boolean,
    mainTab: Int,
    hubDot: Boolean,
    onVoice: () -> Unit,
    onChat: () -> Unit,
    onHub: () -> Unit,
    onSearch: () -> Unit,
    onClipboard: () -> Unit,
    onSettings: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            PixelPurrsiMark(size = 18.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (isFa) "پرسی" else "Purrsi",
                color = DexTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(7.dp))
            Box(
                Modifier.size(6.dp).clip(CircleShape)
                    .background(if (hasAnyKey) DexTealDot else DexTextMuted.copy(alpha = 0.45f))
            )
            Spacer(Modifier.weight(1f))
            CompactClassicToolbarAction(if (isFa) "جستجو" else "Spotlight", onSearch) {
                com.purrsi.ui.DexIconSearch(size = 17.dp, tint = DexTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            CompactClassicToolbarAction(if (isFa) "کپی هوشمند" else "Clipboard", onClipboard) {
                com.purrsi.ui.DexIconCopy(size = 17.dp, tint = DexTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            CompactClassicToolbarAction(if (isFa) "تنظیمات" else "Settings", onSettings) {
                DexIconSettings(size = 17.dp, tint = DexTextPrimary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .clip(dexShape(11.dp))
                .background(DexSurface)
                .border(dexStroke(), DexBorder, dexShape(11.dp))
                .padding(3.dp)
        ) {
            ModeSegmentButton(
                label = if (isFa) "صدا" else "Voice",
                selected = mainTab == 0,
                modifier = Modifier.weight(1f),
                onClick = onVoice
            )
            ModeSegmentButton(
                label = if (isFa) "گفتگو" else "Chat",
                selected = mainTab == 1,
                modifier = Modifier.weight(1f),
                onClick = onChat
            )
            ModeSegmentButton(
                label = if (isFa) "میز کار" else "Hub",
                selected = mainTab == 2,
                showDot = hubDot,
                modifier = Modifier.weight(1f),
                onClick = onHub
            )
        }
    }
}

@Composable
internal fun CompactClassicToolbarAction(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
            .clip(dexShape(10.dp))
            .background(DexSurface)
            .border(dexStroke(), DexBorder, dexShape(10.dp))
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick)
    ) { icon() }
}

@Composable
internal fun ModeSegmentButton(
    label: String,
    selected: Boolean,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(dexShape(9.dp))
            .background(
                if (selected) {
                    Brush.verticalGradient(listOf(dexSurf(Color(0xFF281E3B)), dexSurf(Color(0xFF1C1829))))
                } else {
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                }
            )
            .border(
                width = 1.dp,
                color = if (selected) DexPurpleGlow.copy(alpha = 0.65f) else Color.Transparent,
                shape = dexShape(9.dp)
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected) dexInk() else DexTextMuted,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
        if (showDot) {
            Spacer(modifier = Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (selected) DexTealDot else Color(0xFFF59E0B))
            )
        }
    }
}

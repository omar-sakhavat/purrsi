package com.purrsi.ui

import com.purrsi.ui.skin.dexShape
import com.purrsi.ui.skin.dexPill
import com.purrsi.ui.skin.dexStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purrsi.data.CompanionVitality
import com.purrsi.data.PurrsiAccessory
import com.purrsi.data.PurrsiPose
import com.purrsi.live.LiveState

private enum class StudioCategory(val labelFa: String, val labelEn: String) {
    ALL("همه", "All"),
    WORK("کار و تمرکز", "Work"),
    FUN("تحرک و انرژی", "Moves"),
    CHILL("روزمره", "Chill");

    fun localized(isFa: Boolean): String = if (isFa) labelFa else labelEn
}

private data class StudioPoseEntry(
    val pose: PurrsiPose,
    val category: StudioCategory,
    val accent: Color
)

private val CuratedStudioPoses = listOf(
    // CHILL (6)
    StudioPoseEntry(PurrsiPose.COFFEE, StudioCategory.CHILL, Color(0xFFF59E0B)),
    StudioPoseEntry(PurrsiPose.GLASSES, StudioCategory.CHILL, Color(0xFF2DD4BF)),
    StudioPoseEntry(PurrsiPose.SIT, StudioCategory.CHILL, Color(0xFF34D399)),
    StudioPoseEntry(PurrsiPose.SLEEP, StudioCategory.CHILL, Color(0xFF818CF8)),
    StudioPoseEntry(PurrsiPose.PHONE, StudioCategory.CHILL, Color(0xFF60A5FA)),
    StudioPoseEntry(PurrsiPose.WALK, StudioCategory.CHILL, Color(0xFF22D3EE)),
    // WORK (6)
    StudioPoseEntry(PurrsiPose.LAPTOP, StudioCategory.WORK, Color(0xFF8B5CF6)),
    StudioPoseEntry(PurrsiPose.READING, StudioCategory.WORK, Color(0xFF38BDF8)),
    StudioPoseEntry(PurrsiPose.IDEA, StudioCategory.WORK, Color(0xFFFBBF24)),
    StudioPoseEntry(PurrsiPose.CLIPBOARD, StudioCategory.WORK, Color(0xFFA78BFA)),
    StudioPoseEntry(PurrsiPose.POINTER, StudioCategory.WORK, Color(0xFFFB923C)),
    StudioPoseEntry(PurrsiPose.WAVE, StudioCategory.WORK, Color(0xFF4ADE80)),
    // FUN (6)
    StudioPoseEntry(PurrsiPose.DANCE, StudioCategory.FUN, Color(0xFFEC4899)),
    StudioPoseEntry(PurrsiPose.BACKFLIP, StudioCategory.FUN, Color(0xFFF43F5E)),
    StudioPoseEntry(PurrsiPose.SIU, StudioCategory.FUN, Color(0xFF10B981)),
    StudioPoseEntry(PurrsiPose.JUTSU, StudioCategory.FUN, Color(0xFFC084FC)),
    StudioPoseEntry(PurrsiPose.LANDING, StudioCategory.FUN, Color(0xFFF97316)),
    StudioPoseEntry(PurrsiPose.LASER, StudioCategory.FUN, Color(0xFFEF4444))
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurrsiStudioSheet(
    activePose: PurrsiPose,
    accessory: PurrsiAccessory,
    beatSync: Boolean,
    vitality: CompanionVitality,
    isFa: Boolean,
    onSelectPose: (PurrsiPose) -> Unit,
    onSelectAccessory: (PurrsiAccessory) -> Unit,
    onToggleBeatSync: (Boolean) -> Unit,
    onGiveCoffee: () -> Unit,
    onPatHead: () -> Unit,
    onOpenThemes: () -> Unit = {},
    onClose: () -> Unit
) {
    val dexWin = com.purrsi.ui.LocalDexWindow.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Poses, 1 = Style & Care
    var selectedCategory by remember { mutableStateOf(StudioCategory.ALL) }
    var previewPose by remember(activePose) { mutableStateOf(activePose) }

    val filteredPoses = remember(selectedCategory) {
        if (selectedCategory == StudioCategory.ALL) {
            CuratedStudioPoses
        } else {
            CuratedStudioPoses.filter { it.category == selectedCategory }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                // v14.5: capped width on a tablet, same look on a phone.
                .widthIn(max = dexWin.sheetMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(DexCard, DexBgBlack)
                    )
                )
                .border(
                    width = 1.dp,
                    color = dexInk().copy(alpha = 0.12f),
                    shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(horizontal = dexWin.sheetPadding, vertical = 14.dp)
        ) {
            // Drag Handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(dexInk().copy(alpha = 0.18f))
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Header Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isFa) "استودیوی پرسی" else "Purrsi Studio",
                        color = DexTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isFa) {
                            "وضعیت: ${vitality.moodFa} · سطح همراهی ${DexBidi.num(vitality.level, true)}"
                        } else {
                            "Mood: ${vitality.moodEn} · Companion Lv.${vitality.level}"
                        },
                        color = DexTextMuted,
                        fontSize = 11.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(dexShape(10.dp))
                        .background(DexPurple.copy(alpha = 0.22f))
                        .border(dexStroke(), DexPurpleBright.copy(alpha = 0.6f), dexShape(10.dp))
                        .clickable(onClick = onOpenThemes)
                        .padding(horizontal = 10.dp)
                ) {
                    DexIconSparkle(size = 13.dp, tint = DexPurpleGlow)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(if (isFa) "تم‌ها" else "Themes", color = DexTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(dexShape(10.dp))
                        .background(DexCard)
                        .border(dexStroke(), DexBorder, dexShape(10.dp))
                        .clickable(onClick = onClose)
                ) {
                    DexIconClose(size = 13.dp, tint = DexTextPrimary)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Live Preview & Vitality Hero Card
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(dexSurf(Color(0xFF1E192B)), dexSurf(Color(0xFF15151E)))
                        )
                    )
                    .border(dexStroke(), DexPurple.copy(alpha = 0.38f), dexShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(74.dp)
                        .clip(dexShape(16.dp))
                        .background(dexSurf(Color(0xFF101017)))
                        .border(dexStroke(), dexInk().copy(alpha = 0.08f), dexShape(16.dp))
                ) {
                    RealPurrsiSprite(
                        pose = previewPose,
                        liveState = LiveState.IDLE,
                        amplitude = 0f,
                        isLoadingChat = false,
                        sizeDp = 64.dp,
                        accessory = accessory,
                        beatSyncActive = beatSync
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = previewPose.localized(isFa),
                            color = dexInk(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isFa) {
                                "${DexBidi.num(vitality.energy, true)}٪ انرژی"
                            } else {
                                "${vitality.energy}% Energy"
                            },
                            color = DexTealDot,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(7.dp))

                    // Smooth Energy Bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(dexInk().copy(alpha = 0.09f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((vitality.energy / 100f).coerceIn(0.08f, 1f))
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(DexPurpleBright, DexTealDot)
                                    )
                                )
                        )
                    }

                    Spacer(modifier = Modifier.height(9.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(dexShape(9.dp))
                                .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                                .border(dexStroke(), Color(0xFFF59E0B).copy(alpha = 0.45f), dexShape(9.dp))
                                .clickable {
                                    previewPose = PurrsiPose.COFFEE
                                    onGiveCoffee()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            DexIconCoffee(size = 13.dp, tint = Color(0xFFFBBF24))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isFa) "قهوه" else "Coffee",
                                color = Color(0xFFFDE68A),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(dexShape(9.dp))
                                .background(DexPurple.copy(alpha = 0.18f))
                                .border(dexStroke(), DexPurple.copy(alpha = 0.48f), dexShape(9.dp))
                                .clickable {
                                    previewPose = PurrsiPose.WAVE
                                    onPatHead()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            DexIconHeart(size = 12.dp, tint = DexPurpleGlow)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isFa) "نوازش" else "Pat",
                                color = dexInk(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2-Tab Segmented Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dexShape(12.dp))
                    .background(DexSurface)
                    .border(dexStroke(), DexBorder, dexShape(12.dp))
                    .padding(3.dp)
            ) {
                StudioTabButton(
                    label = if (isFa) "حرکت‌ها (۱۸)" else "Poses (18)",
                    selected = selectedTab == 0,
                    modifier = Modifier.weight(1f),
                    onClick = { selectedTab = 0 }
                )
                StudioTabButton(
                    label = if (isFa) "ظاهر و ریتم" else "Style & Beat",
                    selected = selectedTab == 1,
                    modifier = Modifier.weight(1f),
                    onClick = { selectedTab = 1 }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // v14.3.7: with a large system font, three pose chips per row left no room for the label.
            val bigFont = LocalDensity.current.fontScale >= 1.3f

            if (selectedTab == 0) {
                // Category Filter Chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    StudioCategory.entries.forEach { cat ->
                        val active = selectedCategory == cat
                        Box(
                            modifier = Modifier
                                .clip(dexShape(9.dp))
                                .background(if (active) DexPurple.copy(alpha = 0.24f) else DexSurface)
                                .border(
                                    1.dp,
                                    if (active) DexPurpleGlow else DexBorder,
                                    dexShape(9.dp)
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = cat.localized(isFa),
                                color = if (active) dexInk() else DexTextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = if (bigFont) 2 else 3,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        filteredPoses.forEach { entry ->
                            val isSelected = previewPose == entry.pose
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clip(dexShape(12.dp))
                                    .background(
                                        if (isSelected) entry.accent.copy(alpha = 0.18f) else DexSurface
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) entry.accent else DexBorder,
                                        shape = dexShape(12.dp)
                                    )
                                    .clickable {
                                        previewPose = entry.pose
                                        onSelectPose(entry.pose)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(entry.accent)
                                )
                                Spacer(modifier = Modifier.width(7.dp))
                                Text(
                                    text = entry.pose.localized(isFa),
                                    color = if (isSelected) dexInk() else DexTextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (isFa) "لوازم جانبی سه‌بعدی" else "3D Accessories",
                        color = DexTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PurrsiAccessory.entries.forEach { item ->
                            val active = accessory == item
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(dexShape(13.dp))
                                    .background(if (active) DexPurple.copy(alpha = 0.22f) else DexSurface)
                                    .border(
                                        1.dp,
                                        if (active) DexPurpleGlow else DexBorder,
                                        dexShape(13.dp)
                                    )
                                    .clickable { onSelectAccessory(item) }
                                    .padding(horizontal = 12.dp)
                            ) {
                                DexIconCrown(
                                    size = 14.dp,
                                    tint = if (active) Color(0xFFFBBF24) else DexTextMuted
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = item.localized(isFa),
                                    color = if (active) dexInk() else DexTextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (active) {
                                    DexIconCheck(size = 13.dp, tint = DexTealDot)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Music Beat-Sync Card
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(dexShape(14.dp))
                            .background(DexSurface)
                            .border(
                                1.dp,
                                if (beatSync) DexTealDot.copy(alpha = 0.65f) else DexBorder,
                                dexShape(14.dp)
                            )
                            .clickable { onToggleBeatSync(!beatSync) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        DexIconMusicNote(
                            size = 16.dp,
                            tint = if (beatSync) DexTealDot else DexPurpleGlow
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isFa) "هماهنگی زنده با ریتم موزیک" else "Live Music Beat-Sync",
                                color = DexTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isFa) {
                                    "وقتی آهنگی در گوشی پخش شود، پرسی با ضرب‌آهنگ حرکت می‌کند."
                                } else {
                                    "Purrsi subtly grooves whenever media is playing on your phone."
                                },
                                color = DexTextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(dexShape(8.dp))
                                .background(if (beatSync) DexTealDot.copy(alpha = 0.20f) else DexCard)
                                .border(
                                    1.dp,
                                    if (beatSync) DexTealDot else DexBorder,
                                    dexShape(8.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (beatSync) {
                                    if (isFa) "فعال" else "ON"
                                } else {
                                    if (isFa) "غیرفعال" else "OFF"
                                },
                                color = if (beatSync) DexTealDot else DexTextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTabButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(dexShape(9.dp))
            .background(if (selected) DexCard else Color.Transparent)
            .border(
                1.dp,
                if (selected) DexPurple.copy(alpha = 0.65f) else Color.Transparent,
                dexShape(9.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (selected) dexInk() else DexTextMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

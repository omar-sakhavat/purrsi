package com.purrsi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.purrsi.ui.rememberDexClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.UiLanguage
import com.purrsi.live.GeminiChatClient
import com.purrsi.ui.DexBgBlack
import com.purrsi.ui.DexBorder
import com.purrsi.ui.DexCard
import com.purrsi.ui.DexIconCheck
import com.purrsi.ui.DexIconClose
import com.purrsi.ui.DexIconCopy
import com.purrsi.ui.DexIconSend
import com.purrsi.ui.DexIconSparkle
import com.purrsi.ui.DexPurple
import com.purrsi.ui.DexPurpleBright
import com.purrsi.ui.DexPurpleGlow
import com.purrsi.ui.DexSurface
import com.purrsi.ui.DexTealDot
import com.purrsi.ui.DexTextMuted
import com.purrsi.ui.DexTextPrimary
import com.purrsi.ui.DexTheme
import com.purrsi.ui.PixelPurrsiMark
import com.purrsi.ui.dexFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * OS-Wide Translucent AI Quick-Action Sheet (v12.0):
 * - Appears directly inside Android's system text selection popup (`ACTION_PROCESS_TEXT` -> «پرسی»)
 *   across Chrome, Telegram, Notes, PDF readers, and messaging apps.
 * - Appears inside Android's system Share Sheet (`ACTION_SEND` for plain text, URLs, and shared images).
 * - Supports 1-tap Translate, Summarize, Polish/Rewrite, Save to Quick Notes, Image OCR/Analysis,
 *   and direct in-place text replacement when invoked from an editable text field!
 */
class DexQuickActionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val action = intent?.action.orEmpty()
        val isProcessText = action == Intent.ACTION_PROCESS_TEXT
        val isReadOnly = if (isProcessText) {
            intent?.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true) ?: true
        } else {
            true
        }

        val incomingText = when (action) {
            Intent.ACTION_PROCESS_TEXT -> intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
            Intent.ACTION_SEND -> {
                val extraTxt = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                if (subject.isNotBlank() && !extraTxt.contains(subject)) "$subject\n$extraTxt".trim() else extraTxt
            }
            // v14.3.6 security: the debug text extra only works in emulator-QA builds
            else -> if (BuildConfig.DEX_QA_TRUST_EXTERNAL) intent?.getStringExtra("test_text")?.trim().orEmpty() else ""
        }

        val sharedImageUri: Uri? = if (action == Intent.ACTION_SEND && intent?.type?.startsWith("image/") == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } else {
            null
        }?.takeIf { com.purrsi.core.DexLaunchGuard.isSafeSharedUri(it, packageName) } // v14.3.6: no own/private files

        val isFa = PurrsiPreferences.getUiLanguage(this) == UiLanguage.FA

        setContent {
            DexTheme(isFa = isFa) {
                DexQuickActionSheetScreen(
                    initialText = incomingText,
                    sharedImageUri = sharedImageUri,
                    canReplaceSelection = isProcessText && !isReadOnly,
                    isFa = isFa,
                    onReplaceSelection = { replacement ->
                        val resIntent = Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, replacement)
                        setResult(Activity.RESULT_OK, resIntent)
                        finish()
                    },
                    onOpenInMainApp = { promptToOpen ->
                        val launch = com.purrsi.core.DexLaunchGuard.sign(this, Intent(this, MainActivity::class.java)).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra("open_tab", 1)
                            if (promptToOpen.isNotBlank()) {
                                putExtra("prefill_prompt", promptToOpen)
                            }
                        }
                        startActivity(launch)
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    // If the activity is already alive (e.g. in the back stack) and a new
    // ACTION_PROCESS_TEXT / ACTION_SEND intent arrives, recreate so the new
    // text is picked up in onCreate instead of being ignored.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DexQuickActionSheetScreen(
    initialText: String,
    sharedImageUri: Uri?,
    canReplaceSelection: Boolean,
    isFa: Boolean,
    onReplaceSelection: (String) -> Unit,
    onOpenInMainApp: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = rememberDexClipboard()
    val scope = rememberCoroutineScope()

    var imageBase64 by remember { mutableStateOf<String?>(null) }
    var isEncodingImg by remember { mutableStateOf(sharedImageUri != null) }
    var customQuestion by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var activeActionTitle by remember { mutableStateOf<String?>(null) }
    var aiResultText by remember { mutableStateOf<String?>(null) }
    var savedNoteDone by remember { mutableStateOf(false) }

    LaunchedEffect(sharedImageUri) {
        if (sharedImageUri != null) {
            isEncodingImg = true
            imageBase64 = withContext(Dispatchers.IO) {
                encodeSharedImageUri(context, sharedImageUri)
            }
            isEncodingImg = false
        }
    }

    fun executeQuickAi(actionLabel: String, instructionPrompt: String) {
        if (isLoading) return
        val apiKey = PurrsiPreferences.getApiKey(context)
        if (apiKey.isBlank() && PurrsiPreferences.getNoVpnAltKey(context).isBlank()) {
            aiResultText = if (isFa) {
                "برای پردازش هوش مصنوعی، ابتدا کلید API جمنای را در تنظیمات پرسی ثبت کنید."
            } else {
                "Please add your Gemini API key inside Purrsi Settings first."
            }
            return
        }
        isLoading = true
        activeActionTitle = actionLabel
        scope.launch {
            val res = GeminiChatClient.runQuickPrompt(
                context = context,
                prompt = instructionPrompt,
                imageBase64Jpeg = imageBase64,
                enableWebGrounding = initialText.contains("http://") || initialText.contains("https://")
            )
            isLoading = false
            res.fold(
                onSuccess = { (outText, _) -> aiResultText = outText },
                onFailure = { err ->
                    aiResultText = if (isFa) {
                        "خطا در ارتباط: ${err.message?.take(120) ?: "لطفاً دوباره امتحان کنید."}"
                    } else {
                        "Request failed: ${err.message?.take(120) ?: "Please try again."}"
                    }
                }
            )
        }
    }

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .navigationBarsPadding()
                .imePadding()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF191924), Color(0xFF101016))
                    )
                )
                .border(1.dp, DexPurple.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(16.dp)
        ) {
            // Sheet Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                PixelPurrsiMark(size = 22.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isFa) "دستیار سریع پرسی" else "Purrsi Quick Action",
                        color = DexTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            sharedImageUri != null -> if (isFa) "تصویر اشتراک‌گذاری‌شده آماده تحلیل است" else "Shared image ready for analysis"
                            canReplaceSelection -> if (isFa) "متن انتخابی (با قابلیت جایگزینی مستقیم)" else "Selected text (direct replacement enabled)"
                            else -> if (isFa) "پردازش فوری متن یا لینک انتخابی" else "Instant AI tools for selected text or link"
                        },
                        color = DexTextMuted,
                        fontSize = 10.5.sp
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(DexCard)
                        .clickable { onDismiss() }
                ) {
                    DexIconClose(size = 12.dp, tint = DexTextMuted)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Source Preview Card
            if (initialText.isNotBlank() || sharedImageUri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DexBgBlack)
                        .border(1.dp, DexBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = when {
                            initialText.isNotBlank() -> initialText
                            isEncodingImg -> if (isFa) "در حال آماده‌سازی تصویر..." else "Preparing shared image..."
                            else -> if (isFa) "تصویر پیوست شد" else "Shared image attached"
                        },
                        color = DexTextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            fontFamily = dexFontFamily(isFa),
                            textDirection = TextDirection.Content
                        )
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // v13.8: "translate to…" any language (not only FA↔EN)
            var showTrLangs by remember { mutableStateOf(false) }

            // Instant 1-Tap Action Chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (sharedImageUri != null && initialText.isBlank()) {
                    QuickChipButton(
                        label = if (isFa) "تحلیل و استخراج متن" else "Analyze & Extract Text",
                        accent = true
                    ) {
                        executeQuickAi(
                            if (isFa) "تحلیل تصویر" else "Image Analysis",
                            if (isFa) "محتوای این تصویر را دقیق تحلیل کن و اگر متنی داخلش هست استخراج کن."
                            else "Analyze this image clearly and extract any visible text."
                        )
                    }
                    QuickChipButton(
                        label = if (isFa) "ترجمه متن تصویر" else "Translate Image"
                    ) {
                        executeQuickAi(
                            if (isFa) "ترجمه تصویر" else "Image Translation",
                            if (isFa) "تمام متن‌های داخل این تصویر را به فارسی روان و طبیعی ترجمه کن."
                            else "Translate all text visible inside this image into natural English."
                        )
                    }
                    QuickChipButton(
                        label = if (isFa) "توضیح ساده" else "Explain Simply"
                    ) {
                        executeQuickAi(
                            if (isFa) "توضیح ساده" else "Simple Explanation",
                            if (isFa) "موضوع این تصویر را به زبان ساده و کوتاه توضیح بده."
                            else "Explain what is shown in this image simply and concisely."
                        )
                    }
                } else {
                    QuickChipButton(
                        label = if (isFa) "ترجمه روان" else "Translate",
                        accent = true
                    ) {
                        val prompt = if (isFa) {
                            "اگر متن زیر انگلیسی یا زبان دیگر است به فارسی طبیعی و روان ترجمه کن، و اگر فارسی است به انگلیسی طبیعی ترجمه کن (فقط خود ترجمه را بنویس):\n\n$initialText"
                        } else {
                            "Translate the following text into natural, fluent English (if already English, translate to fluent Persian). Output only the translation:\n\n$initialText"
                        }
                        executeQuickAi(if (isFa) "ترجمه" else "Translate", prompt)
                    }

                    QuickChipButton(
                        label = if (showTrLangs) {
                            if (isFa) "ترجمه به… ▴" else "Translate to… ▴"
                        } else {
                            if (isFa) "ترجمه به… ▾" else "Translate to… ▾"
                        }
                    ) { showTrLangs = !showTrLangs }

                    if (showTrLangs) {
                        com.purrsi.feature.today.DexTranslatorLangs.all.forEach { lang ->
                            QuickChipButton(label = if (isFa) lang.fa else lang.en) {
                                val prompt = "Translate the following text into natural, fluent ${lang.englishName}. " +
                                    "Keep names and numbers. Output only the translation:\n\n$initialText"
                                executeQuickAi(
                                    if (isFa) "ترجمه به ${lang.fa}" else "To ${lang.en}",
                                    prompt
                                )
                            }
                        }
                    }

                    QuickChipButton(
                        label = if (isFa) "خلاصه کلیدی" else "Summarize"
                    ) {
                        val prompt = if (isFa) {
                            "نکات کلیدی متن یا لینک زیر را کوتاه، دقیق و شماره‌بندی‌شده خلاصه کن:\n\n$initialText"
                        } else {
                            "Summarize the key takeaways of the following text or URL concisely:\n\n$initialText"
                        }
                        executeQuickAi(if (isFa) "خلاصه" else "Summary", prompt)
                    }

                    QuickChipButton(
                        label = if (isFa) "ویرایش و بهینه‌سازی" else "Polish Writing"
                    ) {
                        val prompt = if (isFa) {
                            "این متن را از نظر نگارش، وضوح و لحن حرفه‌ای بازنویسی و بهتر کن (فقط نسخه نهایی بازنویسی‌شده را بده):\n\n$initialText"
                        } else {
                            "Rewrite and polish this text to be clear, natural, and well-written (return only the improved text):\n\n$initialText"
                        }
                        executeQuickAi(if (isFa) "ویرایش" else "Polish", prompt)
                    }

                    if (initialText.isNotBlank()) {
                        QuickChipButton(
                            label = if (savedNoteDone) {
                                if (isFa) "ذخیره شد" else "Saved"
                            } else {
                                if (isFa) "ذخیره در یادداشت" else "Save Note"
                            }
                        ) {
                            PurrsiPreferences.addQuickNote(context, initialText.take(220))
                            savedNoteDone = true
                            Toast.makeText(
                                context,
                                if (isFa) "در یادداشت‌های میز کار ذخیره شد" else "Saved to Quick Notes",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }

                QuickChipButton(
                    label = if (isFa) "ادامه در پرسی" else "Open in Purrsi"
                ) {
                    onOpenInMainApp(initialText)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Custom Question Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(DexSurface)
                        .border(1.dp, DexBorder, RoundedCornerShape(11.dp))
                        .padding(horizontal = 12.dp)
                ) {
                    if (customQuestion.isBlank()) {
                        Text(
                            text = if (isFa) "دستور دلخواه درباره این مورد..." else "Ask anything about this...",
                            color = DexTextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    BasicTextField(
                        value = customQuestion,
                        onValueChange = { customQuestion = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = DexTextPrimary,
                            fontSize = 12.sp,
                            fontFamily = dexFontFamily(isFa),
                            textDirection = TextDirection.Content
                        ),
                        cursorBrush = SolidColor(DexPurpleBright),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (customQuestion.isNotBlank()) {
                                    val q = customQuestion.trim()
                                    val full = if (initialText.isNotBlank()) "$q\n\n$initialText" else q
                                    executeQuickAi(q.take(20), full)
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (customQuestion.isNotBlank() && !isLoading) DexPurple else DexCard)
                        .clickable(enabled = customQuestion.isNotBlank() && !isLoading) {
                            val q = customQuestion.trim()
                            val full = if (initialText.isNotBlank()) "$q\n\n$initialText" else q
                            executeQuickAi(q.take(20), full)
                        }
                        .padding(horizontal = 13.dp)
                ) {
                    DexIconSend(size = 13.dp, tint = Color.White)
                }
            }

            // Loading or Result Area
            if (isLoading) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DexSurface)
                        .padding(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = DexPurpleGlow,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (isFa) "پرسی در حال آماده‌سازی پاسخ..." else "Purrsi is working on it...",
                        color = DexTextPrimary,
                        fontSize = 12.sp
                    )
                }
            } else if (!aiResultText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DexSurface)
                        .border(1.dp, DexPurple.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    if (!activeActionTitle.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DexIconSparkle(size = 11.dp, tint = DexPurpleGlow)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = activeActionTitle!!,
                                color = DexPurpleGlow,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 210.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = aiResultText!!,
                            color = DexTextPrimary,
                            fontSize = 12.5.sp,
                            lineHeight = 20.sp,
                            style = TextStyle(
                                fontFamily = dexFontFamily(isFa),
                                textDirection = TextDirection.Content
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(DexCard)
                                .border(1.dp, DexBorder, RoundedCornerShape(9.dp))
                                .clickable {
                                    clipboard.setText(aiResultText.orEmpty())
                                    Toast.makeText(
                                        context,
                                        if (isFa) "در کلیپ‌بورد کپی شد" else "Copied to clipboard",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            DexIconCopy(size = 11.dp, tint = DexTextPrimary)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isFa) "کپی پاسخ" else "Copy Result",
                                color = DexTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (canReplaceSelection) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(DexPurple)
                                    .clickable { aiResultText?.let { onReplaceSelection(it) } }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                DexIconCheck(size = 11.dp, tint = Color.White)
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isFa) "جایگزینی در متن" else "Replace Selection",
                                    color = Color.White,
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
}

@Composable
private fun QuickChipButton(
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (accent) DexPurple.copy(alpha = 0.24f) else DexCard)
            .border(
                1.dp,
                if (accent) DexPurpleBright else DexBorder,
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (accent) Color.White else DexTextPrimary,
            fontSize = 11.5.sp,
            fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private fun encodeSharedImageUri(context: Context, uri: Uri): String? {
    return runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val maxSide = 1024
        val ratio = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
        val scaled = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bmp
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

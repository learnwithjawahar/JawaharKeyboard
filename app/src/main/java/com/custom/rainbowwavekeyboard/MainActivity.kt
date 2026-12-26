package com.custom.rainbowwavekeyboard

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val scheme = darkColorScheme(
                primary = Color(0xFF00E5FF),
                secondary = Color(0xFFFF4081),
                tertiary = Color(0xFF7C4DFF),
                background = Color(0xFF090B15),
                surface = Color(0xFF13162A)
            )
            MaterialTheme(colorScheme = scheme) {
                StudioScreen()
            }
        }
    }
}

private fun isImeEnabled(ctx: Context): Boolean {
    val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
    return imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
}

private fun isImeSelected(ctx: Context): Boolean {
    val current = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
    return current.startsWith("${ctx.packageName}/")
}

@Composable
private fun StudioScreen() {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var settings by remember { mutableStateOf(KeyboardConfigStore.load(ctx)) }
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var updateStatus by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        WordEngine.initAsync(ctx)
        AppUpdater.checkForUpdate(ctx) { info, _ ->
            if (info != null) availableUpdate = info
        }
    }
    var enabled by remember { mutableStateOf(isImeEnabled(ctx)) }
    var selected by remember { mutableStateOf(isImeSelected(ctx)) }
    var activeTab by remember { mutableIntStateOf(0) }
    var previewText by remember { mutableStateOf("Tap keys to splash! ") }
    var previewRef by remember { mutableStateOf<RainbowKeysView?>(null) }
    var selectedColorSlot by remember { mutableIntStateOf(0) }
    var testChat by remember { mutableStateOf("") }
    var testPin by remember { mutableStateOf("") }
    var testPass by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabled = isImeEnabled(ctx)
                selected = isImeSelected(ctx)
                settings = KeyboardConfigStore.load(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Also refresh when system IME picker dialog dismisses without pausing the Activity.
    val hostView = LocalView.current
    DisposableEffect(hostView) {
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                enabled = isImeEnabled(ctx)
                selected = isImeSelected(ctx)
            }
        }
        hostView.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose { hostView.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener) }
    }

    fun updateSettings(next: KeyboardSettings) {
        settings = next
        KeyboardConfigStore.save(ctx, next)
    }
    val latestSettings by rememberUpdatedState(settings)

    val paletteBrush = remember(settings.theme, settings.customColors) {
        Brush.horizontalGradient(settings.activePalette().map { Color(it) })
    }
    val gradientLabelStyle = remember {
        TextStyle(
            color = Color.White,
            fontWeight = FontWeight.Bold,
            shadow = Shadow(color = Color(0xCC000000), offset = Offset(0f, 1.5f), blurRadius = 5f)
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090B15))
            .safeDrawingPadding(),
        color = Color(0xFF090B15)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Branded Header (Richa Infotech • Jawahar Keyboard)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_header_logo),
                    contentDescription = "Jawahar Keyboard icon",
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.2.dp, paletteBrush, RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Jawahar Keyboard",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        style = TextStyle(brush = paletteBrush)
                    )
                    Text(
                        text = "Richa Infotech • Made by Jawahar with ❤",
                        fontSize = 11.sp,
                        color = Color(0xFFB4BCD6)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(paletteBrush)
                        .clickable { previewRef?.demoSplash() }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                ) {
                    Text("Splash!", style = gradientLabelStyle, fontSize = 12.sp)
                }
            }

            // Auto-Update Banner (only appears when a newer signed release is found on update.json)
            availableUpdate?.let { upd ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF14213D))
                        .border(1.2.dp, Color(0xFF00E5FF), RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update Available: v${upd.versionName}",
                                color = Color(0xFF00E5FF),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (upd.notes.isNotEmpty()) {
                                Text(upd.notes, color = Color(0xFFD5DCF0), fontSize = 11.sp, maxLines = 2)
                            }
                        }
                        Button(
                            onClick = {
                                if (updateProgress in 0..99) return@Button
                                updateProgress = 0
                                updateStatus = "Downloading update…"
                                AppUpdater.downloadAndInstall(
                                    ctx = ctx,
                                    info = upd,
                                    onProgress = { pct -> updateProgress = pct },
                                    onNeedsPermission = {
                                        updateProgress = -1
                                        updateStatus = "Allow \"Install unknown apps\", then tap Update again"
                                        Toast.makeText(ctx, updateStatus, Toast.LENGTH_LONG).show()
                                    },
                                    onReadyToInstall = {
                                        updateProgress = -1
                                        updateStatus = "Tap Update in Android installer"
                                    },
                                    onError = { err ->
                                        updateProgress = -1
                                        updateStatus = err
                                        Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
                                    }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853))
                        ) {
                            Text(if (updateProgress in 0..99) "$updateProgress%" else "Update", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (updateProgress in 0..99) {
                        LinearProgressIndicator(
                            progress = { updateProgress / 100f },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                            color = Color(0xFF00E5FF),
                            trackColor = Color(0xFF283458)
                        )
                    } else if (updateStatus.isNotEmpty()) {
                        Text(updateStatus, color = Color(0xFF80DEEA), fontSize = 10.5.sp)
                    }
                }
            }

            // Live Keyboard Preview Card — completely transparent/blank in center when Split Mode is active!
            val isPreviewSplit = settings.splitMode == SplitMode.ON ||
                (settings.splitMode == SplitMode.AUTO_LANDSCAPE &&
                    ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .then(
                        if (isPreviewSplit) {
                            Modifier.background(Color.Transparent)
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.linearGradient(
                                        when (settings.glassPreset) {
                                            GlassPreset.LIQUID_GLASS -> listOf(Color(0xFF1F4B88), Color(0xFF2872A8), Color(0xFF425B88))
                                            GlassPreset.FROSTED_BLUR -> listOf(Color(0xFFE8EDF3), Color(0xFFD5DCE6), Color(0xFFC4CFDE))
                                            GlassPreset.GLOSSY_CRYSTAL -> listOf(Color(0xFF0E2958), Color(0xFF1D4E94), Color(0xFF091B3A))
                                            GlassPreset.MIDNIGHT_DARK_GLASS -> listOf(Color(0xFF141B2D), Color(0xFF283556), Color(0xFF0E1320))
                                            GlassPreset.CLEAN_MINIMAL -> listOf(Color(0xFF121528), Color(0xFF121528))
                                            GlassPreset.RAINBOW_WAVE_GLASS -> listOf(Color(0xFF3E63A6), Color(0xFF7B4CA8), Color(0xFF1F7FA3))
                                        }
                                    )
                                )
                                .border(
                                    if (settings.glassPreset == GlassPreset.LIQUID_GLASS) 2.dp else 1.2.dp,
                                    if (settings.glassPreset == GlassPreset.FROSTED_BLUR) Color(0x88FFFFFF) else Color(0xCCFFFFFF),
                                    RoundedCornerShape(18.dp)
                                )
                        }
                    )
            ) {
                val previewLight = !isPreviewSplit && settings.glassPreset == GlassPreset.FROSTED_BLUR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = previewText.ifEmpty { "Tap keys below to preview…" },
                        color = if (previewLight) {
                            if (previewText.isEmpty()) Color(0xAA1E3D63) else Color(0xFF1E3D63)
                        } else {
                            if (previewText.isEmpty()) Color(0xFFB8C6E6) else Color.White
                        },
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Reset",
                        color = if (previewLight) Color(0xFF235199) else Color(0xFF80DEEA),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                previewText = ""
                                previewRef?.resetColorPhase()
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(212.dp),
                    factory = { context ->
                        RainbowKeysView(context).apply {
                            this.settings = settings
                            listener = object : KeyboardActionListener {
                                override fun onCommitText(text: String) {
                                    val out = if (latestSettings.language == KeyboardLang.ENGLISH && latestSettings.fontStyle != FontStyle.NORMAL && text.length == 1 && text[0].isLetterOrDigit()) {
                                        latestSettings.fontStyle.transform(text)
                                    } else text
                                    previewText = (previewText + out).takeLast(80)
                                }
                                override fun onDeleteChar() {
                                    if (previewText.isNotEmpty()) {
                                        val last = previewText.last()
                                        val drop = if (previewText.length >= 2 && last.isLowSurrogate()) 2 else 1
                                        previewText = previewText.dropLast(drop)
                                    }
                                }
                                override fun onDeleteWord() {
                                    previewText = previewText.trimEnd().substringBeforeLast(' ', "")
                                }
                                override fun onEnter() {
                                    previewText = ""
                                }
                                override fun onMoveCursor(steps: Int) = Unit
                                override fun onOpenEmoji() {
                                    previewText = (previewText + "🌈").takeLast(80)
                                }
                                override fun onSwitchInputMethod() {
                                    runCatching {
                                        (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                                    }
                                }
                                override fun onToggleLanguage(newLang: KeyboardLang) {
                                    updateSettings(latestSettings.copy(language = newLang))
                                }
                                override fun onGlideWord(visitedChars: String) {
                                    val w = WordEngine.matchGlide(visitedChars) ?: return
                                    previewText = (previewText + "$w ").takeLast(80)
                                }
                                override fun onOneHandedChanged(mode: OneHandedMode) {
                                    updateSettings(latestSettings.copy(oneHandedMode = mode))
                                }
                            }
                            previewRef = this
                        }
                    },
                    update = { view ->
                        if (view.settings != settings) {
                            view.settings = settings
                        }
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            // Unmissable Visual Theme Gallery right on the Home Screen (Top Section!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassPreset.values().forEach { gp ->
                    val isSel = settings.glassPreset == gp
                    val cardColors = when (gp) {
                        GlassPreset.LIQUID_GLASS -> listOf(Color(0xFF3A7BD5), Color(0xFF6DD5FA), Color(0xFFBA68C8))
                        GlassPreset.FROSTED_BLUR -> listOf(Color(0xFFEFF3F8), Color(0xFFCFD8E4))
                        GlassPreset.GLOSSY_CRYSTAL -> listOf(Color(0xFF2E72D2), Color(0xFF0D2D6B))
                        GlassPreset.RAINBOW_WAVE_GLASS -> listOf(Color(0xFFFF4081), Color(0xFF00E5FF))
                        GlassPreset.MIDNIGHT_DARK_GLASS -> listOf(Color(0xFF283048), Color(0xFF0D1020))
                        GlassPreset.CLEAN_MINIMAL -> listOf(Color(0xFF1E2440), Color(0xFF13172A))
                    }
                    val cardLight = gp == GlassPreset.FROSTED_BLUR
                    Column(
                        modifier = Modifier
                            .width(136.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(cardColors))
                            .border(if (isSel) 2.2.dp else 1.dp, if (isSel) Color.White else Color(0x66FFFFFF), RoundedCornerShape(14.dp))
                            .clickable { updateSettings(settings.copy(glassPreset = gp)) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (isSel) "✓ ${gp.label}" else gp.label,
                            color = if (cardLight) Color(0xFF1E3D63) else Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                        Text(
                            text = gp.subtitle,
                            color = if (cardLight) Color(0xCC28466E) else Color(0xDDE4ECFF),
                            fontSize = 9.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Tab selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("🎨 Color Maker", "⌨ Features", "🧪 Setup & Test").forEachIndexed { idx, title ->
                    val isSel = activeTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSel) paletteBrush else Brush.horizontalGradient(listOf(Color(0xFF191D33), Color(0xFF191D33))))
                            .clickable { activeTab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            style = if (isSel) gradientLabelStyle else TextStyle(color = Color(0xFFB4BCD6), fontWeight = FontWeight.Bold),
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Scrollable tab content with smooth Crossfade transition (resets cleanly to top per tab)
            androidx.compose.animation.Crossfade(
                targetState = activeTab,
                animationSpec = androidx.compose.animation.core.tween(180),
                modifier = Modifier.weight(1f),
                label = "studio_tab"
            ) { tabIdx ->
                val perTabScroll = remember(tabIdx) { androidx.compose.foundation.ScrollState(0) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(perTabScroll)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (tabIdx) {
                        0 -> ColorMakerTab(
                            settings = settings,
                            selectedSlot = selectedColorSlot,
                            onSelectSlot = { selectedColorSlot = it },
                            onUpdate = { updateSettings(it) }
                        )
                        1 -> FeaturesTab(
                            settings = settings,
                            onUpdate = { updateSettings(it) },
                            onClearWords = {
                                KeyboardConfigStore.clearUserWords(ctx)
                                PersonalCacheStore.clear(ctx)
                                Toast.makeText(ctx, "Learned words & chat cache cleared", Toast.LENGTH_SHORT).show()
                            }
                        )
                        2 -> SetupAndTestTab(
                            enabled = enabled,
                            selected = selected,
                            testChat = testChat,
                            onTestChat = { testChat = it },
                            testPin = testPin,
                            onTestPin = { testPin = it },
                            testPass = testPass,
                            onTestPass = { testPass = it },
                            onUpdateFound = { availableUpdate = it },
                            onEnableClick = {
                                runCatching { ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                                    .onFailure { Toast.makeText(ctx, "Open Settings → Languages → Keyboard", Toast.LENGTH_SHORT).show() }
                            },
                            onSelectClick = {
                                runCatching {
                                    (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF13162A))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(text = title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun <T> ChipStrip(items: List<Pair<String, T>>, selected: T, onPick: (T) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { (label, value) ->
            val isSel = value == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSel) Color(0xFF00E5FF) else Color(0xFF1F2442))
                    .border(1.dp, if (isSel) Color.White else Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                    .clickable { onPick(value) }
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSel) Color(0xFF090B15) else Color.White
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xFFD5DCF0), fontSize = 12.5.sp)
            Text(valueText, color = Color(0xFF00E5FF), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color(0xFF00E5FF),
                inactiveTrackColor = Color(0xFF2B3156)
            )
        )
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = Color(0xFF939CBA), fontSize = 11.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF00C8FF)
            )
        )
    }
}

@Composable
private fun ColorMakerTab(
    settings: KeyboardSettings,
    selectedSlot: Int,
    onSelectSlot: (Int) -> Unit,
    onUpdate: (KeyboardSettings) -> Unit
) {
    SectionCard("Liquid Glass & Frosted Blur (iOS Style)") {
        Text("Glass Preset", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(GlassPreset.values().map { it.label to it }, settings.glassPreset) {
            onUpdate(settings.copy(glassPreset = it))
        }
        LabeledSlider("Blur Intensity", "${settings.blurStrength}%", settings.blurStrength.toFloat(), 0f..100f) {
            onUpdate(settings.copy(blurStrength = it.roundToInt()))
        }
        LabeledSlider("Frosted Opacity", "${settings.glassOpacity}%", settings.glassOpacity.toFloat(), 15f..90f) {
            onUpdate(settings.copy(glassOpacity = it.roundToInt()))
        }
        LabeledSlider("Liquid Gloss / Rim Shine", "${settings.glossIntensity}%", settings.glossIntensity.toFloat(), 0f..100f) {
            onUpdate(settings.copy(glossIntensity = it.roundToInt()))
        }
    }

    SectionCard("Animation Controls (Complete OFF Mode)") {
        ToggleRow(
            title = "Enable Animations",
            subtitle = "Turn OFF to halt every animation loop for instant zero-lag typing & battery savings",
            checked = settings.animationsEnabled
        ) { onUpdate(settings.copy(animationsEnabled = it)) }

        if (settings.animationsEnabled) {
            ToggleRow("Tap Wave / Ripple Effect", checked = settings.animWaveRipple) {
                onUpdate(settings.copy(animWaveRipple = it))
            }
            ToggleRow("Liquid Splash Wobble (Jelly)", "Underdamped spring squish on tap", settings.animLiquidWobble) {
                onUpdate(settings.copy(animLiquidWobble = it))
            }
            ToggleRow("Water Ripple Wave (Shader)", "Refractive wave expanding from touch point", settings.animWaterRipple) {
                onUpdate(settings.copy(animWaterRipple = it))
            }
            LabeledSlider("Wave / Wobble Strength", "${settings.waveStrength}%", settings.waveStrength.toFloat(), 0f..100f) {
                onUpdate(settings.copy(waveStrength = it.roundToInt()))
            }
            ToggleRow("Sparkle / Particle Effect", checked = settings.animSparkles) {
                onUpdate(settings.copy(animSparkles = it))
            }
            ToggleRow("Background Rainbow / Liquid Motion", checked = settings.animBgMotion) {
                onUpdate(settings.copy(animBgMotion = it))
            }
            ToggleRow("Key Press Pop / Glow Animation", checked = settings.animKeyPop) {
                onUpdate(settings.copy(animKeyPop = it))
            }
            LabeledSlider("Animation Speed", String.format("%.2fx", settings.animSpeed), settings.animSpeed, 0.25f..2.0f) {
                onUpdate(settings.copy(animSpeed = it))
            }
            LabeledSlider("Animation Intensity", "${settings.animIntensity}%", settings.animIntensity.toFloat(), 0f..100f) {
                onUpdate(settings.copy(animIntensity = it.roundToInt()))
            }
        }
    }

    SectionCard("Rainbow Palette (for Rainbow Glass)") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KbTheme.values().toList().chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { t ->
                        val isSel = settings.theme == t
                        val cols = if (t == KbTheme.CUSTOM_MAKER) settings.customColors else t.colors.toList()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1A1F38))
                                .border(
                                    width = if (isSel) 2.dp else 1.dp,
                                    color = if (isSel) Color.White else Color(0x28FFFFFF),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onUpdate(settings.copy(theme = t)) }
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(18.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Brush.horizontalGradient(cols.map { Color(it) }))
                            )
                            Text(
                                text = if (isSel) "✓ ${t.label}" else t.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    SectionCard("Custom Color Maker (अपना रेनबो बनाओ)") {
        val slots = settings.customColors
        val safeSlot = selectedSlot.coerceIn(0, (slots.size - 1).coerceAtLeast(0))
        val slotColor = slots[safeSlot]
        val hsv = remember(slotColor) { RainbowColorEngine.colorToHsv(slotColor) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            slots.forEachIndexed { idx, col ->
                val isSel = idx == safeSlot
                Box(
                    modifier = Modifier
                        .size(if (isSel) 42.dp else 34.dp)
                        .clip(CircleShape)
                        .background(Color(col))
                        .border(if (isSel) 3.dp else 1.dp, Color.White, CircleShape)
                        .clickable {
                            onSelectSlot(idx)
                            if (settings.theme != KbTheme.CUSTOM_MAKER) {
                                onUpdate(settings.copy(theme = KbTheme.CUSTOM_MAKER))
                            }
                        }
                )
            }
        }

        // Visual rainbow Hue bar preview above slider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                            Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000)
                        )
                    )
                )
        )

        fun updateSlot(h: Float, s: Float, v: Float) {
            val updated = slots.toMutableList()
            updated[safeSlot] = RainbowColorEngine.hsvToColor(h, s, v)
            onUpdate(settings.copy(theme = KbTheme.CUSTOM_MAKER, customColors = updated))
        }

        LabeledSlider("Hue", "${hsv[0].roundToInt()}°", hsv[0], 0f..360f) { updateSlot(it, hsv[1], hsv[2]) }
        LabeledSlider("Saturation", "${(hsv[1] * 100).roundToInt()}%", hsv[1], 0f..1f) { updateSlot(hsv[0], it, hsv[2]) }
        LabeledSlider("Brightness", "${(hsv[2] * 100).roundToInt()}%", hsv[2], 0.25f..1f) { updateSlot(hsv[0], hsv[1], it) }
    }

    SectionCard("Wave & Water Splash Effects") {
        Text("Wave Pattern", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(WaveStyle.values().map { it.label to it }, settings.waveStyle) {
            onUpdate(settings.copy(waveStyle = it))
        }

        Text("Key Color Mode", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(KeyColorMode.values().map { it.label to it }, settings.keyColorMode) {
            onUpdate(settings.copy(keyColorMode = it))
        }

        Text("Click Splash Style", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(SplashStyle.values().map { it.label to it }, settings.splashStyle) {
            onUpdate(settings.copy(splashStyle = it))
        }

        ToggleRow(
            title = "Tap Changes Color",
            subtitle = "हर क्लिक पर कीबोर्ड और वॉटर स्प्लैश का रंग बदलता रहे",
            checked = settings.tapColorShift
        ) { onUpdate(settings.copy(tapColorShift = it)) }

        if (settings.tapColorShift) {
            LabeledSlider("Color Shift per Click", "${settings.tapShiftStep.roundToInt()}°", settings.tapShiftStep, 8f..80f) {
                onUpdate(settings.copy(tapShiftStep = it))
            }
        }

        ToggleRow(
            title = "Every Key Distinct Color",
            subtitle = "हर कीबोर्ड बटन का अलग-अलग रेनबो रंग",
            checked = settings.distinctKeyColors
        ) { onUpdate(settings.copy(distinctKeyColors = it)) }

        LabeledSlider("Wave Speed", String.format("%.1fx", settings.waveSpeed), settings.waveSpeed, 0f..2.4f) {
            onUpdate(settings.copy(waveSpeed = it))
        }
        LabeledSlider("Splash Intensity", String.format("%.1fx", settings.splashIntensity), settings.splashIntensity, 0.4f..1.6f) {
            onUpdate(settings.copy(splashIntensity = it))
        }
        LabeledSlider("Key Corner Roundness", "${settings.keyCornerRadiusDp.roundToInt()} dp", settings.keyCornerRadiusDp, 2f..18f) {
            onUpdate(settings.copy(keyCornerRadiusDp = it))
        }
    }
}

@Composable
private fun FeaturesTab(
    settings: KeyboardSettings,
    onUpdate: (KeyboardSettings) -> Unit,
    onClearWords: () -> Unit
) {
    SectionCard("Language, Dialect & Layout") {
        Text("Keyboard Mode (EN / Hinglish / हिन्दी)", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(KeyboardLang.values().map { it.label to it }, settings.language) {
            onUpdate(settings.copy(language = it))
        }
        Text("English Dictionary", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(EnglishDialect.values().map { it.label to it }, settings.englishDialect) {
            onUpdate(settings.copy(englishDialect = it))
        }
        Text("Fancy Font Style (WhatsApp / Insta)", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(FontStyle.values().map { "${it.label} (${it.preview})" to it }, settings.fontStyle) {
            onUpdate(settings.copy(fontStyle = it))
        }
        Text("Split Keyboard (Landscape / Gaming)", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(SplitMode.values().map { it.label to it }, settings.splitMode) {
            onUpdate(settings.copy(splitMode = it))
        }
        LabeledSlider("Left Spacebar Size", "${settings.leftSplitSpacePct}%", settings.leftSplitSpacePct.toFloat(), 35f..72f) {
            onUpdate(settings.copy(leftSplitSpacePct = it.roundToInt()))
        }
        LabeledSlider("Right Spacebar Size", "${settings.rightSplitSpacePct}%", settings.rightSplitSpacePct.toFloat(), 40f..78f) {
            onUpdate(settings.copy(rightSplitSpacePct = it.roundToInt()))
        }
        Text("One-Handed Mode", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(OneHandedMode.values().map { it.label to it }, settings.oneHandedMode) {
            onUpdate(settings.copy(oneHandedMode = it))
        }
        LabeledSlider("Keyboard Height", "${settings.heightPercent}%", settings.heightPercent.toFloat(), 68f..135f) {
            onUpdate(settings.copy(heightPercent = it.roundToInt()))
        }
        ToggleRow("Number Row (1–0)", "Show dedicated digits row above QWERTY", settings.showNumberRow) {
            onUpdate(settings.copy(showNumberRow = it))
        }
    }

    SectionCard("Live Game Translator (EN / Hinglish → Urdu)") {
        val tCtx = androidx.compose.ui.platform.LocalContext.current
        var packStatus by remember { mutableStateOf("Tap below for ~20ms offline Urdu pack (~30 MB)") }
        var pairState by remember { mutableStateOf(GameTranslatorEngine.loadPair(tCtx)) }
        Text("Default Language Pair", color = Color(0xFFB4BCD6), fontSize = 11.5.sp)
        ChipStrip(TranslatePair.values().map { it.label to it }, pairState) { p ->
            pairState = p
            GameTranslatorEngine.savePair(tCtx, p)
        }
        Button(
            onClick = {
                GameTranslatorEngine.downloadModelPack(pairState) { msg ->
                    packStatus = msg
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0091EA))
        ) {
            Text("Download ${pairState.label} Offline Pack", color = Color.White, fontWeight = FontWeight.Bold)
        }
        Text(packStatus, color = Color(0xFF80DEEA), fontSize = 11.sp)
    }

    SectionCard("Gboard Smart Typing (20k EN + 12k HI)") {
        ToggleRow("Precision Touch Mode (Fix M↔N)", "Center-weighted hitboxes, edge dead-zone & micro-slide lock", settings.precisionTouchMode) {
            onUpdate(settings.copy(precisionTouchMode = it))
        }
        ToggleRow("Smart Proximity Auto-Correct", "2D QWERTY-weighted English & Hinglish typo fixes", settings.smartProximityAutoCorrect) {
            onUpdate(settings.copy(smartProximityAutoCorrect = it))
        }
        ToggleRow("Word & Emoji Suggestions", "English (US/UK) + Hinglish + Hindi Devanagari", settings.showSuggestions) {
            onUpdate(settings.copy(showSuggestions = it))
        }
        ToggleRow("Auto-Correction", "Fix typos automatically on Space (Backspace undoes)", settings.autoCorrect) {
            onUpdate(settings.copy(autoCorrect = it))
        }
        ToggleRow("Grammar & Sentence Suggestions", "\"Did you mean…?\" fixes for grammar mistakes", settings.grammarCheck) {
            onUpdate(settings.copy(grammarCheck = it))
        }
        ToggleRow("Glide / Swipe Typing", "Slide across keys for English & Hinglish (जवाहर!)", settings.glideTyping) {
            onUpdate(settings.copy(glideTyping = it))
        }
        ToggleRow("Spacebar Cursor Control", "Slide left/right on Spacebar to move cursor", settings.spaceCursorSwipe) {
            onUpdate(settings.copy(spaceCursorSwipe = it))
        }
        ToggleRow("Swipe Backspace to Delete Word", "Slide left from ⌫ to erase whole words", settings.swipeDeleteWord) {
            onUpdate(settings.copy(swipeDeleteWord = it))
        }
        ToggleRow("Auto-Capitalize", "Capitalize first letter of sentences", settings.autoCapitalize) {
            onUpdate(settings.copy(autoCapitalize = it))
        }
        ToggleRow("Double-Space Period", "Double-tap Space to insert \". \"", settings.doubleSpacePeriod) {
            onUpdate(settings.copy(doubleSpacePeriod = it))
        }
        ToggleRow("Key Popup Preview", "Show floating magnified key bubble on tap", settings.keyPopupPreview) {
            onUpdate(settings.copy(keyPopupPreview = it))
        }
    }

    SectionCard("Feedback & Privacy") {
        ToggleRow("Haptic Vibration", "Vibrate subtly on every key press", settings.hapticEnabled) {
            onUpdate(settings.copy(hapticEnabled = it))
        }
        if (settings.hapticEnabled) {
            ChipStrip(listOf("Light" to 0, "Medium" to 1, "Strong" to 2), settings.hapticStrength) {
                onUpdate(settings.copy(hapticStrength = it))
            }
        }
        ToggleRow("Key Click Sound", "Play subtle click sound on tap", settings.soundEnabled) {
            onUpdate(settings.copy(soundEnabled = it))
        }
        Button(
            onClick = onClearWords,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF281F3D)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Clear Learned Words & Cache", color = Color(0xFFFF80AB))
        }
    }

    // Personal Chat Memory & Old Chat Sync (100% private on-device cache!)
    val ctx = LocalContext.current
    var syncPaste by remember { mutableStateOf("") }
    var cacheStats by remember { mutableStateOf(PersonalCacheStore.stats()) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val (w, l) = PersonalCacheStore.syncChatText(ctx, raw)
                cacheStats = PersonalCacheStore.stats()
                Toast.makeText(ctx, "Synced $w words & $l phrase links!", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "Could not read chat file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    SectionCard("Chat Memory Sync (पुरानी बातें याद रखें)") {
        Text(
            text = "Cached: ${cacheStats.first} words • ${cacheStats.second} phrase links (100% offline & private)",
            color = Color(0xFF80DEEA),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = syncPaste,
            onValueChange = { syncPaste = it },
            label = { Text("Paste old chats / sentences to remember") },
            minLines = 2,
            maxLines = 4,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF00E5FF),
                unfocusedBorderColor = Color(0xFF333B62),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (syncPaste.isNotBlank()) {
                        val (w, l) = PersonalCacheStore.syncChatText(ctx, syncPaste)
                        syncPaste = ""
                        cacheStats = PersonalCacheStore.stats()
                        Toast.makeText(ctx, "Synced $w words & $l phrase links!", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00B0FF)),
                modifier = Modifier.weight(1f)
            ) {
                Text("Sync Text", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { filePicker.launch(arrayOf("text/plain", "*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C4DFF)),
                modifier = Modifier.weight(1f)
            ) {
                Text("Import .txt", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            text = "Export a WhatsApp chat as .txt or paste messages — the keyboard learns your exact words & sentence flow automatically.",
            color = Color(0xFF939CBA),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SetupAndTestTab(
    enabled: Boolean,
    selected: Boolean,
    testChat: String,
    onTestChat: (String) -> Unit,
    testPin: String,
    onTestPin: (String) -> Unit,
    testPass: String,
    onTestPass: (String) -> Unit,
    onUpdateFound: (UpdateInfo) -> Unit,
    onEnableClick: () -> Unit,
    onSelectClick: () -> Unit
) {
    SectionCard("Activate Jawahar Keyboard") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onEnableClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (enabled) Color(0xFF00A86B) else Color(0xFF7C4DFF)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (enabled) "✓ Enabled" else "1. Enable", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onSelectClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (selected) Color(0xFF00A86B) else Color(0xFF00B0FF)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (selected) "✓ Active" else "2. Select", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            text = when {
                enabled && selected -> "Ready! Tap any test box below to enjoy the full keyboard."
                enabled -> "Almost done! Tap \"2. Select\" and choose Jawahar Keyboard."
                else -> "Tap \"1. Enable\" and turn ON Jawahar Keyboard in Settings."
            },
            color = Color(0xFFB4BCD6),
            fontSize = 12.sp
        )
    }

    SectionCard("Test Real Keyboard Fields") {
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color(0xFF00E5FF),
            unfocusedBorderColor = Color(0xFF333B62),
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Color(0xFF00E5FF)
        )
        OutlinedTextField(
            value = testChat,
            onValueChange = onTestChat,
            label = { Text("Normal Chat / Suggestions / Glide / Voice") },
            minLines = 2,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = testPin,
            onValueChange = onTestPin,
            label = { Text("Number Field (auto numpad)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = testPass,
            onValueChange = onTestPass,
            label = { Text("Password Field (suggestions & popup OFF)") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
    }

    val ctx = LocalContext.current
    var updateUrl by remember { mutableStateOf(AppUpdater.getUpdateUrl(ctx)) }
    var checkMsg by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }

    SectionCard("App Updates (Auto-Update)") {
        Text(
            text = "Current version: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
            color = Color(0xFF80DEEA),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = updateUrl,
            onValueChange = { updateUrl = it },
            label = { Text("update.json HTTPS URL") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF00E5FF),
                unfocusedBorderColor = Color(0xFF333B62),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    AppUpdater.saveUpdateUrl(ctx, updateUrl)
                    Toast.makeText(ctx, "Update URL saved", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B3156)),
                modifier = Modifier.weight(1f)
            ) {
                Text("Save URL", color = Color.White)
            }
            Button(
                onClick = {
                    AppUpdater.saveUpdateUrl(ctx, updateUrl)
                    checking = true
                    checkMsg = "Checking…"
                    AppUpdater.checkForUpdate(ctx) { info, err ->
                        checking = false
                        checkMsg = when {
                            info != null -> "New version v${info.versionName} available! Tap Update banner above."
                            err != null -> "Check failed: $err"
                            else -> "You are on the latest version (v${BuildConfig.VERSION_NAME})."
                        }
                        if (info != null) {
                            onUpdateFound(info)
                            Toast.makeText(ctx, "Found v${info.versionName}!", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00B0FF)),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (checking) "Checking…" else "Check Update", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        if (checkMsg.isNotEmpty()) {
            Text(checkMsg, color = Color(0xFFD5DCF0), fontSize = 11.5.sp)
        }
        Text(
            text = "Android blocks completely silent self-installs on sideloaded APKs. Users allow \"Install unknown apps\" once, then updates download in-app with 1-tap Install.",
            color = Color(0xFF939CBA),
            fontSize = 11.sp
        )
    }
}

package ru.inikonoff.zerno.viewer

import android.graphics.Bitmap
import android.widget.SeekBar
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sourceforge.opencamera.R

@Composable
internal fun FilmEditor(
    item: MediaItem,
    repository: MediaRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var profile by remember { mutableStateOf(FilmProfile.SOFT_LIGHT) }
    var showMonochrome by remember { mutableStateOf(false) }
    var adjustments by remember { mutableStateOf(FilmAdjustments()) }
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var loading by remember(item.id) { mutableStateOf(true) }
    val source by produceState<Bitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { repository.loadBitmap(item, 800) }
        loading = false
    }
    val preview by produceState<Bitmap?>(null, source, profile, adjustments) {
        val original = source ?: return@produceState
        val selected = profile
        val settings = adjustments
        delay(40)
        value = withContext(Dispatchers.Default) {
            try {
                original.copy(Bitmap.Config.ARGB_8888, true)?.also { selected.apply(it, settings) }
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val photo: @Composable () -> Unit = {
            val display = if (comparing) source else preview ?: source
            Box(
                Modifier.fillMaxSize().background(Color.Black)
                    .pointerInput(item.id) {
                        detectTapGestures(onPress = {
                            comparing = true
                            try {
                                tryAwaitRelease()
                            } finally {
                                comparing = false
                            }
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (display != null) {
                    Image(display.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    BasicText(stringResource(if (loading) R.string.zerno_film_loading else R.string.zerno_film_open_failed), style = TextStyle(color = Color.White))
                }
            }
        }
        val controls: @Composable () -> Unit = {
            BasicText(
                stringResource(if (comparing) R.string.zerno_film_original else R.string.zerno_film_compare),
                style = TextStyle(color = Color.LightGray, fontSize = 12.sp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(R.string.zerno_film_color), !showMonochrome, Modifier.weight(1f)) {
                    if (!saving && showMonochrome) {
                        showMonochrome = false
                        profile = FilmProfile.SOFT_LIGHT
                    }
                }
                TextButton(stringResource(R.string.zerno_film_monochrome), showMonochrome, Modifier.weight(1f)) {
                    if (!saving && !showMonochrome) {
                        showMonochrome = true
                        profile = FilmProfile.SILVER
                    }
                }
            }
            FilmProfile.entries.filter { it.isMonochrome == showMonochrome }.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { choice ->
                        TextButton(stringResource(choice.label), choice == profile, Modifier.weight(1f)) {
                            if (!saving) profile = choice
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            FilmSlider(R.string.zerno_film_strength, adjustments.strength, 0, !saving) {
                adjustments = adjustments.copy(strength = it)
            }
            FilmSlider(R.string.zerno_film_matte, adjustments.matte, 0, !saving) {
                adjustments = adjustments.copy(matte = it)
            }
            FilmSlider(R.string.zerno_film_highlights, adjustments.highlights, 0, !saving) {
                adjustments = adjustments.copy(highlights = it)
            }
            FilmSlider(R.string.zerno_film_bokeh, adjustments.bokeh, 0, !saving) {
                adjustments = adjustments.copy(bokeh = it)
            }
            FilmSlider(R.string.zerno_film_grain, adjustments.grain, -100, !saving) {
                adjustments = adjustments.copy(grain = it)
            }
            if (profile.isMonochrome) {
                BasicText(stringResource(R.string.zerno_film_mono_filter), style = TextStyle(color = Color.White, fontSize = 13.sp))
                MonoFilter.entries.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { filter ->
                            TextButton(
                                stringResource(filter.label), filter == adjustments.monoFilter, Modifier.weight(1f),
                            ) {
                                if (!saving) adjustments = adjustments.copy(monoFilter = filter)
                            }
                        }
                    }
                }
            }
        }
        val export: @Composable () -> Unit = {
            if (saveFailed) {
                BasicText(stringResource(R.string.zerno_film_failed), style = TextStyle(color = Color.White))
            }
            TextButton(
                stringResource(if (saving) R.string.zerno_film_saving else R.string.zerno_film_save),
                primary = source != null && !saving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (source != null && !saving) {
                    val selected = profile
                    val settings = adjustments
                    saving = true
                    saveFailed = false
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { repository.saveFilmCopy(item, selected, settings) }
                        saving = false
                        if (saved) onSaved() else saveFailed = true
                    }
                }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color(0xFF1C1C1E))
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
        ) {
            val landscape = maxWidth > maxHeight
            val controlsMaxHeight = maxHeight * 0.55f
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(stringResource(R.string.zerno_film), style = TextStyle(color = Color.White, fontSize = 18.sp))
                    TextButton(stringResource(R.string.zerno_cancel), primary = false) { if (!saving) onDismiss() }
                }
                if (landscape) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { photo() }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) { controls() }
                            export()
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) { photo() }
                    Column(
                        Modifier.heightIn(max = controlsMaxHeight).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { controls() }
                    export()
                }
            }
        }
    }
}


@Composable
private fun FilmSlider(labelId: Int, value: Int, minimum: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val label = stringResource(labelId, value)
    val change by rememberUpdatedState(onChange)
    BasicText(label, style = TextStyle(color = Color.White, fontSize = 13.sp))
    AndroidView(
        factory = { context ->
            SeekBar(context).apply {
                max = 100 - minimum
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (fromUser) change(progress + minimum)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
        },
        modifier = Modifier.fillMaxWidth(),
        update = {
            it.progress = value - minimum
            it.isEnabled = enabled
            it.contentDescription = label
        },
    )
}

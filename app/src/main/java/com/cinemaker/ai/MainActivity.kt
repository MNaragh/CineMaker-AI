package com.cinemaker.ai

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1B1D25)
private val Gold = Color(0xFFE0B66D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CineMakerHome() }
    }
}

@Composable
fun CineMakerHome() {
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var environmentUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var environmentVideoUri by remember { mutableStateOf<Uri?>(null) }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var preset by remember { mutableStateOf("Epic Shot") }
    var durationSeconds by remember { mutableIntStateOf(5) }
    var notice by remember { mutableStateOf("برای ساخت کلیپ آفلاین، یک عکس انتخاب کن.") }
    var isRendering by remember { mutableStateOf(false) }
    var renderProgress by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var depthPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var depthMap by remember { mutableStateOf<Bitmap?>(null) }
    var isBuilding3d by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var backendStatus by remember { mutableStateOf("اتصال ابری هنوز پیکربندی نشده است؛ امکانات آفلاین مستقل کار می‌کنند.") }
    var isCheckingBackend by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        imageUri = it
        if (it != null) {
            notice = "عکس انتخاب شد."
            depthPhoto?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            depthMap?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            depthPhoto = null
            depthMap = null
        }
    }
    val environmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        environmentUris = uris.distinct().take(5)
        if (environmentUris.isNotEmpty()) notice = "${environmentUris.size} عکس محیط برای ساخت سکانس انتخاب شد."
    }
    val environmentVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        environmentVideoUri = uri
        if (uri != null) notice = "ویدئوی محیط انتخاب شد؛ حداکثر پنج فریم از آن وارد سکانس می‌شود."
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        audioUri = it
        if (it != null) notice = "فایل صوتی انتخاب شد."
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, secondary = Color(0xFFB88C50), background = Ink, surface = Panel,
        onPrimary = Ink, onBackground = Color(0xFFF5F1EA), onSurface = Color(0xFFF5F1EA)
    )) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("CINEMAKER", style = MaterialTheme.typography.labelLarge, color = Gold)
                        Text("AI STUDIO", style = MaterialTheme.typography.headlineMedium)
                        Text(if (page == 0) "استودیوی ساخت ویدئو" else "تبلیغات و درباره سازنده", color = Color.LightGray)
                    }
                    Text("✦", color = Gold, style = MaterialTheme.typography.displaySmall)
                }

                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("ساخت ویدئو", "تبلیغات و سازنده").forEachIndexed { index, label ->
                        val selected = page == index
                        Surface(
                            onClick = { page = index },
                            modifier = Modifier.weight(1f),
                            color = if (selected) Color(0xFF3B3021) else Panel,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(label, Modifier.padding(vertical = 13.dp, horizontal = 8.dp),
                                color = if (selected) Gold else Color.LightGray,
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                when (page) {
                    0 -> Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("پروژه جدید", style = MaterialTheme.typography.titleLarge)
                                Text("رسانه‌های پروژه را انتخاب کن", color = Color.LightGray)
                                Text("در خروجی، اگر سوژه انسانی به‌خوبی تشخیص داده شود، جداسازی خودکار سوژه و نرم‌کردن پس‌زمینه نیز به‌صورت آفلاین انجام می‌شود.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { imagePicker.launch("image/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (imageUri == null) "＋ انتخاب عکس" else "✓ عکس انتخاب شد")
                                }
                                OutlinedButton(onClick = { environmentPicker.launch("image/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (environmentUris.isEmpty()) "＋ افزودن چند عکس از محیط (حداکثر ۵ عکس)" else "✓ ${environmentUris.size} عکس محیط انتخاب شد")
                                }
                                if (environmentUris.isNotEmpty()) {
                                    Text("عکس‌ها به‌ترتیب انتخاب، به‌صورت سکانس‌های متحرک با گذار نرم وارد MP4 می‌شوند.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { environmentUris = emptyList() }) { Text("حذف عکس‌های محیط") }
                                }
                                OutlinedButton(onClick = { environmentVideoPicker.launch("video/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (environmentVideoUri == null) "＋ افزودن ویدئوی کوتاه از محیط (اختیاری)" else "✓ ویدئوی محیط انتخاب شد")
                                }
                                if (environmentVideoUri != null) {
                                    Text("تا پنج فریم کلیدی استخراج می‌شود؛ اگر صدای جداگانه انتخاب نکنی، صدای خود ویدئو هم در صورت وجود استفاده می‌شود.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { environmentVideoUri = null }) { Text("حذف ویدئوی محیط") }
                                }
                                OutlinedButton(onClick = { audioPicker.launch("audio/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (audioUri == null) "＋ انتخاب صدا (WAV / MP3 / M4A)" else "✓ صدا انتخاب شد")
                                }
                                if (audioUri != null) {
                                    Text("صدا هنگام خروجی به AAC تبدیل می‌شود.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { audioUri = null }) { Text("حذف صدا") }
                                }
                                if (imageUri != null) {
                                    OutlinedButton(
                                        enabled = !isBuilding3d,
                                        onClick = {
                                            val selected = imageUri
                                            if (selected != null) {
                                                isBuilding3d = true
                                                depthPhoto?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                depthMap?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                depthPhoto = null
                                                depthMap = null
                                                notice = "در حال تحلیل عمق عکس و ساخت مش سه‌بعدی روی گوشی…"
                                                scope.launch {
                                                    var loaded: Bitmap? = null
                                                    var photoFor3d: Bitmap? = null
                                                    try {
                                                        val decoded = withContext(Dispatchers.IO) {
                                                            context.contentResolver.openInputStream(selected).use { stream ->
                                                                requireNotNull(stream) { "عکس باز نشد." }
                                                                BitmapFactory.decodeStream(stream) ?: error("خواندن عکس ناموفق بود.")
                                                            }
                                                        }
                                                        loaded = decoded
                                                        val maxSide = maxOf(decoded.width, decoded.height)
                                                        photoFor3d = if (maxSide > 768) {
                                                            val ratio = 768f / maxSide
                                                            Bitmap.createScaledBitmap(decoded,
                                                                (decoded.width * ratio).toInt().coerceAtLeast(1),
                                                                (decoded.height * ratio).toInt().coerceAtLeast(1), true)
                                                        } else decoded
                                                        if (photoFor3d !== decoded && !decoded.isRecycled) decoded.recycle()
                                                        val estimator = DepthAnythingEstimator(context)
                                                        val estimatedDepth = try { estimator.estimate(photoFor3d!!) } finally { estimator.close() }
                                                        depthPhoto = photoFor3d
                                                        photoFor3d = null
                                                        depthMap = estimatedDepth
                                                        notice = "مدل برجسته سه‌بعدی ساخته شد؛ دوربین در پیش‌نمایش حرکت می‌کند."
                                                    } catch (error: Exception) {
                                                        photoFor3d?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                        loaded?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                        notice = "ساخت مدل سه‌بعدی ناموفق بود: " + (error.message ?: "خطای نامشخص")
                                                    } finally {
                                                        isBuilding3d = false
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isBuilding3d) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Text("ساخت مدل سه‌بعدی از عکس")
                                    }
                                }
                            }
                        }
                        if (depthPhoto != null && depthMap != null) {
                            Text("پیش‌نمایش سه‌بعدی مبتنی بر نقشه عمق", color = Gold, style = MaterialTheme.typography.titleMedium)
                            AndroidView(
                                factory = { viewContext -> DepthMeshSurfaceView(viewContext, depthPhoto!!, depthMap!!) },
                                modifier = Modifier.fillMaxWidth().height(300.dp)
                            )
                            Text("این مدل برجسته‌سازی سه‌بعدی از یک عکس است؛ بخش‌های پنهان پشت سوژه بازسازی قطعی نمی‌شوند. در خروجی MP4 نیز پارالاکس مبتنی بر نقشه عمق اعمال می‌شود؛ بااین‌حال محیط کامل سه‌بعدی و بخش‌های پنهان بازسازی نمی‌شوند.",
                                color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("اتصال هوش مصنوعی ابری", color = Gold, style = MaterialTheme.typography.titleMedium)
                                Text(backendStatus, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(
                                    enabled = !isCheckingBackend,
                                    onClick = {
                                        isCheckingBackend = true
                                        scope.launch {
                                            backendStatus = try {
                                                AiBackendClient.checkHealth()
                                            } catch (error: Exception) {
                                                "بررسی اتصال ناموفق بود: " + (error.message ?: "خطای نامشخص")
                                            } finally {
                                                isCheckingBackend = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isCheckingBackend) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    else Text("بررسی اتصال سرور")
                                }
                            }
                        }
                        Text("حرکت و سبک سینمایی", style = MaterialTheme.typography.titleLarge)
                        listOf("Indoor · Dolly In", "Indoor · Lateral Reveal", "Indoor · Soft Arc", "Indoor · Crane Rise", "Outdoor · Push Through", "Outdoor · Aerial Rise", "Outdoor · Tracking Shot", "Outdoor · Epic Pullback", "Dynamic · Vertical Chase", "Dynamic · Spiral Rise", "Dynamic · Rapid Orbit Chase", "Epic Shot", "Orbit 360°", "Drone Fly-In", "Earth Zoom-Out").forEach { item ->
                            val selected = preset == item
                            Surface(onClick = { preset = item }, color = if (selected) Color(0xFF3B3021) else Panel,
                                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(item, Modifier.weight(1f), color = if (selected) Gold else Color.White)
                                    if (selected) Text("انتخاب‌شده", color = Gold)
                                }
                            }
                        }
                        Text("مدت ویدئو", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf(5, 10, 15, 20, 30).forEach { seconds ->
                                Surface(onClick = { durationSeconds = seconds },
                                    color = if (durationSeconds == seconds) Color(0xFF3B3021) else Panel,
                                    shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                                    Text("$seconds ثانیه", Modifier.padding(vertical = 12.dp),
                                        color = if (durationSeconds == seconds) Gold else Color.White,
                                        style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                                }
                            }
                        }
                        Button(
                            enabled = imageUri != null && !isRendering,
                            onClick = {
                                val selectedImage = imageUri
                                if (selectedImage != null) {
                                    isRendering = true
                                    renderProgress = 0
                                    resultUri = null
                                    notice = "در حال آماده‌سازی رسانه‌ها…"
                                    scope.launch {
                                        try {
                                            resultUri = StillImageVideoExporter.export(
                                                context, selectedImage, durationSeconds, audioUri, preset,
                                                environmentUris, environmentVideoUri
                                            ) { progress -> renderProgress = progress.coerceIn(0, 100) }
                                            notice = "ویدئو ساخته و در پوشه Movies/CineMaker ذخیره شد."
                                        } catch (error: Exception) {
                                            notice = "ساخت ویدئو ناموفق بود: " + (error.message ?: "خطای نامشخص")
                                        } finally { isRendering = false }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp)
                        ) {
                            if (isRendering) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Text("ساخت ویدئوی MP4", style = MaterialTheme.typography.titleMedium)
                        }
                        if (isRendering) {
                            LinearProgressIndicator(
                                progress = { renderProgress / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = Gold
                            )
                            Text("پیشرفت ساخت: $renderProgress٪", color = Gold, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(notice, color = Gold)
                        resultUri?.let { uri ->
                            OutlinedButton(onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                            }, modifier = Modifier.fillMaxWidth()) { Text("پخش ویدئوی ساخته‌شده") }
                            OutlinedButton(onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "اشتراک‌گذاری ویدئو"))
                            }, modifier = Modifier.fillMaxWidth()) { Text("اشتراک‌گذاری ویدئو") }
                        }
                    }
                    else -> Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("تبلیغات", style = MaterialTheme.typography.titleLarge, color = Gold, modifier = Modifier.weight(1f))
                                    Text("🔒 قفل موقت", color = Gold, style = MaterialTheme.typography.labelMedium)
                                }
                                Text("بخش ثبت و انتشار تبلیغات در نسخه فعلی غیرفعال است. پس از آماده‌سازی پرداخت درون‌برنامه‌ای و فعال‌سازی توسط مدیر در دسترس قرار می‌گیرد.",
                                    color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                                    Text("به‌زودی فعال می‌شود")
                                }
                            }
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("درباره سازنده", style = MaterialTheme.typography.titleLarge, color = Gold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Image(painter = painterResource(id = R.drawable.creator_portrait),
                                        contentDescription = "تصویر سازنده CineMaker AI",
                                        modifier = Modifier.width(112.dp).height(148.dp).clip(RoundedCornerShape(16.dp)),
                                        contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Majid Naraghizadeh", style = MaterialTheme.typography.titleMedium)
                                        Text("بنیان‌گذار و طراح CineMaker AI", color = Gold, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Text("پژوهشگر حوزه روان‌شناسی و نویسنده چند مقاله؛ دانشجوی زبان انگلیسی و مدرس زبان؛ علاقه‌مند و ایده‌پرداز فناوری هوش مصنوعی؛ بنیان‌گذار و طراح CineMaker AI، گپینو و بازی نبرد نهایی.",
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("ارتباط: Majidnaraghi1399@gmail.com", color = Gold)
                            }
                        }
                        Text("طراحی و توسعه: Majid Naraghizadeh", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

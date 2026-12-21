package com.cinemaker.ai

import android.net.Uri
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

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
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var preset by remember { mutableStateOf("Epic Shot") }
    var durationSeconds by remember { mutableIntStateOf(5) }
    var notice by remember { mutableStateOf("برای ساخت کلیپ آفلاین، یک عکس انتخاب کن.") }
    var isRendering by remember { mutableStateOf(false) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        imageUri = it
        if (it != null) notice = "عکس انتخاب شد."
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        audioUri = it
        if (it != null) notice = "فایل صوتی انتخاب شد."
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        videoUri = it
        if (it != null) notice = "ویدئوی ورودی انتخاب شد."
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, secondary = Color(0xFFB88C50),
        background = Ink, surface = Panel,
        onPrimary = Ink, onBackground = Color(0xFFF5F1EA),
        onSurface = Color(0xFFF5F1EA)
    )) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("CINEMAKER", style = MaterialTheme.typography.labelLarge, color = Gold)
                        Text("AI STUDIO", style = MaterialTheme.typography.headlineMedium)
                        Text("استودیوی شخصی ساخت ویدئو", color = Color.LightGray)
                    }
                    Text("✦", color = Gold, style = MaterialTheme.typography.displaySmall)
                }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("پروژه جدید", style = MaterialTheme.typography.titleLarge)
                        Text("رسانه‌های پروژه را انتخاب کن", color = Color.LightGray)
                        OutlinedButton(onClick = { imagePicker.launch("image/*") }, Modifier.fillMaxWidth()) {
                            Text(if (imageUri == null) "＋ انتخاب عکس چهره" else "✓ عکس انتخاب شد")
                        }
                        OutlinedButton(onClick = { audioPicker.launch("audio/*") }, Modifier.fillMaxWidth()) {
                            Text(if (audioUri == null) "＋ انتخاب صدای واقعی" else "✓ صدا انتخاب شد")
                        }
                        OutlinedButton(onClick = { videoPicker.launch("video/*") }, Modifier.fillMaxWidth()) {
                            Text(if (videoUri == null) "＋ انتخاب ویدئوی ورودی (اختیاری)" else "✓ ویدئو انتخاب شد")
                        }
                    }
                }
                Text("حرکت و سبک سینمایی", style = MaterialTheme.typography.titleLarge)
                val presets = listOf("Epic Shot", "Orbit 360°", "Drone Fly-In", "Earth Zoom-Out")
                presets.forEach { item ->
                    val selected = preset == item
                    Surface(
                        onClick = { preset = item },
                        color = if (selected) Color(0xFF3B3021) else Panel,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(item, Modifier.weight(1f), color = if (selected) Gold else Color.White)
                            if (selected) Text("انتخاب‌شده", color = Gold)
                        }
                    }
                }
                Text("مدت ویدئو", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 20, 30).forEach { seconds ->
                        Surface(
                            onClick = { durationSeconds = seconds },
                            color = if (durationSeconds == seconds) Color(0xFF3B3021) else Panel,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "$seconds ثانیه",
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = if (durationSeconds == seconds) Gold else Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                Button(
                    enabled = imageUri != null && !isRendering,
                    onClick = {
                        val selectedImage = imageUri
                        if (selectedImage != null) {
                            isRendering = true
                            resultUri = null
                            notice = "در حال ساخت ویدئوی " + durationSeconds + " ثانیه‌ای روی گوشی…"
                            scope.launch {
                                try {
                                    resultUri = StillImageVideoExporter.export(context, selectedImage, durationSeconds, audioUri, preset)
                                    notice = "ویدئوی " + durationSeconds + " ثانیه‌ای ساخته و در پوشه Movies/CineMaker ذخیره شد."
                                } catch (error: Exception) {
                                    notice = "ساخت ویدئو ناموفق بود: " + (error.message ?: "خطای نامشخص")
                                } finally {
                                    isRendering = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (isRendering) CircularProgressIndicator(
                        modifier = Modifier.size(20.dp), strokeWidth = 2.dp
                    ) else Text("ساخت ویدئوی MP4", style = MaterialTheme.typography.titleMedium)
                }
                Text(notice, color = Gold)
                resultUri?.let { uri ->
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "video/mp4")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("پخش ویدئوی ساخته‌شده") }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("تبلیغات", style = MaterialTheme.typography.titleLarge, color = Gold, modifier = Modifier.weight(1f))
                            Text("🔒 قفل موقت", color = Gold, style = MaterialTheme.typography.labelMedium)
                        }
                        Text(
                            "بخش ثبت و انتشار تبلیغات در نسخه فعلی غیرفعال است. پس از آماده‌سازی پرداخت درون‌برنامه‌ای و فعال‌سازی توسط مدیر در دسترس قرار می‌گیرد.",
                            color = Color.LightGray,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedButton(
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("به‌زودی فعال می‌شود")
                        }
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("درباره سازنده", style = MaterialTheme.typography.titleLarge, color = Gold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.creator_portrait),
                                contentDescription = "تصویر سازنده CineMaker AI",
                                modifier = Modifier
                                    .width(112.dp)
                                    .height(148.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Majid Naraghizadeh", style = MaterialTheme.typography.titleMedium)
                                Text("بنیان‌گذار و طراح CineMaker AI", color = Gold, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(
                            "پژوهشگر حوزه روان‌شناسی و نویسنده چند مقاله؛ کارشناس توان‌بخشی سازمان بهزیستی؛ دانشجوی زبان انگلیسی و مدرس زبان؛ علاقه‌مند و ایده‌پرداز فناوری هوش مصنوعی و بنیان‌گذار و طراح CineMaker AI.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("ارتباط: Majidnaraghi1399@gmail.com", color = Gold)
                    }
                }
                Text("طراحی و توسعه: Majid Naraghizadeh", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

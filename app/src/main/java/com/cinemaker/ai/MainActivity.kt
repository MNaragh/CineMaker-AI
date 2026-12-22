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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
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

private val Ink = Color(0xFFF3F6FB)
private val Panel = Color(0xFFFFFFFF)
private val Gold = Color(0xFF247F83)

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
    var useSubjectAsActor by remember { mutableStateOf(false) }
    var environmentVideoUri by remember { mutableStateOf<Uri?>(null) }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var preset by remember { mutableStateOf("Auto · Smart Director") }
    var durationSeconds by remember { mutableIntStateOf(5) }
    var motionIntensity by remember { mutableFloatStateOf(1f) }
    var transitionStyle by remember { mutableStateOf("Crossfade") }
    var subjectScale by remember { mutableFloatStateOf(1f) }
    var subjectHorizontal by remember { mutableFloatStateOf(0.5f) }
    var subjectBottom by remember { mutableFloatStateOf(0.94f) }
    var notice by remember { mutableStateOf("برای ساخت کلیپ آفلاین، یک عکس انتخاب کن.") }
    var poseNotice by remember { mutableStateOf<String?>(null) }
    var posePoints by remember { mutableStateOf<List<ActorPosePoint>>(emptyList()) }
    var actorRig by remember { mutableStateOf<ActorRigModel?>(null) }
    var motionConstraints by remember { mutableStateOf<ActorMotionConstraints?>(null) }
    var motionStyle by remember { mutableStateOf(ActorMotionStyle.WALK) }
    var motionPreviewProgress by remember { mutableFloatStateOf(0.25f) }
    var poseAspectRatio by remember { mutableFloatStateOf(0.75f) }
    var isAnalyzingPose by remember { mutableStateOf(false) }
    var isRendering by remember { mutableStateOf(false) }
    var renderProgress by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var depthPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var depthMap by remember { mutableStateOf<Bitmap?>(null) }
    var isBuilding3d by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    var errorReportText by remember { mutableStateOf(CineMakerErrorReporter.latestText(context)) }
    val scope = rememberCoroutineScope()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        imageUri = it
        posePoints = emptyList()
        actorRig = null
        motionConstraints = null
        poseNotice = null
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

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Gold,
        onPrimary = Color.White,
        secondary = Color(0xFF7866B2),
        onSecondary = Color.White,
        background = Ink,
        surface = Panel,
        onBackground = Color(0xFF1D2940),
        onSurface = Color(0xFF1D2940),
        surfaceVariant = Color(0xFFE9EFF6),
        onSurfaceVariant = Color(0xFF64748B),
        outline = Color(0xFFD5DFEA)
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
                        Text(if (page == 0) "استودیوی ساخت ویدئو" else "تبلیغات و درباره سازنده", color = Color(0xFF64748B))
                    }
                    Text("✦", color = Gold, style = MaterialTheme.typography.displaySmall)
                }

                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("ساخت ویدئو", "تبلیغات و سازنده").forEachIndexed { index, label ->
                        val selected = page == index
                        Surface(
                            onClick = { page = index },
                            modifier = Modifier.weight(1f),
                            color = if (selected) Color(0xFFDCEFED) else Panel,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(label, Modifier.padding(vertical = 13.dp, horizontal = 8.dp),
                                color = if (selected) Color(0xFF176B70) else Color(0xFF334155),
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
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
                                Text("رسانه‌های پروژه را انتخاب کن", color = Color(0xFF526277))
                                Text("در خروجی، اگر سوژه انسانی به‌خوبی تشخیص داده شود، جداسازی خودکار سوژه و نرم‌کردن پس‌زمینه نیز به‌صورت آفلاین انجام می‌شود.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { imagePicker.launch("image/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (imageUri == null) "＋ انتخاب عکس" else "✓ عکس انتخاب شد")
                                }
                                OutlinedButton(
                                    enabled = imageUri != null && !isAnalyzingPose,
                                    onClick = {
                                        val selected = imageUri ?: return@OutlinedButton
                                        isAnalyzingPose = true
                                        poseNotice = "در حال تشخیص نقاط اسکلتی بدن به‌صورت آفلاین…"
                                        scope.launch {
                                            var actorBitmap: Bitmap? = null
                                            try {
                                                actorBitmap = withContext(Dispatchers.IO) {
                                                    context.contentResolver.openInputStream(selected).use { stream ->
                                                        requireNotNull(stream) { "عکس سوژه باز نشد." }
                                                        val decoded = BitmapFactory.decodeStream(stream)
                                                            ?: error("خواندن عکس سوژه ناموفق بود.")
                                                        poseAspectRatio = decoded.width.toFloat() / decoded.height.toFloat()
                                                        val maxSide = maxOf(decoded.width, decoded.height)
                                                        if (maxSide > 768) {
                                                            val ratio = 768f / maxSide
                                                            val scaled = Bitmap.createScaledBitmap(decoded,
                                                                (decoded.width * ratio).toInt().coerceAtLeast(1),
                                                                (decoded.height * ratio).toInt().coerceAtLeast(1), true)
                                                            if (scaled !== decoded) decoded.recycle()
                                                            scaled
                                                        } else decoded
                                                    }
                                                }
                                                val summary = withContext(Dispatchers.Default) {
                                                    ActorPoseAnalyzer(context).use { it.analyze(requireNotNull(actorBitmap)) }
                                                }
                                                posePoints = summary.points
                                                val rig = ActorRigModel.from(summary)
                                                actorRig = rig
                                                motionConstraints = ActorMotionConstraints.from(rig)
                                                poseNotice = when {
                                                    summary.isFullBodyUsable ->
                                                        "نقشهٔ تمام‌قد مناسب برای مرحلهٔ ریگ شناسایی شد: ${summary.fullBodyVisibleCount} از ۱۲ مفصل اصلی بدن قابل‌اعتماد است. این هنوز انیمیشن نیست؛ دادهٔ پایه برای ساخت حرکت است."
                                                    summary.visiblePointCount >= 12 ->
                                                        "بخشی از اسکلت شناسایی شد، اما برای ریگ تمام‌قد کافی نیست (${summary.fullBodyVisibleCount} از ۱۲ مفصل اصلی). عکس تمام‌قد با هر دو دست و پا در کادر انتخاب کن."
                                                    else ->
                                                        "تشخیص بدن ضعیف بود (${summary.visiblePointCount} نقطهٔ قابل‌اعتماد). عکس واضح‌تر و تمام‌قد با دست‌وپاهای قابل‌مشاهده انتخاب کن."
                                                }
                                            } catch (error: Exception) {
                                                val report = CineMakerErrorReporter.record(context, "تحلیل اسکلت سوژه", error, "POSE_ANALYSIS_FAILURE")
                                                errorReportText = report.asText()
                                                poseNotice = "تحلیل اسکلت ناموفق بود: " + report.userMessage + " | شناسه گزارش: " + report.id
                                            } finally {
                                                actorBitmap?.let { if (!it.isRecycled) it.recycle() }
                                                isAnalyzingPose = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isAnalyzingPose) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    else Text("تحلیل اسکلت و نقاط مفصلی سوژه")
                                }
                                poseNotice?.let {
                                    Text(it, color = Gold, style = MaterialTheme.typography.bodySmall)
                                }
                                if (posePoints.isNotEmpty()) {
                                    Text("نقشهٔ مفاصل شناسایی‌شده", color = Gold, style = MaterialTheme.typography.titleSmall)
                                    PoseSkeletonPreview(points = posePoints, aspectRatio = poseAspectRatio)
                                    actorRig?.let { rig ->
                                        Text(
                                            if (rig.isReadyForArticulation) "ریگ هندسی اولیه آماده است؛ ${rig.bones.count { it.usable }} قطعهٔ مفصلی قابل‌اعتماد شناسایی شد. حرکت محدود دوبعدی در خروجی MP4 اعمال می‌شود." else "ریگ هندسی هنوز برای حرکت ایمن آماده نیست؛ در خروجی، سوژه ثابت می‌ماند تا حرکت ساختگی و نامطمئن ایجاد نشود.",
                                            color = if (rig.isReadyForArticulation) Gold else Color(0xFF526277),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            "نسبت‌های تصویری: عرض شانه ${"%.2f".format(rig.shoulderWidth)} | تنه ${"%.2f".format(rig.torsoLength)} | پای چپ ${"%.2f".format(rig.leftLegLength)} | پای راست ${"%.2f".format(rig.rightLegLength)}",
                                            color = Color(0xFF526277),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        motionConstraints?.let { limits ->
                                            Text(
                                                if (limits.isSafeToPlan) "محدودیت‌های هندسی حرکت محاسبه شد: ${limits.joints.count { it.enabled }} مفصل و ${limits.bones.count { it.enabled }} قطعهٔ اندامی قابل استفاده‌اند. این مرحله هنوز حرکت پیکسلی تولید نمی‌کند."
                                                else (limits.disabledReason ?: "اطلاعات بدن برای برنامه‌ریزی حرکت کافی نیست."),
                                                color = if (limits.isSafeToPlan) Gold else Color(0xFF526277),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        motionConstraints?.takeIf { it.isSafeToPlan }?.let { limits ->
                                            Text("انتخاب حرکت بدن برای خروجی MP4", color = Gold, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "این انتخاب در حالت «قرار دادن سوژه در محیط» روی لایهٔ سوژه و هنگام ساخت MP4 اعمال می‌شود؛ پیش‌نمایش زیر مسیر مفصلی را نشان می‌دهد، نه کیفیت نهایی پیکسل‌ها.",
                                                color = Color(0xFF526277),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                listOf(
                                                    ActorMotionStyle.IDLE to "ایستادن",
                                                    ActorMotionStyle.WALK to "راه‌رفتن",
                                                    ActorMotionStyle.TURN to "حرکت چرخشی",
                                                    ActorMotionStyle.WAVE to "دست تکان‌دادن"
                                                ).forEach { (style, label) ->
                                                    OutlinedButton(
                                                        onClick = { motionStyle = style },
                                                        modifier = Modifier.weight(1f),
                                                        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 7.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(
                                                            contentColor = if (motionStyle == style) Color(0xFF176B70) else Color(0xFF334155),
                                                            containerColor = if (motionStyle == style) Color(0xFFDCEFED) else Color.White
                                                        )
                                                    ) { Text(label, style = MaterialTheme.typography.labelSmall) }
                                                }
                                            }
                                            Text("فاز حرکت: ${(motionPreviewProgress * 100).toInt()}٪", color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall)
                                            Slider(value = motionPreviewProgress, onValueChange = { motionPreviewProgress = it })
                                            val plannedPose = ActorMotionPlanner.poseAt(
                                                rig, limits, motionStyle, motionPreviewProgress
                                            )
                                            if (plannedPose.isUsable) {
                                                PoseSkeletonPreview(
                                                    points = plannedPose.joints.map {
                                                        ActorPosePoint(it.x, it.y, it.depth, it.confidence)
                                                    },
                                                    aspectRatio = poseAspectRatio
                                                )
                                            }
                                            Text(
                                                plannedPose.warning ?: "مسیر مفصلی آماده است.",
                                                color = Color(0xFF526277),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                                OutlinedButton(onClick = { environmentPicker.launch("image/*") }, Modifier.fillMaxWidth()) {
                                    Text(if (environmentUris.isEmpty()) "＋ افزودن چند عکس از محیط (حداکثر ۵ عکس)" else "✓ ${environmentUris.size} عکس محیط انتخاب شد")
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("قرار دادن سوژهٔ عکس اصلی در محیط", color = Gold, style = MaterialTheme.typography.titleSmall)
                                        Text("عکس اول = شخص؛ عکس‌ها و ویدئوی محیط = پس‌زمینه‌های جداگانه", color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(
                                        checked = useSubjectAsActor,
                                        onCheckedChange = { useSubjectAsActor = it },
                                        enabled = imageUri != null && (environmentUris.isNotEmpty() || environmentVideoUri != null)
                                    )
                                }
                                if (useSubjectAsActor) {
                                    Text("سوژه با جداسازی آفلاین روی محیط‌ها ترکیب می‌شود. اگر اسکلت بدن با اطمینان کافی تشخیص داده شود، حرکت محدود دوبعدی اندام‌ها در MP4 اعمال می‌شود؛ در غیر این صورت سوژه ثابت می‌ماند. این قابلیت انیمیشن سه‌بعدی یا بازسازی اندام‌های پنهان نیست.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                    Text("اندازه سوژه", style = MaterialTheme.typography.titleSmall)
                                    Slider(value = subjectScale, onValueChange = { subjectScale = it }, valueRange = 0.65f..1.25f)
                                    Text("جایگاه افقی سوژه", style = MaterialTheme.typography.titleSmall)
                                    Slider(value = subjectHorizontal, onValueChange = { subjectHorizontal = it }, valueRange = 0.2f..0.8f)
                                    Text("جایگاه عمودی سوژه", style = MaterialTheme.typography.titleSmall)
                                    Slider(value = subjectBottom, onValueChange = { subjectBottom = it }, valueRange = 0.65f..0.98f)
                                } else if (environmentUris.isNotEmpty()) {
                                    Text("عکس‌ها به‌ترتیب انتخاب، به‌صورت سکانس‌های متحرک با گذار نرم وارد MP4 می‌شوند.", color = Gold, style = MaterialTheme.typography.bodySmall)
                                }
                                if (environmentUris.isNotEmpty()) {
                                    TextButton(onClick = { environmentUris = emptyList(); useSubjectAsActor = false }) { Text("حذف عکس‌های محیط") }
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
                                                notice = "در حال تحلیل عمق عکس و ساخت پیش‌نمایش برجسته‌سازی 2.5D روی گوشی…"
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
                                                        notice = "پیش‌نمایش 2.5D آماده شد؛ حرکت دوربین روی نقشه عمق نمایش داده می‌شود."
                                                    } catch (error: Exception) {
                                                        photoFor3d?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                        loaded?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
                                                        notice = "ساخت پیش‌نمایش عمق ناموفق بود: " + (error.message ?: "خطای نامشخص")
                                                    } finally {
                                                        isBuilding3d = false
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isBuilding3d) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Text("ساخت پیش‌نمایش عمق و حرکت از عکس")
                                    }
                                }
                            }
                        }
                        if (depthPhoto != null && depthMap != null) {
                            Text("پیش‌نمایش برجسته‌سازی 2.5D مبتنی بر نقشه عمق", color = Gold, style = MaterialTheme.typography.titleMedium)
                            AndroidView(
                                factory = { viewContext -> DepthMeshSurfaceView(viewContext, depthPhoto!!, depthMap!!) },
                                modifier = Modifier.fillMaxWidth().height(300.dp)
                            )
                            Text("این پیش‌نمایش و خروجی MP4 از نقشه عمق و پارالاکس 2.5D استفاده می‌کنند. این روش حرکت لایه‌ای و اختلاف عمق را شبیه‌سازی می‌کند، اما هندسه کامل سه‌بعدی یا بخش‌های پنهان تصویر را بازسازی نمی‌کند.",
                                color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall)
                        }

                        Text("حرکت و سبک سینمایی", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "حرکت‌ها از یک یا چند تصویر ثابت ساخته می‌شوند؛ بنابراین جابه‌جایی دوربین در فضای تصویر و پارالاکس 2.5D است، نه گردش واقعی دوربین در محیط سه‌بعدی.",
                            color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall
                        )
                        listOf(
                            Triple("Auto · Smart Director", "کارکرد: بر اساس ترکیب‌بندی و نقشه عمق، یکی از حرکت‌های ملایم را خودکار انتخاب می‌کند.", "مناسب: کلیپ‌های عمومی، عکس‌های خانوادگی و زمانی که نمی‌خواهی حرکت را دستی انتخاب کنی."),
                            Triple("Indoor · Dolly In", "کارکرد: نزدیک‌شدن آرام و تدریجی قاب به سوژه.", "مناسب: پرتره، محصول، نماهای احساسی و معرفی سوژه."),
                            Triple("Indoor · Lateral Reveal", "کارکرد: حرکت افقی محدود برای آشکارشدن تدریجی بخش دیگری از قاب.", "مناسب: معماری، فضای داخلی، منظره و عکس‌های عریض."),
                            Triple("Indoor · Crane Rise", "کارکرد: بالا رفتن نرم قاب با بزرگ‌نمایی کنترل‌شده.", "مناسب: ساختمان، طبیعت، جمعیت و نماهایی که می‌خواهی حس شکوه بدهند."),
                            Triple("Outdoor · Tracking Shot", "کارکرد: حرکت افقی شبیه دنبال‌کردن سوژه؛ فقط در محدوده تصویر موجود.", "مناسب: عکس‌های ورزشی، خودرو، خیابان و سوژه‌های نزدیک به یک‌سوی قاب."),
                            Triple("Outdoor · Epic Pullback", "کارکرد: عقب‌نشینی و بازترشدن قاب برای نمایش بخش بیشتری از تصویر.", "مناسب: منظره، گروه، ساختمان و پایان‌بندی کلیپ."),
                            Triple("Drone Fly-In", "کارکرد: نزدیک‌شدن مورب و رو به پایین با حس حرکت پهپادی؛ پرواز آزاد یا تولید فضای خارج از عکس انجام نمی‌شود.", "مناسب: منظره، نمای شهری و عکس‌هایی با عمق قابل‌تشخیص."),
                            Triple("Orbit 360°", "کارکرد: قوس و چرخش محدود تصویر برای القای حرکت دورانی؛ چرخش واقعی ۳۶۰ درجه دور سوژه نیست.", "مناسب: پرتره و سوژه مرکزی با پس‌زمینه نسبتاً واضح؛ در عکس‌های شلوغ احتمال اعوجاج بیشتر است."),
                            Triple("Cinematic Push-In", "کارکرد: نزدیک‌شدن سینمایی با شتاب نرم و تأکید بر مرکز قاب.", "مناسب: چهره، جزئیات محصول، لحظه‌های احساسی و تیزر کوتاه."),
                            Triple("Whip Pan", "کارکرد: پن سریع و کوتاه افقی با حس انرژی و تغییر ناگهانی توجه.", "مناسب: کلیپ‌های پرتحرک، ورزشی و تدوین‌های ضرب‌آهنگ‌دار؛ برای پرتره آرام پیشنهاد نمی‌شود."),
                            Triple("Dynamic · Drone Chase", "کارکرد: تعقیب مورب سوژه با حرکت هم‌زمان افقی و اوج‌گیری نرم؛ همراه با پارالاکس عمق در صورت وجود نقشه عمق.", "مناسب: سوژه‌های متحرک، خودرو، مسیرهای شهری و نماهای اکشن؛ حرکت در محدوده تصویر موجود باقی می‌ماند."),
                            Triple("Aerial · Vertical Pullback", "کارکرد: دوربین هم‌زمان از سوژه فاصله می‌گیرد و ارتفاع می‌گیرد؛ قاب به‌تدریج بازتر می‌شود.", "مناسب: پایان‌بندی باشکوه، منظره، ساختمان و نمایش محیط اطراف سوژه."),
                            Triple("Dynamic · Horizontal Chase", "کارکرد: تعقیب افقی با قوس نرم و تغییر ارتفاع بسیار کم؛ مناسب دنبال‌کردن سوژه در عرض قاب.", "مناسب: ورزش، دویدن، خودرو و سوژه‌هایی که در یک مسیر افقی حرکت می‌کنند."),
                            Triple("Dynamic · Spiral Rise", "کارکرد: مسیر مارپیچی ترکیبی با اوج‌گیری و چرخش محدود دوربین؛ بدون ادعای گردش واقعی ۳۶۰ درجه.", "مناسب: نماهای حماسی و معرفی سوژه در عکس‌هایی با فضای خالی کافی پیرامون آن."),
                            Triple("Dynamic · Orbit Chase", "کارکرد: تعقیب قوسی دور سوژه با جابه‌جایی افقی و عمودی و چرخش کنترل‌شده قاب؛ شبیه‌سازی دوبعدی/۲٫۵بعدی.", "مناسب: سوژه مرکزی و عکس‌هایی با اختلاف عمق قابل تشخیص؛ جایگزین فیلم‌برداری واقعی دور سوژه نیست.")
                        ).forEach { (item, function, usage) ->
                            val selected = preset == item
                            Surface(
                                onClick = { preset = item },
                                color = if (selected) Color(0xFFE0F2F1) else Color.White,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                                border = androidx.compose.foundation.BorderStroke(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) Color(0xFF247F83) else Color(0xFFD5DFEA)
                                )
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(item, Modifier.weight(1f), color = Color(0xFF1D2940),
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                        if (selected) Text("انتخاب‌شده", color = Color(0xFF176B70),
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    }
                                    Text(function, color = Color(0xFF334155), style = MaterialTheme.typography.bodySmall)
                                    Text(usage, color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Text("نوع گذار بین صحنه‌ها", style = MaterialTheme.typography.titleLarge)
                        listOf(
                            Triple("Crossfade", "ترکیب نرم", "دو تصویر برای مدت کوتاه روی هم محو می‌شوند؛ مناسب کلیپ‌های چندعکسی و روایت آرام."),
                            Triple("Cut", "برش مستقیم", "تصویر بعدی بی‌درنگ جای قبلی را می‌گیرد؛ مناسب تدوین سریع، ورزشی و ضرب‌آهنگ‌دار."),
                            Triple("Fade to Black", "فید به سیاهی", "تصویر به سیاهی می‌رود و صحنه بعد ظاهر می‌شود؛ مناسب پایان یا جداسازی فصل‌های یک کلیپ.")
                        ).forEach { (value, label, description) ->
                            val selected = transitionStyle == value
                            Surface(
                                onClick = { transitionStyle = value },
                                color = if (selected) Color(0xFFE0F2F1) else Panel,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                border = androidx.compose.foundation.BorderStroke(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) Color(0xFF247F83) else Color(0xFFD5DFEA)
                                )
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("$label${if (selected) "  •  انتخاب‌شده" else ""}",
                                        color = Color(0xFF1D2940), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Text(description, color = Color(0xFF526277), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Text("شدت حرکت دوربین", style = MaterialTheme.typography.titleLarge)
                        Text(
                            when {
                                motionIntensity < 0.8f -> "حرکت آرام و ملایم"
                                motionIntensity > 1.2f -> "حرکت پرانرژی و چشمگیر"
                                else -> "حرکت متعادل سینمایی"
                            },
                            color = Gold,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = motionIntensity,
                            onValueChange = { motionIntensity = it },
                            valueRange = 0.5f..1.5f,
                            steps = 3
                        )
                        Text("مدت ویدئو", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf(5, 10, 15, 20, 30).forEach { seconds ->
                                Surface(onClick = { durationSeconds = seconds },
                                    color = if (durationSeconds == seconds) Color(0xFF3B3021) else Panel,
                                    shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                                    Text("$seconds ثانیه", Modifier.padding(vertical = 12.dp),
                                        color = if (durationSeconds == seconds) Color.White else Color(0xFF243247),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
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
                                    CineMakerErrorReporter.clearLatest(context)
                                    errorReportText = null
                                    notice = "در حال آماده‌سازی رسانه‌ها…"
                                    scope.launch {
                                        try {
                                            resultUri = StillImageVideoExporter.export(
                                                context, selectedImage, durationSeconds, audioUri, preset,
                                                environmentUris, environmentVideoUri,
                                                motionIntensity = motionIntensity,
                                                subjectOverEnvironment = useSubjectAsActor,
                                                transitionStyle = transitionStyle,
                                                subjectScale = subjectScale,
                                                subjectHorizontal = subjectHorizontal,
                                                subjectBottom = subjectBottom,
                                                actorMotionStyle = motionStyle
                                            ) { progress ->
                                                renderProgress = progress.coerceIn(0, 100)
                                                errorReportText = CineMakerErrorReporter.latestText(context)
                                            }
                                            notice = "ویدئو ساخته و در پوشه Movies/CineMaker ذخیره شد."
                                        } catch (error: Exception) {
                                            val savedReport = CineMakerErrorReporter.latestText(context)
                                            val reportText = savedReport ?: CineMakerErrorReporter.record(context, "ساخت و ذخیره ویدئو", error, "UI_EXPORT_FAILURE").asText()
                                            errorReportText = reportText
                                            val reportId = Regex("Report ID: ([A-F0-9]+)").find(reportText)?.groupValues?.getOrNull(1) ?: "نامشخص"
                                            notice = "ساخت ویدئو ناموفق بود: " + (error.message ?: "علت نامشخص") + " | شناسه گزارش: " + reportId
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
                        errorReportText?.let { report ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1F0)),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("گزارش خطای اخیر", color = Color(0xFF9B2525), style = MaterialTheme.typography.titleSmall)
                                    Text(report.lineSequence().take(7).joinToString("\n"), color = Color(0xFF572D2D), style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CineMaker error report", report))
                                            notice = "گزارش خطا کپی شد."
                                        }) { Text("کپی گزارش کامل") }
                                        OutlinedButton(onClick = {
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "CineMaker AI error report")
                                                putExtra(Intent.EXTRA_TEXT, report)
                                            }
                                            context.startActivity(Intent.createChooser(share, "ارسال گزارش خطا"))
                                        }) { Text("اشتراک‌گذاری") }
                                    }
                                }
                            }
                        }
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
                                    color = Color(0xFF526277), style = MaterialTheme.typography.bodyMedium)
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
                        Text("طراحی و توسعه: Majid Naraghizadeh", color = Color(0xFF526277), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

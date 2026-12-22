package com.cinemaker.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Offline H.264 still-image video exporter. WAV/PCM audio is transcoded to AAC before MP4 muxing. */
object StillImageVideoExporter {
    private const val WIDTH = 720
    private const val HEIGHT = 1280
    private const val FPS = 30
    private const val VIDEO_MIME = "video/avc"

    // Reused for every encoded frame to avoid per-frame settings allocations.
    private val ACTOR_MESH_SETTINGS = ActorMeshDeformer.Settings(
        columns = 32,
        rows = 32,
        influenceRadius = 0.13f,
        maxDisplacement = 0.055f,
        confidenceFloor = 0.65f
    )

    // A restrained filmic grade: slightly richer contrast, softened saturation,
    // and a subtle warm highlight bias without crushing the original image.
    private val CINEMATIC_COLOR_FILTER = android.graphics.ColorMatrixColorFilter(
        android.graphics.ColorMatrix().apply {
            setSaturation(0.94f)
            postConcat(android.graphics.ColorMatrix(floatArrayOf(
                1.075f, 0f, 0f, 0f, -7f,
                0f, 1.035f, 0f, 0f, -5f,
                0f, 0f, 0.965f, 0f, -2f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
    )

    private val VIGNETTE_PAINT = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.RadialGradient(
            WIDTH / 2f, HEIGHT / 2f, maxOf(WIDTH, HEIGHT) * 0.76f,
            intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.argb(118, 0, 0, 0)),
            floatArrayOf(0.48f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
    }

    private val SIGNATURE_TEXT_PAINT = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(230, 232, 195, 125)
        textSize = 21f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setShadowLayer(2.5f, 1f, 1f, android.graphics.Color.BLACK)
    }

    private val SIGNATURE_BACKGROUND_PAINT = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(105, 0, 0, 0)
    }

    suspend fun export(context: Context, source: Uri, durationSeconds: Int, audioSource: Uri? = null, preset: String = "Epic Shot", environmentSources: List<Uri> = emptyList(), environmentVideoSource: Uri? = null, motionIntensity: Float = 1f, subjectOverEnvironment: Boolean = false, transitionStyle: String = "Crossfade", subjectScale: Float = 1f, subjectHorizontal: Float = 0.5f, subjectBottom: Float = 0.94f, actorMotionStyle: ActorMotionStyle = ActorMotionStyle.WALK, onProgress: (Int) -> Unit = {}): Uri = withContext(Dispatchers.IO) {
        var diagnosticStage = "اعتبارسنجی ورودی‌ها"
        onProgress(1)
        require(durationSeconds in 5..30) { "مدت ویدئو باید بین ۵ تا ۳۰ ثانیه باشد." }
        CameraTrajectory.validateSingleViewPreset(preset)
        require(Build.VERSION.SDK_INT >= 29) { "ذخیره مستقیم در گالری به اندروید ۱۰ یا بالاتر نیاز دارد." }
        val sceneUris = if (subjectOverEnvironment) environmentSources.distinct().take(5) else (listOf(source) + environmentSources).distinct().take(6)
        require(sceneUris.size <= 6) { "حداکثر ۶ عکس برای هر صحنه مجاز است." }
        if (subjectOverEnvironment) {
            require(environmentSources.isNotEmpty() || environmentVideoSource != null) {
                "برای قرار دادن سوژه در محیط، حداقل یک عکس یا ویدئوی محیط انتخاب کن."
            }
        }
        val bitmaps = mutableListOf<Bitmap>()
        val depthMaps = mutableListOf<Bitmap>()
        var actorLayer: ActorAnimationLayer? = null
        try {
            if (subjectOverEnvironment) {
                diagnosticStage = "جداسازی سوژه از محیط"
                val subjectPhoto = decodeSceneBitmap(context, source, 1)
                var cutout: Bitmap? = null
                try {
                    SubjectSegmentationEnhancer(context).use { enhancer ->
                        cutout = enhancer.extractForeground(subjectPhoto)
                    }
                    val foreground = cutout
                        ?: throw IllegalArgumentException("سوژه انسانی در عکس اصلی با اطمینان کافی تشخیص داده نشد؛ عکس واضح‌تر و با پس‌زمینه ساده‌تر انتخاب کن.")
                    val sourceRig = try {
                        val summary = ActorPoseAnalyzer(context).use { it.analyze(subjectPhoto) }
                        require(summary.isFullBodyUsable) {
                            "برای جان‌بخشی سوژه، بدن باید تقریباً کامل و مفاصل اصلی قابل‌تشخیص باشند."
                        }
                        ActorRigModel.from(summary).also { rig ->
                            require(rig.isReadyForArticulation) {
                                "اسکلت تشخیص‌داده‌شده برای جان‌بخشی مفصلی کیفیت کافی ندارد."
                            }
                        }
                    } catch (error: Exception) {
                        CineMakerErrorReporter.record(context, "تشخیص اسکلت سوژه برای ریگ", error, "POSE_ANALYSIS_FAILED")
                        throw IllegalStateException(
                            "جان‌بخشی سوژه انجام نشد؛ خروجی با سوژه ثابت جایگزین نمی‌شود. علت: " +
                                (error.message ?: error.javaClass.simpleName),
                            error
                        )
                    }
                    actorLayer = ActorAnimationLayer.create(foreground, sourceRig)
                        ?: throw IllegalArgumentException("ساخت لایه مستقل سوژه ناموفق بود.")
                    val backgrounds = mutableListOf<Bitmap>()
                    try {
                        sceneUris.forEachIndexed { index, imageUri ->
                            backgrounds += decodeSceneBitmap(context, imageUri, index + 1)
                        }
                        if (environmentVideoSource != null && backgrounds.size < 10) {
                            backgrounds += extractEnvironmentFrames(context, environmentVideoSource, 10 - backgrounds.size)
                        }
                        require(backgrounds.isNotEmpty()) { "هیچ تصویر محیطی قابل استفاده‌ای پیدا نشد." }
                        backgrounds.forEachIndexed { index, background ->
                            // Keep the environment clean and render the actor as a
                            // separate animated layer on every encoded video frame.
                            bitmaps += background
                            onProgress(15 + ((index + 1) * 10 / backgrounds.size))
                        }
                        backgrounds.clear()
                    } catch (error: Throwable) {
                        backgrounds.forEach { if (!it.isRecycled) it.recycle() }
                        throw error
                    }
                } finally {
                    if (!subjectPhoto.isRecycled) subjectPhoto.recycle()
                    cutout?.let { if (!it.isRecycled) it.recycle() }
                }
            } else {
                diagnosticStage = "بارگذاری و آماده‌سازی تصاویر"
                sceneUris.forEachIndexed { index, imageUri ->
                    bitmaps += decodeSceneBitmap(context, imageUri, index + 1)
                    onProgress(5 + ((index + 1) * 10 / sceneUris.size))
                }
                if (environmentVideoSource != null && bitmaps.size < 10) {
                    bitmaps += extractEnvironmentFrames(context, environmentVideoSource, 10 - bitmaps.size)
                }
                require(bitmaps.isNotEmpty()) { "برای ساخت ویدئو هیچ تصویر قابل استفاده‌ای وجود ندارد." }

                // Preserve the user's selected photographs exactly in the default slideshow path.
                // Automatic person segmentation is intentionally not applied here: model masks can
                // soften or partially erase image content and are not required for camera movement.
                onProgress(25)
            }

            // Depth is mandatory for the advertised single-view 3D export path.
            // A camera-only downgrade must never be presented as a successful 3D render.
            diagnosticStage = "تخمین عمق صحنه"
            try {
                val estimator = DepthAnythingEstimator(context)
                try {
                    bitmaps.forEachIndexed { index, sourceBitmap ->
                        val maxSide = maxOf(sourceBitmap.width, sourceBitmap.height)
                        val scale = minOf(1f, 512f / maxSide.toFloat())
                        val probe = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                sourceBitmap,
                                (sourceBitmap.width * scale).toInt().coerceAtLeast(1),
                                (sourceBitmap.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                        } else sourceBitmap
                        try {
                            val estimated = estimator.estimate(probe)
                            val compact = Bitmap.createScaledBitmap(estimated, 256, 256, true)
                            if (compact !== estimated) estimated.recycle()
                            depthMaps += compact
                            onProgress(25 + ((index + 1) * 15 / bitmaps.size))
                        } finally {
                            if (probe !== sourceBitmap && !probe.isRecycled) probe.recycle()
                        }
                    }
                } finally {
                    estimator.close()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CineMakerErrorReporter.record(context, "تخمین عمق صحنه", error, "DEPTH_ESTIMATION_FAILED")
                // Never continue with a 2D camera-only result when the user requested
                // the depth-mesh pipeline. The outer cleanup releases all partial maps.
                throw IllegalStateException(
                    "ساخت نقشه عمق برای رندر سه‌بعدی ناموفق بود؛ خروجی دوبعدی جایگزین ساخته نشد. علت: " +
                        (error.message ?: error.javaClass.simpleName),
                    error
                )
            }
        } catch (error: Throwable) {
            CineMakerErrorReporter.record(context, diagnosticStage, error, "PRE_RENDER_FAILURE")
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            depthMaps.forEach { if (!it.isRecycled) it.recycle() }
            actorLayer?.bitmap?.let { if (!it.isRecycled) it.recycle() }
            throw error
        }
        val name = "CineMaker_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        diagnosticStage = "ایجاد فایل خروجی در گالری"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CineMaker")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: run {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                depthMaps.forEach { if (!it.isRecycled) it.recycle() }
                actorLayer?.bitmap?.let { if (!it.isRecycled) it.recycle() }
                throw IllegalStateException("ساخت فایل خروجی در گالری ناموفق بود.")
            }
        var tempAac: File? = null
        try {
            diagnosticStage = "آماده‌سازی صدا"
            val selectedAudio = audioSource ?: environmentVideoSource?.takeIf { hasAudioTrack(context, it) }
            if (selectedAudio != null) tempAac = transcodeAudioToAac(context, selectedAudio, durationSeconds)
            diagnosticStage = "رندر فریم‌ها و رمزگذاری H.264"
            resolver.openFileDescriptor(uri, "w").use { pfd ->
                requireNotNull(pfd) { "فایل خروجی باز نشد." }
                render(context, bitmaps, depthMaps, pfd.fileDescriptor, durationSeconds, tempAac, preset, motionIntensity.coerceIn(0.5f, 1.5f), transitionStyle, actorLayer, subjectScale, subjectHorizontal, subjectBottom, actorMotionStyle) { encoded ->
                    onProgress(40 + (encoded * 58 / 100))
                }
            }
            // Mandatory quality gate: do not publish a black, truncated, or unreadable MP4.
            diagnosticStage = "اعتبارسنجی و بازخوانی MP4 نهایی"
            verifyMp4Output(context, uri, durationSeconds, expectAudio = tempAac != null)
            val publishedRows = resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                null,
                null
            )
            check(publishedRows > 0) { "انتشار فایل ویدئو در گالری ناموفق بود." }
            onProgress(100)
            uri
        } catch (error: Throwable) {
            CineMakerErrorReporter.record(context, diagnosticStage, error, "EXPORT_FAILURE")
            resolver.delete(uri, null, null)
            throw error
        } finally {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            depthMaps.forEach { if (!it.isRecycled) it.recycle() }
            actorLayer?.bitmap?.let { if (!it.isRecycled) it.recycle() }
            tempAac?.delete()
        }
    }

    /**
     * Places an extracted transparent subject over a separately selected environment.
     * The subject remains a still cutout; depth-aware camera motion later animates the
     * composite. This is not independent body animation or full 3D reconstruction.
     */
    private fun composeSubjectOverEnvironment(background: Bitmap, subject: Bitmap, subjectScale: Float, subjectHorizontal: Float, subjectBottom: Float): Bitmap {
        val pixels = IntArray(subject.width * subject.height)
        subject.getPixels(pixels, 0, subject.width, 0, 0, subject.width, subject.height)
        var left = subject.width
        var top = subject.height
        var right = -1
        var bottom = -1
        for (y in 0 until subject.height) for (x in 0 until subject.width) {
            if ((pixels[y * subject.width + x] ushr 24) > 24) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        require(right > left && bottom > top) { "مرز سوژه قابل تشخیص نیست." }
        val crop = android.graphics.Rect(left, top, right + 1, bottom + 1)
        val maxWidth = background.width * 0.72f * subjectScale.coerceIn(0.65f, 1.25f)
        val maxHeight = background.height * 0.82f * subjectScale.coerceIn(0.65f, 1.25f)
        val scale = minOf(maxWidth / crop.width(), maxHeight / crop.height())
        val drawWidth = crop.width() * scale
        val drawHeight = crop.height() * scale
        val centerX = background.width * subjectHorizontal.coerceIn(0.2f, 0.8f)
        val bottomY = background.height * subjectBottom.coerceIn(0.65f, 0.98f)
        val destination = android.graphics.RectF(
            centerX - drawWidth / 2f, bottomY - drawHeight,
            centerX + drawWidth / 2f, bottomY
        )
        val output = Bitmap.createBitmap(background.width, background.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            canvas.drawBitmap(background, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawBitmap(subject, crop, destination, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return output
        } catch (error: Throwable) {
            if (!output.isRecycled) output.recycle()
            throw error
        }
    }

    /**
     * Samples up to five keyframes from an optional short environment video.
     * This creates a multi-shot 2D sequence; it is not 3D reconstruction.
     */
    private fun extractEnvironmentFrames(context: Context, uri: Uri, maxFrames: Int): List<Bitmap> {
        if (maxFrames <= 0) return emptyList()
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: throw IllegalArgumentException("مدت ویدئوی محیط قابل تشخیص نیست.")
            require(durationMs >= 1000L) { "ویدئوی محیط باید حداقل یک ثانیه باشد." }
            val usableCount = minOf(5, maxFrames, (durationMs / 1000L).toInt().coerceAtLeast(1))
            val sampleWindowMs = minOf(durationMs, 20_000L)
            for (i in 0 until usableCount) {
                val timeUs = ((i + 1L) * sampleWindowMs * 1000L) / (usableCount + 1L)
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val maxSide = maxOf(frame.width, frame.height)
                val bounded = try {
                    if (maxSide > 1280) {
                        val scale = 1280f / maxSide
                        Bitmap.createScaledBitmap(
                            frame,
                            (frame.width * scale).toInt().coerceAtLeast(1),
                            (frame.height * scale).toInt().coerceAtLeast(1),
                            true
                        )
                    } else frame
                } catch (error: Throwable) {
                    if (!frame.isRecycled) frame.recycle()
                    throw error
                }
                if (bounded !== frame && !frame.isRecycled) frame.recycle()
                frames += bounded
            }
            require(frames.isNotEmpty()) { "از ویدئوی محیط هیچ فریم قابل خواندنی استخراج نشد." }
            return frames
        } catch (error: Throwable) {
            frames.forEach { if (!it.isRecycled) it.recycle() }
            throw IllegalArgumentException("استخراج فریم از ویدئوی محیط ناموفق بود: " + (error.message ?: "خطای نامشخص"), error)
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    /** Reject empty or fully black decoded images before encoding. */
    private fun requireVisibleImage(bitmap: Bitmap, label: String) {
        check(!bitmap.isRecycled && bitmap.width > 1 && bitmap.height > 1) { "$label معتبر نیست یا آزاد شده است." }
        var visible = 0
        for (gy in 0..10) for (gx in 0..10) {
            val x = gx * (bitmap.width - 1) / 10
            val y = gy * (bitmap.height - 1) / 10
            val p = bitmap.getPixel(x, y)
            if (((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255) > 24) visible++
        }
        check(visible >= 2) { "$label تقریباً کاملاً سیاه است یا محتوای تصویری ندارد." }
    }

    /** Decode the saved MP4 and reject black or truncated output before publishing it. */
    private fun verifyMp4Output(context: Context, uri: Uri, expectedSeconds: Int, expectAudio: Boolean) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: error("مدت فایل MP4 قابل خواندن نیست.")
            check(duration >= expectedSeconds * 850L) { "مدت ویدئوی خروجی ناقص است." }
            val decodedWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val decodedHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            check(decodedWidth == WIDTH && decodedHeight == HEIGHT) {
                "ابعاد ویدئوی رمزگشایی‌شده با خروجی مورد انتظار سازگار نیست."
            }
            // Sample inside the visible body of the clip. The first and last frames
            // may be intentionally black when the selected transition is Fade to Black.
            // Sample six interior positions so short transitions or scene boundaries
            // cannot make a valid export fail because of only one unlucky decode point.
            val times = listOf(10L, 25L, 40L, 60L, 75L, 90L)
                .map { (duration * it / 100L).coerceAtLeast(150L) }
                .distinct()
            var validFrames = 0
            val sampleDiagnostics = mutableListOf<String>()
            for (time in times) {
                val frame = retriever.getFrameAtTime(time * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                if (frame == null) {
                    sampleDiagnostics += "${time}ms:null-frame"
                    continue
                }
                try {
                    var visible = 0
                    var total = 0
                    var lumaSum = 0L
                    val sx = (frame.width / 32).coerceAtLeast(1)
                    val sy = (frame.height / 32).coerceAtLeast(1)
                    var y = 0
                    while (y < frame.height) {
                        var x = 0
                        while (x < frame.width) {
                            val p = frame.getPixel(x, y)
                            val red = (p shr 16) and 255
                            val green = (p shr 8) and 255
                            val blue = p and 255
                            val luma = (299L * red + 587L * green + 114L * blue) / 1000L
                            if (luma > 18L) visible++
                            lumaSum += luma
                            total++
                            x += sx
                        }
                        y += sy
                    }
                    val acceptable = FrameQualityGate.isAcceptable(total, visible, lumaSum)
                    if (acceptable) validFrames++
                    val averageLuma = if (total > 0) lumaSum / total else 0L
                    val visiblePercent = if (total > 0) visible * 100 / total else 0
                    sampleDiagnostics += "${time}ms:${frame.width}x${frame.height},avgY=${averageLuma},visible=${visiblePercent}%,pass=${acceptable}"
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
            check(validFrames >= 2) {
                "کنترل کیفیت رد شد: حداقل دو فریم داخلی از MP4 باید تصویر قابل‌مشاهده داشته باشند؛ فایل منتشر نشد. " +
                    "فریم‌های سالم: $validFrames از ${times.size}. نمونه‌ها: " + sampleDiagnostics.joinToString(" | ")
            }
        } catch (e: Exception) {
            throw IllegalStateException("اعتبارسنجی نهایی ویدئو ناموفق بود: " + (e.message ?: "خطای رمزگشایی MP4"), e)
        } finally { try { retriever.release() } catch (_: Exception) {} }

        if (expectAudio) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                        ?.startsWith("audio/") == true
                }
                check(audioTrack != null) {
                    "کنترل کیفیت رد شد: صدای انتخاب‌شده در فایل MP4 نهایی وجود ندارد."
                }
                val audioFormat = extractor.getTrackFormat(audioTrack!!)
                val audioDurationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    audioFormat.getLong(MediaFormat.KEY_DURATION)
                } else 0L
                check(audioDurationUs <= 0L || audioDurationUs >= expectedSeconds * 750_000L) {
                    "مدت ترک صوتی MP4 کوتاه‌تر از حد انتظار است."
                }
            } catch (e: Exception) {
                throw IllegalStateException(
                    "اعتبارسنجی ترک صوتی MP4 ناموفق بود: " +
                        (e.message ?: "ترک صوتی قابل خواندن نیست."), e
                )
            } finally {
                try { extractor.release() } catch (_: Exception) {}
            }
        }
    }
    /** Decode large phone photos at a bounded size to keep multi-photo projects within mobile memory limits. */
    private fun decodeSceneBitmap(context: Context, uri: Uri, index: Int): Bitmap {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "عکس شماره $index باز نشد." }
            android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "ابعاد عکس شماره $index قابل خواندن نیست." }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1440) sample *= 2
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "عکس شماره $index باز نشد." }
            android.graphics.BitmapFactory.decodeStream(stream, null, options)
                ?: throw IllegalArgumentException("خواندن عکس شماره $index ناموفق بود.")
        }
        return try { requireVisibleImage(decoded, "عکس شماره $index"); decoded }
        catch (e: Throwable) { if (!decoded.isRecycled) decoded.recycle(); throw e }
    }

    /** Detect an audio track so silent environment videos do not fail an otherwise valid export. */
    private fun hasAudioTrack(context: Context, source: Uri): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, source, null)
            (0 until extractor.trackCount).any { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } catch (_: Exception) {
            false
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }
    }
    /** Decodes source audio (including WAV/PCM) and encodes AAC-LC into a temporary M4A container. */
    private fun transcodeAudioToAac(context: Context, source: Uri, maxDurationSeconds: Int): File {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        val outputFile = File.createTempFile("cinemaker_audio_", ".m4a", context.cacheDir)
        try {
            extractor.setDataSource(context, source, null)
            var sourceTrack = -1
            var sourceFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    sourceTrack = i
                    sourceFormat = f
                    break
                }
            }
            require(sourceTrack >= 0 && sourceFormat != null) { "فایل انتخاب‌شده ترک صوتی ندارد." }
            val inputFormat = sourceFormat!!
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            extractor.selectTrack(sourceTrack)
            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderInputDone = false
            var encoderFormatReady = false
            var outputTrack = -1
            var muxerStarted = false
            var pendingPcm: ByteArray? = null
            var pendingPts = 0L
            var pendingOffset = 0
            var lastPts = 0L

            while (true) {
                if (!extractorDone) {
                    val inIndex = decoder.dequeueInputBuffer(0)
                    if (inIndex >= 0) {
                        val inBuffer = decoder.getInputBuffer(inIndex)!!
                        inBuffer.clear()
                        val sampleTimeUs = extractor.sampleTime
                        val maxDurationUs = maxDurationSeconds.coerceAtLeast(1) * 1_000_000L
                        if (sampleTimeUs < 0 || sampleTimeUs >= maxDurationUs) {
                            // Stop decoding once the selected video duration is covered.
                            // This avoids converting minutes of audio for a short MP4.
                            decoder.queueInputBuffer(inIndex, 0, 0, maxDurationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            val size = extractor.readSampleData(inBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val pts = sampleTimeUs.coerceAtLeast(0)
                                decoder.queueInputBuffer(inIndex, 0, size, pts, extractor.sampleFlags)
                                extractor.advance()
                            }
                        }
                    }
                }

                if (pendingPcm != null || decoderDone) {
                    val inIndex = encoder.dequeueInputBuffer(0)
                    if (inIndex >= 0) {
                        val inBuffer = encoder.getInputBuffer(inIndex)!!
                        inBuffer.clear()
                        if (pendingPcm != null) {
                            val pcm = pendingPcm!!
                            val count = minOf(inBuffer.remaining(), pcm.size - pendingOffset)
                            inBuffer.put(pcm, pendingOffset, count)
                            val pts = pendingPts
                            val bytesPerFrame = channels * 2
                            val durationUs = count.toLong() * 1_000_000L / (sampleRate.toLong() * bytesPerFrame)
                            encoder.queueInputBuffer(inIndex, 0, count, pts, 0)
                            pendingOffset += count
                            pendingPts += durationUs
                            if (pendingOffset >= pcm.size) {
                                pendingPcm = null
                                pendingOffset = 0
                            }
                        } else if (decoderDone && !encoderInputDone) {
                            encoder.queueInputBuffer(inIndex, 0, 0, lastPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encoderInputDone = true
                        }
                    }
                }

                val decOut = if (pendingPcm == null && !decoderDone) decoder.dequeueOutputBuffer(decInfo, 0) else MediaCodec.INFO_TRY_AGAIN_LATER
                if (decOut >= 0) {
                    val out = decoder.getOutputBuffer(decOut)
                    if (decInfo.size > 0 && out != null) {
                        val bytes = ByteArray(decInfo.size)
                        out.position(decInfo.offset)
                        out.limit(decInfo.offset + decInfo.size)
                        out.get(bytes)
                        pendingPcm = bytes
                        pendingPts = decInfo.presentationTimeUs
                        pendingOffset = 0
                    }
                    if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) decoderDone = true
                    decoder.releaseOutputBuffer(decOut, false)
                }

                when (val encOut = encoder.dequeueOutputBuffer(encInfo, 0)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!encoderFormatReady) {
                            outputTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                            encoderFormatReady = true
                        }
                    }
                    else -> if (encOut >= 0) {
                        val out = encoder.getOutputBuffer(encOut)
                        if (encInfo.size > 0 && out != null) {
                            check(muxerStarted) { "فرمت صدای AAC آماده نشد." }
                            out.position(encInfo.offset)
                            out.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(outputTrack, out, encInfo)
                            lastPts = encInfo.presentationTimeUs
                        }
                        val eos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(encOut, false)
                        if (eos) break
                    }
                }
            }
            check(muxerStarted) { "تبدیل صدا به AAC ناموفق بود." }
            return outputFile
        } catch (e: Throwable) {
            outputFile.delete()
            throw IllegalArgumentException("تبدیل فایل صوتی به AAC ناموفق بود: " + (e.message ?: "فرمت پشتیبانی‌نشده"), e)
        } finally {
            try { extractor.release() } catch (_: Exception) {}
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private data class ConfiguredVideoEncoder(
        val codec: MediaCodec,
        val colorFormat: Int,
        val stride: Int,
        val sliceHeight: Int
    )

    /**
     * Select only an AVC encoder that explicitly advertises a byte-buffer YUV420 layout.
     * Prefer hardware encoding and NV12, but fall back to planar YUV420 when required.
     */
    private fun createConfiguredVideoEncoder(): ConfiguredVideoEncoder {
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        val candidates = mutableListOf<Triple<MediaCodecInfo, Int, Int>>()
        for (info in infos) {
            if (!info.isEncoder || info.supportedTypes.none { it.equals(VIDEO_MIME, ignoreCase = true) }) continue
            val capabilities = try {
                info.getCapabilitiesForType(VIDEO_MIME)
            } catch (_: Exception) {
                continue
            }
            val videoCapabilities = try {
                capabilities.videoCapabilities
            } catch (_: Exception) {
                continue
            }
            // Reject codecs that advertise AVC but cannot actually accept our fixed
            // portrait size/rate. This avoids selecting a nominally compatible encoder
            // that fails only after configuration or emits malformed output.
            if (!videoCapabilities.areSizeAndRateSupported(WIDTH, HEIGHT, FPS.toDouble())) continue
            val formats = capabilities.colorFormats.toSet()
            if (MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in formats) {
                candidates += Triple(info, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar, 0)
            }
            if (MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in formats) {
                candidates += Triple(info, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar, 1)
            }
        }
        val ordered = candidates.sortedWith(
            compareBy<Triple<MediaCodecInfo, Int, Int>>(
                { if (Build.VERSION.SDK_INT >= 29 && it.first.isHardwareAccelerated) 0 else 1 },
                { it.third }
            )
        )
        for ((info, colorFormat, _) in ordered) {
            var candidate: MediaCodec? = null
            try {
                candidate = MediaCodec.createByCodecName(info.name)
                val format = MediaFormat.createVideoFormat(VIDEO_MIME, WIDTH, HEIGHT).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                    setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                candidate.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                candidate.start()
                // Encoder input buffers may use padded rows/slices. Never assume that
                // their YUV layout is tightly packed to the visible frame dimensions.
                val inputFormat = candidate.inputFormat
                val videoCaps = info.getCapabilitiesForType(VIDEO_MIME).videoCapabilities
                val widthAlignment = videoCaps.widthAlignment.coerceAtLeast(1)
                val heightAlignment = videoCaps.heightAlignment.coerceAtLeast(1)
                fun aligned(value: Int, alignment: Int): Int =
                    ((value + alignment - 1) / alignment) * alignment
                val reportedStride = if (inputFormat.containsKey(MediaFormat.KEY_STRIDE))
                    inputFormat.getInteger(MediaFormat.KEY_STRIDE) else 0
                val reportedSliceHeight = if (inputFormat.containsKey(MediaFormat.KEY_SLICE_HEIGHT))
                    inputFormat.getInteger(MediaFormat.KEY_SLICE_HEIGHT) else 0
                // Some codec implementations expose zero for an unspecified slice height.
                // In that case use the codec's declared dimension alignment, never zero.
                val stride = reportedStride.takeIf { it > 0 } ?: aligned(WIDTH, widthAlignment)
                val sliceHeight = reportedSliceHeight.takeIf { it > 0 } ?: aligned(HEIGHT, heightAlignment)
                require(stride >= WIDTH && sliceHeight >= HEIGHT && stride % 2 == 0 && sliceHeight % 2 == 0) {
                    "ابعاد stride/slice-height انکودر با فریم YUV420 سازگار نیست."
                }
                return ConfiguredVideoEncoder(candidate, colorFormat, stride, sliceHeight)
            } catch (_: Exception) {
                try { candidate?.stop() } catch (_: Exception) {}
                try { candidate?.release() } catch (_: Exception) {}
            }
        }
        throw IllegalStateException("هیچ انکودر H.264 با ورودی YUV420 سازگار روی این گوشی پیدا نشد.")
    }


    /**
     * Surface-input AVC path for depth-enabled scenes. The existing Canvas compositor
     * still creates the complete frame (grade, actor, transitions and signature); EGL
     * then maps that frame onto the per-frame depth mesh before H.264 encoding.
     * Returns false only when Surface/EGL setup fails before the muxer is opened.
     */
    private fun renderWithSurface(
        context: Context,
        bitmaps: List<Bitmap>,
        depthMaps: List<Bitmap>,
        descriptor: java.io.FileDescriptor,
        durationSeconds: Int,
        audioFile: File?,
        preset: String,
        motionIntensity: Float,
        transitionStyle: String,
        actorLayer: ActorAnimationLayer?,
        subjectScale: Float,
        subjectHorizontal: Float,
        subjectBottom: Float,
        actorMotionStyle: ActorMotionStyle,
        onProgress: (Int) -> Unit
    ) {
        var session: SurfaceAvcEncoderSession? = null
        var renderer: EglOffscreenRenderer? = null
        try {
            session = SurfaceAvcEncoderSession.create(WIDTH, HEIGHT, FPS, 4_000_000)
            renderer = EglOffscreenRenderer(session.inputSurface, WIDTH, HEIGHT)
        } catch (failure: Throwable) {
            try { renderer?.close() } catch (_: Exception) {}
            try { session?.close() } catch (_: Exception) {}
            CineMakerErrorReporter.record(
                context, "راه‌اندازی رندر EGL و انکودر Surface", failure, "SURFACE_RENDER_SETUP_FAILED"
            )
            throw IllegalStateException(
                "راه‌اندازی رندر سه‌بعدی EGL/Surface ناموفق بود؛ خروجی دوبعدی جایگزین ساخته نمی‌شود. علت: " +
                    (failure.message ?: failure.javaClass.simpleName),
                failure
            )
        }

        val activeSession = requireNotNull(session)
        val activeRenderer = requireNotNull(renderer)
        val codec = activeSession.codec
        var muxer: MediaMuxer? = null
        val audioExtractor = if (audioFile != null) MediaExtractor() else null
        var muxerStarted = false
        var videoTrack = -1
        var audioTrack = -1
        var frameBitmap: Bitmap? = null
        var outputEnded = false
        var encodedSamples = 0
        val info = MediaCodec.BufferInfo()

        try {
            muxer = MediaMuxer(descriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val activeMuxer = requireNotNull(muxer)
            if (audioExtractor != null) {
                audioExtractor.setDataSource(audioFile!!.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val format = audioExtractor.getTrackFormat(i)
                    if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC) {
                        audioTrack = activeMuxer.addTrack(format)
                        audioExtractor.selectTrack(i)
                        break
                    }
                }
                check(audioTrack >= 0) { "AAC audio track is unavailable." }
            }

            fun drainEncoder(timeoutUs: Long): Boolean {
                var reachedEos = false
                var first = true
                while (true) {
                    val outputIndex = codec.dequeueOutputBuffer(info, if (first) timeoutUs else 0L)
                    first = false
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> return reachedEos
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(videoTrack < 0) { "AVC output format changed more than once." }
                            videoTrack = activeMuxer.addTrack(codec.outputFormat)
                            activeMuxer.start()
                            muxerStarted = true
                        }
                        outputIndex >= 0 -> {
                            val output = codec.getOutputBuffer(outputIndex)
                            if (info.size > 0 && output != null &&
                                (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                check(muxerStarted && videoTrack >= 0) { "AVC muxer track is not ready." }
                                check(info.offset >= 0 && info.size >= 0 &&
                                    info.offset.toLong() + info.size.toLong() <= output.capacity().toLong()
                                ) { "AVC output buffer range is invalid." }
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                activeMuxer.writeSampleData(videoTrack, output, info)
                                encodedSamples++
                            }
                            val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                            if (eos) {
                                reachedEos = true
                                return true
                            }
                        }
                    }
                }
            }

            frameBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frameBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = CINEMATIC_COLOR_FILTER
            }
            val meshVertices = FloatArray(33 * 33 * 2)
            val actorMeshVertices = FloatArray(33 * 33 * 2)
            val depthFields = depthMaps.map { buildDepthGrid(it) }
            val depthStrengths = depthFields.map { field ->
                val span = (field.maxOrNull() ?: 0.5f) - (field.minOrNull() ?: 0.5f)
                (0.10f + span.coerceIn(0f, 1f) * 0.14f).coerceIn(0.10f, 0.24f)
            }
            val total = FPS * durationSeconds
            var frame = 0
            var firstRenderError: RuntimeException? = null
            var emergencyRendererLatched = false

            while (frame < total) {
                try {
                    if (emergencyRendererLatched) {
                        drawEmergencyFrame(canvas, bitmaps, frame, total, transitionStyle)
                    } else {
                        try {
                            drawFrame(
                                canvas, paint, bitmaps, depthFields, depthStrengths, frame, total,
                                preset, motionIntensity, transitionStyle, meshVertices, actorLayer,
                                subjectScale, subjectHorizontal, subjectBottom, actorMotionStyle,
                                actorMeshVertices
                            )
                        } catch (renderError: RuntimeException) {
                            if (firstRenderError == null) firstRenderError = renderError
                            emergencyRendererLatched = true
                            drawEmergencyFrame(canvas, bitmaps, frame, total, transitionStyle)
                        }
                    }

                    if (frame == total / 10 || frame == total / 2 || frame == (total * 9) / 10) {
                        requireVisibleImage(frameBitmap, "Surface pipeline frame")
                    }

                    val raw = frame.toFloat() / (total - 1).coerceAtLeast(1)
                    val scenePosition = raw * bitmaps.size
                    val sceneIndex = scenePosition.toInt().coerceIn(0, bitmaps.lastIndex)
                    val sceneProgress = (scenePosition - sceneIndex).coerceIn(0f, 1f)
                    val depthBitmap = depthMaps.getOrNull(sceneIndex)
                        ?: error("Depth map is missing for the active scene.")
                    val plan = DepthMeshFramePlan.create(
                        depthBitmap = depthBitmap,
                        columns = 33,
                        rows = 33,
                        cameraPath = CameraTrajectory.pathForPreset(preset),
                        progress = sceneProgress,
                        depthScale = 0.65f,
                        sourceAspectRatio = WIDTH.toFloat() / HEIGHT.toFloat(),
                        worldHeight = 3.2f
                    )
                    activeRenderer.renderDepthFrame(
                        frameBitmap,
                        plan.mesh,
                        plan.cameraPose,
                        frame.toLong() * 1_000_000_000L / FPS,
                        textureRevision = frame.toLong()
                    )
                    drainEncoder(0L)
                    frame++
                    if (frame % 6 == 0 || frame == total) onProgress(frame * 100 / total)
                } catch (failure: Throwable) {
                    throw IllegalStateException(
                        "Depth-mesh Surface render failed at frame " + frame + " of " + total +
                            ": " + (failure.message ?: failure.javaClass.simpleName),
                        failure
                    )
                }
            }

            firstRenderError?.let {
                CineMakerErrorReporter.record(context, "Surface render frame recovery", it, "FRAME_RENDER_FALLBACK")
                throw IllegalStateException(
                    "رندر سه‌بعدی در یکی از فریم‌ها شکست خورد؛ فریم اضطراری فقط برای تشخیص/جلوگیری از فریم سیاه ساخته شد و خروجی منتشر نمی‌شود. " +
                        "علت: ${it.message ?: it.javaClass.simpleName}",
                    it
                )
            }

            activeRenderer.close()
            activeSession.signalEndOfInputStream()
            val deadline = System.nanoTime() + 30_000_000_000L
            while (!outputEnded && System.nanoTime() < deadline) {
                outputEnded = drainEncoder(10_000L)
            }
            check(outputEnded) { "AVC Surface encoder did not reach end-of-stream." }
            check(muxerStarted && videoTrack >= 0) { "AVC Surface encoder produced no video track." }
            check(encodedSamples >= (total * 0.90f).toInt()) {
                "AVC Surface encoder produced too few video samples."
            }

            if (audioExtractor != null && audioTrack >= 0) {
                val maxInput = 1_048_576
                val buffer = java.nio.ByteBuffer.allocateDirect(maxInput)
                val audioInfo = MediaCodec.BufferInfo()
                val maxDurationUs = durationSeconds * 1_000_000L
                while (true) {
                    buffer.clear()
                    val size = audioExtractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val pts = audioExtractor.sampleTime
                    if (pts < 0 || pts >= maxDurationUs) break
                    audioInfo.set(0, size, pts, audioExtractor.sampleFlags)
                    buffer.position(0)
                    buffer.limit(size)
                    activeMuxer.writeSampleData(audioTrack, buffer, audioInfo)
                    if (!audioExtractor.advance()) break
                }
            }
        } finally {
            try { frameBitmap?.recycle() } catch (_: Exception) {}
            try { audioExtractor?.release() } catch (_: Exception) {}
            try { renderer?.close() } catch (_: Exception) {}
            try { session?.close() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun render(context: Context, bitmaps: List<Bitmap>, depthMaps: List<Bitmap>, descriptor: java.io.FileDescriptor, durationSeconds: Int, audioFile: File?, preset: String, motionIntensity: Float, transitionStyle: String, actorLayer: ActorAnimationLayer?, subjectScale: Float, subjectHorizontal: Float, subjectBottom: Float, actorMotionStyle: ActorMotionStyle, onProgress: (Int) -> Unit) {
        require(depthMaps.size == bitmaps.size && depthMaps.isNotEmpty()) {
            "Depth maps must be available for every scene before 3D export."
        }
        renderWithSurface(
            context, bitmaps, depthMaps, descriptor, durationSeconds, audioFile, preset,
            motionIntensity, transitionStyle, actorLayer, subjectScale, subjectHorizontal, subjectBottom,
            actorMotionStyle, onProgress
        )
        return
        val selectedEncoder = createConfiguredVideoEncoder()
        val encoder = selectedEncoder.codec
        val encoderColorFormat = selectedEncoder.colorFormat
        val encoderStride = selectedEncoder.stride
        val encoderSliceHeight = selectedEncoder.sliceHeight
        val muxer = MediaMuxer(descriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val audioExtractor = if (audioFile != null) MediaExtractor() else null
        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        try {
            if (audioExtractor != null) {
                audioExtractor.setDataSource(audioFile!!.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val candidate = audioExtractor.getTrackFormat(i)
                    if (candidate.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC) {
                        audioTrack = i
                        audioFormat = candidate
                        audioExtractor.selectTrack(i)
                        break
                    }
                }
                require(audioTrack >= 0 && audioFormat != null) { "فایل AAC موقت قابل خواندن نیست." }
            }
            var started = false
            var videoTrack = -1
            var muxAudioTrack = -1
            val info = MediaCodec.BufferInfo()
            var frameBitmap: Bitmap? = null
            try {
                if (audioFormat != null) muxAudioTrack = muxer.addTrack(audioFormat!!)
                frameBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frameBitmap)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.colorFilter = CINEMATIC_COLOR_FILTER
                // Reuse frame conversion and mesh buffers across all encoded frames.
                // This avoids allocating several megabytes per frame on mid-range phones.
                val framePixels = IntArray(WIDTH * HEIGHT)
                val yuvSize = encoderStride.toLong() * encoderSliceHeight.toLong() * 3L / 2L
                require(yuvSize in 1..Int.MAX_VALUE.toLong()) { "ابعاد بافر YUV انکودر معتبر نیست." }
                val yuvBuffer = ByteArray(yuvSize.toInt())
                val meshVertices = FloatArray(33 * 33 * 2)
                val actorMeshVertices = FloatArray(33 * 33 * 2)
                val depthFields = depthMaps.map { buildDepthGrid(it) }
                // Scale parallax conservatively per scene. Flat/uncertain depth maps receive
                // less displacement, reducing the chance of face and object deformation.
                val depthStrengths = depthFields.map { field ->
                    val span = (field.maxOrNull() ?: 0.5f) - (field.minOrNull() ?: 0.5f)
                    (0.10f + span.coerceIn(0f, 1f) * 0.14f).coerceIn(0.10f, 0.24f)
                }
                val total = FPS * durationSeconds
                var frame = 0
                var videoSamples = 0
                var firstFrameRenderError: RuntimeException? = null
                // Latch the safe renderer after a failure; alternating renderers can flash.
                var emergencyRendererLatched = false
                var inputEnded = false
                var outputEnded = false
                while (!outputEnded) {
                    if (frame < total) {
                        val index = encoder.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val input = encoder.getInputBuffer(index) ?: error("ورودی انکودر در دسترس نیست.")
                            input.clear()
                            if (emergencyRendererLatched) {
                                drawEmergencyFrame(canvas, bitmaps, frame, total, transitionStyle)
                            } else {
                                try {
                                    drawFrame(canvas, paint, bitmaps, depthFields, depthStrengths, frame, total, preset, motionIntensity, transitionStyle, meshVertices, actorLayer, subjectScale, subjectHorizontal, subjectBottom, actorMotionStyle, actorMeshVertices)
                                } catch (renderError: RuntimeException) {
                                    if (firstFrameRenderError == null) firstFrameRenderError = renderError
                                    emergencyRendererLatched = true
                                    drawEmergencyFrame(canvas, bitmaps, frame, total, transitionStyle)
                                }
                            }
                            // Fade-to-black intentionally makes the first/last frames black.
                            // Validate representative visible portions, not transition endpoints.
                            if (frame == total / 10 || frame == total / 2 || frame == (total * 9) / 10) {
                                try {
                                    requireVisibleImage(frameBitmap, "فریم خروجی")
                                } catch (renderError: IllegalStateException) {
                                    // Recover from a failed mesh/camera draw before sending a black
                                    // frame to the encoder. The decoded source was validated earlier.
                                    drawEmergencyFrame(canvas, bitmaps, frame, total, transitionStyle)
                                    try {
                                        requireVisibleImage(frameBitmap, "فریم بازیابی‌شده")
                                    } catch (recoveryError: IllegalStateException) {
                                        val sourceSummary = bitmaps.mapIndexed { sourceIndex, bitmap ->
                                            "$sourceIndex:${bitmap.width}x${bitmap.height},recycled=${bitmap.isRecycled}"
                                        }.joinToString("; ")
                                        val originalCause = firstFrameRenderError ?: renderError
                                        throw IllegalStateException(
                                            "فریم خروجی پس از رندر عادی و مسیر بازیابی همچنان سیاه است. " +
                                                "شماره فریم: $frame از $total؛ زمان: ${frame * 1000 / FPS}ms؛ " +
                                                "پریست: $preset؛ انتقال: $transitionStyle؛ شدت حرکت: $motionIntensity؛ " +
                                                "تعداد تصاویر مبنا: ${bitmaps.size}؛ ابعاد تصاویر: [$sourceSummary]. " +
                                                "خطای مسیر بازیابی: ${recoveryError.message ?: recoveryError.javaClass.simpleName}",
                                            originalCause
                                        )
                                    }
                                }
                            }
                            val frameBytes = toYuv420(
                                frameBitmap, framePixels, yuvBuffer, encoderColorFormat,
                                encoderStride, encoderSliceHeight
                            )
                            check(input.remaining() >= frameBytes.size) {
                                "بافر ورودی انکودر برای فریم کامل کافی نیست؛ ساخت ویدئو متوقف شد."
                            }
                            input.put(frameBytes)
                            encoder.queueInputBuffer(index, 0, frameBytes.size, frame * 1_000_000L / FPS, 0)
                            frame++
                            if (frame % 6 == 0 || frame == total) {
                                onProgress((frame * 100) / total)
                            }
                        }
                    } else if (!inputEnded) {
                        val index = encoder.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            encoder.queueInputBuffer(index, 0, 0, total * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        }
                    }
                    val outputIndex = encoder.dequeueOutputBuffer(info, 10_000)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            started = true
                        }
                        outputIndex >= 0 -> {
                            val output = encoder.getOutputBuffer(outputIndex)
                            if (info.size > 0 && output != null &&
                                (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                check(started && videoTrack >= 0) { "فرمت ویدئو آماده نشد." }
                                check(info.offset >= 0 && info.size >= 0 &&
                                    info.offset.toLong() + info.size.toLong() <= output.capacity().toLong()
                                ) { "بافر خروجی انکودر محدوده معتبر ندارد." }
                                videoSamples++
                                output.position(info.offset)
                                output.limit(info.offset + info.size)
                                muxer.writeSampleData(videoTrack, output, info)
                            }
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputEnded = true
                            encoder.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
                firstFrameRenderError?.let { renderError ->
                    CineMakerErrorReporter.record(
                        context,
                        "رندر فریم (ادامه با مسیر بازیابی ایمن)",
                        renderError,
                        "FRAME_RENDER_FALLBACK"
                    )
                }
                check(started && videoTrack >= 0) { "انکودر هیچ ترک ویدئویی تولید نکرد." }
                check(videoSamples >= (total * 0.90f).toInt()) {
                    "تعداد فریم‌های رمزگذاری‌شده کمتر از حد قابل‌قبول است؛ فایل منتشر نمی‌شود."
                }
                if (audioExtractor != null && muxAudioTrack >= 0) {
                    val maxInput = if (audioFormat!!.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                        audioFormat!!.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024) else 1024 * 1024
                    val buffer = java.nio.ByteBuffer.allocateDirect(maxInput.coerceAtMost(4 * 1024 * 1024))
                    val audioInfo = MediaCodec.BufferInfo()
                    val maxDurationUs = durationSeconds * 1_000_000L
                    while (true) {
                        buffer.clear()
                        val size = audioExtractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        val pts = audioExtractor.sampleTime
                        if (pts < 0 || pts >= maxDurationUs) break
                        audioInfo.set(0, size, pts, audioExtractor.sampleFlags)
                        buffer.position(0)
                        buffer.limit(size)
                        muxer.writeSampleData(muxAudioTrack, buffer, audioInfo)
                        if (!audioExtractor.advance()) break
                    }
                }
            } finally {
                frameBitmap?.recycle()
                try { audioExtractor?.release() } catch (_: Exception) {}
                try { encoder.stop() } catch (_: Exception) {}
                encoder.release()
                if (started) try { muxer.stop() } catch (_: Exception) {}
                muxer.release()
            }
        } catch (e: Throwable) {
            try { encoder.release() } catch (_: Exception) {}
            try { audioExtractor?.release() } catch (_: Exception) {}
            try { muxer.release() } catch (_: Exception) {}
            throw e
        }
    }

    /**
     * Deterministic offline camera language.
     * Camera paths drive a depth-warped 2.5D image mesh. This adds relative-depth parallax
     * to the MP4, but it is not full volumetric reconstruction or a true 3D camera orbit.
     * Every path is eased and kept inside a crop-safe frame.
     */
    private data class CameraMove(
        val zoomStart: Float,
        val zoomEnd: Float,
        val travelX: Float = 0f,
        val travelY: Float = 0f,
        val rollDegrees: Float = 0f,
        val arcAmount: Float = 0f,
        val continuousRollDegrees: Float = 0f,
        val rapid: Boolean = false,
        val pathStyle: String = "linear"
    )

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    private fun cameraMove(preset: String): CameraMove = when (preset) {
        "Indoor · Dolly In" -> CameraMove(1.02f, 1.24f, travelY = 0.015f)
        "Indoor · Lateral Reveal" -> CameraMove(1.20f, 1.20f, travelX = 0.105f)
        "Indoor · Soft Arc" -> CameraMove(1.12f, 1.18f, travelX = 0.075f, rollDegrees = 1.4f, arcAmount = 1f)
        "Indoor · Crane Rise" -> CameraMove(1.18f, 1.12f, travelY = 0.105f)
        "Outdoor · Push Through" -> CameraMove(1.04f, 1.30f, travelY = -0.035f)
        "Outdoor · Aerial Rise" -> CameraMove(1.30f, 1.08f, travelY = 0.12f)
        "Outdoor · Tracking Shot" -> CameraMove(1.22f, 1.22f, travelX = 0.14f)
        "Outdoor · Epic Pullback" -> CameraMove(1.42f, 1.02f, travelY = -0.045f)
        "Dynamic · Vertical Chase" -> CameraMove(1.10f, 1.38f, travelX = 0.105f, travelY = 0.22f, rollDegrees = 2.2f, arcAmount = 1f, continuousRollDegrees = 0.8f, rapid = true, pathStyle = "drone_chase")
        "Dynamic · Drone Chase" -> CameraMove(1.32f, 1.10f, travelX = 0.10f, travelY = 0.17f, rollDegrees = 1.4f, continuousRollDegrees = 1.2f, rapid = true, pathStyle = "drone_chase")
        "Aerial · Vertical Pullback" -> CameraMove(1.52f, 1.06f, travelX = 0.025f, travelY = 0.24f, rollDegrees = 0.5f, pathStyle = "aerial_pullback")
        "Dynamic · Horizontal Chase" -> CameraMove(1.30f, 1.10f, travelX = 0.22f, travelY = 0.025f, rollDegrees = 1.1f, rapid = true, pathStyle = "horizontal_follow")
        "Dynamic · Spiral Rise" -> CameraMove(1.28f, 1.12f, travelX = 0.13f, travelY = 0.25f, rollDegrees = 1.8f, arcAmount = 1f, continuousRollDegrees = 3.5f, rapid = true, pathStyle = "spiral_rise")
        "Dynamic · Orbit Chase" -> CameraMove(1.24f, 1.12f, travelX = 0.12f, travelY = 0.10f, rollDegrees = 1.2f, arcAmount = 1f, continuousRollDegrees = 2.2f, rapid = true, pathStyle = "orbit_chase")
        "Dynamic · Rapid Orbit Chase" -> CameraMove(1.16f, 1.32f, travelX = 0.17f, travelY = 0.18f, rollDegrees = 2.2f, arcAmount = 1f, continuousRollDegrees = -2.5f, rapid = true, pathStyle = "orbit_chase")
        "Earth Zoom-Out" -> CameraMove(1.55f, 1.0f)
        "Drone Fly-In" -> CameraMove(1.35f, 1.12f, travelY = 0.10f)
        "Orbit 360°" -> CameraMove(1.18f, 1.18f, travelX = 0.045f, rollDegrees = 1.2f, arcAmount = 1f)
        "Cinematic Push-In" -> CameraMove(1.02f, 1.42f, travelY = -0.035f, arcAmount = 0.35f)
        "Reverse Dolly" -> CameraMove(1.42f, 1.02f, travelX = -0.045f, arcAmount = 0.25f)
        "Diagonal Reveal" -> CameraMove(1.22f, 1.18f, travelX = 0.14f, travelY = 0.12f, arcAmount = 0.6f)
        "Handheld Drift" -> CameraMove(1.12f, 1.16f, travelX = 0.035f, travelY = 0.025f, rollDegrees = 0.7f, arcAmount = 0.5f, pathStyle = "handheld")
        "Whip Pan" -> CameraMove(1.18f, 1.30f, travelX = 0.22f, rollDegrees = 2.5f, continuousRollDegrees = -1.5f, rapid = true, pathStyle = "whip")
        "Cinematic · S-Curve" -> CameraMove(1.08f, 1.28f, travelX = 0.11f, travelY = 0.035f, rollDegrees = 1.1f, pathStyle = "s_curve")
        "Cinematic · Parallax Sweep" -> CameraMove(1.18f, 1.22f, travelX = 0.12f, travelY = -0.025f, arcAmount = 1f, pathStyle = "parallax")
        "Dynamic · Corkscrew" -> CameraMove(1.12f, 1.34f, travelX = 0.10f, travelY = 0.10f, rollDegrees = 4f, continuousRollDegrees = 8f, rapid = true, pathStyle = "corkscrew")
        "Dynamic · Jib Reveal" -> CameraMove(1.30f, 1.10f, travelX = 0.035f, travelY = 0.16f, rollDegrees = 0.8f, pathStyle = "jib")
        "Dynamic · Snap Zoom" -> CameraMove(1.02f, 1.40f, travelY = -0.02f, rapid = true, pathStyle = "snap_zoom")
        "Cinematic · Orbit Arc" -> CameraMove(1.10f, 1.24f, travelX = 0.12f, travelY = 0.045f, rollDegrees = 1.4f, continuousRollDegrees = -1.2f, arcAmount = 1f, pathStyle = "orbit_arc")
        "Cinematic · Dolly Zoom" -> CameraMove(1.34f, 1.06f, travelX = 0.035f, travelY = 0.035f, pathStyle = "vertigo")
        "Dynamic · Roll & Rise" -> CameraMove(1.14f, 1.30f, travelX = 0.055f, travelY = 0.18f, rollDegrees = 3.2f, continuousRollDegrees = -4f, rapid = true, pathStyle = "jib")
        "Dynamic · Speed Ramp" -> CameraMove(1.06f, 1.38f, travelX = 0.13f, travelY = -0.04f, rollDegrees = 1.8f, rapid = true, pathStyle = "speed_ramp")
        else -> CameraMove(1.0f, 1.20f, travelX = -0.025f)
    }

    /**
     * Offline shot suggestion from image composition and the available depth field.
     * This is a conservative heuristic, not semantic scene understanding.
     */
    private fun smartCameraPreset(source: Bitmap, depthField: FloatArray?): String {
        val aspect = source.width.toFloat() / source.height.coerceAtLeast(1)
        var depthRange = 0f
        if (depthField != null && depthField.isNotEmpty()) {
            var low = 1f
            var high = 0f
            for (value in depthField) {
                low = minOf(low, value)
                high = maxOf(high, value)
            }
            depthRange = high - low
        }
        return when {
            aspect < 0.72f && depthRange > 0.22f -> "Dynamic · Jib Reveal"
            aspect < 0.72f -> "Cinematic Push-In"
            aspect > 1.55f && depthRange > 0.18f -> "Cinematic · Parallax Sweep"
            aspect > 1.55f -> "Outdoor · Tracking Shot"
            depthRange > 0.30f -> "Cinematic · Orbit Arc"
            depthRange > 0.16f -> "Cinematic · S-Curve"
            else -> "Indoor · Dolly In"
        }
    }

    private fun buildDepthGrid(depthMap: Bitmap): FloatArray {
        val grid = 32
        val pixels = IntArray(depthMap.width * depthMap.height)
        depthMap.getPixels(pixels, 0, depthMap.width, 0, 0, depthMap.width, depthMap.height)
        val sampled = FloatArray((grid + 1) * (grid + 1)) { index ->
            val x = index % (grid + 1)
            val y = index / (grid + 1)
            val px = (x.toFloat() / grid * (depthMap.width - 1)).toInt().coerceIn(0, depthMap.width - 1)
            val py = (y.toFloat() / grid * (depthMap.height - 1)).toInt().coerceIn(0, depthMap.height - 1)
            ((pixels[py * depthMap.width + px] ushr 24) and 0xFF) / 255f
        }
        // Robustly stretch the useful depth range while ignoring a few extreme pixels.
        // This makes subtle depth maps more usable without allowing outliers to dominate.
        val sorted = sampled.copyOf().apply { sort() }
        val low = sorted[(sorted.lastIndex * 0.05f).toInt()]
        val high = sorted[(sorted.lastIndex * 0.95f).toInt()]
        val range = high - low
        val raw = if (range < 0.035f) {
            FloatArray(sampled.size) { 0.5f }
        } else {
            FloatArray(sampled.size) { index ->
                ((sampled[index] - low) / range).coerceIn(0f, 1f)
            }
        }
        // Edge-aware 3x3 smoothing suppresses isolated depth spikes while avoiding
        // the heavy cross-edge blur of a plain Gaussian filter. Keeping foreground /
        // background boundaries sharper reduces facial and hairline deformation.
        return FloatArray(raw.size) { index ->
            val x = index % (grid + 1)
            val y = index / (grid + 1)
            val center = raw[index]
            var sum = 0f
            var weightSum = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val nx = (x + dx).coerceIn(0, grid)
                val ny = (y + dy).coerceIn(0, grid)
                val neighbor = raw[ny * (grid + 1) + nx]
                val spatialWeight = if (dx == 0 && dy == 0) 4f else if (dx == 0 || dy == 0) 2f else 1f
                val depthDifference = neighbor - center
                val rangeWeight = 1f / (1f + depthDifference * depthDifference * 144f)
                val weight = spatialWeight * rangeWeight
                sum += neighbor * weight
                weightSum += weight
            }
            if (weightSum > 0f) sum / weightSum else center
        }
    }

    private fun drawFrame(canvas: Canvas, paint: Paint, sources: List<Bitmap>, depthFields: List<FloatArray>, depthStrengths: List<Float>, frame: Int, total: Int, preset: String, motionIntensity: Float, transitionStyle: String, meshVertices: FloatArray, actorLayer: ActorAnimationLayer?, subjectScale: Float, subjectHorizontal: Float, subjectBottom: Float, actorMotionStyle: ActorMotionStyle, actorMeshVertices: FloatArray) {
        canvas.drawColor(android.graphics.Color.BLACK)
        val raw = frame.toFloat() / (total - 1).coerceAtLeast(1)
        val scenePosition = raw * sources.size
        val sceneIndex = scenePosition.toInt().coerceIn(0, sources.lastIndex)
        val local = (scenePosition - sceneIndex).coerceIn(0f, 1f)
        val move = cameraMove(if (preset == "Auto · Smart Director") smartCameraPreset(sources[sceneIndex], depthFields.getOrNull(sceneIndex)) else preset)
        val p = if (move.rapid) local * local * local * (local * (local * 6f - 15f) + 10f) else smooth(local)
        val transition = if (sceneIndex < sources.lastIndex && transitionStyle != "Cut")
            ((local - 0.78f) / 0.22f).coerceIn(0f, 1f) else 0f

        fun drawLayer(sourceIndex: Int, layerLocal: Float, alpha: Int) {
            val source = sources[sourceIndex]
            val layerMove = cameraMove(if (preset == "Auto · Smart Director") smartCameraPreset(source, depthFields.getOrNull(sourceIndex)) else preset)
            paint.alpha = alpha
            // Each incoming shot starts at its own opening camera position during the
            // cross-fade, rather than inheriting the outgoing shot's late-stage zoom.
            val t = layerLocal.coerceIn(0f, 1f)
            val layerProgress = if (layerMove.rapid) {
                t * t * t * (t * (t * 6f - 15f) + 10f)
            } else smooth(t)
            val zoomProgress = if (layerMove.pathStyle == "snap_zoom") {
                val snap = smooth((t / 0.58f).coerceIn(0f, 1f))
                (snap * 0.88f + layerProgress * 0.12f).coerceIn(0f, 1f)
            } else layerProgress
            val wave = kotlin.math.sin(t * Math.PI).toFloat()
            val arc = if (layerMove.arcAmount != 0f) kotlin.math.sin(t * Math.PI * 2.0).toFloat() else 0f
            val roll = (layerMove.rollDegrees * wave + layerMove.continuousRollDegrees * layerLocal) * motionIntensity
            // Add only the overscan required by the requested roll. This prevents
            // rotated portrait/landscape frames from exposing black corner wedges.
            val rollRadians = Math.toRadians(roll.toDouble())
            val rotationCos = kotlin.math.abs(kotlin.math.cos(rollRadians)).toFloat()
            val rotationSin = kotlin.math.abs(kotlin.math.sin(rollRadians)).toFloat()
            val rotationOverscan = maxOf(
                1f,
                (WIDTH * rotationCos + HEIGHT * rotationSin) / WIDTH,
                (HEIGHT * rotationCos + WIDTH * rotationSin) / HEIGHT
            )
            val requestedZoom = 1f + (layerMove.zoomStart - 1f + (layerMove.zoomEnd - layerMove.zoomStart) * zoomProgress) * motionIntensity
            val zoom = requestedZoom * rotationOverscan
            val base = maxOf(WIDTH.toFloat() / source.width, HEIGHT.toFloat() / source.height)
            val w = source.width * base * zoom
            val h = source.height * base * zoom
            val linearX = layerMove.travelX * (layerProgress - 0.5f) * 2f
            val linearY = -layerMove.travelY * (layerProgress - 0.5f) * 2f
            val pathX = when (layerMove.pathStyle) {
                "s_curve" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.075f
                "parallax" -> linearX + kotlin.math.sin(t * Math.PI * 2.0).toFloat() * 0.055f
                "corkscrew", "spiral_rise" -> linearX + kotlin.math.sin(t * Math.PI * 2.0).toFloat() * 0.075f
                "orbit_arc" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.085f
                "orbit_chase" -> linearX + kotlin.math.sin(t * Math.PI * 2.0).toFloat() * 0.055f
                "drone_chase" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.045f
                "aerial_pullback" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.025f
                "horizontal_follow" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.035f
                "handheld" -> linearX + kotlin.math.sin(t * Math.PI * 6.4).toFloat() * 0.0045f
                "vertigo" -> linearX + kotlin.math.sin(t * Math.PI).toFloat() * 0.018f
                "speed_ramp" -> layerMove.travelX * (smooth((t * 1.28f).coerceIn(0f, 1f)) - 0.5f) * 2f
                "whip" -> layerMove.travelX * ((smooth((t * 1.55f).coerceIn(0f, 1f)) * 1.65f) - 0.82f)
                else -> linearX + arc * 0.018f
            }
            val pathY = when (layerMove.pathStyle) {
                "parallax" -> linearY + kotlin.math.sin(t * Math.PI * 2.0).toFloat() * 0.018f
                "corkscrew" -> linearY + kotlin.math.cos(t * Math.PI * 2.0).toFloat() * 0.032f
                "spiral_rise" -> linearY - t * 0.045f + kotlin.math.cos(t * Math.PI * 2.0).toFloat() * 0.024f
                "orbit_chase" -> linearY + (1f - kotlin.math.cos(t * Math.PI * 2.0).toFloat()) * 0.018f
                "drone_chase" -> linearY - kotlin.math.sin(t * Math.PI).toFloat() * 0.085f
                "aerial_pullback" -> linearY - kotlin.math.sin(t * Math.PI).toFloat() * 0.055f
                "horizontal_follow" -> linearY + kotlin.math.sin(t * Math.PI * 2.0).toFloat() * 0.012f
                "orbit_arc" -> linearY + kotlin.math.sin(t * Math.PI).toFloat() * 0.028f
                "handheld" -> linearY + kotlin.math.sin(t * Math.PI * 5.2).toFloat() * 0.0035f
                "vertigo" -> linearY - kotlin.math.sin(t * Math.PI).toFloat() * 0.012f
                "speed_ramp" -> linearY + kotlin.math.sin(t * Math.PI).toFloat() * 0.018f
                "jib" -> linearY - kotlin.math.sin(t * Math.PI / 2.0).toFloat() * 0.075f
                "whip" -> linearY + kotlin.math.sin(t * Math.PI).toFloat() * 0.012f
                else -> linearY
            }
            val requestedX = pathX * WIDTH * motionIntensity
            val requestedY = pathY * HEIGHT * motionIntensity
            // Keep every camera move inside the image crop so no black edges flash into the MP4.
            val safeX = ((w - WIDTH) / 2f - 6f).coerceAtLeast(0f)
            val safeY = ((h - HEIGHT) / 2f - 6f).coerceAtLeast(0f)
            val driftX = requestedX.coerceIn(-safeX, safeX)
            val driftY = requestedY.coerceIn(-safeY, safeY)
            val left = (WIDTH - w) / 2f + driftX
            val top = (HEIGHT - h) / 2f + driftY
            val canvasSaveCount = canvas.save()
            try {
                canvas.rotate(roll, WIDTH / 2f, HEIGHT / 2f)

            val depthField = depthFields.getOrNull(sourceIndex)
            val depthStrength = depthStrengths.getOrNull(sourceIndex) ?: 0.16f
            if (depthField != null && depthField.size == 33 * 33) {
                // A 32x32 textured mesh bends each depth band by a small, depth-dependent
                // amount. This creates real image-space parallax in the encoded MP4.
                val mesh = 32
                val vertices = meshVertices
                for (row in 0..mesh) {
                    val fy = row.toFloat() / mesh
                    for (col in 0..mesh) {
                        val fx = col.toFloat() / mesh
                        val index = row * (mesh + 1) + col
                        val relativeDepth = depthField[index] - 0.5f
                        val parallaxX = -driftX * relativeDepth * depthStrength
                        val parallaxY = -driftY * relativeDepth * depthStrength
                        // A forward/backward camera move also changes apparent scale by depth.
                        // Keep this radial component deliberately small to avoid face warping.
                        val zoomParallax = (zoom - 1f) * relativeDepth * depthStrength *
                            maxOf(WIDTH, HEIGHT) * 0.10f
                        val radialX = (fx - 0.5f) * 2f * zoomParallax
                        val radialY = (fy - 0.5f) * 2f * zoomParallax
                        vertices[index * 2] = left + fx * w + parallaxX + radialX
                        vertices[index * 2 + 1] = top + fy * h + parallaxY + radialY
                    }
                }
                canvas.drawBitmapMesh(source, mesh, mesh, vertices, 0, null, 0, paint)
            } else {
                canvas.drawBitmap(source, null, android.graphics.RectF(left, top, left + w, top + h), paint)
            }
            if (actorLayer != null) {
                drawActorLayer(
                    canvas, paint, source, actorLayer, base, zoom, left, top,
                    subjectScale, subjectHorizontal, subjectBottom,
                    layerProgress, actorMotionStyle, alpha, actorMeshVertices
                )
            }
            } finally {
                // Always restore the canvas matrix/clip and shared Paint state, even if
                // mesh rendering or actor deformation throws before the layer completes.
                paint.alpha = 255
                canvas.restoreToCount(canvasSaveCount)
            }
        }

        val easedTransition = smooth(transition)
        val fadeIn = if (transitionStyle == "Fade to Black" && local < 0.22f)
            smooth((local / 0.22f).coerceIn(0f, 1f)) else 1f
        val fadeOut = if (transitionStyle == "Fade to Black" && local > 0.78f)
            1f - easedTransition else 1f
        val sceneAlpha = (255f * minOf(fadeIn, fadeOut)).toInt().coerceIn(0, 255)
        drawLayer(sceneIndex, local, sceneAlpha)
        if (transition > 0f && sceneIndex < sources.lastIndex && transitionStyle == "Crossfade") {
            drawLayer(sceneIndex + 1, transition, (easedTransition * 255f).toInt().coerceIn(0, 255))
        }

        // Soft edge vignette adds visual focus without hiding the subject or
        // applying a heavy black letterbox to the portrait composition.
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), VIGNETTE_PAINT)

        // Permanent creator signature: rendered into every frame before H.264 encoding.
        val signature = "# c. Majid. Naraghizadeh"
        val margin = 20f
        val textWidth = SIGNATURE_TEXT_PAINT.measureText(signature)
        val textX = WIDTH - margin - textWidth
        val baseline = HEIGHT - 25f
        canvas.drawRoundRect(textX - 10f, baseline - 25f, WIDTH - 10f, baseline + 8f, 9f, 9f, SIGNATURE_BACKGROUND_PAINT)
        canvas.drawText(signature, textX, baseline, SIGNATURE_TEXT_PAINT)
    }

    /**
     * Draws the transparent actor over the clean environment using a per-frame
     * confidence-limited 2D pose mesh. Camera transform is shared with the scene.
     */
    private fun drawActorLayer(
        canvas: Canvas,
        paint: Paint,
        background: Bitmap,
        actor: ActorAnimationLayer,
        cameraScale: Float,
        zoom: Float,
        cameraLeft: Float,
        cameraTop: Float,
        subjectScale: Float,
        subjectHorizontal: Float,
        subjectBottom: Float,
        progress: Float,
        actorMotionStyle: ActorMotionStyle,
        alpha: Int,
        meshVertices: FloatArray
    ) {
        val subject = actor.bitmap
        val scaleFactor = subjectScale.coerceIn(0.65f, 1.25f)
        val maxWidth = background.width * 0.72f * scaleFactor
        val maxHeight = background.height * 0.82f * scaleFactor
        val fit = minOf(maxWidth / subject.width, maxHeight / subject.height)
        val centerX = background.width * subjectHorizontal.coerceIn(0.2f, 0.8f)
        val bottomY = background.height * subjectBottom.coerceIn(0.65f, 0.98f)
        val actorLeft = centerX - subject.width * fit / 2f
        val actorTop = bottomY - subject.height * fit
        val transform = cameraScale * zoom
        val destination = android.graphics.RectF(
            cameraLeft + actorLeft * transform,
            cameraTop + actorTop * transform,
            cameraLeft + (actorLeft + subject.width * fit) * transform,
            cameraTop + (actorTop + subject.height * fit) * transform
        )
        if (actor.rig.joints.isEmpty()) {
            paint.alpha = alpha
            canvas.drawBitmap(subject, null, destination, paint)
            return
        }

        val targetJoints = if (actor.constraints.isSafeToPlan) {
            ActorMotionPlanner.poseAt(
                actor.rig, actor.constraints, actorMotionStyle, progress
            ).takeIf { it.isUsable }?.joints ?: actor.rig.joints
        } else actor.rig.joints

        val vertices = ActorMeshDeformer.buildVertices(
            subject.width, subject.height, actor.rig.joints, targetJoints, ACTOR_MESH_SETTINGS, meshVertices
        )
        for (index in vertices.indices step 2) {
            vertices[index] = cameraLeft + (actorLeft + vertices[index] * fit) * transform
            vertices[index + 1] = cameraTop + (actorTop + vertices[index + 1] * fit) * transform
        }
        paint.alpha = alpha
        canvas.drawBitmapMesh(subject, 32, 32, vertices, 0, null, 0, paint)
    }

    /**
     * Last-resort visible-frame recovery. It deliberately bypasses depth mesh, camera
     * transforms, vignette and color grading so a rendering defect cannot encode black.
     */
    private fun drawEmergencyFrame(
        canvas: Canvas,
        sources: List<Bitmap>,
        frame: Int,
        total: Int,
        transitionStyle: String
    ) {
        require(sources.isNotEmpty()) { "هیچ تصویر مبنایی برای بازیابی فریم وجود ندارد." }
        val progress = frame.toFloat() / (total - 1).coerceAtLeast(1)
        val scenePosition = progress * sources.size
        val sceneIndex = scenePosition.toInt().coerceIn(0, sources.lastIndex)
        val local = (scenePosition - sceneIndex).coerceIn(0f, 1f)
        val transition = if (sceneIndex < sources.lastIndex && transitionStyle == "Crossfade") {
            smooth(((local - 0.78f) / 0.22f).coerceIn(0f, 1f))
        } else 0f

        canvas.drawColor(android.graphics.Color.BLACK)

        fun drawSource(index: Int, alpha: Int) {
            val source = sources[index]
            check(!source.isRecycled && source.width > 1 && source.height > 1) {
                "تصویر مبنا برای بازیابی فریم معتبر نیست."
            }
            val scale = maxOf(WIDTH.toFloat() / source.width, HEIGHT.toFloat() / source.height)
            val drawWidth = source.width * scale
            val drawHeight = source.height * scale
            val destination = android.graphics.RectF(
                (WIDTH - drawWidth) / 2f,
                (HEIGHT - drawHeight) / 2f,
                (WIDTH + drawWidth) / 2f,
                (HEIGHT + drawHeight) / 2f
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.alpha = alpha.coerceIn(0, 255)
            }
            canvas.drawBitmap(source, null, destination, paint)
        }

        val baseAlpha = if (transitionStyle == "Fade to Black") {
            when {
                local < 0.22f -> (smooth((local / 0.22f).coerceIn(0f, 1f)) * 255f).toInt()
                local > 0.78f -> ((1f - smooth(((local - 0.78f) / 0.22f).coerceIn(0f, 1f))) * 255f).toInt()
                else -> 255
            }
        } else 255
        drawSource(sceneIndex, baseAlpha)
        if (transition > 0f && sceneIndex < sources.lastIndex) {
            drawSource(sceneIndex + 1, (transition * 255f).toInt())
        }
    }

    private fun toYuv420(
        bitmap: Bitmap,
        pixels: IntArray,
        bytes: ByteArray,
        colorFormat: Int,
        stride: Int,
        sliceHeight: Int
    ): ByteArray {
        require(
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar ||
                colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        ) { "چیدمان رنگ ورودی انکودر پشتیبانی نمی‌شود." }
        val width = bitmap.width
        val height = bitmap.height
        require(width % 2 == 0 && height % 2 == 0) { "ابعاد فریم برای کدگذاری YUV420 باید زوج باشد." }
        require(stride >= width && sliceHeight >= height && stride % 2 == 0 && sliceHeight % 2 == 0) {
            "stride یا slice-height انکودر برای YUV420 معتبر نیست."
        }
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        Yuv420FrameConverter.convert(
            pixels = pixels,
            width = width,
            height = height,
            stride = stride,
            sliceHeight = sliceHeight,
            semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            output = bytes
        )
        return bytes
    }
}

package com.cinemaker.ai

/** Stable diagnostic identifiers; never renumber or reuse published codes. */
internal enum class CineMakerErrorCode(val code: String, val title: String) {
 INPUT_VALIDATION("CMA-1001","اعتبارسنجی ورودی"),
 CAMERA_PRESET_UNSUPPORTED("CMA-1101","حرکت دوربین پشتیبانی‌نشده"),
 CAMERA_ORBIT_360("CMA-1110","حرکت دوربین Orbit 360"),
 CAMERA_DOLLY_IN("CMA-1111","حرکت دوربین Dolly In"),
 CAMERA_DOLLY_OUT("CMA-1112","حرکت دوربین Dolly Out"),
 CAMERA_DRONE_FLY_IN("CMA-1113","حرکت دوربین Drone Fly-In"),
 CAMERA_EPIC_ARC("CMA-1114","حرکت دوربین Epic Arc"),
 IMAGE_DECODE("CMA-1201","خواندن تصویر"),
 SUBJECT_SEGMENTATION("CMA-1301","جداسازی سوژه"),
 POSE_ANALYSIS("CMA-1302","تحلیل مفاصل و اسکلت"),
 ACTOR_RIG_BUILD("CMA-1303","ساخت ریگ سوژه"),
 ACTOR_MOTION_PLAN("CMA-1304","برنامه‌ریزی حرکت سوژه"),
 ACTOR_MOTION_IDLE("CMA-1310","حرکت بدن: حالت ایستا"),
 ACTOR_MOTION_WALK("CMA-1311","حرکت بدن: راه‌رفتن"),
 ACTOR_MOTION_TURN("CMA-1312","حرکت بدن: چرخش"),
 ACTOR_MOTION_WAVE("CMA-1313","حرکت بدن: دست تکان دادن"),
 DEPTH_ESTIMATION("CMA-2001","تخمین عمق"),
 DEPTH_MESH_BUILD("CMA-2002","ساخت مش عمقی"),
 VOLUMETRIC_MESH_VALIDATION("CMA-2003","اعتبارسنجی مش حجمی"),
 EGL_INITIALIZATION("CMA-3001","راه‌اندازی EGL"),
 EGL_SHADER("CMA-3002","راه‌اندازی شیدر"),
 EGL_TEXTURE_UPLOAD("CMA-3003","بارگذاری بافت"),
 EGL_FRAME_RENDER("CMA-3004","رندر فریم EGL"),
 EGL_FRAME_PRESENT("CMA-3005","ارسال فریم به سطح خروجی"),
 AVC_ENCODER_CREATE("CMA-4001","ساخت رمزگذار AVC"),
 AVC_ENCODER_DRAIN("CMA-4002","دریافت فریم رمزگذاری‌شده"),
 AVC_ENCODER_EOS("CMA-4003","پایان رمزگذاری AVC"),
 AUDIO_DECODE("CMA-5001","رمزگشایی صدا"),
 AUDIO_ENCODE("CMA-5002","رمزگذاری AAC"),
 AUDIO_MUX("CMA-5003","ترکیب صدای MP4"),
 MP4_MUX("CMA-6001","ترکیب ترک‌های MP4"),
 MP4_VERIFY_VIDEO("CMA-6002","اعتبارسنجی تصویر MP4"),
 MP4_VERIFY_AUDIO("CMA-6003","اعتبارسنجی صدای MP4"),
 GALLERY_PUBLISH("CMA-6004","ذخیره و انتشار در گالری"),
 CLEANUP("CMA-9001","آزادسازی منابع"),
 UNKNOWN("CMA-9999","خطای طبقه‌بندی‌نشده");

 companion object {
  fun resolve(stage: String, category: String): CineMakerErrorCode = when {
   category.contains("ACTOR_MOTION_IDLE",true) -> ACTOR_MOTION_IDLE
   category.contains("ACTOR_MOTION_WALK",true) -> ACTOR_MOTION_WALK
   category.contains("ACTOR_MOTION_TURN",true) -> ACTOR_MOTION_TURN
   category.contains("ACTOR_MOTION_WAVE",true) -> ACTOR_MOTION_WAVE
   category.contains("CAMERA_ORBIT_360",true) -> CAMERA_ORBIT_360
   category.contains("CAMERA_DOLLY_IN",true) -> CAMERA_DOLLY_IN
   category.contains("CAMERA_DOLLY_OUT",true) -> CAMERA_DOLLY_OUT
   category.contains("CAMERA_DRONE_FLY_IN",true) -> CAMERA_DRONE_FLY_IN
   category.contains("CAMERA_EPIC_ARC",true) -> CAMERA_EPIC_ARC
   category.contains("CAMERA",true) -> CAMERA_PRESET_UNSUPPORTED
   category.contains("POSE",true) -> POSE_ANALYSIS
   category.contains("ACTOR_RIG",true) -> ACTOR_RIG_BUILD
   category.contains("SEGMENTATION",true) -> SUBJECT_SEGMENTATION
   category.contains("DEPTH_MESH",true) -> DEPTH_MESH_BUILD
   category.contains("DEPTH",true) -> DEPTH_ESTIMATION
   category.contains("EGL_INITIALIZATION",true) -> EGL_INITIALIZATION
   category.contains("EGL_SHADER",true) -> EGL_SHADER
   category.contains("EGL_TEXTURE",true) -> EGL_TEXTURE_UPLOAD
   category.contains("EGL_FRAME",true) || category.contains("FRAME_RENDER",true) -> EGL_FRAME_RENDER
   category.contains("AVC_ENCODER_DRAIN",true) -> AVC_ENCODER_DRAIN
   category.contains("AVC_ENCODER_EOS",true) -> AVC_ENCODER_EOS
   category.contains("AVC_ENCODER",true) || category.contains("ENCODER",true) -> AVC_ENCODER_CREATE
   category.contains("AUDIO_MUX",true) -> AUDIO_MUX
   category.contains("AUDIO_DECODE",true) -> AUDIO_DECODE
   category.contains("AUDIO",true) -> AUDIO_ENCODE
   category.contains("MP4_AUDIO",true) -> MP4_VERIFY_AUDIO
   category.contains("MP4_MUX",true) -> MP4_MUX
   category.contains("MP4",true) -> MP4_VERIFY_VIDEO
   category.contains("PUBLISH",true) -> GALLERY_PUBLISH
   stage.contains("ورودی") -> INPUT_VALIDATION
   stage.contains("تصویر") || stage.contains("عکس") -> IMAGE_DECODE
   stage.contains("جداسازی سوژه") -> SUBJECT_SEGMENTATION
   stage.contains("اسکلت") || stage.contains("مفصل") -> POSE_ANALYSIS
   stage.contains("ریگ") -> ACTOR_RIG_BUILD
   stage.contains("عمق") -> DEPTH_ESTIMATION
   stage.contains("مش") -> DEPTH_MESH_BUILD
   stage.contains("EGL") || stage.contains("Surface") -> EGL_FRAME_RENDER
   stage.contains("صدا") -> AUDIO_ENCODE
   stage.contains("MP4") || stage.contains("ویدئو") -> MP4_VERIFY_VIDEO
   stage.contains("گالری") -> GALLERY_PUBLISH
   else -> UNKNOWN
  }
  fun forCameraPath(path: CameraPath): CineMakerErrorCode = when (path) {
   CameraPath.ORBIT_360 -> CAMERA_ORBIT_360
   CameraPath.DOLLY_IN -> CAMERA_DOLLY_IN
   CameraPath.DOLLY_OUT -> CAMERA_DOLLY_OUT
   CameraPath.DRONE_FLY_IN -> CAMERA_DRONE_FLY_IN
   CameraPath.EPIC_ARC -> CAMERA_EPIC_ARC
  }
  fun forActorMotion(style: ActorMotionStyle): CineMakerErrorCode = when (style) {
   ActorMotionStyle.IDLE -> ACTOR_MOTION_IDLE
   ActorMotionStyle.WALK -> ACTOR_MOTION_WALK
   ActorMotionStyle.TURN -> ACTOR_MOTION_TURN
   ActorMotionStyle.WAVE -> ACTOR_MOTION_WAVE
  }
 }
}

/** Carries a classified action failure through cleanup layers without losing its code. */
internal class CineMakerActionException(
 val diagnosticCode: CineMakerErrorCode,
 message: String,
 cause: Throwable
) : IllegalStateException(message, cause)

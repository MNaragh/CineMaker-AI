package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class CineMakerErrorCodeTest {
 @Test fun cameraPresetFailureHasStableDedicatedCode() {
  assertEquals("CMA-1101", CineMakerErrorCode.resolve("اعتبارسنجی حرکت دوربین", "CAMERA_PRESET_UNSUPPORTED").code)
 }
 @Test fun everyCameraPathHasItsOwnDiagnosticCode() {
  assertEquals("CMA-1110", CineMakerErrorCode.resolve("حرکت دوربین", "CAMERA_ORBIT_360_FAILED").code)
  assertEquals("CMA-1111", CineMakerErrorCode.resolve("حرکت دوربین", "CAMERA_DOLLY_IN_FAILED").code)
  assertEquals("CMA-1112", CineMakerErrorCode.resolve("حرکت دوربین", "CAMERA_DOLLY_OUT_FAILED").code)
  assertEquals("CMA-1113", CineMakerErrorCode.resolve("حرکت دوربین", "CAMERA_DRONE_FLY_IN_FAILED").code)
  assertEquals("CMA-1114", CineMakerErrorCode.resolve("حرکت دوربین", "CAMERA_EPIC_ARC_FAILED").code)
 }
 @Test fun everyCameraPathHasItsOwnRuntimeCode() {
  assertEquals("CMA-1110", CineMakerErrorCode.forCameraPath(CameraPath.ORBIT_360).code)
  assertEquals("CMA-1111", CineMakerErrorCode.forCameraPath(CameraPath.DOLLY_IN).code)
  assertEquals("CMA-1112", CineMakerErrorCode.forCameraPath(CameraPath.DOLLY_OUT).code)
  assertEquals("CMA-1113", CineMakerErrorCode.forCameraPath(CameraPath.DRONE_FLY_IN).code)
  assertEquals("CMA-1114", CineMakerErrorCode.forCameraPath(CameraPath.EPIC_ARC).code)
 }
 @Test fun everyActorMotionHasItsOwnDiagnosticCode() {
  assertEquals("CMA-1310", CineMakerErrorCode.forActorMotion(ActorMotionStyle.IDLE).code)
  assertEquals("CMA-1311", CineMakerErrorCode.forActorMotion(ActorMotionStyle.WALK).code)
  assertEquals("CMA-1312", CineMakerErrorCode.forActorMotion(ActorMotionStyle.TURN).code)
  assertEquals("CMA-1313", CineMakerErrorCode.forActorMotion(ActorMotionStyle.WAVE).code)
 }
 @Test fun depthMeshFailureIsNotMisclassifiedAsDepthInference() {
  assertEquals("CMA-2002", CineMakerErrorCode.resolve("ساخت مش عمقی فریم", "DEPTH_MESH_BUILD_FAILED").code)
 }
 @Test fun eglFrameFailureHasItsOwnCode() {
  assertEquals("CMA-3004", CineMakerErrorCode.resolve("رندر فریم با EGL", "EGL_FRAME_RENDER_FAILED").code)
 }
 @Test fun encoderDrainFailureHasItsOwnCode() {
  assertEquals("CMA-4002", CineMakerErrorCode.resolve("دریافت خروجی رمزگذار AVC", "AVC_ENCODER_DRAIN_FAILED").code)
 }
 @Test fun encoderCreationAndEosAreDistinct() {
  assertEquals("CMA-4001", CineMakerErrorCode.resolve("ساخت رمزگذار AVC", "AVC_ENCODER_CREATE_FAILED").code)
  assertEquals("CMA-4003", CineMakerErrorCode.resolve("پایان ورودی رمزگذار", "AVC_ENCODER_EOS_FAILED").code)
 }
 @Test fun audioMuxIsDistinctFromAacEncoding() {
  assertEquals("CMA-5003", CineMakerErrorCode.resolve("ترکیب صدای MP4", "AUDIO_MUX_FAILED").code)
 }
 @Test fun unknownFailuresRemainExplicitlyUnclassified() {
  assertEquals("CMA-9999", CineMakerErrorCode.resolve("مرحله نامعلوم", "UNCLASSIFIED").code)
 }
}

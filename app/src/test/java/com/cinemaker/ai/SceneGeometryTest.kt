package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneGeometryTest {
    @Test
    fun flatDepthBuildsRegularGridWithTwoTrianglesPerCell() {
        val mesh = DepthSceneMeshBuilder.build(FloatArray(12) { 0.5f }, 4, 3)
        assertEquals(12, mesh.vertexCount)
        assertEquals(12, mesh.triangleCount)
        assertEquals(-0.9f, mesh.positions[0], 0.0001f)
        assertEquals(1.6f, mesh.positions[1], 0.0001f)
        assertEquals(24, mesh.textureCoordinates.size)
        assertEquals(1f, mesh.textureCoordinates[6], 0.0001f)
    }

    @Test
    fun meshPreservesPortraitAndLandscapeAspectRatios() {
        val portrait = DepthSceneMeshBuilder.build(FloatArray(4) { 0.5f }, 2, 2, sourceAspectRatio = 9f / 16f)
        val landscape = DepthSceneMeshBuilder.build(FloatArray(4) { 0.5f }, 2, 2, sourceAspectRatio = 16f / 9f)
        assertEquals(-0.9f, portrait.positions[0], 0.0001f)
        assertEquals(1.6f, portrait.positions[1], 0.0001f)
        assertEquals(-1.6f, landscape.positions[0], 0.0001f)
        assertEquals(0.9f, landscape.positions[1], 0.0001f)
    }

    @Test
    fun worldHeightScalesTheSceneWithoutChangingTextureCoordinates() {
        val compact = DepthSceneMeshBuilder.build(FloatArray(4) { 0.5f }, 2, 2, worldHeight = 1f)
        val cinematic = DepthSceneMeshBuilder.build(FloatArray(4) { 0.5f }, 2, 2, worldHeight = 3.2f)
        assertEquals(3.2f, cinematic.positions[1] / compact.positions[1], 0.0001f)
        assertEquals(compact.textureCoordinates.toList(), cinematic.textureCoordinates.toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidWorldHeightIsRejected() {
        DepthSceneMeshBuilder.build(FloatArray(4), 2, 2, worldHeight = 0f)
    }

    @Test
    fun strongDepthEdgeDoesNotCreateStretchingTriangles() {
        val depth = floatArrayOf(
            0.1f, 0.1f, 0.9f,
            0.1f, 0.1f, 0.9f,
            0.1f, 0.1f, 0.9f
        )
        val mesh = DepthSceneMeshBuilder.build(depth, 3, 3, discontinuityThreshold = 0.2f)
        assertEquals(4, mesh.triangleCount)
        assertTrue(mesh.indices.all { it in 0..8 })
    }

    @Test
    fun depthValuesAreClampedToFiniteSceneDisplacement() {
        val mesh = DepthSceneMeshBuilder.build(floatArrayOf(-2f, 2f, -1f, 3f), 2, 2, depthScale = 0.8f)
        assertEquals(-0.4f, mesh.positions[2], 0.0001f)
        assertEquals(0.4f, mesh.positions[5], 0.0001f)
        assertTrue(mesh.positions.all { it.isFinite() })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonFiniteDepthSamples() {
        DepthSceneMeshBuilder.build(floatArrayOf(0f, Float.NaN, 0f, 1f), 2, 2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDepthMapWithWrongSampleCount() {
        DepthSceneMeshBuilder.build(FloatArray(5), 3, 3)
    }

    @Test
    fun publicCinematicPresetsResolveToStableWorldCameraPaths() {
        assertEquals(CameraPath.ORBIT_360, CameraTrajectory.pathForPreset("Orbit 360°"))
        assertEquals(CameraPath.DRONE_FLY_IN, CameraTrajectory.pathForPreset("Drone Fly-In"))
        assertEquals(CameraPath.DOLLY_OUT, CameraTrajectory.pathForPreset("Earth Zoom-Out"))
        assertEquals(CameraPath.EPIC_ARC, CameraTrajectory.pathForPreset("Epic Shot"))
    }

    @Test
    fun singleViewExportRejectsOrbitUntilHiddenSurfacesExist() {
        listOf("Orbit 360°", "Orbit 360", "Dynamic · Orbit Chase",
            "Dynamic · Rapid Orbit Chase", "Cinematic · Orbit Arc").forEach { preset ->
            try {
                CameraTrajectory.validateSingleViewPreset(preset)
                throw AssertionError("Single-view 360 orbit alias must not be advertised: $preset")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("سطوح پنهان"))
            }
        }
        listOf("Epic Shot", "Drone Fly-In", "Earth Zoom-Out").forEach {
            CameraTrajectory.validateSingleViewPreset(it)
        }
    }

    @Test
    fun orbitCameraMovesAroundWorldOriginAndClosesLoop() {
        val start = CameraTrajectory.sample(CameraPath.ORBIT_360, 0f)
        val middle = CameraTrajectory.sample(CameraPath.ORBIT_360, 0.25f)
        val end = CameraTrajectory.sample(CameraPath.ORBIT_360, 1f)
        assertNotEquals(start.eyeX, middle.eyeX)
        assertEquals(start.eyeX, end.eyeX, 0.0001f)
        assertEquals(start.eyeZ, end.eyeZ, 0.0001f)
    }

    @Test
    fun supportedCameraPathsRemainFiniteAndContinuousAcrossTheShot() {
        listOf(CameraPath.DOLLY_IN, CameraPath.DOLLY_OUT, CameraPath.DRONE_FLY_IN, CameraPath.EPIC_ARC).forEach { path ->
            var previous = CameraTrajectory.sample(path, 0f)
            for (step in 1..100) {
                val current = CameraTrajectory.sample(path, step / 100f)
                val values = listOf(current.eyeX, current.eyeY, current.eyeZ,
                    current.targetX, current.targetY, current.targetZ)
                assertTrue(values.all { it.isFinite() })
                val delta = kotlin.math.sqrt(
                    (current.eyeX - previous.eyeX) * (current.eyeX - previous.eyeX) +
                    (current.eyeY - previous.eyeY) * (current.eyeY - previous.eyeY) +
                    (current.eyeZ - previous.eyeZ) * (current.eyeZ - previous.eyeZ)
                )
                assertTrue("Camera path $path has a discontinuity at step $step: $delta", delta < 0.25f)
                previous = current
            }
        }
    }

    @Test
    fun dollyMovesCameraForwardWithoutChangingTarget() {
        val start = CameraTrajectory.sample(CameraPath.DOLLY_IN, 0f)
        val end = CameraTrajectory.sample(CameraPath.DOLLY_IN, 1f)
        assertTrue(end.eyeZ < start.eyeZ)
        assertEquals(start.targetZ, end.targetZ, 0f)
    }

    @Test
    fun dollyOutMovesCameraAwayWithoutChangingTarget() {
        val start = CameraTrajectory.sample(CameraPath.DOLLY_OUT, 0f)
        val end = CameraTrajectory.sample(CameraPath.DOLLY_OUT, 1f)
        assertTrue(end.eyeZ > start.eyeZ)
        assertEquals(start.targetZ, end.targetZ, 0f)
        assertEquals(CameraPath.DOLLY_OUT, CameraTrajectory.pathForPreset("Earth Zoom-Out"))
        assertEquals(CameraPath.DOLLY_OUT, CameraTrajectory.pathForPreset("Outdoor · Epic Pullback"))
    }

    @Test
    fun droneFlyInLowersAndAdvancesCamera() {
        val start = CameraTrajectory.sample(CameraPath.DRONE_FLY_IN, 0f)
        val end = CameraTrajectory.sample(CameraPath.DRONE_FLY_IN, 1f)
        assertTrue(end.eyeY < start.eyeY)
        assertTrue(end.eyeZ < start.eyeZ)
    }
}

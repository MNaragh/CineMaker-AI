package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SceneReconstructionEvidenceTest {
    @Test
    fun singleImageDepthIsRecordedOnlyAsObservedFrontSurface() {
        val mesh = DepthSceneMeshBuilder.build(FloatArray(16) { 0.5f }, 4, 4)
        val evidence = SceneReconstructionEvidence.fromSingleViewDepthMesh(mesh)
        assertEquals(1, evidence.inputViewCount)
        assertEquals(16, evidence.observedSurfaceVertexCount)
        assertEquals(0, evidence.inferredSurfaceVertexCount)
        assertEquals(0, evidence.generatedSurfaceVertexCount)
        assertEquals(SceneReconstructionEvidence.HiddenSurfaceState.NOT_OBSERVED,
            evidence.hiddenSurfaceState)
        assertEquals(SceneReconstructionEvidence.DepthSemantics.RELATIVE_MONOCULAR,
            evidence.depthSemantics)
    }

    @Test
    fun hiddenSurfacesCannotBeClaimedAsObservedOnlyEvidence() {
        assertThrows(IllegalArgumentException::class.java) {
            SceneReconstructionEvidence(
                inputViewCount = 1,
                observedSurfaceVertexCount = 10,
                inferredSurfaceVertexCount = 2,
                generatedSurfaceVertexCount = 0,
                hiddenSurfaceState = SceneReconstructionEvidence.HiddenSurfaceState.NOT_OBSERVED,
                depthSemantics = SceneReconstructionEvidence.DepthSemantics.RELATIVE_MONOCULAR
            )
        }
    }

    @Test
    fun metricDepthCannotBeAssignedToSingleViewRelativeEvidenceByDefault() {
        assertThrows(IllegalArgumentException::class.java) {
            SceneReconstructionEvidence(
                inputViewCount = 2,
                observedSurfaceVertexCount = 10,
                inferredSurfaceVertexCount = 0,
                generatedSurfaceVertexCount = 0,
                hiddenSurfaceState = SceneReconstructionEvidence.HiddenSurfaceState.NOT_OBSERVED,
                depthSemantics = SceneReconstructionEvidence.DepthSemantics.RELATIVE_MONOCULAR
            )
        }
    }
}

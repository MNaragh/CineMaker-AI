package com.cinemaker.ai

/**
 * Provenance contract for geometry reconstructed from photographs.
 * A monocular depth map only observes the camera-facing surface; it must never
 * be reported as evidence for the unseen back or occluded parts of a scene.
 */
internal data class SceneReconstructionEvidence(
    val inputViewCount: Int,
    val observedSurfaceVertexCount: Int,
    val inferredSurfaceVertexCount: Int,
    val generatedSurfaceVertexCount: Int,
    val hiddenSurfaceState: HiddenSurfaceState,
    val depthSemantics: DepthSemantics
) {
    enum class HiddenSurfaceState {
        NOT_OBSERVED,
        INFERRED_WITH_UNCERTAINTY,
        GENERATED_WITH_PROVENANCE
    }

    enum class DepthSemantics {
        RELATIVE_MONOCULAR,
        CALIBRATED_METRIC
    }

    init {
        require(inputViewCount > 0) { "At least one source view is required." }
        require(observedSurfaceVertexCount >= 0 && inferredSurfaceVertexCount >= 0 &&
            generatedSurfaceVertexCount >= 0) { "Surface evidence counts cannot be negative." }
        require(observedSurfaceVertexCount + inferredSurfaceVertexCount +
            generatedSurfaceVertexCount > 0) { "Scene evidence must describe at least one surface vertex." }
        if (hiddenSurfaceState == HiddenSurfaceState.NOT_OBSERVED) {
            require(inferredSurfaceVertexCount == 0 && generatedSurfaceVertexCount == 0) {
                "Unobserved hidden surfaces cannot be counted as inferred or generated."
            }
        }
        if (depthSemantics == DepthSemantics.RELATIVE_MONOCULAR) {
            require(inputViewCount == 1) {
                "Relative monocular depth semantics must describe exactly one source view."
            }
        }
    }

    companion object {
        fun fromSingleViewDepthMesh(mesh: DepthSceneMesh): SceneReconstructionEvidence {
            require(mesh.vertexCount > 0) { "Depth mesh contains no observed vertices." }
            return SceneReconstructionEvidence(
                inputViewCount = 1,
                observedSurfaceVertexCount = mesh.vertexCount,
                inferredSurfaceVertexCount = 0,
                generatedSurfaceVertexCount = 0,
                hiddenSurfaceState = HiddenSurfaceState.NOT_OBSERVED,
                depthSemantics = DepthSemantics.RELATIVE_MONOCULAR
            )
        }
    }
}

package org.tavall.qa.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable verification state for one operator inspecting one surface at one module generation.
 */
public record SurfaceVerificationRecord(
        String surfaceId,
        String moduleId,
        String moduleGeneration,
        String revision,
        String environment,
        String operatorAccountId,
        SurfaceInspectionState state,
        String evidenceSummary,
        Instant inspectedAt,
        Instant verifiedAt
) {
    public SurfaceVerificationRecord {
        requireText(surfaceId, "surfaceId");
        requireText(moduleId, "moduleId");
        requireText(moduleGeneration, "moduleGeneration");
        requireText(revision, "revision");
        requireText(environment, "environment");
        requireText(operatorAccountId, "operatorAccountId");
        Objects.requireNonNull(state, "state");
        if (state == SurfaceInspectionState.HV) {
            requireText(evidenceSummary, "evidenceSummary");
            Objects.requireNonNull(verifiedAt, "verifiedAt");
        }
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}

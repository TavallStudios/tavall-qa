package org.tavall.qa.domain;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tracks per-operator surface inspection state and enforces the canonical QA verification
 * invariants:
 *
 * <ul>
 *   <li>Inspection telemetry (seen / inspected) never promotes a surface to
 *       {@link SurfaceInspectionState#HV}.</li>
 *   <li>Human verification requires a non-blank operator account id and linked evidence, and is
 *       recorded against the exact module generation and revision.</li>
 *   <li>A new module generation or revision marks previously verified records
 *       {@link SurfaceInspectionState#STALE} and resets unverified records to
 *       {@link SurfaceInspectionState#NEW}.</li>
 * </ul>
 *
 * <p>Records are keyed by {@code (operatorAccountId, surfaceId)} so two operators maintain
 * independent inspection state on the same surface. Verification queries span all operators.
 */
public final class SurfaceVerificationTracker {
    private final Clock clock;
    private final Map<RecordKey, SurfaceVerificationRecord> records = new LinkedHashMap<>();

    public SurfaceVerificationTracker() {
        this(Clock.systemUTC());
    }

    public SurfaceVerificationTracker(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Marks the surface as seen by the operator. Only advances NEW to SEEN. */
    public synchronized SurfaceVerificationRecord recordSeen(
            String operatorAccountId,
            String surfaceId,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment
    ) {
        return recordTelemetry(operatorAccountId, surfaceId, moduleId, moduleGeneration, revision,
                environment, SurfaceInspectionState.SEEN);
    }

    /** Marks the surface as inspected by the operator. Never promotes to HV. */
    public synchronized SurfaceVerificationRecord recordInspected(
            String operatorAccountId,
            String surfaceId,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment
    ) {
        return recordTelemetry(operatorAccountId, surfaceId, moduleId, moduleGeneration, revision,
                environment, SurfaceInspectionState.INSPECTED);
    }

    /** Explicitly flags the surface as needing human verification. Never downgrades HV. */
    public synchronized SurfaceVerificationRecord recordNeedsHumanVerification(
            String operatorAccountId,
            String surfaceId,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment
    ) {
        requireText(operatorAccountId, "operatorAccountId");
        requireText(surfaceId, "surfaceId");
        requireText(moduleId, "moduleId");
        requireText(moduleGeneration, "moduleGeneration");
        requireText(revision, "revision");
        requireText(environment, "environment");

        RecordKey key = new RecordKey(operatorAccountId, surfaceId);
        SurfaceVerificationRecord existing = currentForMetadata(
                key, moduleId, moduleGeneration, revision, environment);
        if (existing != null && existing.state() == SurfaceInspectionState.HV) {
            return existing;
        }
        SurfaceVerificationRecord updated = new SurfaceVerificationRecord(
                surfaceId,
                moduleId,
                moduleGeneration,
                revision,
                environment,
                operatorAccountId,
                SurfaceInspectionState.NHV,
                null,
                null,
                null
        );
        records.put(key, updated);
        return updated;
    }

    /**
     * Records explicit human verification for the exact module generation and revision. Requires
     * a non-blank operator account id and non-blank evidence summary.
     */
    public synchronized SurfaceVerificationRecord recordHumanVerification(
            String operatorAccountId,
            String surfaceId,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment,
            String evidenceSummary
    ) {
        requireText(operatorAccountId, "operatorAccountId");
        requireText(surfaceId, "surfaceId");
        requireText(moduleId, "moduleId");
        requireText(moduleGeneration, "moduleGeneration");
        requireText(revision, "revision");
        requireText(environment, "environment");
        requireText(evidenceSummary, "evidenceSummary");

        Instant now = Instant.now(clock);
        RecordKey key = new RecordKey(operatorAccountId, surfaceId);
        SurfaceVerificationRecord updated = new SurfaceVerificationRecord(
                surfaceId,
                moduleId,
                moduleGeneration,
                revision,
                environment,
                operatorAccountId,
                SurfaceInspectionState.HV,
                evidenceSummary,
                now,
                now
        );
        records.put(key, updated);
        return updated;
    }

    /**
     * Signals a new module generation or revision for a surface. Previously HV records become
     * STALE; all other records reset to NEW for the new generation.
     *
     * @return the updated records for the surface, in insertion order
     */
    public synchronized List<SurfaceVerificationRecord> onNewGeneration(
            String surfaceId,
            String newModuleGeneration,
            String newRevision
    ) {
        requireText(surfaceId, "surfaceId");
        requireText(newModuleGeneration, "newModuleGeneration");
        requireText(newRevision, "newRevision");

        List<SurfaceVerificationRecord> updated = new ArrayList<>();
        for (Map.Entry<RecordKey, SurfaceVerificationRecord> entry : records.entrySet()) {
            RecordKey key = entry.getKey();
            if (!key.surfaceId().equals(surfaceId)) {
                continue;
            }
            SurfaceVerificationRecord record = entry.getValue();
            if (record.moduleGeneration().equals(newModuleGeneration)
                    && record.revision().equals(newRevision)) {
                updated.add(record);
                continue;
            }
            boolean wasVerified = record.state() == SurfaceInspectionState.HV
                    || record.state() == SurfaceInspectionState.STALE;
            SurfaceVerificationRecord next = new SurfaceVerificationRecord(
                    record.surfaceId(),
                    record.moduleId(),
                    newModuleGeneration,
                    newRevision,
                    record.environment(),
                    record.operatorAccountId(),
                    wasVerified ? SurfaceInspectionState.STALE : SurfaceInspectionState.NEW,
                    wasVerified ? record.evidenceSummary() : null,
                    wasVerified ? record.inspectedAt() : null,
                    wasVerified ? record.verifiedAt() : null
            );
            entry.setValue(next);
            updated.add(next);
        }
        return List.copyOf(updated);
    }

    /**
     * True only when some operator's record for the surface is HV and matches the exact module
     * generation and revision.
     */
    public synchronized boolean isHumanVerifiedFor(
            String surfaceId,
            String moduleGeneration,
            String revision
    ) {
        requireText(surfaceId, "surfaceId");
        requireText(moduleGeneration, "moduleGeneration");
        requireText(revision, "revision");
        return records.values().stream().anyMatch(record ->
                record.surfaceId().equals(surfaceId)
                        && record.state() == SurfaceInspectionState.HV
                        && record.moduleGeneration().equals(moduleGeneration)
                        && record.revision().equals(revision));
    }

    /** Returns the operator's record for a surface, if any. */
    public synchronized Optional<SurfaceVerificationRecord> findRecord(
            String operatorAccountId,
            String surfaceId
    ) {
        requireText(operatorAccountId, "operatorAccountId");
        requireText(surfaceId, "surfaceId");
        return Optional.ofNullable(records.get(new RecordKey(operatorAccountId, surfaceId)));
    }

    /** Returns all operator records for a surface, in insertion order. */
    public synchronized List<SurfaceVerificationRecord> recordsForSurface(String surfaceId) {
        requireText(surfaceId, "surfaceId");
        List<SurfaceVerificationRecord> matching = new ArrayList<>();
        for (SurfaceVerificationRecord record : records.values()) {
            if (record.surfaceId().equals(surfaceId)) {
                matching.add(record);
            }
        }
        return List.copyOf(matching);
    }

    private SurfaceVerificationRecord recordTelemetry(
            String operatorAccountId,
            String surfaceId,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment,
            SurfaceInspectionState telemetryState
    ) {
        requireText(operatorAccountId, "operatorAccountId");
        requireText(surfaceId, "surfaceId");
        requireText(moduleId, "moduleId");
        requireText(moduleGeneration, "moduleGeneration");
        requireText(revision, "revision");
        requireText(environment, "environment");

        RecordKey key = new RecordKey(operatorAccountId, surfaceId);
        currentForMetadata(key, moduleId, moduleGeneration, revision, environment);
        SurfaceVerificationRecord existing = records.get(key);
        if (existing != null
                && (existing.state() == SurfaceInspectionState.HV
                || existing.state() == SurfaceInspectionState.STALE)) {
            // Telemetry never touches human verification or a stale verification record.
            return existing;
        }
        SurfaceInspectionState nextState = existing == null
                ? telemetryState
                : advanceTelemetry(existing.state(), telemetryState);
        Instant now = Instant.now(clock);
        Instant inspectedAt = nextState == SurfaceInspectionState.INSPECTED
                ? (existing != null && existing.inspectedAt() != null ? existing.inspectedAt() : now)
                : null;
        SurfaceVerificationRecord updated = new SurfaceVerificationRecord(
                surfaceId,
                moduleId,
                moduleGeneration,
                revision,
                environment,
                operatorAccountId,
                nextState,
                null,
                inspectedAt,
                null
        );
        records.put(key, updated);
        return updated;
    }

    /**
     * Returns the existing record, or null when absent. If the existing record was verified for a
     * different generation/revision it is first converted to STALE so telemetry cannot carry HV
     * across generations.
     */
    private SurfaceVerificationRecord currentForMetadata(
            RecordKey key,
            String moduleId,
            String moduleGeneration,
            String revision,
            String environment
    ) {
        SurfaceVerificationRecord existing = records.get(key);
        if (existing == null) {
            return null;
        }
        if (existing.moduleGeneration().equals(moduleGeneration)
                && existing.revision().equals(revision)) {
            return existing;
        }
        if (existing.state() == SurfaceInspectionState.HV) {
            SurfaceVerificationRecord stale = new SurfaceVerificationRecord(
                    existing.surfaceId(),
                    existing.moduleId(),
                    existing.moduleGeneration(),
                    existing.revision(),
                    existing.environment(),
                    existing.operatorAccountId(),
                    SurfaceInspectionState.STALE,
                    existing.evidenceSummary(),
                    existing.inspectedAt(),
                    existing.verifiedAt()
            );
            records.put(key, stale);
            return stale;
        }
        return existing;
    }

    private static SurfaceInspectionState advanceTelemetry(
            SurfaceInspectionState current,
            SurfaceInspectionState telemetry
    ) {
        return switch (current) {
            case NEW -> telemetry;
            case SEEN -> telemetry == SurfaceInspectionState.INSPECTED
                    ? SurfaceInspectionState.INSPECTED
                    : SurfaceInspectionState.SEEN;
            case INSPECTED, NHV -> current;
            case HV, STALE -> throw new IllegalStateException(
                    "telemetry must not be applied to verified state " + current);
        };
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    private record RecordKey(String operatorAccountId, String surfaceId) {
        private RecordKey {
            Objects.requireNonNull(operatorAccountId, "operatorAccountId");
            Objects.requireNonNull(surfaceId, "surfaceId");
        }
    }
}

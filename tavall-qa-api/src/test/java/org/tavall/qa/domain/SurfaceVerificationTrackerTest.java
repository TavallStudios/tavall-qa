package org.tavall.qa.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

final class SurfaceVerificationTrackerTest {
    private static final String SURFACE = "qa-dashboard/project-detail";
    private static final String MODULE = "tavall-web-qa";
    private static final String GENERATION = "gen-1";
    private static final String REVISION = "rev-1";
    private static final String ENVIRONMENT = "dev-storage";
    private static final String OPERATOR_A = "account-a";
    private static final String OPERATOR_B = "account-b";
    private static final Instant NOW = Instant.parse("2026-12-22T05:00:00Z");

    private final SurfaceVerificationTracker tracker =
            new SurfaceVerificationTracker(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void inspectedNeverEqualsHumanVerified() {
        SurfaceVerificationRecord seen = tracker.recordSeen(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);
        SurfaceVerificationRecord inspected = tracker.recordInspected(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);

        assertEquals(SurfaceInspectionState.SEEN, seen.state());
        assertEquals(SurfaceInspectionState.INSPECTED, inspected.state());
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));

        // Repeated inspection telemetry still never promotes to HV.
        SurfaceVerificationRecord again = tracker.recordInspected(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);
        assertEquals(SurfaceInspectionState.INSPECTED, again.state());
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));
    }

    @Test
    void telemetryMovesOnlyNewToSeenToInspectedAndKeepsNhv() {
        SurfaceVerificationRecord inspectedFromNew = tracker.recordInspected(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);
        assertEquals(SurfaceInspectionState.INSPECTED, inspectedFromNew.state());

        // Seen after inspected does not regress.
        assertEquals(SurfaceInspectionState.INSPECTED, tracker.recordSeen(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT).state());

        // NHV is preserved by inspection telemetry.
        tracker.recordNeedsHumanVerification(
                OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);
        assertEquals(SurfaceInspectionState.NHV, tracker.recordSeen(
                OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT).state());
        assertEquals(SurfaceInspectionState.NHV, tracker.recordInspected(
                OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT).state());
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));
    }

    @Test
    void explicitVerificationRequiresOperatorAndEvidence() {
        assertThrows(IllegalArgumentException.class, () -> tracker.recordHumanVerification(
                "  ", SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42"));
        assertThrows(IllegalArgumentException.class, () -> tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, " "));
        assertThrows(NullPointerException.class, () -> tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, null));
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));

        SurfaceVerificationRecord verified = tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42");

        assertEquals(SurfaceInspectionState.HV, verified.state());
        assertEquals(OPERATOR_A, verified.operatorAccountId());
        assertEquals("screenshot #42", verified.evidenceSummary());
        assertEquals(NOW, verified.verifiedAt());
        assertTrue(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));
    }

    @Test
    void humanVerificationMatchesExactGenerationAndRevisionOnly() {
        tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42");

        assertFalse(tracker.isHumanVerifiedFor(SURFACE, "gen-2", REVISION));
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, "rev-2"));
        assertFalse(tracker.isHumanVerifiedFor("other-surface", GENERATION, REVISION));
    }

    @Test
    void newGenerationTurnsVerifiedRecordStaleAndResetsUnverifiedToNew() {
        tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42");
        tracker.recordInspected(
                OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);

        List<SurfaceVerificationRecord> updated =
                tracker.onNewGeneration(SURFACE, "gen-2", "rev-2");

        assertEquals(2, updated.size());
        SurfaceVerificationRecord verified = tracker.findRecord(OPERATOR_A, SURFACE).orElseThrow();
        assertEquals(SurfaceInspectionState.STALE, verified.state());
        assertEquals("gen-2", verified.moduleGeneration());
        assertEquals("rev-2", verified.revision());
        assertEquals("screenshot #42", verified.evidenceSummary());
        assertEquals(NOW, verified.verifiedAt());

        SurfaceVerificationRecord unverified = tracker.findRecord(OPERATOR_B, SURFACE).orElseThrow();
        assertEquals(SurfaceInspectionState.NEW, unverified.state());
        assertEquals("gen-2", unverified.moduleGeneration());
        assertEquals("rev-2", unverified.revision());
        assertNull(unverified.inspectedAt());
        assertNull(unverified.verifiedAt());

        assertFalse(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));
        assertFalse(tracker.isHumanVerifiedFor(SURFACE, "gen-2", "rev-2"));
    }

    @Test
    void sameGenerationAndRevisionLeavesRecordsUntouched() {
        tracker.recordHumanVerification(
                OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42");

        List<SurfaceVerificationRecord> updated =
                tracker.onNewGeneration(SURFACE, GENERATION, REVISION);

        assertEquals(1, updated.size());
        assertEquals(SurfaceInspectionState.HV, updated.getFirst().state());
        assertTrue(tracker.isHumanVerifiedFor(SURFACE, GENERATION, REVISION));
    }

    @Test
    void twoOperatorsMaintainIndependentInspectionStatesOnTheSameSurface() {
        tracker.recordSeen(OPERATOR_A, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);
        tracker.recordInspected(OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT);

        assertEquals(SurfaceInspectionState.SEEN,
                tracker.findRecord(OPERATOR_A, SURFACE).orElseThrow().state());
        assertEquals(SurfaceInspectionState.INSPECTED,
                tracker.findRecord(OPERATOR_B, SURFACE).orElseThrow().state());

        tracker.recordHumanVerification(
                OPERATOR_B, SURFACE, MODULE, GENERATION, REVISION, ENVIRONMENT, "screenshot #42");

        assertEquals(SurfaceInspectionState.SEEN,
                tracker.findRecord(OPERATOR_A, SURFACE).orElseThrow().state());
        assertEquals(SurfaceInspectionState.HV,
                tracker.findRecord(OPERATOR_B, SURFACE).orElseThrow().state());
        assertNotNull(tracker.findRecord(OPERATOR_B, SURFACE).orElseThrow().verifiedAt());
    }
}

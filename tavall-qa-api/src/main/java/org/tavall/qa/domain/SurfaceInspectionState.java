package org.tavall.qa.domain;

/**
 * Per-operator inspection state for a deployable product surface.
 *
 * <p>Only an explicit {@link SurfaceVerificationTracker#recordHumanVerification} with an
 * identified operator and linked evidence may produce {@link #HV}. Click, view and inspection
 * telemetry can never promote a surface past {@link #INSPECTED}. A new module generation or
 * revision turns a previously human-verified surface {@link #STALE}.
 */
public enum SurfaceInspectionState {
    /** The operator has not seen this generation of the surface. */
    NEW,
    /** The operator has seen this generation but has not inspected it. */
    SEEN,
    /** The operator inspected this generation; this is never human verification. */
    INSPECTED,
    /** Needs human verification: flagged for explicit human review. */
    NHV,
    /** Human verified with linked operator evidence for the exact generation and revision. */
    HV,
    /** Previously human verified, but the module generation or revision has since changed. */
    STALE
}

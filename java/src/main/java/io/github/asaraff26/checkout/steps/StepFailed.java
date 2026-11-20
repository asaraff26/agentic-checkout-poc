package io.github.asaraff26.checkout.steps;

/** A step could not complete. The orchestrator decides what to undo. */
public final class StepFailed extends RuntimeException {
    public StepFailed(String reason) {
        super(reason);
    }
}

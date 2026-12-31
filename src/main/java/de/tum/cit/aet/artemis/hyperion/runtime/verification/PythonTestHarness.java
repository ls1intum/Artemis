package de.tum.cit.aet.artemis.hyperion.runtime.verification;

import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;

/**
 * The unmodified, single-container LocalCI layout for Python. Neither model input nor a repository can supply commands.
 * A parity test checks these phases against templates/phases/python/default.yaml.
 */
public final class PythonTestHarness {

    public static final String ASSIGNMENT = "assignment";

    public static final String COMPILE = "python3 -m compileall . -q";

    public static final String TEST = "pytest structural behavior --junitxml=test-reports/results.xml";

    public static final String REPORTS = "test-reports/*results.xml";

    /** Core localizes this fixed advisory for the requesting instructor when attaching the review thread. */
    public static final SpecFidelityReport.Finding MANUAL_REVIEW = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE,
            "The Python exercise needs instructor review", "Hyperion checked the build and grading. Review the requirements, examples and test coverage before release.");

    private PythonTestHarness() {
    }
}

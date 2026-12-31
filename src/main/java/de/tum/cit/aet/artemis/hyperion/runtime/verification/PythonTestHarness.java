package de.tum.cit.aet.artemis.hyperion.runtime.verification;

/**
 * The unmodified, single-container LocalCI layout for Python. Neither model input nor a repository can supply commands.
 * A parity test checks these phases against templates/phases/python/default.yaml.
 */
public final class PythonTestHarness {

    public static final String ASSIGNMENT = "assignment";

    public static final String COMPILE = "python3 -m compileall . -q";

    public static final String TEST = "pytest structural behavior --junitxml=test-reports/results.xml";

    public static final String REPORTS = "test-reports/*results.xml";

    private PythonTestHarness() {
    }
}

package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The classes of a commit of the tests repository whose test cases the policy editor assigns to policies.
 *
 * @param testClasses the top-level classes of the Java sources, sorted by name
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxTestStructureDTO(List<TestClassDTO> testClasses) {

    /**
     * Replaces an omitted list, because it is empty, by an empty list.
     */
    public SandboxTestStructureDTO {
        testClasses = Objects.requireNonNullElse(testClasses, List.of());
    }

    /**
     * A top-level class.
     *
     * @param qualifiedName    its fully qualified name
     * @param testCases        the names of its test methods, in their order in the source
     * @param testClass        whether it is a test class whose test cases can be assigned to a policy; false for a helper class without tests
     * @param switchedOff      whether its {@code @Policy} annotation switches the sandbox off, so its test cases run without it and cannot be assigned
     * @param fixedCases       the test cases whose own {@code @Policy} annotation switches the sandbox off or cannot be evaluated, so they cannot be assigned
     * @param overloadedCases  the test cases that more than one test method has; they use a policy only together with their whole class
     * @param inheritedCases   the test methods it inherits from another test class and runs without overriding them, sorted by name; they are none of its
     *                             test cases and use a policy only together with their whole class
     * @param subclassCases    the test cases that another test class runs with their annotations, because it extends this class without overriding them, in
     *                             their order in the source; their annotations, and so how the class is assigned, cannot change without changing the policy of
     *                             that class
     * @param nestedTests      whether a class nested in it declares tests, e.g. a jqwik group or a JUnit {@code @Nested} class; they are none of its test
     *                             cases, have no annotation of their own and use the policy of the class annotation
     * @param nestedPolicyPath the policy file the class annotation gives the tests in nested classes, which no entry of a policy shows where the test methods of
     *                             the class have annotations of their own; null if the annotation names none or the class has no such tests
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxTestClassDTO")
    public record TestClassDTO(String qualifiedName, List<String> testCases, boolean testClass, boolean switchedOff, List<String> fixedCases, List<String> overloadedCases,
            List<String> inheritedCases, List<String> subclassCases, boolean nestedTests, @Nullable String nestedPolicyPath) {

        /**
         * Replaces lists that were omitted, because they are empty, by empty lists.
         */
        public TestClassDTO {
            testCases = Objects.requireNonNullElse(testCases, List.of());
            fixedCases = Objects.requireNonNullElse(fixedCases, List.of());
            overloadedCases = Objects.requireNonNullElse(overloadedCases, List.of());
            inheritedCases = Objects.requireNonNullElse(inheritedCases, List.of());
            subclassCases = Objects.requireNonNullElse(subclassCases, List.of());
        }

        /**
         * A class without tests in nested classes.
         */
        public TestClassDTO(String qualifiedName, List<String> testCases, boolean testClass, boolean switchedOff, List<String> fixedCases, List<String> overloadedCases,
                List<String> inheritedCases, List<String> subclassCases) {
            this(qualifiedName, testCases, testClass, switchedOff, fixedCases, overloadedCases, inheritedCases, subclassCases, false, null);
        }

        /**
         * A class without tests in nested classes whose test cases no other test class runs.
         */
        public TestClassDTO(String qualifiedName, List<String> testCases, boolean testClass, boolean switchedOff, List<String> fixedCases, List<String> overloadedCases,
                List<String> inheritedCases) {
            this(qualifiedName, testCases, testClass, switchedOff, fixedCases, overloadedCases, inheritedCases, List.of());
        }
    }
}

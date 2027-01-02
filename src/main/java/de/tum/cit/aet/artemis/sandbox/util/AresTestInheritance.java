package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * How test classes inherit test methods from the test classes they extend, as far as the annotations that Ares applies depend on it: which method of a
 * superclass a subclass overrides, and which it runs as its own test.
 */
final class AresTestInheritance {

    private AresTestInheritance() {
    }

    /**
     * The class a type extends, among the types of the repository: like Java, the first candidate that exists wins, so a class of the type's own package
     * takes precedence over one of a wildcard import.
     */
    static Optional<String> superclassOf(AresTestSources.TypeDeclaration type, Set<String> allTypeNames) {
        return type.superclass().stream().filter(allTypeNames::contains).findFirst();
    }

    /**
     * A class whose superclass is a nested class of the repository, e.g. {@code Bridge.Middle}, may inherit tests through it, which Artemis cannot follow,
     * as it reads the supertypes of top-level types only. Like Java, the first candidate of the superclass that exists wins.
     *
     * @param typesByName the top-level types of the repository by their qualified name
     * @return the qualified names of the top-level types that extend a nested class of the repository, sorted
     */
    static List<String> extendingNestedClasses(Map<String, AresTestSources.TypeDeclaration> typesByName) {
        List<String> extending = new ArrayList<>();
        for (AresTestSources.TypeDeclaration type : typesByName.values()) {
            type.superclass().stream().filter(candidate -> typesByName.containsKey(candidate) || isNestedType(candidate, typesByName.keySet())).findFirst()
                    .filter(superclass -> !typesByName.containsKey(superclass)).ifPresent(_ -> extending.add(type.qualifiedName()));
        }
        extending.sort(null);
        return extending;
    }

    /**
     * @return whether the name starts with a top-level type of the repository, e.g. {@code de.example.Bridge.Middle}
     */
    private static boolean isNestedType(String qualifiedName, Set<String> topLevelTypes) {
        for (int dot = qualifiedName.lastIndexOf('.'); dot > 0; dot = qualifiedName.lastIndexOf('.', dot - 1)) {
            if (topLevelTypes.contains(qualifiedName.substring(0, dot))) {
                return true;
            }
        }
        return false;
    }

    /**
     * A method annotation that Ares applies to a test the class runs.
     *
     * @param inherited whether the class inherits the test method from another test class instead of declaring it
     */
    record MethodPolicyInEffect(AresPolicyAnnotations.Annotation annotation, boolean inherited) {
    }

    /**
     * Ares applies the annotation of a test method instead of the one of its class, also to the test methods a class inherits from other test classes, because
     * it reads the annotation of the method where it is declared before the one of the class that runs it, unless a class in between overrides the method.
     * An active one in a class whose annotation switches the sandbox off runs that test with the sandbox, and an inherited one keeps the test of the subclass
     * on another policy than its class. Neither the state of the class nor its assignments could show that, so such a class is not supported.
     *
     * @return the method annotations Ares applies to the tests the class runs: its own and those of the test methods it inherits without an override
     */
    static List<MethodPolicyInEffect> methodPoliciesInEffect(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
            Map<String, AresTestSources.TypeDeclaration> typesByName) {
        List<AresTestSources.TypeDeclaration> chain = testClassChain(testClass, testClassesByName, typesByName);
        List<MethodPolicyInEffect> policies = new ArrayList<>();
        SubclassMethods subclassMethods = new SubclassMethods();
        for (int index = 0; index < chain.size(); index++) {
            AresTestSources.TypeDeclaration type = chain.get(index);
            Map<String, List<AresTestCases.TestSignature>> testSignatures = testSignaturesByName(type);
            for (Map.Entry<String, AresPolicyAnnotations.Annotation> methodPolicy : type.methodPolicies().entrySet()) {
                List<AresTestCases.TestSignature> signatures = testSignatures.getOrDefault(methodPolicy.getKey(), List.of());
                if (!subclassMethods.override(type, signatures)) {
                    policies.add(new MethodPolicyInEffect(methodPolicy.getValue(), index > 0));
                }
            }
            subclassMethods.add(type);
        }
        return policies;
    }

    /**
     * Which test classes run test methods they inherit from other test classes of the repository, i.e. extend them without overriding the methods. Ares
     * applies the annotations of these methods also when a subclass runs them, so changing them changes the policy of the subclass, and the subclass runs
     * them with its class annotation where they have none.
     *
     * @param runBySubclasses the names of the inherited test methods by the qualified name of the class that declares them; a class without such methods is
     *                            left out
     * @param runInherited    the names of the inherited test methods by the qualified name of the test class that runs them; a class without such methods is
     *                            left out
     */
    record Inheritance(Map<String, Set<String>> runBySubclasses, Map<String, Set<String>> runInherited) {
    }

    /**
     * @param testClasses the test classes of the repository, see {@link TestRepositoryFiles#testClasses(List)}
     * @param typesByName the top-level types of the repository by their qualified name
     * @return the test methods inherited without an override, see {@link Inheritance}
     */
    static Inheritance inheritance(List<AresTestSources.TypeDeclaration> testClasses, Map<String, AresTestSources.TypeDeclaration> typesByName) {
        Map<String, AresTestSources.TypeDeclaration> testClassesByName = new HashMap<>();
        testClasses.forEach(testClass -> testClassesByName.put(testClass.qualifiedName(), testClass));
        Map<String, Set<String>> runBySubclasses = new HashMap<>();
        Map<String, Set<String>> runInherited = new HashMap<>();
        Map<String, Map<String, List<AresTestCases.TestSignature>>> testSignatures = new HashMap<>();
        for (AresTestSources.TypeDeclaration testClass : testClasses) {
            List<AresTestSources.TypeDeclaration> chain = testClassChain(testClass, testClassesByName, typesByName);
            SubclassMethods subclassMethods = new SubclassMethods();
            subclassMethods.add(testClass);
            for (AresTestSources.TypeDeclaration type : chain.subList(1, chain.size())) {
                testSignatures.computeIfAbsent(type.qualifiedName(), _ -> testSignaturesByName(type)).forEach((method, signatures) -> {
                    if (!subclassMethods.override(type, signatures)) {
                        runBySubclasses.computeIfAbsent(type.qualifiedName(), _ -> new HashSet<>()).add(method);
                        runInherited.computeIfAbsent(testClass.qualifiedName(), _ -> new HashSet<>()).add(method);
                    }
                });
                subclassMethods.add(type);
            }
        }
        return new Inheritance(runBySubclasses, runInherited);
    }

    /**
     * @return the test class first, then the class it extends and so on, as long as they are test classes
     */
    private static List<AresTestSources.TypeDeclaration> testClassChain(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
            Map<String, AresTestSources.TypeDeclaration> typesByName) {
        List<AresTestSources.TypeDeclaration> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Optional<AresTestSources.TypeDeclaration> declaring = Optional.of(testClass);
        // Like Java, the first candidate of the superclass that exists wins, also if it is no test class, which ends the chain of test classes.
        while (declaring.isPresent() && visited.add(declaring.get().qualifiedName())) {
            chain.add(declaring.get());
            declaring = superclassOf(declaring.get(), typesByName.keySet()).map(testClassesByName::get);
        }
        return chain;
    }

    /** @return the test methods of the type, grouped by their name, in the order of their first declaration */
    private static Map<String, List<AresTestCases.TestSignature>> testSignaturesByName(AresTestSources.TypeDeclaration type) {
        return type.testSignatures().stream().collect(Collectors.groupingBy(AresTestCases.TestSignature::name, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
    }

    /**
     * The methods of the classes between the class that runs the tests and a type it extends, including the former, by which it is decided whether they
     * override the test methods of the type.
     */
    private static final class SubclassMethods {

        private final Set<String> signatures = new HashSet<>();

        private final Map<String, Set<String>> signaturesByPackage = new HashMap<>();

        void add(AresTestSources.TypeDeclaration subclass) {
            Set<String> ofPackage = signaturesByPackage.computeIfAbsent(subclass.packageName(), _ -> new HashSet<>());
            subclass.methodSignatures().forEach(signature -> {
                signatures.add(signature.text());
                ofPackage.add(signature.text());
            });
        }

        /**
         * Whether the subclasses override every test method of the type with a name, so that none of them runs as an inherited test. A name that several test
         * methods of the type share counts as inherited as long as one of them is not overridden.
         *
         * @param testMethods the test methods of the type with the name
         */
        boolean override(AresTestSources.TypeDeclaration type, List<AresTestCases.TestSignature> testMethods) {
            return !testMethods.isEmpty() && testMethods.stream().allMatch(testMethod -> override(type, testMethod));
        }

        /**
         * Whether a subclass overrides the test method, so that JUnit runs the override with its own annotations instead, or no test at all if the override
         * is no test method: it declares a method with the same signature, and is in the same package unless the method is public or protected. The signatures
         * are compared as they are written, see {@link AresTestCases.TestSignature#text()}, so an override that writes a parameter type differently, e.g.
         * {@code java.util.List} for {@code List}, counts as inherited, which can only report a class as not supported. Two types of the same simple name in
         * different files, e.g. {@code java.util.Date} and {@code java.sql.Date}, are not told apart.
         */
        private boolean override(AresTestSources.TypeDeclaration type, AresTestCases.TestSignature testMethod) {
            Set<String> candidates = testMethod.visibleInOtherPackages() ? signatures : signaturesByPackage.getOrDefault(type.packageName(), Set.of());
            return candidates.contains(testMethod.text());
        }
    }
}

package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which public types the packages of the JDK declare, so that a simple type name of a test source can be resolved like the compiler resolves it through
 * {@code java.lang} and the wildcard imports of JDK packages, e.g. {@code Date} through {@code import java.util.*;}. Only the exported packages of the
 * modules of the JDK in the boot layer count; a type is looked up without being initialized.
 */
final class JdkTypes {

    /** The modules of the JDK by the packages they export to every module. */
    private static final Map<String, Module> EXPORTED_PACKAGES = ModuleLayer.boot().modules().stream()
            .filter(module -> module.getName().startsWith("java.") || module.getName().startsWith("jdk."))
            .flatMap(module -> module.getPackages().stream().filter(module::isExported).map(packageName -> Map.entry(packageName, module)))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, _) -> first));

    /** Whether each looked-up type exists and is public, by its qualified name. */
    private static final Map<String, Boolean> PUBLIC_TYPES = new ConcurrentHashMap<>();

    private JdkTypes() {
    }

    /**
     * Resolves a simple type name through {@code java.lang} and type-imports-on-demand, as the compiler does if no single-type import, no type of the file
     * and no type of its package has the name.
     *
     * @param simpleName      a simple type name, e.g. {@code Date}
     * @param wildcardImports the packages and types whose members the file imports on demand, e.g. {@code java.util}
     * @return the qualified name of the only type of the name in {@code java.lang} and the imported packages, e.g. {@code java.util.Date}; empty if an
     *         import is not a package of the JDK, so its types are unknown, or if no type or several have the name
     */
    static Optional<String> resolve(String simpleName, List<String> wildcardImports) {
        if (!wildcardImports.stream().allMatch(EXPORTED_PACKAGES::containsKey)) {
            return Optional.empty();
        }
        List<String> candidates = Stream.concat(Stream.of("java.lang"), wildcardImports.stream()).distinct().map(packageName -> packageName + "." + simpleName)
                .filter(JdkTypes::isPublicType).toList();
        return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
    }

    private static boolean isPublicType(String qualifiedName) {
        return PUBLIC_TYPES.computeIfAbsent(qualifiedName, name -> {
            Module module = EXPORTED_PACKAGES.get(name.substring(0, name.lastIndexOf('.')));
            try {
                Class<?> type = module == null ? null : Class.forName(module, name);
                return type != null && Modifier.isPublic(type.getModifiers());
            }
            catch (LinkageError | SecurityException e) {
                return false;
            }
        });
    }
}

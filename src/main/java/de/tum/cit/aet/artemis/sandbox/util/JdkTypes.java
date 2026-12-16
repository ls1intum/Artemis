package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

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

    /** Marks a static wildcard import in the list of wildcard imports, see {@link AresPolicyAnnotations#allWildcardImports}. */
    private static final String STATIC = "static ";

    /** Whether each looked-up type exists and is public, by its qualified name. */
    private static final Map<String, Boolean> PUBLIC_TYPES = new ConcurrentHashMap<>();

    private JdkTypes() {
    }

    /**
     * Resolves a simple type name through {@code java.lang} and type-imports-on-demand, as the compiler does if no single-type import, no type of the file
     * and no type of its package has the name.
     *
     * @param simpleName      a simple type name, e.g. {@code Date}
     * @param wildcardImports the packages and types whose members the file imports on demand, e.g. {@code java.util} or {@code static java.lang.Math}
     * @return the qualified name of the only type of the name in {@code java.lang}, the imported packages and the static member types of the statically
     *         imported types, e.g. {@code java.util.Date}; empty if an import is not a package or a type of the JDK, so its types are unknown, or if no type
     *         or several have the name
     */
    static Optional<String> resolve(String simpleName, List<String> wildcardImports) {
        Set<String> candidates = new LinkedHashSet<>();
        if (isPublicType("java.lang." + simpleName)) {
            candidates.add("java.lang." + simpleName);
        }
        for (String imported : wildcardImports) {
            if (imported.startsWith(STATIC)) {
                // A static import of a type of the JDK imports its static member types, e.g. Entry of import static java.util.Map.*.
                String type = imported.substring(STATIC.length());
                if (!isPublicType(type)) {
                    return Optional.empty();
                }
                if (isPublicType(type + "$" + simpleName)) {
                    candidates.add(type + "." + simpleName);
                }
            }
            else if (!EXPORTED_PACKAGES.containsKey(imported)) {
                return Optional.empty();
            }
            else if (isPublicType(imported + "." + simpleName)) {
                candidates.add(imported + "." + simpleName);
            }
        }
        return candidates.size() == 1 ? Optional.of(candidates.iterator().next()) : Optional.empty();
    }

    /**
     * @param qualifiedName the binary name of a type of the JDK, e.g. {@code java.util.Map$Entry} for a member type, or its qualified name for a top-level type
     */
    private static boolean isPublicType(String qualifiedName) {
        return PUBLIC_TYPES.computeIfAbsent(qualifiedName, name -> {
            String topLevel = name.contains("$") ? name.substring(0, name.indexOf('$')) : name;
            Module module = topLevel.lastIndexOf('.') < 0 ? null : EXPORTED_PACKAGES.get(topLevel.substring(0, topLevel.lastIndexOf('.')));
            try {
                Class<?> type = module == null ? null : Class.forName(module, name);
                // A member type that a static import imports is a static one.
                return type != null && Modifier.isPublic(type.getModifiers()) && (!name.contains("$") || Modifier.isStatic(type.getModifiers()));
            }
            catch (LinkageError | SecurityException e) {
                return false;
            }
        });
    }
}

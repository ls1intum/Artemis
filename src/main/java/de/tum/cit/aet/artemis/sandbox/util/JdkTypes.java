package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

    /** Whether each looked-up type exists and is public, by its qualified name. */
    private static final Map<String, Boolean> PUBLIC_TYPES = new ConcurrentHashMap<>();

    private JdkTypes() {
    }

    /** @return the type of {@code java.lang} with the simple name, e.g. {@code java.lang.String}; empty if there is none */
    static Optional<String> inJavaLang(String simpleName) {
        return isPublicType("java.lang." + simpleName) ? Optional.of("java.lang." + simpleName) : Optional.empty();
    }

    /** @return whether the name is a package that a module of the JDK exports, whose types are known */
    static boolean isPackage(String packageName) {
        return EXPORTED_PACKAGES.containsKey(packageName);
    }

    /** @return the public type of the package with the simple name, e.g. {@code java.util.Date}; empty if there is none */
    static Optional<String> inPackage(String packageName, String simpleName) {
        return isPublicType(packageName + "." + simpleName) ? Optional.of(packageName + "." + simpleName) : Optional.empty();
    }

    /** @return whether the qualified name is a public top-level type of the JDK, whose member types are known */
    static boolean isType(String qualifiedName) {
        return isPublicType(qualifiedName);
    }

    /**
     * The static member type of a type of the JDK that a static import of the type provides, also one it inherits, e.g. {@code SimpleEntry} of
     * {@code java.util.HashMap}, which {@code java.util.AbstractMap} declares.
     *
     * @param qualifiedType a public top-level type of the JDK, see {@link #isType}
     * @return the canonical name of the member type, named by the type that declares it, e.g. {@code java.util.AbstractMap.SimpleEntry}; empty if there is none
     */
    static Optional<String> staticMember(String qualifiedType, String simpleName) {
        Module module = EXPORTED_PACKAGES.get(qualifiedType.substring(0, Math.max(0, qualifiedType.lastIndexOf('.'))));
        try {
            Class<?> type = module == null ? null : Class.forName(module, qualifiedType);
            if (type == null) {
                return Optional.empty();
            }
            // The public member types, also inherited ones, without initializing any of them.
            return Arrays.stream(type.getClasses()).filter(member -> member.getSimpleName().equals(simpleName) && Modifier.isStatic(member.getModifiers()))
                    .map(Class::getCanonicalName).filter(Objects::nonNull).distinct().reduce((first, second) -> first.equals(second) ? first : "").filter(name -> !name.isEmpty());
        }
        catch (LinkageError | SecurityException e) {
            return Optional.empty();
        }
    }

    private static boolean isPublicType(String qualifiedName) {
        return PUBLIC_TYPES.computeIfAbsent(qualifiedName, name -> {
            Module module = name.lastIndexOf('.') < 0 ? null : EXPORTED_PACKAGES.get(name.substring(0, name.lastIndexOf('.')));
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

package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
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
     * {@code java.util.HashMap}, which {@code java.util.AbstractMap} declares. Like Java, a member type a type declares hides the member types of the same name
     * of its supertypes, e.g. {@code java.text.DateFormat.Field} hides {@code java.text.Format.Field} (JLS 8.5).
     *
     * @param qualifiedType a public top-level type of the JDK, see {@link #isType}
     * @return the canonical name of the member type, named by the type that declares it, e.g. {@code java.util.AbstractMap.SimpleEntry}; empty if there is
     *         none, if it is not public and static, or if several supertypes provide one
     */
    static Optional<String> staticMember(String qualifiedType, String simpleName) {
        Module module = EXPORTED_PACKAGES.get(qualifiedType.substring(0, Math.max(0, qualifiedType.lastIndexOf('.'))));
        try {
            Class<?> type = module == null ? null : Class.forName(module, qualifiedType);
            if (type == null) {
                return Optional.empty();
            }
            Set<Class<?>> members = memberTypes(type, simpleName);
            if (members.size() != 1) {
                return Optional.empty();
            }
            Class<?> member = members.iterator().next();
            boolean imported = Modifier.isStatic(member.getModifiers()) && Modifier.isPublic(member.getModifiers());
            return imported ? Optional.ofNullable(member.getCanonicalName()) : Optional.empty();
        }
        catch (LinkageError | SecurityException e) {
            return Optional.empty();
        }
    }

    /**
     * @return the member types of the name of the type, without initializing any: the one it declares itself, which hides those of its supertypes, or else
     *         those it inherits, i.e. the member types of its supertypes that are not private and, if they are package-private, belong to its package
     */
    private static Set<Class<?>> memberTypes(Class<?> type, String simpleName) {
        for (Class<?> declared : type.getDeclaredClasses()) {
            if (declared.getSimpleName().equals(simpleName)) {
                return Set.of(declared);
            }
        }
        Set<Class<?>> inherited = new HashSet<>();
        List<Class<?>> supertypes = new ArrayList<>(List.of(type.getInterfaces()));
        if (type.getSuperclass() != null) {
            supertypes.add(type.getSuperclass());
        }
        for (Class<?> supertype : supertypes) {
            for (Class<?> member : memberTypes(supertype, simpleName)) {
                int modifiers = member.getModifiers();
                boolean samePackage = member.getPackageName().equals(type.getPackageName());
                if (!Modifier.isPrivate(modifiers) && (Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers) || samePackage)) {
                    inherited.add(member);
                }
            }
        }
        return inherited;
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

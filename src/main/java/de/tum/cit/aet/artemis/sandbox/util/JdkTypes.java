package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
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

    /**
     * @return whether the canonical name is a public type of the JDK, top-level or a public member type of one, e.g. {@code java.util.Map.Entry}, whose member
     *         types are known
     */
    static boolean isType(String qualifiedName) {
        return isPublicType(qualifiedName) || load(qualifiedName).isPresent();
    }

    /**
     * A member type of a type of the JDK.
     *
     * @param simpleName    its simple name
     * @param declaringType the canonical name of the type that declares it, e.g. {@code java.util.AbstractMap} for {@code SimpleEntry}
     * @param packageName   the package of the type that declares it
     * @param modifiers     its modifiers, see {@link Modifier}
     */
    record MemberType(String simpleName, String declaringType, String packageName, int modifiers) {
    }

    /**
     * @param qualifiedType the canonical name of a public type of the JDK, see {@link #isType}
     * @return the canonical name of its member type of the name, also one it inherits, named by the type that declares it, e.g.
     *         {@code java.util.AbstractMap.SimpleEntry} for {@code SimpleEntry} of {@code java.util.HashMap}; empty if it has none or several
     */
    static Optional<String> memberType(String qualifiedType, String simpleName) {
        List<String> declared = memberTypes(qualifiedType).orElse(List.of()).stream().filter(member -> member.simpleName().equals(simpleName))
                .map(member -> member.declaringType() + "." + simpleName).distinct().toList();
        return declared.size() == 1 ? Optional.of(declared.getFirst()) : Optional.empty();
    }

    /** The member types of each type of the JDK looked up so far, by its canonical name. */
    private static final Map<String, List<MemberType>> MEMBER_TYPES = new ConcurrentHashMap<>();

    /**
     * The member types of a type of the JDK, as Java reads them: those it declares, which hide the member types of the same name of its supertypes, and those
     * it inherits, i.e. the member types of its supertypes that are not private and, if they are package-private, belong to its package.
     *
     * @param qualifiedType the canonical name of a public type of the JDK, see {@link #isType}
     * @return its member types; empty if the type cannot be read
     */
    static Optional<List<MemberType>> memberTypes(String qualifiedType) {
        Optional<Class<?>> type = load(qualifiedType);
        if (type.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(MEMBER_TYPES.computeIfAbsent(qualifiedType,
                    _ -> memberTypesByName(type.get()).values().stream().flatMap(Set::stream)
                            .filter(member -> member.getCanonicalName() != null && member.getDeclaringClass() != null && member.getDeclaringClass().getCanonicalName() != null)
                            .map(member -> new MemberType(member.getSimpleName(), member.getDeclaringClass().getCanonicalName(), member.getPackageName(), member.getModifiers()))
                            .toList()));
        }
        catch (LinkageError | SecurityException _) {
            return Optional.empty();
        }
    }

    /** @return the member types of the type by their simple names, see {@link #memberTypes(String)} */
    private static Map<String, Set<Class<?>>> memberTypesByName(Class<?> type) {
        Map<String, Set<Class<?>>> members = new HashMap<>();
        for (Class<?> declared : type.getDeclaredClasses()) {
            members.computeIfAbsent(declared.getSimpleName(), _ -> new HashSet<>()).add(declared);
        }
        Set<String> declaredNames = Set.copyOf(members.keySet());
        List<Class<?>> supertypes = new ArrayList<>(List.of(type.getInterfaces()));
        if (type.getSuperclass() != null) {
            supertypes.add(type.getSuperclass());
        }
        for (Class<?> supertype : supertypes) {
            memberTypesByName(supertype).forEach((simpleName, inherited) -> {
                if (declaredNames.contains(simpleName)) {
                    return;
                }
                for (Class<?> member : inherited) {
                    int modifiers = member.getModifiers();
                    if (!Modifier.isPrivate(modifiers)
                            && (Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers) || member.getPackageName().equals(type.getPackageName()))) {
                        members.computeIfAbsent(simpleName, _ -> new HashSet<>()).add(member);
                    }
                }
            });
        }
        return members;
    }

    /**
     * Loads a public type of the JDK by its canonical name, also a member type, e.g. {@code java.util.Map.Entry}, without initializing it.
     *
     * @return the type; empty if there is none, or if it or a type around it is not public
     */
    private static Optional<Class<?>> load(String canonicalName) {
        // The longest start of the name that is an exported package; what follows are the type and its member types.
        for (int dot = canonicalName.lastIndexOf('.'); dot > 0; dot = canonicalName.lastIndexOf('.', dot - 1)) {
            Module module = EXPORTED_PACKAGES.get(canonicalName.substring(0, dot));
            if (module == null) {
                continue;
            }
            try {
                Class<?> type = Class.forName(module, canonicalName.substring(0, dot) + "." + canonicalName.substring(dot + 1).replace('.', '$'));
                for (Class<?> around = type; around != null; around = around.getDeclaringClass()) {
                    if (!Modifier.isPublic(around.getModifiers())) {
                        return Optional.empty();
                    }
                }
                return Optional.ofNullable(type);
            }
            catch (LinkageError | SecurityException _) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * The static member type of a type of the JDK that a static import of the type provides, also one it inherits, e.g. {@code SimpleEntry} of
     * {@code java.util.HashMap}, which {@code java.util.AbstractMap} declares. Like Java, a member type a type declares hides the member types of the same name
     * of its supertypes, e.g. {@code java.text.DateFormat.Field} hides {@code java.text.Format.Field} (JLS 8.5).
     *
     * @param qualifiedType a public type of the JDK, see {@link #isType}
     * @return the canonical name of the member type, named by the type that declares it, e.g. {@code java.util.AbstractMap.SimpleEntry}; empty if there is
     *         none, if it is not public and static, or if several supertypes provide one
     */
    static Optional<String> staticMember(String qualifiedType, String simpleName) {
        return importedMember(qualifiedType, simpleName, true);
    }

    /**
     * The member type of a type of the JDK that an import on demand of the type, e.g. {@code import java.util.Map.*;}, provides (JLS 7.5.2): its public member
     * type of the name, also one it inherits, as for {@link #staticMember}, but also one that is not static.
     *
     * @param qualifiedType a public type of the JDK, see {@link #isType}
     * @return the canonical name of the member type, named by the type that declares it, e.g. {@code java.util.Map.Entry}; empty if there is none, if it
     *         is not public, or if several supertypes provide one
     */
    static Optional<String> publicMember(String qualifiedType, String simpleName) {
        return importedMember(qualifiedType, simpleName, false);
    }

    private static Optional<String> importedMember(String qualifiedType, String simpleName, boolean staticImport) {
        try {
            Optional<Class<?>> loaded = load(qualifiedType);
            if (loaded.isEmpty()) {
                return Optional.empty();
            }
            Set<Class<?>> members = memberTypesByName(loaded.get()).getOrDefault(simpleName, Set.of());
            if (members.size() != 1) {
                return Optional.empty();
            }
            Class<?> member = members.iterator().next();
            boolean imported = (!staticImport || Modifier.isStatic(member.getModifiers())) && Modifier.isPublic(member.getModifiers());
            return imported ? Optional.ofNullable(member.getCanonicalName()) : Optional.empty();
        }
        catch (LinkageError | SecurityException _) {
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
            catch (LinkageError | SecurityException _) {
                return false;
            }
        });
    }
}

package ${packageName};

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;

/** Checks generic types and exact declared exceptions from the approved specification, independently of the reference implementation. */
@Public
@Policy(value = "SecurityPolicy.yaml")
class GenericTypeTest {

    @TestFactory
    @StrictTimeout(10)
    // A container with a URI source, exactly like Ares' structural providers: otherwise Maven surefire reports genericApi()[n] instead of the display name.
    DynamicContainer genericApi() throws Exception {
        JSONArray oracle;
        try (InputStream input = getClass().getResourceAsStream("test.json")) {
            if (input == null) {
                throw new IllegalStateException("The approved structure oracle is missing");
            }
            oracle = new JSONArray(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        List<DynamicTest> tests = new ArrayList<>();
        for (int i = 0; i < oracle.length(); i++) {
            JSONObject entry = oracle.getJSONObject(i);
            if (entry.has("genericApi")) {
                String name = entry.getJSONObject("class").getString("name");
                tests.add(DynamicTest.dynamicTest("testClass[GenericApi:" + name + "]", () -> check(entry)));
            }
        }
        return DynamicContainer.dynamicContainer(getClass().getName(), new URI(getClass().getName()), tests.stream());
    }

    private static void check(JSONObject entry) throws Exception {
        JSONObject contract = entry.getJSONObject("genericApi");
        String packageName = entry.getJSONObject("class").getString("package");
        String name = entry.getJSONObject("class").getString("name");
        Class<?> owner = Class.forName(packageName.isEmpty() ? name : packageName + "." + name);
        TypeVariable<?>[] variables = owner.getTypeParameters();
        assertEquals(contract.getInt("parameterCount"), variables.length, "Declare the required class type parameters");
        for (TypeVariable<?> variable : variables) {
            assertTrue(Arrays.equals(new Type[] { Object.class }, variable.getBounds()), "The class type parameters must be unbounded");
        }
        Set<String> actual = new HashSet<>();
        Type superclass = owner.getGenericSuperclass();
        if (superclass != null && superclass != Object.class) {
            actual.add("superclass:" + shape(superclass, owner, contract));
        }
        for (Type supertype : owner.getGenericInterfaces()) {
            actual.add("interface:" + shape(supertype, owner, contract));
        }
        for (var method : owner.getDeclaredMethods()) {
            if (visible(method.getModifiers()) && !method.isSynthetic()) {
                actual.add("method:" + method.getName() + parameters(method.getGenericParameterTypes(), owner, contract) + ":"
                        + shape(method.getGenericReturnType(), owner, contract) + ":throws="
                        + Arrays.stream(method.getGenericExceptionTypes()).map(type -> shape(type, owner, contract)).sorted().toList());
            }
        }
        for (var constructor : owner.getDeclaredConstructors()) {
            if (visible(constructor.getModifiers())) {
                actual.add("constructor:" + parameters(constructor.getGenericParameterTypes(), owner, contract) + ":throws="
                        + Arrays.stream(constructor.getGenericExceptionTypes()).map(type -> shape(type, owner, contract)).sorted().toList());
            }
        }
        for (var field : owner.getDeclaredFields()) {
            if (visible(field.getModifiers())) {
                actual.add("field:" + field.getName() + ":" + shape(field.getGenericType(), owner, contract));
            }
        }
        for (Object signature : contract.getJSONArray("signatures")) {
            assertTrue(actual.contains(signature.toString()), "Missing generic API contract: " + signature);
        }
    }

    private static boolean visible(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static List<String> parameters(Type[] types, Class<?> owner, JSONObject contract) {
        return Arrays.stream(types).map(type -> shape(type, owner, contract)).toList();
    }

    // A signature may refer to a member of another class. Read the actual declarations so a literal dollar sign stays intact.
    private static String sourceName(Type type) {
        if (type instanceof Class<?> declaration) {
            return declaration.getCanonicalName();
        }
        if (type instanceof ParameterizedType generic) {
            String name = sourceName(generic.getRawType());
            if (generic.getOwnerType() instanceof ParameterizedType enclosing && generic.getRawType() instanceof Class<?> member) {
                name = sourceName(enclosing) + "." + member.getSimpleName();
            }
            Type[] arguments = generic.getActualTypeArguments();
            return arguments.length == 0 ? name : name + Arrays.stream(arguments).map(GenericTypeTest::sourceName).collect(Collectors.joining(",", "<", ">"));
        }
        if (type instanceof GenericArrayType array) {
            return sourceName(array.getGenericComponentType()) + "[]";
        }
        if (type instanceof WildcardType wildcard) {
            if (wildcard.getLowerBounds().length > 0) {
                return "? super " + sourceName(wildcard.getLowerBounds()[0]);
            }
            Type upper = wildcard.getUpperBounds()[0];
            return upper == Object.class ? "?" : "? extends " + sourceName(upper);
        }
        return type.getTypeName();
    }

    private static String shape(Type type, Class<?> owner, JSONObject contract) {
        String name = sourceName(type);
        // Bind type variables before shortening qualified class names, which may shadow those variables.
        TypeVariable<?>[] variables = owner.getTypeParameters();
        for (int i = 0; i < variables.length; i++) {
            name = name.replaceAll("(?<![\\w$.])" + Pattern.quote(variables[i].getName()) + "(?![\\w$.])", java.util.regex.Matcher.quoteReplacement("$" + i));
        }
        String prefix = owner.getPackageName();
        for (Object exerciseType : contract.getJSONArray("exerciseTypes")) {
            if (!prefix.isEmpty()) {
                name = name.replaceAll("(?<![\\w$])" + Pattern.quote(prefix + "." + exerciseType) + "(?![\\w$])", exerciseType.toString());
            }
        }
        for (String namespace : List.of("java.lang.", "java.util.")) {
            var matcher = Pattern.compile("(?<![\\w$])" + Pattern.quote(namespace) + "([A-Z][\\w$]*)(?![\\w$])").matcher(name);
            StringBuilder normalized = new StringBuilder();
            while (matcher.find()) {
                boolean owned = contract.getJSONArray("exerciseTypes").toList().contains(matcher.group(1));
                matcher.appendReplacement(normalized, java.util.regex.Matcher.quoteReplacement(owned ? matcher.group() : matcher.group(1)));
            }
            matcher.appendTail(normalized);
            name = normalized.toString();
        }
        return name;
    }
}

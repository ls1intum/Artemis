package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The type variable scopes of a file, in the order of their bodies, each with the nearest scope whose body encloses it, so that the scopes around an
 * offset are found from the nearest one before it rather than by testing every scope of the file for every method.
 *
 * @param parents for each scope the index of the nearest scope around it; -1 if there is none
 */
record TypeVariableScopes(List<TypeVariableScopes.TypeVariableScope> scopes, int[] parents) {

    /**
     * The type variables a generic type declares, which are in scope between the braces of its body.
     *
     * @param topLevel whether a top-level type declares them, so its header, where their bounds are, has neither its member types nor those of another type
     *                     in scope (JLS 6.3)
     */
    record TypeVariableScope(int bodyStart, int bodyEnd, Set<String> names, Map<String, String> bounds, boolean topLevel) {
    }

    // The parents are compared and shown by their content, like the scopes.
    @Override
    public boolean equals(Object other) {
        return other instanceof TypeVariableScopes that && scopes.equals(that.scopes) && Arrays.equals(parents, that.parents);
    }

    @Override
    public int hashCode() {
        return 31 * scopes.hashCode() + Arrays.hashCode(parents);
    }

    @Override
    public String toString() {
        return "TypeVariableScopes[scopes=" + scopes + ", parents=" + Arrays.toString(parents) + "]";
    }

    /** The name of a type variable, group 1, followed by its bound or by the separator, which stays unconsumed. */
    private static final String TYPE_VARIABLE_NAME = "(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)\\s*(?=extends(?!\\p{javaJavaIdentifierPart})|[,>&])";

    /**
     * A name in angle brackets that may declare a type variable, e.g. {@code Date} in {@code <X, @Marker Date extends java.sql.Date>}, group 1 being the
     * name. It is matched once the annotations are removed, and the separator after the name stays unconsumed, so the next name after a comma is found as
     * well. It is only searched in the headers of types and methods, where it also matches a type argument such as {@code String} in a return type
     * {@code List<String>}, which only makes the check more cautious.
     */
    private static final Pattern TYPE_VARIABLE = Pattern.compile("[<,]\\s*" + TYPE_VARIABLE_NAME);

    /** A type parameter of a parameter list without annotations: its name, group 1, and its bounds after {@code extends}, group 2. */
    private static final Pattern TYPE_PARAMETER = Pattern
            .compile("\\s*+(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)(?:\\s++extends(?!\\p{javaJavaIdentifierPart})(.*))?", Pattern.DOTALL);

    static TypeVariableScopes of(List<TypeVariableScope> scopes) {
        int[] parents = new int[scopes.size()];
        Deque<Integer> open = new ArrayDeque<>();
        for (int scope = 0; scope < scopes.size(); scope++) {
            while (!open.isEmpty() && scopes.get(open.peek()).bodyEnd() < scopes.get(scope).bodyStart()) {
                open.pop();
            }
            parents[scope] = open.isEmpty() ? -1 : open.peek();
            open.push(scope);
        }
        return new TypeVariableScopes(scopes, parents);
    }

    /** @return the scopes whose bodies contain the offset, the outermost first, so that a type variable of an inner type shadows one of an outer one */
    List<TypeVariableScope> around(int offset) {
        int low = 0;
        int high = scopes.size() - 1;
        int nearest = -1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (scopes.get(middle).bodyStart() < offset) {
                nearest = middle;
                low = middle + 1;
            }
            else {
                high = middle - 1;
            }
        }
        List<TypeVariableScope> around = new ArrayList<>();
        for (int scope = nearest; scope >= 0; scope = parents[scope]) {
            if (offset < scopes.get(scope).bodyEnd()) {
                around.addFirst(scopes.get(scope));
            }
        }
        return around;
    }

    /**
     * The type variables of a type the file declares are in scope in its body only, e.g. not in the methods of the class that declares a generic member type;
     * a type argument elsewhere, e.g. of a field, declares none.
     */
    static TypeVariableScopes in(String masked, JavaSourceIndex index) {
        List<TypeVariableScope> typeVariableScopes = new ArrayList<>();
        List<MatchResult> types = AresPolicyAnnotations.TYPE_DECLARATION.matcher(masked).results().toList();
        // The braces before each declaration, counted once for all, show whether it is top-level; the masked source has no braces in literals or comments.
        int depth = 0;
        int counted = 0;
        for (int type = 0; type < types.size(); type++) {
            for (; counted < types.get(type).start(); counted++) {
                depth += depthChange(masked.charAt(counted));
            }
            // The body opens before the next declaration, which a header never contains, so the source is searched once for all bodies.
            int next = type + 1 < types.size() ? types.get(type + 1).start() : masked.length();
            scopeOf(masked, index, types.get(type), next, depth == 0).ifPresent(typeVariableScopes::add);
        }
        return of(typeVariableScopes);
    }

    /** @return how a character of the masked source changes the brace depth */
    private static int depthChange(char character) {
        return switch (character) {
            case '{' -> 1;
            case '}' -> -1;
            default -> 0;
        };
    }

    /**
     * @param type     the match of a type declaration
     * @param next     where the next type declaration starts, before which the body of this one opens
     * @param topLevel whether the type is declared on the top level of the file
     * @return the scope of the type variables the type declares; empty if it declares none
     */
    private static Optional<TypeVariableScope> scopeOf(String masked, JavaSourceIndex index, MatchResult type, int next, boolean topLevel) {
        int body = index.typeBodyBrace(masked, type.end(), next);
        String typeParameters = body < 0 ? "" : typeParameterList(masked.substring(type.end(), body));
        Set<String> names = typeVariables(typeParameters);
        if (names.isEmpty()) {
            return Optional.empty();
        }
        int bodyEnd = index.closingBracket(body);
        return Optional.of(new TypeVariableScope(body, bodyEnd < 0 ? masked.length() : bodyEnd, names, typeParameterBounds(typeParameters), topLevel));
    }

    /**
     * @param header the masked header of a type or a method, up to its body or its name
     * @return the names it may declare as type variables, see {@link #TYPE_VARIABLE}
     */
    static Set<String> typeVariables(String header) {
        Set<String> names = new HashSet<>();
        Matcher typeVariable = TYPE_VARIABLE.matcher(AresTestCases.withoutAnnotations(header));
        while (typeVariable.find()) {
            names.add(typeVariable.group(1));
        }
        return names;
    }

    /**
     * @param list a type parameter list without annotations, e.g. {@code <T extends java.util.Date & Comparable<T>, U>}, see {@link #typeParameterList(String)}
     * @return the leftmost bound of each type variable the list declares, e.g. {@code java.util.Date} for {@code T}, without its type arguments; empty for
     *         a type variable without a bound, e.g. {@code U}
     */
    static Map<String, String> typeParameterBounds(String list) {
        Map<String, String> bounds = new HashMap<>();
        int nesting = 0;
        int start = 1;
        for (int index = 1; index < list.length(); index++) {
            char character = list.charAt(index);
            if (character == '<') {
                nesting++;
            }
            else if (character == '>' && nesting > 0) {
                nesting--;
            }
            else if (nesting == 0 && (character == ',' || character == '>')) {
                // Whitespace may surround a parameter, e.g. <T >, also one without a bound.
                Matcher parameter = TYPE_PARAMETER.matcher(list.substring(start, index).strip());
                if (parameter.matches()) {
                    bounds.put(parameter.group(1), parameter.group(2) == null ? "" : leftmostBound(parameter.group(2)));
                }
                start = index + 1;
            }
        }
        return bounds;
    }

    /**
     * @param bounds the bounds of a type variable, e.g. {@code java.util.Date & Comparable<T>}
     * @return the first of them without its type arguments and whitespace, e.g. {@code java.util.Date}
     */
    private static String leftmostBound(String bounds) {
        StringBuilder bound = new StringBuilder();
        int nesting = 0;
        for (char character : bounds.toCharArray()) {
            if (character == '&' && nesting == 0) {
                break;
            }
            nesting += character == '<' ? 1 : 0;
            if (nesting == 0 && !Character.isWhitespace(character)) {
                bound.append(character);
            }
            nesting -= character == '>' ? 1 : 0;
        }
        return bound.toString();
    }

    /**
     * @param header the part of a type declaration between its name and its body
     * @return the type parameters the type declares, e.g. {@code <T extends Comparable<T>>}, without the type arguments of the types it extends or implements,
     *         such as {@code Date} in {@code implements Marker<Date>}; empty if it declares none
     */
    static String typeParameterList(String header) {
        // An annotation of a type parameter may have arguments with a >, e.g. @Flag(1 > 0), which is no end of the list.
        String parameters = AresTestCases.withoutAnnotations(header).stripLeading();
        if (!parameters.startsWith("<")) {
            return "";
        }
        int nesting = 0;
        for (int index = 0; index < parameters.length(); index++) {
            char character = parameters.charAt(index);
            nesting += character == '<' ? 1 : 0;
            nesting -= character == '>' ? 1 : 0;
            if (nesting == 0) {
                return parameters.substring(0, index + 1);
            }
        }
        return parameters;
    }
}

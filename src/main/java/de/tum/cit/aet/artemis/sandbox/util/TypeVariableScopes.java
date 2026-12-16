package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The type variable scopes of a file, in the order of their bodies, each with the nearest scope whose body encloses it, so that the scopes around an
 * offset are found from the nearest one before it rather than by testing every scope of the file for every method.
 *
 * @param parents for each scope the index of the nearest scope around it; -1 if there is none
 */
record TypeVariableScopes(List<TypeVariableScopes.TypeVariableScope> scopes, int[] parents) {

    /**
     * The type variables a generic type declares, which are in scope between the braces of its body.
     */
    record TypeVariableScope(int bodyStart, int bodyEnd, Set<String> names, Map<String, String> bounds) {
    }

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
}

package de.tum.cit.aet.artemis.sandbox.util;

import static de.tum.cit.aet.artemis.sandbox.util.AresPolicyAnnotations.ACTIVATED_ARGUMENT;
import static de.tum.cit.aet.artemis.sandbox.util.AresPolicyAnnotations.FALSE_LITERAL;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.tum.cit.aet.artemis.sandbox.util.AresPolicyAnnotations.Argument;

/**
 * Removes and adds the {@code activated} argument of an Ares {@code @Policy} annotation, see {@link AresPolicyAnnotations}, and keeps the comments an
 * instructor wrote around it.
 */
final class ActivationFlag {

    private ActivationFlag() {
    }

    /**
     * @param keptComment the comments before the name of the removed activated argument, e.g. {@code // keep value comment} of
     *                        {@code value = "SecurityPolicy.yaml", // keep value comment\n activated = true}; they belong to the argument before it, which
     *                        an instructor wrote them behind, so they stay there; empty if there are none
     * @return the arguments without the activated argument, with its comments at the end of the argument before it or, if it came first, at the start of
     *         the argument after it
     */
    static Map<String, Argument> removed(Map<String, Argument> arguments, String keptComment) {
        List<String> names = List.copyOf(arguments.keySet());
        int position = names.indexOf(ACTIVATED_ARGUMENT);
        if (position < 0) {
            return arguments;
        }
        Map<String, Argument> without = new LinkedHashMap<>(arguments);
        without.remove(ACTIVATED_ARGUMENT);
        if (keptComment.isEmpty() || without.isEmpty()) {
            return without;
        }
        if (position > 0) {
            String before = names.get(position - 1);
            Argument previous = without.get(before);
            String lineComment = previous.lineComment() == null ? keptComment : previous.lineComment() + "\n" + keptComment;
            without.put(before, new Argument(previous.named(), previous.text(), previous.expression(), lineComment));
        }
        else {
            String after = names.get(1);
            Argument next = without.get(after);
            without.put(after, new Argument(next.named(), keptComment + "\n" + next.text(), next.expression(), next.lineComment()));
        }
        return without;
    }

    /**
     * @return the arguments with {@code activated = false}: a replaced activated argument keeps its position, its line comment and a comment before it, e.g.
     *         one that explains it on the line above; a new flag comes first if the last argument ends with a line comment, which would hide it behind
     */
    static Map<String, Argument> deactivated(Map<String, Argument> arguments) {
        Argument previous = arguments.get(ACTIVATED_ARGUMENT);
        String commentBefore = previous == null ? "" : AresPolicyAnnotations.commentBeforeName(previous.text());
        Argument flag = new Argument(true, commentBefore + ACTIVATED_ARGUMENT + " = " + FALSE_LITERAL, FALSE_LITERAL, previous == null ? null : previous.lineComment());
        boolean endsWithComment = !arguments.isEmpty() && List.copyOf(arguments.values()).getLast().lineComment() != null;
        if (previous == null && endsWithComment) {
            Map<String, Argument> flagFirst = new LinkedHashMap<>();
            flagFirst.put(ACTIVATED_ARGUMENT, flag);
            flagFirst.putAll(arguments);
            return flagFirst;
        }
        Map<String, Argument> withFlag = new LinkedHashMap<>(arguments);
        withFlag.put(ACTIVATED_ARGUMENT, flag);
        return withFlag;
    }

    /** Adds the comments to the end of the last argument, which a line break follows; nothing if there are no comments or no argument before them. */
    static void keepBehindLastArgument(Map<String, Argument> arguments, String comments) {
        if (comments.isEmpty() || arguments.isEmpty()) {
            return;
        }
        Map.Entry<String, Argument> last = List.copyOf(arguments.entrySet()).getLast();
        Argument argument = last.getValue();
        String lineComment = argument.lineComment() == null ? comments : argument.lineComment() + "\n" + comments;
        arguments.put(last.getKey(), new Argument(argument.named(), argument.text(), argument.expression(), lineComment));
    }
}

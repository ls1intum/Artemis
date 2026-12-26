import { Service, ViewContainerRef } from '@angular/core';
import { ArtemisTextReplacementPlugin } from 'app/foundation/util/ArtemisTextReplacementPlugin';

/**
 * Regular expression for finding tasks.
 * A Task starts with the identifier `[task]` and the task name in square brackets.
 * This gets followed by a list of test cases in parentheses.
 * @example [task][Implement BubbleSort](testBubbleSort)
 *
 * The regular expression is used to find all tasks inside a problem statement and therefore uses the global flag.
 *
 * This is coupled to the value used in `ProgrammingExerciseTaskService` in the server.
 * If you change the regex, make sure to change it in all places!
 */
export const taskRegex = /\[task]\[([^[\]]+)]\(((?:[^(),]+(?:\([^()]*\)[^(),]*)?(?:,[^(),]+(?:\([^()]*\)[^(),]*)?)*)?)\)/g;

/** @deprecated New statement readers should use the server's task markers and test IDs. */
@Service()
export class ProgrammingExerciseTaskExtensionWrapper extends ArtemisTextReplacementPlugin {
    // We don't have a provider for ViewContainerRef, so we pass it from ProgrammingExerciseInstructionComponent
    viewContainerRef!: ViewContainerRef; // assigned by ProgrammingExerciseInstructionComponent's constructor before any use

    /**
     * The task regex is coupled to the value used in ProgrammingExerciseTaskService in the server
     * and `TaskCommand` in the client
     * If you change the regex, make sure to change it in all places!
     */
    replaceText(text: string): string {
        return text.replace(taskRegex, (match) => {
            return this.escapeTaskSpecialCharactersForMarkdown(match);
        });
    }

    private escapeTaskSpecialCharactersForMarkdown = (text: string) => {
        // We want to avoid special characters (such as underscores) in the task or test case names to be interpreted as markdown, as this may interfere with the preview.
        return text.replace(/[`.*_+\-!${}()|[\]\\]/g, '\\$&');
    };
}

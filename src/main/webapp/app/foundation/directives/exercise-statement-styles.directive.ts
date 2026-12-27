import { DOCUMENT, Directive, ErrorHandler, Service, booleanAttribute, effect, inject, input } from '@angular/core';
import { createScopedExerciseStatementSheet } from 'app/foundation/util/exercise-statement-styles.util';

const STYLESHEET_PATH = 'public/exercise-statement.css';

@Service()
class ExerciseStatementStyles {
    private readonly document = inject(DOCUMENT);
    private readonly errors = inject(ErrorHandler);
    private loading?: Promise<void>;

    /** All statement views share a single sheet and any in-flight request. Retry transient failures on the next view. */
    load(): void {
        if ('adoptedStyleSheets' in this.document && 'CSSScopeRule' in window) {
            if (!this.loading) {
                this.loading = this.install().catch((error: unknown) => {
                    this.loading = undefined;
                    this.errors.handleError(new Error('Could not load the exercise statement stylesheet.', { cause: error }));
                });
            }
        }
    }

    private async install(): Promise<void> {
        const response = await window.fetch(STYLESHEET_PATH, { mode: 'same-origin', redirect: 'error', cache: 'no-cache' });
        if (!response.ok || response.headers.get('Content-Type')?.split(';')[0].trim().toLowerCase() !== 'text/css') {
            throw new Error(`Expected a CSS response from ${STYLESHEET_PATH} (HTTP ${response.status}).`);
        }
        const css = await response.text();
        if (css.trim()) {
            this.document.adoptedStyleSheets.push(createScopedExerciseStatementSheet(css));
        }
    }
}

/** Loads the operator's stylesheet when the host displays an exercise problem statement. */
@Directive({
    selector: '[jhiExerciseStatement]',
    host: { '[attr.artemis-exercise-statement]': 'jhiExerciseStatement() ? "" : null' },
})
export class ExerciseStatementStylesDirective {
    private readonly styles = inject(ExerciseStatementStyles);
    readonly jhiExerciseStatement = input(true, { transform: booleanAttribute });

    constructor() {
        effect(() => {
            if (this.jhiExerciseStatement()) {
                this.styles.load();
            }
        });
    }
}

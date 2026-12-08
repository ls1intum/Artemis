import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { Component, DestroyRef, ElementRef, afterNextRender, afterRenderEffect, computed, inject, input, output, viewChild } from '@angular/core';
import { AssessmentNote } from 'app/assessment/shared/entities/assessment-note.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { autogrowTextarea } from 'app/foundation/util/textarea-autogrow.util';

@Component({
    selector: 'jhi-assessment-note',
    templateUrl: './assessment-note.component.html',
    styleUrls: ['./assessment-note.component.css'],
    imports: [TranslateDirective, TumAetUiInputDirective],
})
export class AssessmentNoteComponent {
    private readonly destroyRef = inject(DestroyRef);

    private readonly noteTextarea = viewChild<ElementRef<HTMLTextAreaElement>>('noteTextarea');

    readonly assessmentNote = input<AssessmentNote | undefined>();
    /** Whether the title is shown; a host that names the note elsewhere (e.g. in a tab) turns it off. */
    readonly showTitle = input(true);
    readonly readOnly = input(false);

    readonly onAssessmentNoteChange = output<AssessmentNote>();

    /** Same cap as a feedback description, shown to the tutor as an `n/500` counter. The column itself is unbounded. */
    protected readonly NOTE_MAX_LENGTH = 500;

    /** The host replaces the note on every input, so the length follows the text as it is typed. */
    readonly noteLength = computed(() => (this.assessmentNote()?.note ?? '').length);

    constructor() {
        // Re-fit whenever the note changes, which also covers a note that is loaded after the first render.
        afterRenderEffect(() => {
            this.assessmentNote();
            this.autogrow();
        });

        // The text wraps differently when the available width changes, which no note change signals.
        // Only width changes are handled so that the height written by autogrow does not retrigger the observer.
        afterNextRender(() => {
            const textarea = this.noteTextarea()?.nativeElement;
            if (!textarea) {
                return;
            }
            let lastWidth = textarea.clientWidth;
            const resizeObserver = new ResizeObserver((entries) => {
                const width = entries[0]?.contentRect.width;
                if (width !== undefined && width !== lastWidth) {
                    lastWidth = width;
                    this.autogrow();
                }
            });
            resizeObserver.observe(textarea);
            this.destroyRef.onDestroy(() => resizeObserver.disconnect());
        });
    }

    /**
     * Called whenever an input is made on the internal tutor note text box.
     * @param event the input event containing the text of the note
     */
    onAssessmentNoteInput(event: Event) {
        const target = event.target;
        if (!(target instanceof HTMLTextAreaElement)) {
            return;
        }
        autogrowTextarea(target);
        const value = target.value;
        const currentNote = this.assessmentNote();

        const updatedNote = new AssessmentNote();
        if (currentNote) {
            updatedNote.id = currentNote.id;
            updatedNote.creator = currentNote.creator;
            updatedNote.createdDate = currentNote.createdDate;
            updatedNote.lastUpdatedDate = currentNote.lastUpdatedDate;
        }
        updatedNote.note = value;

        this.onAssessmentNoteChange.emit(updatedNote);
    }

    private autogrow(): void {
        const textarea = this.noteTextarea()?.nativeElement;
        if (textarea) {
            autogrowTextarea(textarea);
        }
    }
}

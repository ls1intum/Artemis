import { computed, inject, linkedSignal } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { COURSE_EXERCISE_EDITOR_MODE_KEY_PREFIX, LocalStorageService } from 'app/foundation/service/local-storage.service';

/** Instructor preference shared across course exercise editors. Exam editors always expose their full form. */
export class CourseExerciseEditorMode {
    private readonly accountService = inject(AccountService);
    private readonly storage = inject(LocalStorageService);

    private readonly preferenceKey = computed(() => {
        const login = this.accountService.userIdentity()?.login;
        return login ? COURSE_EXERCISE_EDITOR_MODE_KEY_PREFIX + login : undefined;
    });
    private readonly prefersSimple = linkedSignal(() => {
        const key = this.preferenceKey();
        return !key || this.storage.retrieve<boolean>(key) !== false;
    });

    readonly simple = computed(() => !this.exam() && this.prefersSimple());
    /** Defer advanced controls until first use and keep their component-local edits across later switches. */
    readonly advancedOpened = linkedSignal<boolean, boolean>({ source: this.simple, computation: (simple, previous) => !simple || !!previous?.value });

    constructor(private readonly exam: () => boolean) {}

    readonly switchEditMode = () => this.select(!this.simple());

    select(simple: boolean): void {
        this.prefersSimple.set(simple);
        const key = this.preferenceKey();
        if (key) {
            try {
                this.storage.store(key, simple);
            } catch {
                // Storage can be blocked or full. The selected mode still applies to the open form.
            }
        }
    }
}

import { Component, inject, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildWarningComponent } from 'app/programming/manage/build-plan-editor/programming-exercise-build-warning.component';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { BuildPlanEditorComponent } from 'app/programming/manage/build-plan-editor/build-plan-editor.component';
import { LocalCIBuildPlanEditorComponent } from 'app/programming/manage/build-plan-editor/localci-build-plan-editor.component';

/**
 * Routed wrapper for the "Edit build plan" page. It selects the appropriate editor for the active CI system: the
 * structured build plan editor for LocalCI, and the script-based editor for external CI systems (e.g. Jenkins). Both
 * editors read the resolved exercise from this route.
 */
@Component({
    selector: 'jhi-build-plan-editor-page',
    template: `
        <jhi-programming-exercise-build-warning [exercise]="exercise()" />
        @if (isLocalCIActive()) {
            <jhi-localci-build-plan-editor />
        } @else {
            <jhi-build-plan-editor />
        }
    `,
    imports: [BuildPlanEditorComponent, LocalCIBuildPlanEditorComponent, ProgrammingExerciseBuildWarningComponent],
})
export class BuildPlanEditorPageComponent implements ComponentCanDeactivate {
    private readonly profileService = inject(ProfileService);
    private readonly route = inject(ActivatedRoute);

    protected readonly exercise = toSignal(this.route.data.pipe(map(({ exercise }) => exercise as ProgrammingExercise)));
    readonly isLocalCIActive = signal(this.profileService.isProfileActive(PROFILE_LOCALCI));

    private readonly localCIEditor = viewChild(LocalCIBuildPlanEditorComponent);

    /**
     * Delegates the unsaved-changes check to the active LocalCI editor so the pending changes guard on the route warns
     * before its edits are discarded. The external CI editor keeps no editable state here, so leaving it is always allowed.
     */
    canDeactivate(): boolean {
        return this.localCIEditor()?.canDeactivate() ?? true;
    }
}

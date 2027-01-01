import { Component, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { FeatureToggleHideDirective } from 'app/foundation/feature-toggle/feature-toggle-hide.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM } from 'app/app.constants';
import { CompetencyOrchestrationApi } from 'app/openapi/api/competency-orchestration-api';
import { AppliedAction } from 'app/openapi/model/applied-action';
import { CompetencyOrchestrationResult } from 'app/openapi/model/competency-orchestration-result';
import { CompetencyOrchestrationStatus } from 'app/openapi/model/competency-orchestration-status';
import { OrchestrationResultDialogComponent } from 'app/atlas/shared/orchestration-result-dialog/orchestration-result-dialog.component';

/**
 * Instructor-facing trigger for the manual Atlas competency orchestrator on an exercise.
 * Encapsulates the orchestrator button, the run lifecycle (calling {@link CompetencyOrchestrationApi})
 * and the result dialog so that host components (e.g. the exercise detail pages) stay decoupled
 * from Atlas-specific logic. Works for any supported exercise type (programming, text, modeling,
 * file-upload, quiz); the server resolves the exercise generically.
 */
@Component({
    selector: 'jhi-atlas-orchestration-trigger',
    templateUrl: './atlas-orchestration-trigger.component.html',
    // Lay the host out like a bare inline-block button so it aligns with sibling buttons in inline
    // (non-flex) action bars, e.g. the programming exercise detail toolbar. In flex containers the host
    // is a flex item and this display value is ignored, so projected usages are unaffected.
    styles: ':host { display: inline-block; vertical-align: top; }',
    imports: [
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        FeatureToggleHideDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        OrchestrationResultDialogComponent,
    ],
})
export class AtlasOrchestrationTriggerComponent {
    private readonly competencyOrchestrationApi = inject(CompetencyOrchestrationApi);
    private readonly alertService = inject(AlertService);
    private readonly profileService = inject(ProfileService);

    readonly exercise = input<Exercise>();
    readonly lectureUnitId = input<number>();
    /** Optional additional layout classes supplied by host pages. */
    readonly buttonClass = input<string>('');
    readonly showLabel = input(true);

    /**
     * Whether this instance can run competency orchestration at all. Owned here so host pages stay free of Atlas
     * knowledge: a host only decides instructor / non-exam visibility, and this component self-hides otherwise (the
     * {@code AtlasAgent} feature toggle is a separate, finer runtime gate on the button).
     * <p>
     * Deliberately not named after the Atlas module, because the two are independent: Atlas can be active on its own
     * and carries competencies and learning paths either way. Orchestration additionally needs AtlasLLM, which is off
     * unless the instance configured a chat model, and without that the endpoint this button calls is not registered.
     */
    protected readonly orchestrationAvailable =
        this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS) && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLASLLM);

    protected readonly orchestrationDialogVisible = signal(false);
    protected readonly orchestrationDialogMessage = signal('');
    protected readonly orchestrationDialogActions = signal<AppliedAction[]>([]);
    protected readonly orchestrationRunning = signal(false);

    protected readonly faWandMagicSparkles = faWandMagicSparkles;
    protected readonly FeatureToggle = FeatureToggle;

    async triggerAtlasOrchestrator() {
        const exerciseId = this.exercise()?.id;
        const lectureUnitId = this.lectureUnitId();
        if ((!exerciseId && !lectureUnitId) || (exerciseId && lectureUnitId) || this.orchestrationRunning()) {
            return;
        }
        this.orchestrationRunning.set(true);
        try {
            // The server returns 2xx only for SUCCESS; IN_PROGRESS (409) and FAILED (422/500/502/503)
            // surface as HttpErrorResponse and are handled in the catch block below.
            const result = exerciseId
                ? await firstValueFrom(this.competencyOrchestrationApi.runForExercise(exerciseId))
                : await firstValueFrom(this.competencyOrchestrationApi.runForLectureUnit(lectureUnitId!));
            // PARTIAL responds with 207 (MULTI_STATUS, still 2xx), so both SUCCESS and PARTIAL land here.
            // summary/appliedActions may be omitted from the response when empty (@JsonInclude(NON_EMPTY)).
            const summary = result.summary?.trim() ?? '';
            this.orchestrationDialogMessage.set(summary);
            this.orchestrationDialogActions.set(result.appliedActions ?? []);
            this.orchestrationDialogVisible.set(true);
            if (result.status === CompetencyOrchestrationStatus.Partial) {
                this.alertService.addAlert({
                    type: AlertType.WARNING,
                    message: summary || 'artemisApp.atlasOrchestrator.partial',
                    disableTranslation: summary.length > 0,
                });
            }
        } catch (err) {
            const httpErr = err as HttpErrorResponse;
            const body = httpErr?.error as CompetencyOrchestrationResult | undefined;
            const summary = body?.summary?.trim() || '';
            if (httpErr?.status === 409) {
                this.alertService.warning('artemisApp.atlasOrchestrator.inProgress');
            } else if (httpErr?.status === 422 || httpErr?.status === 500 || httpErr?.status === 502 || httpErr?.status === 503) {
                this.alertService.addAlert({
                    type: AlertType.DANGER,
                    message: summary || 'artemisApp.atlasOrchestrator.error',
                    disableTranslation: summary.length > 0,
                });
            } else {
                onError(this.alertService, httpErr);
            }
        } finally {
            this.orchestrationRunning.set(false);
        }
    }
}

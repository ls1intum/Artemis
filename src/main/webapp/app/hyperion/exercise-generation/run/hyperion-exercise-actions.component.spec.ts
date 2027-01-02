import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { exerciseFromCourseManagementDTO } from 'app/course/shared/entities/course-content-response.dto';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExerciseGenerationCapabilities } from 'app/openapi/model/exercise-generation-capabilities';
import { HyperionJobRegistryService } from '../state/hyperion-job-registry.service';
import { GenerationCapabilityRequestsService } from '../generation-capability-requests.service';
import { Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { EMPTY, Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { HyperionExerciseGenerationService } from '../hyperion-exercise-generation.service';
import { HyperionExerciseActionsComponent } from './hyperion-exercise-actions.component';

describe('HyperionExerciseActionsComponent', () => {
    let fixture: ComponentFixture<HyperionExerciseActionsComponent>;
    let service: { getStatus: ReturnType<typeof vi.fn>; subscribeToExerciseState: ReturnType<typeof vi.fn> };
    let profile: { isModuleFeatureActive: ReturnType<typeof vi.fn> };
    const exercise = (id = 42, isAtLeastEditor = true) =>
        Object.assign(new ProgrammingExercise(undefined, undefined), {
            id,
            isAtLeastEditor,
            programmingLanguage: ProgrammingLanguage.JAVA,
            projectType: ProjectType.GRADLE_GRADLE,
        });
    const link = () => fixture.componentInstance['progressLink']()?.toString();
    const registry = { entries: vi.fn((): unknown[] => []) };
    const requests = { describe: vi.fn() };
    const warning = vi.fn();
    const render = async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };

    beforeEach(async () => {
        service = { getStatus: vi.fn(() => of({ jobId: 'job', running: true })), subscribeToExerciseState: vi.fn(() => EMPTY) };
        profile = { isModuleFeatureActive: vi.fn(() => true) };
        await TestBed.configureTestingModule({
            imports: [HyperionExerciseActionsComponent],
            providers: [
                provideRouter([]),
                { provide: HyperionJobRegistryService, useValue: registry },
                { provide: GenerationCapabilityRequestsService, useValue: requests },
                { provide: AlertService, useValue: { warning } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: HyperionExerciseGenerationService, useValue: service },
                { provide: ProfileService, useValue: profile },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(HyperionExerciseActionsComponent);
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exercise());
    });

    afterEach(() => {
        fixture.destroy();
        vi.clearAllMocks();
    });

    it.each([true, false])('uses sanitized latest status for non-owner links when running=%s', async (running) => {
        service.getStatus.mockReturnValue(of({ jobId: 'private-run', running, ownedByCaller: false }));
        await render();
        expect(link()).toContain('aiRun=authoring:42:latest');
        expect(link()).not.toContain('private-run');
    });

    it.each([true, false])('pins owner links to their exact run when running=%s', async (running) => {
        service.getStatus.mockReturnValue(of({ jobId: 'owned-run', running, ownedByCaller: true }));
        await render();
        expect(link()).toContain('aiRun=authoring:42:owned-run');
    });

    it('offers re-entry to an active generation', async () => {
        await render();
        expect(fixture.nativeElement.querySelector('jhi-hyperion-status')).not.toBeNull();
        expect(link()).toContain('aiRun=authoring:');
        expect(link()).not.toContain('/generation');
        expect(service.getStatus).toHaveBeenCalledWith(42);
    });

    it('offers retained results and removes the link when no result is available', async () => {
        service.getStatus.mockReturnValue(of({ jobId: 'job', running: false }));
        await render();
        expect(link()).toBeDefined();
        fixture.componentRef.setInput('exercise', exercise(43));
        service.getStatus.mockReturnValue(of(undefined));
        await render();
        expect(link()).toBeUndefined();
    });

    it('clears the previous exercise link before a new status request completes', async () => {
        await render();
        expect(link()).toBeDefined();
        service.getStatus.mockReturnValue(new Subject());
        fixture.componentRef.setInput('exercise', exercise(43));
        await render();
        expect(link()).toBeUndefined();
    });

    it('does not load status for a student or when the feature is disabled', async () => {
        fixture.componentRef.setInput('exercise', exercise(42, false));
        await render();
        expect(service.getStatus).not.toHaveBeenCalled();
        profile.isModuleFeatureActive.mockReturnValue(false);
        fixture.destroy();
        fixture = TestBed.createComponent(HyperionExerciseActionsComponent);
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exercise(43));
        await render();
        expect(service.getStatus).not.toHaveBeenCalled();
        expect(link()).toBeUndefined();
    });

    it('hides the link on status errors instead of advertising unavailable results', async () => {
        service.getStatus.mockReturnValue(throwError(() => new Error('unavailable')));
        await render();
        expect(link()).toBeUndefined();
    });
    it.each([
        ['DONE', 'SUCCESS', 'saved', 'success'],
        ['DONE', 'NEEDS_REVIEW', 'needsReview', 'warning'],
        ['DONE', 'PARTIAL', 'partial', 'warning'],
        ['ERROR', undefined, 'failed', 'danger'],
        ['CANCELLED', undefined, 'cancelled', 'neutral'],
    ])('shows the outcome status for %s / %s', async (type, completionStatus, status, dot) => {
        service.getStatus.mockReturnValue(of({ jobId: 'job', running: false, events: [{ type, completionStatus }] }));
        await render();
        expect(fixture.nativeElement.querySelector('[data-testid="hyperion-ai-menu"]').getAttribute('title')).toContain('generation.status.' + status);
        expect(!!fixture.nativeElement.querySelector('[data-testid="hyperion-review-warning"]')).toBe(dot === 'warning');
    });

    it.each([ProgrammingLanguage.OCAML, ProgrammingLanguage.PYTHON])(
        'keeps the review warning and variant action when the %s row has no project type',
        async (programmingLanguage) => {
            const row = exerciseFromCourseManagementDTO({ id: 42, title: 'Bus Fare Calculator', type: ExerciseType.PROGRAMMING, programmingLanguage });
            row.isAtLeastEditor = true;
            registry.entries.mockReturnValue([{ courseId: 1, exerciseId: 42, jobId: 'draft', status: 'needsReview' }]);
            fixture.componentRef.setInput('exercise', row);
            fixture.componentRef.setInput('listRow', true);
            await render();

            expect(link()).toContain('authoring:42:draft');
            expect(fixture.nativeElement.querySelector('[data-testid="hyperion-review-warning"]')).not.toBeNull();
            expect(fixture.componentInstance['generationOffered']()).toBe(true);
            expect(service.getStatus).not.toHaveBeenCalled();
        },
    );

    it('uses the latest matching owner run on the list without polling per row', async () => {
        registry.entries.mockReturnValue([
            { courseId: 2, exerciseId: 42, jobId: 'other' },
            { courseId: 1, exerciseId: 42, jobId: 'recent', status: 'needsReview' },
            { courseId: 1, exerciseId: 42, jobId: 'old', status: 'saved' },
        ]);
        fixture.componentRef.setInput('listRow', true);
        await render();
        expect(service.getStatus).not.toHaveBeenCalled();
        expect(service.subscribeToExerciseState).not.toHaveBeenCalled();
        expect(link()).toContain('authoring:42:recent');
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
        fixture.nativeElement.querySelector('[data-testid="hyperion-ai-menu"]').click();
        fixture.detectChanges();
        document.querySelector<HTMLElement>('[data-testid="hyperion-editor-open-generation"]')!.click();
        expect(navigate).toHaveBeenCalledExactlyOnceWith(fixture.componentInstance['progressLink']());
        expect(fixture.nativeElement.querySelector('[data-testid="hyperion-review-warning"]')).not.toBeNull();
    });

    it.each(['adapt', 'refine', 'check'] as const)('hands %s to the editor only for the current navigation', async (action) => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        service.getStatus.mockReturnValue(of(undefined));
        const items = { adapt: 'hyperion-adapt-with-feedback', refine: 'hyperion-refine-problem-statement', check: 'hyperion-check-consistency' };
        await render();
        fixture.nativeElement.querySelector('[data-testid="hyperion-ai-menu"]').click();
        fixture.detectChanges();
        document.querySelector<HTMLElement>('[data-testid="' + items[action] + '"]')!.click();
        expect(navigate).toHaveBeenCalledWith(['/course-management', 1, 'programming-exercises', 42, 'code-editor', expect.anything(), -1], { info: { exerciseId: 42, action } });
    });

    it.each([true, false])('passes the latest completed run before opening a fresh editor (list=%s)', async (listRow) => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        service.getStatus.mockReturnValue(of({ jobId: 'saved', running: false, ownedByCaller: false }));
        fixture.componentRef.setInput('listRow', listRow);
        await render();
        expect(service.getStatus).toHaveBeenCalledTimes(listRow ? 0 : 1);
        fixture.componentInstance['openEditor']('check');
        expect(service.getStatus).toHaveBeenCalledExactlyOnceWith(42);
        expect(navigate).toHaveBeenCalledWith(expect.any(Array), { info: { exerciseId: 42, action: 'check', completedJobId: 'saved' } });
    });

    it.each(['running', 'failed', 'changed'])('does not open the editor when the selected row is %s', async (state) => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const status = new Subject<{ running: boolean }>();
        service.getStatus.mockReturnValue(status);
        fixture.componentRef.setInput('listRow', true);
        await render();
        fixture.componentInstance['openEditor']('refine');
        if (state === 'changed') fixture.componentRef.setInput('exercise', exercise(43));
        if (state === 'failed') status.error(new Error('Unavailable'));
        else status.next({ running: state === 'running' });

        expect(navigate).not.toHaveBeenCalled();
        expect(warning).toHaveBeenCalledTimes(state === 'changed' ? 0 : 1);
    });

    describe('on-demand AI variant preflight', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('listRow', true);
            fixture.componentRef.setInput('exercise', exercise(5));
            requests.describe.mockReturnValue(of({ canCreateVariant: true }));
        });
        const requestVariant = () => fixture.componentInstance['openAiVariantWizard']();

        it('checks once on click, ignores rapid clicks, and opens only after approval', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            requestVariant();
            requestVariant();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(5);
            expect(fixture.componentInstance['variantPreflightPending']()).toBe(true);
            expect(fixture.componentInstance['aiVariantModalVisible']()).toBe(false);
            response.next({ canCreateVariant: true });
            expect(fixture.componentInstance['aiVariantModalVisible']()).toBe(true);
            expect(fixture.componentInstance['variantPreflightPending']()).not.toBe(true);
            requestVariant();
            expect(requests.describe).toHaveBeenCalledTimes(1);
            expect(warning).not.toHaveBeenCalled();
        });

        it.each(['denied', 'error'])('keeps the wizard closed and clears pending when the preflight is %s', (outcome) => {
            vi.mocked(requests.describe).mockReturnValue(
                outcome === 'denied' ? of({ canCreateVariant: false, restriction: 'generationHarnessUnsupported' }) : throwError(() => new HttpErrorResponse({ status: 503 })),
            );
            requestVariant();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(5);
            expect(fixture.componentInstance['aiVariantModalVisible']()).toBe(false);
            expect(fixture.componentInstance['variantPreflightPending']()).not.toBe(true);
            expect(warning).toHaveBeenCalledExactlyOnceWith(`artemisApp.hyperion.generation.blocker.${outcome === 'denied' ? 'harnessUnsupported' : 'capabilitiesUnavailable'}`);
        });

        it('does not open a different row after its input changes during the request', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            requestVariant();
            fixture.componentRef.setInput('exercise', { ...exercise(5), id: 9 });
            response.next({ canCreateVariant: true });
            expect(fixture.componentInstance['aiVariantModalVisible']()).toBe(false);
            expect(fixture.componentInstance['variantPreflightPending']()).not.toBe(true);
            expect(warning).not.toHaveBeenCalled();
        });

        it('unsubscribes on destruction without opening a wizard', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            requestVariant();
            fixture.destroy();
            response.next({ canCreateVariant: true });
            expect(fixture.componentInstance['aiVariantModalVisible']()).toBe(false);
            expect(warning).not.toHaveBeenCalled();
        });

        it.each([
            [ProgrammingLanguage.PYTHON, undefined],
            [ProgrammingLanguage.C, ProjectType.GCC],
            [ProgrammingLanguage.OCAML, undefined],
        ] as const)('offers %s revisions and variants to editors without a capability request on render', (language, projectType) => {
            const example: ProgrammingExercise = exercise(5);
            example.programmingLanguage = language;
            example.projectType = projectType;
            fixture.componentRef.setInput('exercise', example);
            expect(fixture.componentInstance['generationOffered']()).toBe(true);
            expect(fixture.componentInstance['adaptBlocker']()).toBeUndefined();
            expect(requests.describe).not.toHaveBeenCalled();
            requestVariant();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(example.id);
        });

        it('keeps authorization and project prefilters without capability requests', () => {
            const unauthorized = exercise(5);
            unauthorized.isAtLeastEditor = false;
            fixture.componentRef.setInput('exercise', unauthorized);
            expect(fixture.componentInstance['generationOffered']()).toBe(false);
            const unsupported = exercise(5);
            unsupported.programmingLanguage = ProgrammingLanguage.C;
            unsupported.projectType = ProjectType.FACT;
            fixture.componentRef.setInput('exercise', unsupported);
            expect(fixture.componentInstance['generationOffered']()).toBe(false);
            expect(requests.describe).not.toHaveBeenCalled();
        });
    });
});

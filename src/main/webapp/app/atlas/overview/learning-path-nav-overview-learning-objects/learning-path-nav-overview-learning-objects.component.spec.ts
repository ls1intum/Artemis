import { vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { LearningPathNavOverviewLearningObjectsComponent } from 'app/atlas/overview/learning-path-nav-overview-learning-objects/learning-path-nav-overview-learning-objects.component';
import { LearningObjectType } from 'app/openapi/model/learning-object-type';
import { LearningPathNavigationObject } from 'app/openapi/model/learning-path-navigation-object';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { LearningPathNavigationService } from 'app/atlas/overview/learning-path-navigation.service';

describe('LearningPathNavOverviewLearningObjectsComponent', () => {
    let component: LearningPathNavOverviewLearningObjectsComponent;
    let fixture: ComponentFixture<LearningPathNavOverviewLearningObjectsComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;

    const learningPathId = 1;
    const competencyId = 2;

    const learningObjects: LearningPathNavigationObject[] = [
        { id: 1, name: 'Exercise 1', type: LearningObjectType.Exercise, completed: true, competencyId, repeatedTest: false, unreleased: false },
    ];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathNavOverviewLearningObjectsComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                { provide: AlertService, useClass: MockAlertService },
            ],
        }).compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);

        fixture = TestBed.createComponent(LearningPathNavOverviewLearningObjectsComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('learningPathId', learningPathId);
        fixture.componentRef.setInput('competencyId', competencyId);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();

        expect(component).toBeDefined();
        expect(component.learningPathId()).toBe(learningPathId);
        expect(component.competencyId()).toBe(competencyId);
    });

    it.each([true, false])('should expose navigation only for released learning objects (unreleased: %s)', async (unreleased) => {
        const learningObject = { ...learningObjects[0], unreleased };
        component.learningObjects.set([learningObject]);
        fixture.componentRef.setInput('currentCompetencyIdOnPath', competencyId);
        fixture.detectChanges();
        const row = fixture.nativeElement.querySelector('[data-testid="learning-object"]') as HTMLElement;
        const navigate = vi.spyOn(TestBed.inject(LearningPathNavigationService), 'loadRelativeLearningPathNavigation').mockResolvedValue();
        const selected = vi.spyOn(component.onLearningObjectSelected, 'emit');

        expect(row.getAttribute('role')).toBe(unreleased ? null : 'button');
        expect(row.tabIndex).toBe(unreleased ? -1 : 0);
        for (const repeat of [false, true, true]) {
            const event = new KeyboardEvent('keydown', { key: ' ', repeat, bubbles: true, cancelable: true });
            row.dispatchEvent(event);
            expect(event.defaultPrevented).toBe(!unreleased);
        }
        expect(navigate).not.toHaveBeenCalled();
        row.dispatchEvent(new KeyboardEvent('keyup', { key: ' ', bubbles: true }));
        await fixture.whenStable();
        if (unreleased) {
            row.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
            expect(navigate).not.toHaveBeenCalled();
            expect(selected).not.toHaveBeenCalled();
        } else {
            expect(navigate).toHaveBeenCalledExactlyOnceWith(learningPathId, learningObject);
            expect(selected).toHaveBeenCalledOnce();
        }
    });

    it('should load learning objects', async () => {
        fixture.detectChanges();
        TestBed.inject(HttpTestingController).expectOne({ method: 'GET', url: '/api/atlas/learning-paths/1/competencies/2/learning-objects' }).flush(learningObjects);
        await fixture.whenStable();

        expect(component.learningObjects()).toEqual(learningObjects);
    });

    it('should mark only the released current learning object with matching id and type', () => {
        const exercise = learningObjects[0];
        const lecture = { ...exercise, type: LearningObjectType.Lecture };
        const otherExercise = { ...exercise, id: 2 };
        const unreleasedExercise = { ...exercise, unreleased: true };
        component.learningObjects.set([exercise, lecture, otherExercise, unreleasedExercise]);
        fixture.componentRef.setInput('currentCompetencyIdOnPath', competencyId);
        const navigation = TestBed.inject(LearningPathNavigationService).learningPathNavigation;
        navigation.set({ currentLearningObject: exercise, progress: 0 });
        fixture.detectChanges();
        const rows = fixture.nativeElement.querySelectorAll('[data-testid="learning-object"]') as NodeListOf<HTMLElement>;

        expect(Array.from(rows, (row) => row.getAttribute('aria-current'))).toEqual(['true', null, null, null]);

        navigation.set({ currentLearningObject: lecture, progress: 0 });
        fixture.detectChanges();
        expect(Array.from(rows, (row) => row.getAttribute('aria-current'))).toEqual([null, 'true', null, null]);
    });

    it('should show error message when loading learning objects fails', async () => {
        const error = 'Failed to load learning objects';
        vi.spyOn(learningPathApi, 'getLearningObjectsForCompetency').mockReturnValue(throwError(() => error));
        const alertServiceErrorSpy = vi.spyOn(alertService, 'error');

        await component.loadLearningObjects();

        expect(alertServiceErrorSpy).toHaveBeenCalledWith(error);
    });

    it('should set isLoading correctly', async () => {
        vi.spyOn(learningPathApi, 'getLearningObjectsForCompetency').mockReturnValue(of(learningObjects));
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        await component.loadLearningObjects();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });
});

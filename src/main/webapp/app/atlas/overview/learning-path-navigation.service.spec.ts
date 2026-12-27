import { vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { TestBed } from '@angular/core/testing';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { LearningPathNavigationService } from 'app/atlas/overview/learning-path-navigation.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { LearningObjectType } from 'app/openapi/model/learning-object-type';
import { LearningPathNavigation } from 'app/openapi/model/learning-path-navigation';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';

describe('LearningPathNavigationService', () => {
    let learningPathNavigationService: LearningPathNavigationService;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;

    const learningPathId = 1;

    const learningPathNavigationDto: LearningPathNavigation = {
        predecessorLearningObject: {
            id: 1,
            name: 'Lecture 1',
            completed: true,
            type: LearningObjectType.Lecture,
            competencyId: 3,
            repeatedTest: false,
            unreleased: false,
        },
        currentLearningObject: {
            id: 2,
            name: 'Exercise 1',
            completed: false,
            type: LearningObjectType.Exercise,
            competencyId: 3,
            repeatedTest: false,
            unreleased: false,
        },
        successorLearningObject: {
            id: 3,
            name: 'Lecture 2',
            completed: false,
            type: LearningObjectType.Lecture,
            competencyId: 3,
            repeatedTest: false,
            unreleased: false,
        },
        progress: 40,
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: AlertService,
                    useClass: MockAlertService,
                },
            ],
        });

        learningPathApi = TestBed.inject(LearningPathApi);
        learningPathNavigationService = TestBed.inject(LearningPathNavigationService);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should load initial learning path navigation', async () => {
        const loadLearningPathNavigationSpy = vi.spyOn(learningPathApi, 'getLearningPathNavigation').mockReturnValue(of(learningPathNavigationDto));

        await learningPathNavigationService.loadLearningPathNavigation(learningPathId);

        expect(learningPathNavigationService.learningPathNavigation()).toEqual(learningPathNavigationDto);
        expect(learningPathNavigationService.currentLearningObject()).toEqual(learningPathNavigationDto.currentLearningObject);
        expect(learningPathNavigationService.isCurrentLearningObjectCompleted()).toEqual(learningPathNavigationDto.currentLearningObject!.completed);
        expect(loadLearningPathNavigationSpy).toHaveBeenCalledWith(learningPathId);
    });

    it('should load relative learning path navigation', async () => {
        const loading = learningPathNavigationService.loadRelativeLearningPathNavigation(learningPathId, learningPathNavigationDto.currentLearningObject!);
        TestBed.inject(HttpTestingController)
            .expectOne({ method: 'GET', url: '/api/atlas/learning-paths/1/relative-navigation?learningObjectId=2&learningObjectType=EXERCISE&competencyId=3' })
            .flush(learningPathNavigationDto);
        await loading;

        expect(learningPathNavigationService.learningPathNavigation()).toEqual(learningPathNavigationDto);
        expect(learningPathNavigationService.currentLearningObject()).toEqual(learningPathNavigationDto.currentLearningObject);
        expect(learningPathNavigationService.isCurrentLearningObjectCompleted()).toEqual(learningPathNavigationDto.currentLearningObject!.completed);
    });

    it('should complete learning path', async () => {
        const navigationDto: LearningPathNavigation = {
            predecessorLearningObject: {
                id: 2,
                name: 'Exercise 1',
                completed: false,
                type: LearningObjectType.Exercise,
                competencyId: 3,
                repeatedTest: false,
                unreleased: false,
            },
            progress: 90,
        };

        vi.spyOn(learningPathApi, 'getLearningPathNavigation').mockReturnValue(of(navigationDto));
        const completeLearningPathSpy = vi.spyOn(learningPathNavigationService, 'completeLearningPath');

        await learningPathNavigationService.loadLearningPathNavigation(learningPathId);

        learningPathNavigationService.completeLearningPath();

        expect(learningPathNavigationService.learningPathNavigation()).toEqual({
            predecessorLearningObject: navigationDto.currentLearningObject,
            currentLearningObject: undefined,
            successorLearningObject: undefined,
            progress: 100,
        });
        expect(completeLearningPathSpy).toHaveBeenCalled();
    });

    it('should call alert service on learning path loading fail', async () => {
        vi.spyOn(learningPathApi, 'getLearningPathNavigation').mockReturnValue(throwError(() => Error('Server error')));
        const alertServiceErrorSpy = vi.spyOn(alertService, 'error');

        await learningPathNavigationService.loadLearningPathNavigation(learningPathId);

        expect(alertServiceErrorSpy).toHaveBeenCalled();
    });

    it('should call alert service on relative learning path loading fail', async () => {
        vi.spyOn(learningPathApi, 'getRelativeLearningPathNavigation').mockReturnValue(throwError(() => Error('Server error')));
        const alertServiceErrorSpy = vi.spyOn(alertService, 'error');

        await learningPathNavigationService.loadRelativeLearningPathNavigation(learningPathId, learningPathNavigationDto.currentLearningObject!);

        expect(alertServiceErrorSpy).toHaveBeenCalled();
    });

    it('should set current learning object completion to true', () => {
        learningPathNavigationService.setCurrentLearningObjectCompletion(true);
        expect(learningPathNavigationService.isCurrentLearningObjectCompleted()).toBeTruthy();
    });

    it('should set current learning object completion to false', () => {
        learningPathNavigationService.setCurrentLearningObjectCompletion(false);
        expect(learningPathNavigationService.isCurrentLearningObjectCompleted()).toBeFalsy();
    });
});

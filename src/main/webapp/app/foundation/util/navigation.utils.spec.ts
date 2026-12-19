import { TestBed } from '@angular/core/testing';
import { Router, UrlCreationOptions, UrlTree } from '@angular/router';
import { Location } from '@angular/common';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ArtemisNavigationUtilService, getOnlineEditorLink } from 'app/foundation/util/navigation.utils';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockRouter } from 'test/helpers/mocks/mock-router';

describe('Navigation Util Service', () => {
    let service: ArtemisNavigationUtilService;

    const router = new MockRouter();
    router.setUrl('a');

    beforeEach(() => {
        return TestBed.configureTestingModule({
            providers: [
                { provide: Router, useValue: router },
                { provide: Location, useClass: Location },
            ],
        })
            .compileComponents()
            .then(() => {
                service = TestBed.inject(ArtemisNavigationUtilService);
                // @ts-ignore
                service.onFirstPage = true;
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
        router.navigate.mockRestore();
    });

    it('returns a saved exercise to its originating course preparation and isolates other courses', () => {
        vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({ preparationCourseId: 3 });
        const saved = new TextExercise({ id: 3 }, undefined);
        saved.id = 8;
        service.navigateForwardFromExerciseUpdateOrCreation(saved);
        expect(router.navigate).toHaveBeenCalledWith(['/course-management', 3, 'onboarding'], { queryParams: { exercise: 8 }, replaceUrl: true });
        const elsewhere = new TextExercise({ id: 42 }, undefined);
        elsewhere.id = 7;
        service.navigateForwardFromExerciseUpdateOrCreation(elsewhere);
        expect(router.navigate).toHaveBeenLastCalledWith(['course-management', 42, 'text-exercises', 7]);
    });

    it('keeps exam exercise saves and cancellations in the exam even with a preparation origin', () => {
        vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({ preparationCourseId: 3 });
        const exercise = new TextExercise(undefined, { id: 5, exam: { id: 4, course: { id: 3 } } });
        exercise.id = 8;
        service.navigateForwardFromExerciseUpdateOrCreation(exercise);
        expect(router.navigate).toHaveBeenLastCalledWith(['course-management', 3, 'exams', 4, 'exercise-groups', 5, 'text-exercises', 8]);
        service.navigateBackFromExerciseUpdate(exercise);
        expect(router.navigate).toHaveBeenLastCalledWith(['/course-management', 3, 'exams', 4, 'exercise-groups']);
    });

    it('does not return an unsaved exercise to the preparation page as completed', () => {
        vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({ preparationCourseId: 3 });
        const exercise = new TextExercise({ id: 3 }, undefined);
        expect(service.returnToCoursePreparation(exercise)).toBe(false);
        service.navigateBackFromExerciseUpdate(exercise);
        expect(router.navigate).toHaveBeenCalledExactlyOnceWith(['/course-management', 3, 'exercises']);
    });

    it('should go back', () => {
        const backSpy = vi.spyOn(TestBed.inject(Location), 'back');
        // @ts-ignore
        service.onFirstPage = false;

        service.navigateBack([]);

        expect(backSpy).toHaveBeenCalledOnce();
        expect(backSpy).toHaveBeenCalledWith();
    });

    it('should use fallback', () => {
        service.navigateBack(['a', 'b', 'c']);

        expect(router.navigate).toHaveBeenCalledOnce();
        expect(router.navigate).toHaveBeenCalledWith(['a', 'b', 'c']);
    });

    it('should use without optional', () => {
        service.navigateBackWithOptional(['a', 'b', 'c'], undefined);

        expect(router.navigate).toHaveBeenCalledOnce();
        expect(router.navigate).toHaveBeenCalledWith(['a', 'b', 'c']);
    });

    it('should use with optional', () => {
        service.navigateBackWithOptional(['a', 'b', 'c'], 'd');

        expect(router.navigate).toHaveBeenCalledOnce();
        expect(router.navigate).toHaveBeenCalledWith(['a', 'b', 'c', 'd']);
    });

    it('should route correctly', () => {
        const route = ['course-management', 17];
        const queryParam: UrlCreationOptions = { queryParams: { filterOption: 30 } };
        const urlTreeMock = { path: 'urlTreeMockTestValue' } as unknown as UrlTree;
        const creationMock = vi.spyOn(router, 'createUrlTree');
        creationMock.mockReturnValue(urlTreeMock);
        const serializationMock = vi.spyOn(router, 'serializeUrl');
        serializationMock.mockReturnValue('serializationMockTestValue');
        const windowStub = vi.spyOn(window, 'open').mockImplementation(() => null);

        service.routeInNewTab(['course-management', 17], queryParam);

        expect(creationMock).toHaveBeenCalledWith(route, queryParam);
        expect(creationMock).toHaveBeenCalledOnce();
        expect(serializationMock).toHaveBeenCalledWith(urlTreeMock);
        expect(windowStub).toHaveBeenCalledWith('serializationMockTestValue', '_blank');
    });

    it('should pass the url creation options through to createUrlTree unchanged', () => {
        const route = ['/course-management', 1, 'exams', 2, 'supervision', 'seating-plan'];
        const options: UrlCreationOptions = { queryParams: { roomId: 1, identifier: 'NAME', seconds: 20 } };
        const urlTreeMock = { path: 'urlTreeMockTestValue' } as unknown as UrlTree;
        const creationMock = vi.spyOn(router, 'createUrlTree').mockReturnValue(urlTreeMock);
        vi.spyOn(router, 'serializeUrl').mockReturnValue('serializationMockTestValue');
        const windowStub = vi.spyOn(window, 'open').mockImplementation(() => null);

        service.routeInNewTab(route, options);

        expect(creationMock).toHaveBeenCalledOnce();
        expect(creationMock).toHaveBeenCalledWith(route, options);
        expect(creationMock.mock.calls[0][1]).toBe(options);
        expect(windowStub).toHaveBeenCalledWith('serializationMockTestValue', '_blank');
    });

    it('should open the target in the named window with the given features', () => {
        const route = ['/course-management', 1, 'exams', 2, 'supervision', 'seating-plan'];
        const options: UrlCreationOptions = { queryParams: { roomId: 7, identifier: 'LOGIN', seconds: 60 } };
        const urlTreeMock = { path: 'urlTreeMockTestValue' } as unknown as UrlTree;
        const creationMock = vi.spyOn(router, 'createUrlTree').mockReturnValue(urlTreeMock);
        vi.spyOn(router, 'serializeUrl').mockReturnValue('serializationMockTestValue');
        const windowStub = vi.spyOn(window, 'open').mockImplementation(() => null);

        service.routeInWindow(route, { name: 'artemis-seating-plan-2', features: 'popup=yes,width=1600,height=900' }, options);

        expect(creationMock).toHaveBeenCalledWith(route, options);
        expect(windowStub).toHaveBeenCalledWith('serializationMockTestValue', 'artemis-seating-plan-2', 'popup=yes,width=1600,height=900');
    });
});

describe('getOnlineEditorLink', () => {
    it('should open the participation in the code editor of the course management', () => {
        expect(getOnlineEditorLink(10, 1, 3)).toEqual(['/course-management', '10', 'programming-exercises', '1', 'code-editor', 'participations', '3']);
    });

    it('should open the participation of an exam exercise below its exam and exercise group', () => {
        expect(getOnlineEditorLink(10, 1, 3, 8, 9)).toEqual([
            '/course-management',
            '10',
            'exams',
            '9',
            'exercise-groups',
            '8',
            'programming-exercises',
            '1',
            'code-editor',
            'participations',
            '3',
        ]);
    });

    it('should never address the student route, which shows only the own participation of the viewer', () => {
        expect(getOnlineEditorLink(10, 1, 3)).not.toContain('courses');
        expect(getOnlineEditorLink(10, 1, 3, 8, 9)).not.toContain('courses');
    });
});

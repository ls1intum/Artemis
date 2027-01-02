import { vi } from 'vitest';
import { LearningPathLectureUnitComponent } from 'app/atlas/overview/learning-path-lecture-unit/learning-path-lecture-unit.component';
import { TextUnitComponent } from 'app/lecture/overview/course-lectures/text-unit/text-unit.component';
import { AttachmentVideoUnitComponent } from 'app/lecture/overview/course-lectures/attachment-video-unit/attachment-video-unit.component';
import { ExerciseUnitComponent } from 'app/lecture/overview/course-lectures/exercise-unit/exercise-unit.component';
import { OnlineUnitComponent } from 'app/lecture/overview/course-lectures/online-unit/online-unit.component';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { LectureUnitService } from 'app/lecture/manage/lecture-units/services/lecture-unit.service';
import { LectureUnitApi } from 'app/openapi/api/lecture-unit-api';
import type { LectureDetailsAttachmentUnit } from 'app/openapi/model/lecture-details-attachment-unit';
import { of } from 'rxjs';
import { CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { DiscussionSectionComponent } from 'app/communication/shared/discussion-section/discussion-section.component';
import { MockComponent, MockDirective, MockInstance } from 'ng-mocks';
import { LearningPathNavigationService } from 'app/atlas/overview/learning-path-navigation.service';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureUnitCompletionEvent } from 'app/lecture/overview/course-lectures/details/course-lecture-details.component';
import { ElementRef, signal } from '@angular/core';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';

describe('LearningPathLectureUnitComponent', () => {
    let component: LearningPathLectureUnitComponent;
    let fixture: ComponentFixture<LearningPathLectureUnitComponent>;

    let learningPathNavigationService: LearningPathNavigationService;
    let lectureUnitService: LectureUnitService;
    let getLectureUnitByIdSpy: ReturnType<typeof vi.spyOn>;
    let setLearningObjectCompletionSpy: ReturnType<typeof vi.spyOn>;

    const learningPathId = 1;
    const lectureUnit: AttachmentVideoUnit = {
        id: 1,
        description: 'Example video unit',
        name: 'Example video',
        lecture: {
            id: 2,
            course: {
                courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
            },
        },
        completed: false,
        visibleToStudents: true,
        videoSource: 'https://www.youtube.com/embed/8iU8LPEa4o0',
    };

    const generatedLectureUnit: LectureDetailsAttachmentUnit = {
        id: 1,
        description: 'Example video unit',
        name: 'Example video',
        lecture: { id: 2, course: { courseInformationSharingConfiguration: 'COMMUNICATION_AND_MESSAGING' } },
        completed: false,
        visibleToStudents: true,
        videoSource: 'https://www.youtube.com/embed/8iU8LPEa4o0',
        type: 'attachment',
    };

    MockInstance(DiscussionSectionComponent, 'content', signal(new ElementRef(document.createElement('div'))));
    MockInstance(DiscussionSectionComponent, 'messages', signal([new ElementRef(document.createElement('div'))]));
    // @ts-ignore
    MockInstance(DiscussionSectionComponent, 'postCreateEditModal', signal(new ElementRef(document.createElement('div'))));

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathLectureUnitComponent, MockComponent(DiscussionSectionComponent)],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                LocalStorageService,
                SessionStorageService,
                {
                    provide: AlertService,
                    useClass: MockAlertService,
                },
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
            ],
        })
            .overrideComponent(LearningPathLectureUnitComponent, {
                remove: {
                    imports: [TextUnitComponent, AttachmentVideoUnitComponent, ExerciseUnitComponent, OnlineUnitComponent, DiscussionSectionComponent, TranslateDirective],
                },
                add: {
                    imports: [
                        MockComponent(DiscussionSectionComponent),
                        MockComponent(AttachmentVideoUnitComponent),
                        MockComponent(TextUnitComponent),
                        MockComponent(ExerciseUnitComponent),
                        MockComponent(OnlineUnitComponent),
                        MockDirective(TranslateDirective),
                    ],
                },
            })
            .compileComponents();

        lectureUnitService = TestBed.inject(LectureUnitService);
        getLectureUnitByIdSpy = vi.spyOn(TestBed.inject(LectureUnitApi), 'getLectureUnitById').mockReturnValue(of(generatedLectureUnit));
        learningPathNavigationService = TestBed.inject(LearningPathNavigationService);
        setLearningObjectCompletionSpy = vi.spyOn(learningPathNavigationService, 'setCurrentLearningObjectCompletion').mockReturnValue();

        fixture = TestBed.createComponent(LearningPathLectureUnitComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('lectureUnitId', learningPathId);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        expect(component).toBeTruthy();
        expect(component.lectureUnitId()).toBe(learningPathId);
        expect(component.isCommunicationEnabled()).toBeFalsy();
    });

    it('keeps partially watched videos pending unless the unit is checked off', () => {
        component.lectureUnit.set({ ...lectureUnit, completed: false });
        component.updateVideoCompletion(false);
        expect(setLearningObjectCompletionSpy).toHaveBeenLastCalledWith(false);
        component.updateVideoCompletion(true);
        expect(setLearningObjectCompletionSpy).toHaveBeenLastCalledWith(true);
        component.lectureUnit.set({ ...lectureUnit, completed: true });
        component.updateVideoCompletion(false);
        expect(setLearningObjectCompletionSpy).toHaveBeenLastCalledWith(true);
    });

    it('keeps a fully watched unit finished after unchecking and drops coverage on navigation', async () => {
        vi.spyOn(lectureUnitService, 'completeLectureUnit').mockImplementation((_lecture, _event, success) => success?.());
        fixture.detectChanges();
        await fixture.whenStable();
        component.updateVideoCompletion(true);
        component.setLearningObjectCompletion({ completed: false, lectureUnit });
        expect(setLearningObjectCompletionSpy).toHaveBeenLastCalledWith(true);

        getLectureUnitByIdSpy.mockReturnValue(of({ ...generatedLectureUnit, id: 2 }));
        fixture.componentRef.setInput('lectureUnitId', 2);
        fixture.detectChanges();
        await fixture.whenStable();
        component.setLearningObjectCompletion({ completed: false, lectureUnit: component.lectureUnit()! });
        expect(setLearningObjectCompletionSpy).toHaveBeenLastCalledWith(false);
    });

    it('should get lecture unit', async () => {
        const getLectureUnitSpy = vi.spyOn(component, 'loadLectureUnit');

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(getLectureUnitSpy).toHaveBeenCalledWith(learningPathId);
        expect(getLectureUnitByIdSpy).toHaveBeenCalledWith(learningPathId);

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(component.lectureUnit()).toBeInstanceOf(AttachmentVideoUnit);
        expect(component.lectureUnit()).toMatchObject({ id: 1, name: 'Example video', videoSource: lectureUnit.videoSource, visibleToStudents: true });
    });

    it('should not set current learning object on error', async () => {
        const completeLectureUnitSpy = vi.spyOn(lectureUnitService, 'completeLectureUnit').mockImplementationOnce(() => {});

        fixture.detectChanges();
        await fixture.whenStable();

        component.setLearningObjectCompletion({ completed: true, lectureUnit: lectureUnit });

        expect(completeLectureUnitSpy).toHaveBeenCalledExactlyOnceWith(
            lectureUnit.lecture,
            {
                completed: true,
                lectureUnit: lectureUnit,
            },
            expect.any(Function),
        );
        expect(setLearningObjectCompletionSpy).not.toHaveBeenCalled();
    });

    it('should set current learning object completion', async () => {
        const completeLectureUnitSpy = vi
            .spyOn(lectureUnitService, 'completeLectureUnit')
            .mockImplementationOnce((lecture: Lecture, completionEvent: LectureUnitCompletionEvent, onSuccess?: () => void) => {
                completionEvent.lectureUnit.completed = completionEvent.completed;
                onSuccess?.();
            });

        fixture.detectChanges();
        await fixture.whenStable();

        component.setLearningObjectCompletion({ completed: true, lectureUnit: lectureUnit });

        expect(completeLectureUnitSpy).toHaveBeenCalledExactlyOnceWith(
            lectureUnit.lecture,
            {
                completed: true,
                lectureUnit: lectureUnit,
            },
            expect.any(Function),
        );
        expect(component.lectureUnit()?.completed).toBe(true);
        expect(setLearningObjectCompletionSpy).toHaveBeenCalledExactlyOnceWith(true);
    });

    it('should set loading state correctly', async () => {
        const setIsLoadingSpy = vi.spyOn(component.isLoading, 'set');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(setIsLoadingSpy).toHaveBeenCalledWith(true);
        expect(setIsLoadingSpy).toHaveBeenCalledWith(false);
    });

    it('should show discussion section when communication is enabled', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const discussionSection = fixture.nativeElement.querySelector('jhi-discussion-section');
        expect(discussionSection).toBeTruthy();
    });

    it('should not show discussion section when communication is disabled', async () => {
        const lecture = { id: 2, course: { courseInformationSharingConfiguration: 'DISABLED' as const } };
        getLectureUnitByIdSpy.mockReturnValue(of({ ...generatedLectureUnit, lecture }));

        fixture.detectChanges();
        await fixture.whenStable();

        const discussionSection = fixture.nativeElement.querySelector('jhi-discussion-section');
        expect(discussionSection).toBeFalsy();
    });
});

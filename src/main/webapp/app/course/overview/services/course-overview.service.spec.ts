import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { CourseOverviewService } from 'app/course/overview/services/course-overview.service';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { Course } from 'app/course/shared/entities/course.model';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ChannelDTO, getAsChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { ChannelSubType } from 'app/openapi/model/channel-sub-type';
import { provideHttpClient } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { ConversationDTO, ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { TutorialGroup } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { GroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { OneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';

describe('CourseOverviewService', () => {
    let courseOverviewService: CourseOverviewService;
    let localStorageService: LocalStorageService;
    let pastExercise: Exercise;
    let dueSoonExercise: Exercise;
    let currentExercise: Exercise;
    let currentExerciseNoDueDate: Exercise;
    let futureExercise: Exercise;
    let futureExercise2: Exercise;
    let course: Course;
    let pastLecture: Lecture;
    let futureLecture: Lecture;
    let currentLecture: Lecture;
    let generalChannel: ChannelDTO;
    let examChannel: ChannelDTO;
    let exerciseChannel: ChannelDTO;
    let favoriteChannel: ChannelDTO;
    let hiddenChannel: ChannelDTO;
    let generalChannel2: ChannelDTO;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                CourseOverviewService,
                { provide: TranslateService, useClass: MockTranslateService },
                SessionStorageService,
                LocalStorageService,
            ],
        });
        courseOverviewService = TestBed.inject(CourseOverviewService);
        localStorageService = TestBed.inject(LocalStorageService);
        localStorageService.clear();
        const lastWeek = dayjs().subtract(1, 'week');
        const yesterday = dayjs().subtract(1, 'day');
        const tomorrow = dayjs().add(1, 'day');
        const nextWeeks = dayjs().add(2, 'week');

        course = new Course();
        course.id = 1;

        pastExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        pastExercise.dueDate = lastWeek;
        pastExercise.releaseDate = lastWeek;
        pastExercise.title = 'Past Exercise';

        dueSoonExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        dueSoonExercise.dueDate = tomorrow;
        dueSoonExercise.releaseDate = lastWeek;
        dueSoonExercise.title = 'DueSoon Exercise';

        currentExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        currentExercise.dueDate = nextWeeks;
        currentExercise.releaseDate = lastWeek;
        currentExercise.title = 'Current Exercise';

        currentExerciseNoDueDate = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        currentExerciseNoDueDate.dueDate = undefined;
        currentExerciseNoDueDate.releaseDate = lastWeek;
        currentExerciseNoDueDate.title = 'Current Exercise No Due Date';

        futureExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        futureExercise.dueDate = nextWeeks;
        futureExercise.releaseDate = tomorrow;
        futureExercise.title = 'Future Exercise';

        futureExercise2 = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined) as Exercise;
        futureExercise2.dueDate = nextWeeks;
        futureExercise2.releaseDate = lastWeek;
        futureExercise2.startDate = tomorrow;
        futureExercise2.title = 'Future Exercise 2';

        pastLecture = new Lecture();
        pastLecture.id = 6;
        pastLecture.startDate = lastWeek;
        pastLecture.endDate = yesterday;
        pastLecture.title = 'Introduction to Computer Science';

        currentLecture = new Lecture();
        currentLecture.id = 4;
        currentLecture.startDate = yesterday;
        currentLecture.endDate = tomorrow;
        currentLecture.title = 'Algorithms';

        futureLecture = new Lecture();
        futureLecture.id = 8;
        futureLecture.startDate = tomorrow;
        futureLecture.title = 'Advanced Topics in Computer Science';

        generalChannel = new ChannelDTO();
        generalChannel.id = 11;
        generalChannel.name = 'General';
        generalChannel.subType = ChannelSubType.General;

        examChannel = new ChannelDTO();
        examChannel.id = 12;
        examChannel.name = 'exam-test';
        examChannel.subType = ChannelSubType.Exam;

        exerciseChannel = new ChannelDTO();
        exerciseChannel.id = 13;
        exerciseChannel.name = 'exercise-test';
        exerciseChannel.subType = ChannelSubType.Exercise;

        favoriteChannel = new ChannelDTO();
        favoriteChannel.id = 14;
        favoriteChannel.name = 'fav-channel';
        favoriteChannel.subType = ChannelSubType.General;
        favoriteChannel.isFavorite = true;

        hiddenChannel = new ChannelDTO();
        hiddenChannel.id = 15;
        hiddenChannel.name = 'hidden-channel';
        hiddenChannel.subType = ChannelSubType.General;
        hiddenChannel.isHidden = true;

        generalChannel2 = new ChannelDTO();
        generalChannel2.id = 16;
        generalChannel2.name = 'General 2';
        generalChannel2.subType = ChannelSubType.General;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should return true if sidebar collapse state is stored as true in localStorage', () => {
        const storageId = 'testId';
        localStorageService.store<boolean>('sidebar.collapseState.' + storageId, true);

        expect(courseOverviewService.getSidebarCollapseStateFromStorage(storageId)).toBe(true);
    });

    it('should return false if there is no stored sidebar collapse state in localStorage', () => {
        const storageId = 'testId';

        expect(courseOverviewService.getSidebarCollapseStateFromStorage(storageId)).toBe(false);
    });

    it('should sort lectures by startDate and by title if startDates are equal or undefined', () => {
        const lectures = [futureLecture, pastLecture, currentLecture];
        const sortedLectures = courseOverviewService.sortLectures(lectures);

        expect(sortedLectures[0].id).toBe(futureLecture.id);
        expect(sortedLectures[1].id).toBe(currentLecture.id);
        expect(sortedLectures[2].id).toBe(pastLecture.id);
    });

    it('should sort exercises by dueDate and by title if dueDate are equal or undefined', () => {
        const exercises = [dueSoonExercise, pastExercise, futureExercise];
        const sortedExercises = courseOverviewService.sortExercises(exercises);

        expect(sortedExercises[0].id).toBe(futureExercise.id);
        expect(sortedExercises[1].id).toBe(dueSoonExercise.id);
        expect(sortedExercises[2].id).toBe(pastExercise.id);
    });

    it('should group lectures by start date and map to sidebar card elements', () => {
        const sortedLectures = [futureLecture, pastLecture, currentLecture];

        vi.spyOn(courseOverviewService, 'getCorrespondingLectureGroupByDate');

        vi.spyOn(courseOverviewService, 'mapLectureToSidebarCardElement');
        const groupedLectures = courseOverviewService.groupLecturesByStartDate(sortedLectures);

        expect(groupedLectures['current'].entityData).toHaveLength(1);
        expect(groupedLectures['past'].entityData).toHaveLength(1);
        expect(groupedLectures['future'].entityData).toHaveLength(1);
        expect(courseOverviewService.mapLectureToSidebarCardElement).toHaveBeenCalledTimes(3);
        expect(groupedLectures['future'].entityData[0].title).toBe('Advanced Topics in Computer Science');
        expect(groupedLectures['past'].entityData[0].title).toBe('Introduction to Computer Science');
        expect(groupedLectures['current'].entityData[0].title).toBe('Algorithms');
    });

    describe('getUpcomingLecture', () => {
        it('should return undefined if lectures array is undefined', () => {
            expect(courseOverviewService.getUpcomingLecture(undefined)).toBeUndefined();
        });

        it('should return undefined if lectures array is empty', () => {
            expect(courseOverviewService.getUpcomingLecture([])).toBeUndefined();
        });

        it('should handle all past lectures', () => {
            const pastLectures: Lecture[] = [
                { id: 1, title: 'Past Lecture 1', startDate: dayjs().subtract(2, 'day') },
                { id: 2, title: 'Past Lecture 2', startDate: dayjs().subtract(1, 'day') },
            ];
            const upcomingLecture = courseOverviewService.getUpcomingLecture(pastLectures);

            expect(upcomingLecture?.id).toBe(2);
        });

        it('should correctly identify the lecture furthest in the future', () => {
            const lectures: Lecture[] = [
                { id: 1, title: 'Past Lecture', startDate: dayjs().subtract(1, 'day') },
                { id: 2, title: 'Upcoming Lecture', startDate: dayjs().add(1, 'day') },
                { id: 3, title: 'Far Future Lecture', startDate: dayjs().add(2, 'weeks') },
            ];
            const upcomingLecture = courseOverviewService.getUpcomingLecture(lectures);

            expect(upcomingLecture?.id).toBe(3);
        });
    });

    describe('getUpcomingTutorialGroup', () => {
        it('should return undefined if tutorial groups are undefined', () => {
            const result = courseOverviewService.getUpcomingTutorialGroup(undefined);
            expect(result).toBeUndefined();
        });

        it('should return undefined if there are no future tutorial groups', () => {
            const now = dayjs();
            const futureTutorialGroups: TutorialGroup[] = [
                { id: 1, nextSession: { start: now.subtract(1, 'day') } },
                { id: 2, nextSession: { start: now.subtract(2, 'day') } },
            ];
            const result = courseOverviewService.getUpcomingTutorialGroup(futureTutorialGroups);
            expect(result).toBeUndefined();
        });

        it('should return upcoming of tutorial groups', () => {
            const now = dayjs();
            const futureTutorialGroups: TutorialGroup[] = [
                { id: 1, nextSession: { start: now.add(1, 'day') } },
                { id: 2, nextSession: { start: now.add(2, 'day') } },
            ];
            const result = courseOverviewService.getUpcomingTutorialGroup(futureTutorialGroups);
            expect(result?.id).toBe(1);
        });
    });

    it('should map lectures correctly to sidebar card elements', () => {
        const translateService = TestBed.inject(TranslateService);
        vi.spyOn(translateService, 'instant').mockReturnValue('No Date');
        const firstLectureStart = dayjs('2025-01-01T00:00:00Z');
        const lectures: Lecture[] = [
            { id: 1, title: 'Lecture 1', startDate: dayjs('2025-01-01T00:00:00Z') },
            { id: 2, title: 'Lecture 2' },
        ];

        const result = courseOverviewService.mapLecturesToSidebarCardElements(lectures);

        expect(result).toEqual([
            {
                title: 'Lecture 1',
                id: 1,
                subtitleLeft: firstLectureStart.format('MMM DD, YYYY'),
                size: 'M',
                startDate: firstLectureStart,
            },
            {
                title: 'Lecture 2',
                id: 2,
                subtitleLeft: 'No Date',
                size: 'M',
                startDate: undefined,
            },
        ]);
    });

    it('should map tutorial lectures correctly to sidebar card elements', () => {
        const translateService = TestBed.inject(TranslateService);
        vi.spyOn(translateService, 'instant').mockReturnValue('No Date');
        const firstLectureStart = dayjs('2025-01-01T00:00:00Z');
        const lectures: Lecture[] = [
            { id: 1, title: 'Lecture 1', startDate: dayjs('2025-01-01T00:00:00Z'), isTutorialLecture: true },
            { id: 2, title: 'Lecture 2', isTutorialLecture: true },
        ];

        const result = courseOverviewService.mapLecturesToSidebarCardElements(lectures);

        expect(result).toEqual([
            {
                title: 'Lecture 1',
                id: 1,
                targetComponentSubRoute: 'tutorial-lectures',
                subtitleLeft: firstLectureStart.format('MMM DD, YYYY'),
                size: 'M',
                startDate: firstLectureStart,
            },
            {
                title: 'Lecture 2',
                id: 2,
                targetComponentSubRoute: 'tutorial-lectures',
                subtitleLeft: 'No Date',
                size: 'M',
                startDate: undefined,
            },
        ]);
    });

    it('should group exercises by start date and map to sidebar card elements', () => {
        const sortedExercises = [futureExercise, pastExercise, dueSoonExercise, currentExercise, futureExercise2, currentExerciseNoDueDate];

        vi.spyOn(courseOverviewService, 'getCorrespondingExerciseGroupByDate');

        vi.spyOn(courseOverviewService, 'mapExerciseToSidebarCardElement');
        const groupedExercises = courseOverviewService.groupExercisesByDueDate(sortedExercises);

        expect(groupedExercises['current'].entityData).toHaveLength(1);
        expect(groupedExercises['dueSoon'].entityData).toHaveLength(1);
        expect(groupedExercises['past'].entityData).toHaveLength(1);
        expect(groupedExercises['future'].entityData).toHaveLength(2);
        expect(groupedExercises['noDate'].entityData).toHaveLength(1);
        expect(courseOverviewService.mapExerciseToSidebarCardElement).toHaveBeenCalledTimes(6);
        expect(groupedExercises['current'].entityData[0].title).toBe('Current Exercise');
        expect(groupedExercises['dueSoon'].entityData[0].title).toBe('DueSoon Exercise');
        expect(groupedExercises['past'].entityData[0].title).toBe('Past Exercise');
        expect(groupedExercises['future'].entityData[0].title).toBe('Future Exercise');
        expect(groupedExercises['future'].entityData[1].title).toBe('Future Exercise 2');
        expect(groupedExercises['noDate'].entityData[0].title).toBe('Current Exercise No Due Date');
    });

    describe.each([
        // no start date
        { start: undefined, end: undefined, group: 'noDate' },
        { start: undefined, end: dayjs().subtract(1, 'hour'), group: 'past' },
        { start: undefined, end: dayjs().add(2, 'days'), group: 'dueSoon' },
        { start: undefined, end: dayjs().add(4, 'days'), group: 'current' },
        // start date in past
        { start: dayjs().subtract(7, 'days'), end: undefined, group: 'noDate' },
        { start: dayjs().subtract(7, 'days'), end: dayjs().subtract(1, 'hour'), group: 'past' },
        { start: dayjs().subtract(7, 'days'), end: dayjs().add(2, 'days'), group: 'dueSoon' },
        { start: dayjs().subtract(7, 'days'), end: dayjs().add(4, 'days'), group: 'current' },
        // start date in the future
        { start: dayjs().add(5, 'minutes'), end: undefined, group: 'future' },
        { start: dayjs().add(5, 'minutes'), end: dayjs().subtract(1, 'hour'), group: 'future' }, // this case should never happen in actual exercises
        { start: dayjs().add(5, 'minutes'), end: dayjs().add(2, 'days'), group: 'future' },
        { start: dayjs().add(5, 'minutes'), end: dayjs().add(4, 'days'), group: 'future' },
    ])('should group exercises into the correct groups based on start and end dates (expected group: $group)', ({ start, end, group }) => {
        it.each([
            { releaseDate: undefined, startDate: start, endDate: end },
            { releaseDate: start, startDate: undefined, endDate: end },
            // release date can only be same as or earlier than start date
            { releaseDate: start, startDate: start, endDate: end },
            { releaseDate: start?.subtract(1, 'hour'), startDate: start, endDate: end },
        ])('should group them according to start or release date (release: $releaseDate, start: $startDate, end: $endDate)', ({ releaseDate, startDate, endDate }) => {
            const exercise = new TextExercise(course, undefined);
            exercise.releaseDate = releaseDate;
            exercise.startDate = startDate;
            exercise.dueDate = endDate;

            const groupedExercises = courseOverviewService.groupExercisesByDueDate([exercise]);
            for (const possibleGroup of ['past', 'current', 'dueSoon', 'future', 'noDate']) {
                if (possibleGroup === group) {
                    expect(groupedExercises[possibleGroup].entityData).toHaveLength(1);
                } else {
                    expect(groupedExercises[possibleGroup].entityData).toHaveLength(0);
                }
            }
        });
    });

    it('should group an exercise with no release date or due date, but start date in future as future', () => {
        const exercise = new TextExercise(course, undefined);
        exercise.releaseDate = undefined;
        exercise.startDate = dayjs().add(1, 'day');
        exercise.dueDate = undefined;

        const groupedExercises = courseOverviewService.groupExercisesByDueDate([exercise]);
        expect(groupedExercises['future'].entityData).toHaveLength(1);
    });

    it('should group all exercises as past when all exercises have past due dates', () => {
        const pastExercises: Exercise[] = [
            { id: 1, title: 'Past Exercise 1', dueDate: dayjs().subtract(1, 'day') } as Exercise,
            { id: 2, title: 'Past Exercise 2', dueDate: dayjs().subtract(2, 'day') } as Exercise,
            { id: 3, title: 'Past Exercise 3', dueDate: dayjs().subtract(3, 'day') } as Exercise,
        ];
        const sortedExercises = courseOverviewService.sortExercises(pastExercises);

        vi.spyOn(courseOverviewService, 'getCorrespondingExerciseGroupByDate');

        vi.spyOn(courseOverviewService, 'mapExerciseToSidebarCardElement');
        const groupedExercises = courseOverviewService.groupExercisesByDueDate(sortedExercises);

        expect(groupedExercises['past'].entityData).toHaveLength(3);
        expect(groupedExercises['current'].entityData).toHaveLength(0);
        expect(groupedExercises['future'].entityData).toHaveLength(0);
        expect(courseOverviewService.mapExerciseToSidebarCardElement).toHaveBeenCalledTimes(3);
        expect(groupedExercises['past'].entityData[0].title).toBe('Past Exercise 1');
        expect(groupedExercises['past'].entityData[1].title).toBe('Past Exercise 2');
        expect(groupedExercises['past'].entityData[2].title).toBe('Past Exercise 3');
    });

    describe('buildGroupedExerciseData', () => {
        it('uses a type-prefixed tracking key for a group card that collides with an ungrouped exercise id, while keeping the raw group id for routing', () => {
            // The group id deliberately collides with the ungrouped exercise's id.
            const collidingId = 5;
            const ungrouped: Exercise = { id: collidingId, title: 'Ungrouped Exercise', dueDate: dayjs().add(1, 'day') } as Exercise;
            const variantA: Exercise = {
                id: 20,
                title: 'Variant A',
                dueDate: dayjs().add(1, 'day'),
                exerciseVariantGroup: { id: collidingId, title: 'Variant Group' },
            } as Exercise;
            const variantB: Exercise = {
                id: 21,
                title: 'Variant B',
                dueDate: dayjs().add(1, 'day'),
                exerciseVariantGroup: { id: collidingId, title: 'Variant Group' },
            } as Exercise;

            const { ungroupedData } = courseOverviewService.buildGroupedExerciseData([ungrouped, variantA, variantB]);

            const groupCard = ungroupedData.find((card) => card.targetComponentSubRoute === 'group');
            const exerciseCard = ungroupedData.find((card) => card.targetComponentSubRoute !== 'group');

            expect(groupCard).toBeDefined();
            expect(exerciseCard).toBeDefined();

            // Group card: raw id kept for routing (the card routes to ./group/<id>), tracking key type-prefixed.
            expect(groupCard!.id).toBe(collidingId);
            expect(groupCard!.trackId).toBe(`group-${collidingId}`);

            // Ungrouped exercise falls back to its raw id.
            expect(exerciseCard!.id).toBe(collidingId);
            expect(exerciseCard!.trackId).toBeUndefined();

            const groupTrack = groupCard!.trackId ?? groupCard!.id;
            const exerciseTrack = exerciseCard!.trackId ?? exerciseCard!.id;
            expect(groupTrack).not.toBe(exerciseTrack);
        });

        it('hands every exercise card the accuracy of the scores of the course, because the exercises of the overview carry no course', () => {
            const first: Exercise = { id: 1, title: 'First', dueDate: dayjs().add(1, 'day') } as Exercise;
            const second: Exercise = { id: 2, title: 'Second', dueDate: dayjs().add(2, 'days') } as Exercise;
            const course = { accuracyOfScores: 2 };

            const { ungroupedData, groupedData } = courseOverviewService.buildGroupedExerciseData([first, second], course);

            expect(ungroupedData.map((card) => card.course)).toEqual([course, course]);
            expect(Object.values(groupedData).flatMap((timeGroup) => timeGroup.entityData.map((card) => card.course))).toEqual([course, course]);
        });

        it('leaves the course of an exercise card unset without a course', () => {
            const exercise: Exercise = { id: 1, title: 'First', dueDate: dayjs().add(1, 'day') } as Exercise;

            expect(courseOverviewService.mapExerciseToSidebarCardElement(exercise).course).toBeUndefined();
        });

        it('keeps the members on the group card so it stays searchable and selectable, without rendering them', () => {
            const reference = { id: 7, title: 'Variant Group' };
            const variantA: Exercise = { id: 20, title: 'Variant A', dueDate: dayjs().add(1, 'day'), exerciseVariantGroup: reference } as Exercise;
            const variantB: Exercise = { id: 21, title: 'Variant B', dueDate: dayjs().add(1, 'day'), exerciseVariantGroup: reference } as Exercise;

            const { groupedData, ungroupedData } = courseOverviewService.buildGroupedExerciseData([variantA, variantB]);

            // One card for the whole group, carrying its members.
            expect(ungroupedData).toHaveLength(1);
            expect(ungroupedData[0].groupedItems?.map((member) => member.id)).toEqual([20, 21]);
            expect(Object.values(groupedData).flatMap((timeGroup) => timeGroup.entityData)).toHaveLength(1);
        });
    });

    it('should return undefined if exercises array is undefined', () => {
        expect(courseOverviewService.getUpcomingExercise(undefined)).toBeUndefined();
    });

    it('should return undefined if exercises array is empty', () => {
        expect(courseOverviewService.getUpcomingExercise([])).toBeUndefined();
    });

    it('should handle all past exercises', () => {
        const pastLectures: Exercise[] = [
            {
                id: 1,
                title: 'Past Exercise 1',
                dueDate: dayjs().subtract(2, 'day'),
                numberOfAssessmentsOfCorrectionRounds: [],
                secondCorrectionEnabled: false,
                studentAssignedTeamIdComputed: false,
            },
            {
                id: 2,
                title: 'Past Exercise 2',
                dueDate: dayjs().subtract(1, 'day'),
                numberOfAssessmentsOfCorrectionRounds: [],
                secondCorrectionEnabled: false,
                studentAssignedTeamIdComputed: false,
            },
        ];
        const upcomingLecture = courseOverviewService.getUpcomingExercise(pastLectures);

        // Assuming the function should return the most recent past lecture if all are in the past
        expect(upcomingLecture?.id).toBe(2);
    });

    it('should handle all past exams', () => {
        const pastExams: Exam[] = [
            {
                id: 1,
                title: 'Past Exam 1',
                endDate: dayjs().subtract(2, 'day'),
            },
            {
                id: 2,
                title: 'Past Exam 2',
                endDate: dayjs().subtract(1, 'day'),
            },
        ];
        const upcomingExam = courseOverviewService.getUpcomingExam(pastExams);

        // Assuming the function should return the most recent past lecture if all are in the past
        expect(upcomingExam?.id).toBe(2);
    });

    it('should correctly identify the exercises furthest in the future', () => {
        const exercises: Exercise[] = [
            {
                id: 1,
                title: 'Past Exercise',
                dueDate: dayjs().subtract(1, 'day'),
                numberOfAssessmentsOfCorrectionRounds: [],
                secondCorrectionEnabled: false,
                studentAssignedTeamIdComputed: false,
            },
            {
                id: 2,
                title: 'Upcoming Exercise',
                dueDate: dayjs().add(1, 'day'),
                numberOfAssessmentsOfCorrectionRounds: [],
                secondCorrectionEnabled: false,
                studentAssignedTeamIdComputed: false,
            },
            {
                id: 3,
                title: 'Far Future Exercise',
                dueDate: dayjs().add(2, 'weeks'),
                numberOfAssessmentsOfCorrectionRounds: [],
                secondCorrectionEnabled: false,
                studentAssignedTeamIdComputed: false,
            },
        ];
        const upcomingExercise = courseOverviewService.getUpcomingExercise(exercises);

        expect(upcomingExercise?.id).toBe(3);
    });

    it('should correctly identify the exams furthest in the future', () => {
        const exams: Exam[] = [
            {
                id: 1,
                title: 'Past Exam',
                endDate: dayjs().subtract(1, 'day'),
            },
            {
                id: 2,
                title: 'Upcoming Exam',
                endDate: dayjs().add(1, 'day'),
            },
            {
                id: 3,
                title: 'Far Future Exam',
                endDate: dayjs().add(2, 'weeks'),
            },
        ];
        const upcomingExam = courseOverviewService.getUpcomingExam(exams);

        expect(upcomingExam?.id).toBe(3);
    });

    it('should return undefined if exams array is undefined', () => {
        expect(courseOverviewService.getUpcomingExam(undefined)).toBeUndefined();
    });

    it('should return undefined if exams array is empty', () => {
        expect(courseOverviewService.getUpcomingExam([])).toBeUndefined();
    });

    it('should group conversations by conversation types and map to sidebar card elements', () => {
        const conversations = [generalChannel, examChannel, exerciseChannel];

        vi.spyOn(courseOverviewService, 'getCorrespondingChannelSubType');
        vi.spyOn(courseOverviewService, 'mapConversationToSidebarCardElement');
        const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, conversations, true);

        expect(groupedConversations['generalChannels'].entityData).toHaveLength(1);
        expect(groupedConversations['examChannels'].entityData).toHaveLength(1);
        expect(groupedConversations['exerciseChannels'].entityData).toHaveLength(1);
        expect(courseOverviewService.mapConversationToSidebarCardElement).toHaveBeenCalledTimes(3);
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[0].conversation)?.name).toBe('General');
        expect(getAsChannelDTO(groupedConversations['examChannels'].entityData[0].conversation)?.name).toBe('exam-test');
        expect(getAsChannelDTO(groupedConversations['exerciseChannels'].entityData[0].conversation)?.name).toBe('exercise-test');
    });

    it('should group conversations together when having the same type', () => {
        const conversations = [generalChannel, generalChannel2];

        vi.spyOn(courseOverviewService, 'getCorrespondingChannelSubType');
        vi.spyOn(courseOverviewService, 'mapConversationToSidebarCardElement');
        const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, conversations, true);

        expect(groupedConversations['generalChannels'].entityData).toHaveLength(2);
        expect(courseOverviewService.mapConversationToSidebarCardElement).toHaveBeenCalledTimes(2);
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[0].conversation)?.name).toBe('General');
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[1].conversation)?.name).toBe('General 2');
    });

    it('should group favorite and archived conversations correctly', () => {
        const conversations = [generalChannel, examChannel, exerciseChannel, generalChannel2, favoriteChannel, hiddenChannel];

        vi.spyOn(courseOverviewService, 'getCorrespondingChannelSubType');
        vi.spyOn(courseOverviewService, 'mapConversationToSidebarCardElement');
        vi.spyOn(courseOverviewService, 'getConversationGroup');
        vi.spyOn(courseOverviewService, 'getCorrespondingChannelSubType');
        const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, conversations, true);

        expect(groupedConversations['generalChannels'].entityData).toHaveLength(3);
        expect(groupedConversations['examChannels'].entityData).toHaveLength(1);
        expect(groupedConversations['exerciseChannels'].entityData).toHaveLength(1);
        expect(groupedConversations['favoriteChannels'].entityData).toHaveLength(1);
        expect(groupedConversations['archivedChannels'].entityData).toHaveLength(1);
        expect(courseOverviewService.mapConversationToSidebarCardElement).toHaveBeenCalledTimes(6);
        expect(courseOverviewService.getConversationGroup).toHaveBeenCalledTimes(6);
        expect(courseOverviewService.getCorrespondingChannelSubType).toHaveBeenCalledTimes(5);
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[0].conversation)?.name).toBe('fav-channel');
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[1].conversation)?.name).toBe('General');
        expect(getAsChannelDTO(groupedConversations['generalChannels'].entityData[2].conversation)?.name).toBe('General 2');
        expect(getAsChannelDTO(groupedConversations['examChannels'].entityData[0].conversation)?.name).toBe('exam-test');
        expect(getAsChannelDTO(groupedConversations['exerciseChannels'].entityData[0].conversation)?.name).toBe('exercise-test');
        expect(getAsChannelDTO(groupedConversations['favoriteChannels'].entityData[0].conversation)?.name).toBe('fav-channel');
        expect(getAsChannelDTO(groupedConversations['archivedChannels'].entityData[0].conversation)?.name).toBe('hidden-channel');
    });

    it('should not remove favorite conversations from their original section but keep them at the top of the related section', () => {
        const conversations = [generalChannel, examChannel, exerciseChannel, favoriteChannel];

        vi.spyOn(courseOverviewService, 'getCorrespondingChannelSubType');
        vi.spyOn(courseOverviewService, 'mapConversationToSidebarCardElement');
        vi.spyOn(courseOverviewService, 'getConversationGroup');
        const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, conversations, true);

        expect(groupedConversations['favoriteChannels'].entityData).toContainEqual(expect.objectContaining({ id: favoriteChannel.id }));

        expect(groupedConversations['generalChannels'].entityData[0].id).toBe(favoriteChannel.id);

        expect(courseOverviewService.mapConversationToSidebarCardElement).toHaveBeenCalledTimes(4);
        expect(courseOverviewService.getConversationGroup).toHaveBeenCalledTimes(4);
        expect(courseOverviewService.getCorrespondingChannelSubType).toHaveBeenCalledTimes(4);
    });

    it('should correctly set isCurrent based on the date range in mapConversationToSidebarCardElement', () => {
        const now = dayjs();
        const oneAndHalfWeekBefore = now.subtract(1.5, 'week');

        // The dates now travel with the channel itself, projected server-side, rather than being looked up in the course
        const conversationWithinRange = {
            id: 5,
            subType: ChannelSubType.Exercise,
            subTypeReferenceId: 101,
            subTypeReferenceEndDate: oneAndHalfWeekBefore.add(3, 'day'),
            type: ConversationType.CHANNEL,
        } as ConversationDTO;

        const conversationOutsideRange = {
            subType: ChannelSubType.Lecture,
            subTypeReferenceId: 102,
            subTypeReferenceStartDate: oneAndHalfWeekBefore.subtract(1, 'day'),
            type: ConversationType.CHANNEL,
        } as ConversationDTO;

        const sidebarCardWithinRange = courseOverviewService.mapConversationToSidebarCardElement(conversationWithinRange);
        const sidebarCardOutsideRange = courseOverviewService.mapConversationToSidebarCardElement(conversationOutsideRange);

        expect(sidebarCardWithinRange.isCurrent).toBe(true);
        expect(sidebarCardOutsideRange.isCurrent).toBe(false);
    });

    it('should return faBullhorn for announcement channels', () => {
        const announcementChannel = new ChannelDTO();
        announcementChannel.isAnnouncementChannel = true;

        const icon = courseOverviewService.getChannelIcon(announcementChannel);
        expect(icon).toBe(courseOverviewService.faBullhorn);
    });

    it('should return faHashtag for public channels', () => {
        const publicChannel = new ChannelDTO();
        publicChannel.isAnnouncementChannel = false;
        publicChannel.isPublic = true;

        const icon = courseOverviewService.getChannelIcon(publicChannel);
        expect(icon).toBe(courseOverviewService.faHashtag);
    });

    it('should return faLock for private channels', () => {
        const privateChannel = new ChannelDTO();
        privateChannel.isAnnouncementChannel = false;
        privateChannel.isPublic = false;

        const icon = courseOverviewService.getChannelIcon(privateChannel);
        expect(icon).toBe(courseOverviewService.faLock);
    });

    describe('mapTutorialGroupToSidebarCardElement', () => {
        it('should show the server-computed attendance percentage and ignore sessions in the payload', () => {
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 1;
            tutorialGroup.title = 'T01';
            tutorialGroup.capacity = 10;
            tutorialGroup.averageAttendance = 7;
            tutorialGroup.attendancePercentage = 70;
            // a different formula on the client would give 50%: the server definition is the only one
            tutorialGroup.tutorialGroupSessions = [{ attendanceCount: 4 } as any, { attendanceCount: 6 } as any];
            tutorialGroup.nextSession = { start: dayjs('2025-10-25T14:00:00'), end: dayjs('2025-10-25T16:00:00') };
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceText).toBe('Ø 70%');
            expect(result.attendanceChipColor).toBe('var(--warning)');
            expect(result.subtitleLeft).toBe('Oct 25, 2025');
            expect(result.subtitleRight).toBe('14:00–16:00');
        });

        it('should use the server-computed average attendance when the list payload carries no sessions', () => {
            // The tutorial group list endpoint sends averageAttendance (also to students) but never the sessions.
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 4;
            tutorialGroup.title = 'T04';
            tutorialGroup.capacity = 30;
            tutorialGroup.averageAttendance = 20;
            tutorialGroup.attendancePercentage = 67;
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceText).toBe('Ø 67%');
            expect(result.attendanceChipColor).toBe('var(--success)');
        });

        it('should prefer the average attendance over the registrations when staff receive both', () => {
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 5;
            tutorialGroup.title = 'T05';
            tutorialGroup.capacity = 20;
            tutorialGroup.averageAttendance = 10;
            tutorialGroup.attendancePercentage = 50;
            tutorialGroup.numberOfRegisteredUsers = 18;
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceText).toBe('Ø 50%');
            expect(result.attendanceChipColor).toBe('var(--success)');
        });

        it('should show no percentage when the server sends none for a capacity of zero', () => {
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 6;
            tutorialGroup.title = 'T06';
            tutorialGroup.capacity = 0;
            tutorialGroup.averageAttendance = 5;
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceText).toBeUndefined();
            expect(result.attendanceChipColor).toBeUndefined();
        });

        it('should compute attendance from registered users and capacity when no attendance data', () => {
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 2;
            tutorialGroup.title = 'T02';
            tutorialGroup.capacity = 20;
            tutorialGroup.numberOfRegisteredUsers = 18;
            tutorialGroup.nextSession = { start: dayjs('2025-10-30T10:00:00'), end: dayjs('2025-10-30T12:00:00') };
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceText).toBe('18 / 20');
            expect(result.attendanceChipColor).toBe('var(--danger)');
            expect(result.subtitleLeft).toBe('Oct 30, 2025');
            expect(result.subtitleRight).toBe('10:00–12:00');
        });

        it.each([
            [0.9, 'var(--danger)'],
            [0.8, 'color-mix(in srgb, var(--warning) 50%, var(--danger))'],
            [0.7, 'var(--warning)'],
            [0.6, 'var(--success)'],
        ])('should assign correct chip color for percentage', (ratio, expectedColor) => {
            const tutorialGroup = new TutorialGroup();
            tutorialGroup.id = 3;
            tutorialGroup.title = 'TG Ratio Test';
            tutorialGroup.capacity = 20;
            tutorialGroup.attendancePercentage = Math.round(ratio * 100);
            const result = courseOverviewService.mapTutorialGroupToSidebarCardElement(tutorialGroup);

            expect(result.attendanceChipColor).toBe(expectedColor);
            expect(result.attendanceText).toBe(`Ø ${(ratio * 100).toFixed(0)}%`);
        });
    });

    describe('getCorrespondingExerciseGroupByDate with QuizExercise', () => {
        let quizExercise: QuizExercise;

        beforeEach(() => {
            quizExercise = new QuizExercise(course, undefined);
            quizExercise.title = 'Test Quiz';
        });

        it('should return "current" if the Release Date is today', () => {
            quizExercise.releaseDate = dayjs();
            quizExercise.dueDate = dayjs().add(5, 'days');
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('current');
        });

        it('should return "current" if the Start Date is today', () => {
            quizExercise.startDate = dayjs();
            quizExercise.dueDate = dayjs().add(5, 'days');
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('current');
        });

        it('should return "current" if the Due Date is today', () => {
            quizExercise.releaseDate = dayjs().subtract(5, 'days');
            quizExercise.dueDate = dayjs();
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('current');
        });

        it('should return "current" if now is strictly between Release Date and Due Date', () => {
            quizExercise.releaseDate = dayjs().subtract(1, 'day');
            quizExercise.dueDate = dayjs().add(1, 'day');

            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('current');
        });

        it('should return "current" if now is strictly between Start Date and Due Date', () => {
            quizExercise.startDate = dayjs().subtract(1, 'day');
            quizExercise.dueDate = dayjs().add(1, 'day');

            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('current');
        });

        it('should fall back to "past" if the quiz is completely over (dates in past)', () => {
            quizExercise.releaseDate = dayjs().subtract(5, 'days');
            quizExercise.dueDate = dayjs().subtract(2, 'days');
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('past');
        });

        it('should fall back to "future" if the quiz has not started (dates in future)', () => {
            quizExercise.releaseDate = dayjs().add(5, 'days');
            quizExercise.dueDate = dayjs().add(7, 'days');
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('future');
        });

        it('should handle undefined dates gracefully', () => {
            quizExercise.releaseDate = undefined;
            quizExercise.startDate = undefined;
            quizExercise.dueDate = undefined;
            const result = courseOverviewService.getCorrespondingExerciseGroupByDate(quizExercise);
            expect(result).toBe('noDate');
        });
    });

    describe('unreadMessages grouping', () => {
        it('should add DM with unread messages to unreadMessages group', () => {
            const unreadDm = new OneToOneChatDTO();
            unreadDm.id = 99;
            unreadDm.unreadMessagesCount = 3;

            const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [unreadDm], true);

            expect(groupedConversations['unreadMessages'].entityData).toHaveLength(1);
            expect(groupedConversations['unreadMessages'].entityData[0].id).toBe(unreadDm.id);
        });

        it('should not add DM with unreadMessagesCount = 0 to unreadMessages group', () => {
            const readDm = new OneToOneChatDTO();
            readDm.id = 98;
            readDm.unreadMessagesCount = 0;

            const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [readDm], true);
            expect(groupedConversations['unreadMessages'].entityData).toHaveLength(0);
        });

        it('should add GroupChat with unread messages to unreadMessages group', () => {
            const unreadGroup = new GroupChatDTO();
            unreadGroup.id = 23;
            unreadGroup.unreadMessagesCount = 3;

            const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [unreadGroup], true);

            expect(groupedConversations['unreadMessages'].entityData).toHaveLength(1);
            expect(groupedConversations['unreadMessages'].entityData[0].id).toBe(unreadGroup.id);
        });

        it('should not add GroupChat with unreadMessagesCount = 0 to unreadMessages group', () => {
            const readGroup = new GroupChatDTO();
            readGroup.id = 24;
            readGroup.unreadMessagesCount = 0;

            const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [readGroup], true);
            expect(groupedConversations['unreadMessages'].entityData).toHaveLength(0);
        });

        it('should NOT add a channel with unread messages to unreadMessages group', () => {
            generalChannel.unreadMessagesCount = 3;

            const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [generalChannel], true);

            expect(groupedConversations['unreadMessages'].entityData).toHaveLength(0);
        });
    });

    describe('sortConversations', () => {
        describe('sortDirectOrGroupMessages', () => {
            describe.each([
                { label: 'groupChats', createChat: () => new GroupChatDTO() },
                { label: 'directMessages', createChat: () => new OneToOneChatDTO() },
            ])('$label', ({ label, createChat }) => {
                let chat1: ConversationDTO;
                let chat2: ConversationDTO;
                let chat3: ConversationDTO;

                beforeEach(() => {
                    chat1 = createChat();
                    chat1.id = 101;
                    chat1.isFavorite = false;
                    chat1.unreadMessagesCount = 0;
                    chat1.lastMessageDate = dayjs().subtract(3, 'day');

                    chat2 = createChat();
                    chat2.id = 102;
                    chat2.isFavorite = false;
                    chat2.unreadMessagesCount = 0;
                    chat2.lastMessageDate = dayjs().subtract(1, 'day');

                    chat3 = createChat();
                    chat3.id = 103;
                    chat3.isFavorite = false;
                    chat3.unreadMessagesCount = 0;
                    chat3.lastMessageDate = dayjs().subtract(2, 'day');
                });

                it('should sort favorites before non-favorites, then by lastMessageDate', () => {
                    chat1.isFavorite = true;
                    chat1.lastMessageDate = dayjs().subtract(5, 'day');

                    chat2.isFavorite = false;
                    chat2.lastMessageDate = dayjs().subtract(1, 'day');

                    chat3.isFavorite = false;
                    chat3.lastMessageDate = dayjs().subtract(2, 'day');

                    const grouped = courseOverviewService.groupConversationsByChannelType(course, [chat3, chat2, chat1], true);
                    const items = grouped[label].entityData;

                    expect(items[0].id).toBe(chat1.id);
                    expect(items[1].id).toBe(chat2.id);
                    expect(items[2].id).toBe(chat3.id);
                });

                it('should place unread DM/GroupChat in unreadMessages only, not in its own group', () => {
                    chat1.unreadMessagesCount = 5;

                    const grouped = courseOverviewService.groupConversationsByChannelType(course, [chat1, chat2], true);

                    expect(grouped['unreadMessages'].entityData.some((i) => i.id === chat1.id)).toBe(true);
                    expect(grouped[label].entityData.some((i) => i.id === chat1.id)).toBe(false);
                });
            });
        });

        describe('sortUnreadMessages', () => {
            let unreadGroupChat: GroupChatDTO;
            let unreadOneToOneChat: OneToOneChatDTO;

            beforeEach(() => {
                unreadGroupChat = new GroupChatDTO();
                unreadGroupChat.id = 202;
                unreadGroupChat.unreadMessagesCount = 2;
                unreadGroupChat.lastMessageDate = dayjs().subtract(1, 'day');

                unreadOneToOneChat = new OneToOneChatDTO();
                unreadOneToOneChat.id = 203;
                unreadOneToOneChat.unreadMessagesCount = 2;
                unreadOneToOneChat.lastMessageDate = dayjs().subtract(2, 'day');
            });

            it('should sort by type: DM > GroupChat', () => {
                const grouped = courseOverviewService.groupConversationsByChannelType(course, [unreadGroupChat, unreadOneToOneChat], true);
                const items = grouped['unreadMessages'].entityData;

                expect(items[0].id).toBe(unreadOneToOneChat.id);
                expect(items[1].id).toBe(unreadGroupChat.id);
            });

            it('should sort DMs and GroupChats by lastMessageDate when type rank is equal', () => {
                const unreadOneToOneChat2 = new OneToOneChatDTO();
                unreadOneToOneChat2.id = 205;
                unreadOneToOneChat2.unreadMessagesCount = 2;
                unreadOneToOneChat2.lastMessageDate = dayjs().subtract(1, 'day');
                unreadOneToOneChat2.isFavorite = true;
                unreadOneToOneChat.isFavorite = true;

                const unreadGroupChat2 = new GroupChatDTO();
                unreadGroupChat2.id = 206;
                unreadGroupChat2.unreadMessagesCount = 2;
                unreadGroupChat2.lastMessageDate = dayjs().subtract(3, 'day');
                unreadGroupChat2.isFavorite = true;
                unreadGroupChat.isFavorite = true;

                const grouped = courseOverviewService.groupConversationsByChannelType(course, [unreadGroupChat2, unreadGroupChat, unreadOneToOneChat2, unreadOneToOneChat], true);
                const items = grouped['unreadMessages'].entityData;

                expect(items[0].id).toBe(unreadOneToOneChat2.id);
                expect(items[1].id).toBe(unreadOneToOneChat.id);
                expect(items[2].id).toBe(unreadGroupChat.id);
                expect(items[3].id).toBe(unreadGroupChat2.id);
            });

            it('should sort favorites before non-favorites', () => {
                unreadGroupChat.isFavorite = true;

                const grouped = courseOverviewService.groupConversationsByChannelType(course, [unreadOneToOneChat, unreadGroupChat], true);
                const items = grouped['unreadMessages'].entityData;

                expect(items[0].id).toBe(unreadGroupChat.id);
                expect(items[1].id).toBe(unreadOneToOneChat.id);
            });
        });

        describe('sortDefault', () => {
            it('should sort favorites before non-favorites', () => {
                const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [generalChannel, favoriteChannel], true);
                const items = groupedConversations['generalChannels'].entityData;

                expect(items[0].id).toBe(favoriteChannel.id);
                expect(items[1].id).toBe(generalChannel.id);
            });

            it('should sort conversations with unread messages before those without when favorite status is equal', () => {
                generalChannel.unreadMessagesCount = 5;

                const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [generalChannel2, generalChannel], true);
                const items = groupedConversations['generalChannels'].entityData;

                expect(items[0].id).toBe(generalChannel.id);
                expect(items[1].id).toBe(generalChannel2.id);
            });

            it('should sort alphabetically when favorite and unread status are equal', () => {
                const groupedConversations = courseOverviewService.groupConversationsByChannelType(course, [generalChannel2, generalChannel], true);
                const items = groupedConversations['generalChannels'].entityData;

                expect(items[0].id).toBe(generalChannel.id);
                expect(items[1].id).toBe(generalChannel2.id);
            });

            it('should apply all three sort criteria correctly: favorite > unread > alphabetical', () => {
                favoriteChannel.unreadMessagesCount = 0;
                generalChannel.unreadMessagesCount = 5;

                const generalChannel3 = new ChannelDTO();
                generalChannel3.id = 301;
                generalChannel3.name = 'Any Channel';
                generalChannel3.subType = ChannelSubType.General;

                const groupedConversations = courseOverviewService.groupConversationsByChannelType(
                    course,
                    [generalChannel2, generalChannel3, generalChannel, favoriteChannel],
                    true,
                );
                const items = groupedConversations['generalChannels'].entityData;

                expect(items[0].id).toBe(favoriteChannel.id);
                expect(items[1].id).toBe(generalChannel.id);
                expect(items[2].id).toBe(generalChannel3.id);
                expect(items[3].id).toBe(generalChannel2.id);
            });
        });
    });
});

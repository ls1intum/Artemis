import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';

import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { CoursePresentationDetailsComponent } from 'app/presentation/overview/course-presentation-details.component';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('CoursePresentationDetailsComponent', () => {
    const presentations: StudentPresentationAssessment[] = [
        {
            instanceId: 3,
            passed: true,
            presentationDate: '2026-09-18T14:30:00',
            mode: 'IN_PERSON',
            location: 'Room 101',
            remark: 'Clear structure',
            presentationAssessment: { id: 1, title: 'Requirements Pitch', gradingMethod: 'PASS_FAIL', courseId: 1, exerciseId: 7, exerciseTitle: 'Sheet 3' },
        },
        {
            instanceId: 4,
            presentationDate: '2026-10-02T00:00:00',
            mode: 'ONLINE',
            meetingLink: 'https://example.org/meeting',
            presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'SCORE', maxPoints: 100 },
        },
        { instanceId: 5, resultPoints: 20, presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'SCORE', maxPoints: 30, courseId: 1 } },
        { instanceId: 6, rubricScore: 81.3, presentationAssessment: { id: 3, title: 'Demo', gradingMethod: 'RUBRIC' } },
        { instanceId: 7, passed: false, presentationAssessment: { id: 1, title: 'Requirements Pitch', gradingMethod: 'PASS_FAIL' } },
    ];

    function createComponent(instanceId: string) {
        TestBed.configureTestingModule({
            imports: [CoursePresentationDetailsComponent],
            providers: [
                { provide: StudentPresentationsStore, useValue: { presentations: signal(presentations) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: CourseStorageService, useValue: { getCourse: () => ({ id: 1, accuracyOfScores: 2 }) } },
                { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ instanceId })) } },
            ],
        });
        const fixture = TestBed.createComponent(CoursePresentationDetailsComponent);
        fixture.detectChanges();
        return fixture;
    }

    it('should show the selected presentation', () => {
        const fixture = createComponent('3');

        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-details"]').textContent).toContain('Requirements Pitch');
    });

    it('should show when and where the presentation takes place and the remark', () => {
        const element = createComponent('3').nativeElement;

        expect(element.querySelector('[data-testid="student-presentation-time"]').textContent).toBe('14:30');
        expect(element.querySelector('[data-testid="student-presentation-location"]').textContent).toContain('Room 101');
        expect(element.querySelector('[data-testid="student-presentation-meeting-link"]')).toBeNull();
        expect(element.querySelector('[data-testid="student-presentation-remark"]').textContent).toContain('Clear structure');
    });

    it('should link the exercise of the presentation', () => {
        const link = createComponent('3').nativeElement.querySelector('[data-testid="student-presentation-exercise"]');

        expect(link.textContent).toContain('Sheet 3');
        expect(link.getAttribute('href')).toBe('/courses/1/exercises/7');
    });

    it.each([
        { instanceId: '3', result: 'passed', percentage: undefined },
        { instanceId: '7', result: 'failed', percentage: undefined },
        { instanceId: '5', result: '20 / 30', percentage: '66.67' },
        { instanceId: '6', result: '81.3 %', percentage: '81.3' },
    ])('should show the result $result in the assessment', ({ instanceId, result, percentage }) => {
        const assessment = createComponent(instanceId).nativeElement.querySelector('[data-testid="student-presentation-assessment"]');

        expect(assessment.textContent).toContain(result);
        expect(assessment.querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe(percentage);
    });

    it('should leave out the assessment while there is no result and no remark', () => {
        expect(createComponent('4').nativeElement.querySelector('[data-testid="student-presentation-assessment"]')).toBeNull();
    });

    it('should link the meeting and leave out a missing remark', () => {
        const element = createComponent('4').nativeElement;

        expect(element.querySelector('[data-testid="student-presentation-meeting-link"] a').getAttribute('href')).toBe('https://example.org/meeting');
        expect(element.querySelector('[data-testid="student-presentation-location"]')).toBeNull();
        expect(element.querySelector('[data-testid="student-presentation-remark"]')).toBeNull();
    });

    it('should show the maximum points only until the result contains them', () => {
        const fixture = createComponent('4');
        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-max-points"]').textContent).toContain('100');

        TestBed.resetTestingModule();
        expect(createComponent('5').nativeElement.querySelector('[data-testid="student-presentation-max-points"]')).toBeNull();
    });

    it('should ask for a selection when the presentation does not belong to the student', () => {
        const fixture = createComponent('99');

        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-details"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-not-found"]')).not.toBeNull();
    });
});

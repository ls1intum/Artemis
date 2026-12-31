import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';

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
            presentationAssessment: { id: 1, title: 'Requirements Pitch', gradingMethod: 'PASS_FAIL' },
        },
        {
            instanceId: 4,
            presentationDate: '2026-10-02T00:00:00',
            mode: 'ONLINE',
            meetingLink: 'https://example.org/meeting',
            presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'SCORE', maxPoints: 100 },
        },
        { instanceId: 5, resultPoints: 80, presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'SCORE', maxPoints: 100 } },
    ];

    function createComponent(instanceId: string) {
        TestBed.configureTestingModule({
            imports: [CoursePresentationDetailsComponent],
            providers: [
                { provide: StudentPresentationsStore, useValue: { presentations: signal(presentations) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ instanceId })) } },
            ],
        });
        const fixture = TestBed.createComponent(CoursePresentationDetailsComponent);
        fixture.detectChanges();
        return fixture;
    }

    it('should show the selected presentation with its result', () => {
        const fixture = createComponent('3');

        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-details"]').textContent).toContain('Requirements Pitch');
        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-result"]').textContent).toContain('artemisApp.presentationAssessment.result.passed');
    });

    it('should show when and where the presentation takes place and the remark', () => {
        const element = createComponent('3').nativeElement;

        expect(element.querySelector('[data-testid="student-presentation-date"]').textContent).toContain('14:30');
        expect(element.querySelector('[data-testid="student-presentation-location"]').textContent).toContain('Room 101');
        expect(element.querySelector('[data-testid="student-presentation-meeting-link"]')).toBeNull();
        expect(element.querySelector('[data-testid="student-presentation-remark"]').textContent).toContain('Clear structure');
    });

    it('should link the meeting and leave out an unset time and a missing remark', () => {
        const element = createComponent('4').nativeElement;

        expect(element.querySelector('[data-testid="student-presentation-meeting-link"] a').getAttribute('href')).toBe('https://example.org/meeting');
        expect(element.querySelector('[data-testid="student-presentation-date"]').textContent).not.toContain(':');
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

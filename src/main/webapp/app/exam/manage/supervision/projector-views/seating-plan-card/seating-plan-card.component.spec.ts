import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SeatingPlanCardComponent } from 'app/exam/manage/supervision/projector-views/seating-plan-card/seating-plan-card.component';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';

/** A room with a count large enough to span two projector pages. */
const ROOM: ExamSupervisionRoom = { id: 7, roomNumber: 'MI HS 1', name: 'Main hall', building: 'MI', studentCount: 230 };
/** A room the room distribution left empty. */
const EMPTY_ROOM: ExamSupervisionRoom = { id: 9, roomNumber: 'MI HS 2', name: 'Second hall', building: 'MI' };

describe('SeatingPlanCardComponent', () => {
    let fixture: ComponentFixture<SeatingPlanCardComponent> | undefined;
    let navigationUtil: { routeInWindow: Mock };
    let httpTesting: HttpTestingController;

    const component = () => fixture!.componentInstance;
    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));

    const render = (room: ExamSupervisionRoom = ROOM, offline = false): void => {
        fixture = TestBed.createComponent(SeatingPlanCardComponent);
        fixture.componentRef.setInput('courseId', 3);
        fixture.componentRef.setInput('examId', 4);
        fixture.componentRef.setInput('room', room);
        fixture.componentRef.setInput('offline', offline);
        fixture.detectChanges();
    };

    beforeEach(async () => {
        navigationUtil = { routeInWindow: vi.fn() };

        await TestBed.configureTestingModule({
            imports: [SeatingPlanCardComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ArtemisNavigationUtilService, useValue: navigationUtil },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        httpTesting = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        fixture?.destroy();
        fixture = undefined;
        httpTesting.verify();
        vi.restoreAllMocks();
    });

    it('should default to the name identifier and twenty seconds', () => {
        render();

        expect(component().identifier()).toBe('NAME');
        expect(component().seconds()).toBe(20);
    });

    it('should summarise the students and pages of the selected room', () => {
        render();

        expect(component().students()).toBe(230);
        expect(component().pages()).toBe(2);
    });

    it.each([
        [{ ...ROOM, studentCount: 1 }, 'studentCount.one', 'pageCount.one'],
        [ROOM, 'studentCount.other', 'pageCount.other'],
    ])('should pick the singular or plural summary for %#', (room, studentKey, pageKey) => {
        render(room);

        const summary = fixture!.nativeElement.querySelector('[data-testid="seating-plan-summary"]').textContent;
        expect(summary).toContain(`artemisApp.examSupervision.seatingPlan.${studentKey}`);
        expect(summary).toContain(`artemisApp.examSupervision.seatingPlan.${pageKey}`);
    });

    it('should report zero pages and disable the open button for a room without students', () => {
        render(EMPTY_ROOM);

        expect(component().students()).toBe(0);
        expect(component().pages()).toBe(0);
        expect(component().openDisabled()).toBe(true);
        expect(query('seating-plan-open').nativeElement.disabled).toBe(true);
    });

    it('should disable the open button while offline', () => {
        render(ROOM, true);

        expect(component().openDisabled()).toBe(true);
        expect(query('seating-plan-open').nativeElement.disabled).toBe(true);
    });

    it('should mark the seconds input invalid outside five to six hundred', () => {
        render();
        const seconds = fixture!.debugElement.query(By.directive(TumAetUiInputNumberComponent)).componentInstance as TumAetUiInputNumberComponent;

        expect(seconds.invalid()).toBe(false);

        fixture!.debugElement.query(By.directive(TumAetUiInputNumberComponent)).triggerEventHandler('ngModelChange', 601);
        fixture!.detectChanges();

        expect(component().seconds()).toBe(601);
        expect(seconds.invalid()).toBe(true);
    });

    it('should keep the seconds entered through the input', () => {
        render();
        const input = fixture!.debugElement.query(By.directive(TumAetUiInputNumberComponent));

        input.triggerEventHandler('ngModelChange', 60);
        fixture!.detectChanges();

        expect(component().seconds()).toBe(60);
    });

    it('should show the example only behind the TUM ID option', () => {
        render();
        const labelText = (identifier: string): string => fixture!.debugElement.query(By.css(`label[for="seatingPlanIdentifier-${identifier}"]`)).nativeElement.textContent;

        expect(labelText('NAME')).not.toContain('identifierLoginExample');
        expect(labelText('REGISTRATION_NUMBER')).not.toContain('identifierLoginExample');
        expect(labelText('LOGIN')).toContain('identifierLoginExample');
    });

    it('should bind the radio group through checked and selected without a form control', () => {
        render();
        const radios = fixture!.debugElement.queryAll(By.directive(TumAetUiRadioButtonComponent)).map((radio) => radio.componentInstance as TumAetUiRadioButtonComponent);

        expect(radios.map((radio) => radio.name())).toEqual(['seatingPlanIdentifier', 'seatingPlanIdentifier', 'seatingPlanIdentifier']);
        expect(radios.map((radio) => radio.checked())).toEqual([true, false, false]);

        radios[2].selected.emit({ originalEvent: new MouseEvent('click'), value: 'LOGIN' });
        fixture!.detectChanges();

        expect(component().identifier()).toBe('LOGIN');
        expect(radios.map((radio) => radio.checked())).toEqual([false, false, true]);
    });

    it('should open the projector window with the selected room, identifier and seconds', () => {
        render();

        query('seating-plan-open').nativeElement.click();

        expect(navigationUtil.routeInWindow).toHaveBeenCalledWith(
            ['/course-management', 3, 'exams', 4, 'supervision', 'seating-plan'],
            { name: 'artemis-seating-plan-4', features: 'popup=yes,width=1600,height=900' },
            { queryParams: { roomId: 7, identifier: 'NAME', seconds: 20 } },
        );
    });

    it.each([
        [4, 5],
        [601, 600],
    ])('should clamp %i seconds to %i when opening', (entered, clamped) => {
        render();
        component().seconds.set(entered);

        query('seating-plan-open').nativeElement.click();

        expect(navigationUtil.routeInWindow.mock.calls[0][2]).toEqual({ queryParams: { roomId: 7, identifier: 'NAME', seconds: clamped } });
    });

    it('should fall back to the default seconds when the field is empty', () => {
        render();
        const input = fixture!.debugElement.query(By.directive(TumAetUiInputNumberComponent));

        input.triggerEventHandler('ngModelChange', undefined);
        fixture!.detectChanges();
        query('seating-plan-open').nativeElement.click();

        expect(navigationUtil.routeInWindow.mock.calls[0][2]).toEqual({ queryParams: { roomId: 7, identifier: 'NAME', seconds: 20 } });
    });

    it('should pass a changed identifier to the window without issuing a request', () => {
        render();
        const radio = fixture!.debugElement.queryAll(By.directive(TumAetUiRadioButtonComponent))[1];

        radio.componentInstance.selected.emit({ originalEvent: new MouseEvent('click'), value: 'REGISTRATION_NUMBER' });
        fixture!.detectChanges();
        query('seating-plan-open').nativeElement.click();

        expect(navigationUtil.routeInWindow.mock.calls[0][2]).toEqual({ queryParams: { roomId: 7, identifier: 'REGISTRATION_NUMBER', seconds: 20 } });
        httpTesting.verify();
    });
});

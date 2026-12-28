import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { IrisOnboardingRef } from './iris-onboarding-ref';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { IrisOnboardingModalComponent } from './iris-onboarding-modal.component';
import { IrisLogoComponent } from 'app/iris/overview/iris-logo/iris-logo.component';
import { StepperComponent } from './stepper/stepper.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { IrisOnboardingService, OnboardingEvent } from './iris-onboarding.service';
import { Subject } from 'rxjs';
import { signal } from '@angular/core';

function createMockElement(rect: Partial<DOMRect>): HTMLElement {
    const el = document.createElement('div');
    const fullRect = {
        x: 0,
        y: 0,
        width: 0,
        height: 0,
        top: 0,
        right: 0,
        bottom: 0,
        left: 0,
        toJSON: () => {},
        ...rect,
    } as DOMRect;
    el.getBoundingClientRect = vi.fn(() => fullRect);
    // Make the element pass findVisibleElement's getClientRects().length > 0 check.
    // jsdom returns an empty DOMRectList for unattached nodes, so we stub it directly.
    el.getClientRects = vi.fn(() => [fullRect] as unknown as DOMRectList);
    return el;
}

describe('IrisOnboardingModalComponent', () => {
    let component: IrisOnboardingModalComponent;
    let fixture: ComponentFixture<IrisOnboardingModalComponent>;
    let dialogRef: IrisOnboardingRef;
    let onboardingEventSubject: Subject<OnboardingEvent>;

    async function detectChanges(): Promise<void> {
        fixture.detectChanges();
        await fixture.whenStable();
    }

    beforeEach(async () => {
        onboardingEventSubject = new Subject<OnboardingEvent>();

        TestBed.configureTestingModule({
            imports: [
                IrisOnboardingModalComponent,
                MockComponent(IrisLogoComponent),
                MockComponent(StepperComponent),
                MockDirective(TranslateDirective),
                MockPipe(ArtemisTranslatePipe, (key) => key ?? ''),
            ],
            providers: [
                { provide: IrisOnboardingRef, useValue: new IrisOnboardingRef() },
                { provide: TranslateService, useClass: MockTranslateService },
                {
                    provide: IrisOnboardingService,
                    useValue: {
                        onboardingEvent$: onboardingEventSubject,
                        currentStep: signal(0),
                    },
                },
            ],
        });

        fixture = TestBed.createComponent(IrisOnboardingModalComponent);
        component = fixture.componentInstance;
        dialogRef = TestBed.inject(IrisOnboardingRef);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should start on the welcome screen', () => {
        expect(component.step()).toBe(0);
        expect(component.isWelcomeStep()).toBeTruthy();
    });

    it('should expose three numbered tour steps for the stepper indicator', () => {
        expect(component.totalTourSteps).toBe(3);
    });

    it('uses a modal welcome dialog and releases its scroll lock before the interactive tour', async () => {
        await detectChanges();
        const welcome = document.querySelector('[role="dialog"]');
        expect(welcome?.getAttribute('aria-modal')).toBe('true');
        expect(welcome?.getAttribute('aria-label')).toBe('artemisApp.iris.onboarding.title');
        expect(document.documentElement.style.overflow).toBe('hidden');
        const closeSpy = vi.spyOn(dialogRef, 'close');

        document.querySelector<HTMLButtonElement>('[data-testid="start-iris-tour"]')!.click();
        await detectChanges();

        expect(component.step()).toBe(1);
        expect(document.querySelector('[role="dialog"]')).toBeNull();
        expect(document.documentElement.style.overflow).toBe('');
        expect(document.body.getAttribute('data-onboarding-active-step')).toBe('1');
        expect(closeSpy).not.toHaveBeenCalled();
    });

    it('dismisses the welcome with Escape through the dialog', async () => {
        await detectChanges();
        const closeSpy = vi.spyOn(dialogRef, 'close');
        document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await detectChanges();
        expect(closeSpy).toHaveBeenCalledOnce();
    });

    it('keeps the welcome open when the backdrop is clicked', async () => {
        await detectChanges();
        const closeSpy = vi.spyOn(dialogRef, 'close');
        document.querySelector('.cdk-overlay-backdrop')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        await detectChanges();
        expect(document.querySelector('[role="dialog"]')).not.toBeNull();
        expect(closeSpy).not.toHaveBeenCalled();
    });

    it('dismisses the welcome using its named icon button and shows its hint on focus', async () => {
        await detectChanges();
        const closeSpy = vi.spyOn(dialogRef, 'close');
        const close = document.querySelector<HTMLButtonElement>('.iris-onboarding__welcome button[aria-label]')!;
        close.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        await vi.waitFor(() => {
            expect(document.querySelector('[role="tooltip"]')?.textContent).toContain('artemisApp.iris.onboarding.close');
        });
        close.click();
        expect(closeSpy).toHaveBeenCalledOnce();
    });

    describe('next', () => {
        it('should advance to the next step', () => {
            component.step.set(1);
            component.next();
            expect(component.step()).toBe(2);
        });

        it('should call finish when on last step', () => {
            const finishSpy = vi.spyOn(component, 'finish');
            component.step.set(3);
            component.next();
            expect(finishSpy).toHaveBeenCalledOnce();
        });

        it('should advance from step 2 to step 3', () => {
            component.step.set(2);
            component.next();
            expect(component.step()).toBe(3);
        });
    });

    describe('onStartTour', () => {
        it('should set step to 1', () => {
            component.onStartTour();
            expect(component.step()).toBe(1);
        });

        it('should reset position readiness', () => {
            component.isStepPositionReady.set(true);
            component.onStartTour();
            expect(component.isStepPositionReady()).toBe(false);
        });
    });

    describe('finish', () => {
        it('should close dialog with finish result', () => {
            const closeSpy = vi.spyOn(dialogRef, 'close');
            component.finish();
            expect(closeSpy).toHaveBeenCalledWith({ action: 'finish' });
        });
    });

    describe('close', () => {
        it('should close the dialog without a result', () => {
            const closeSpy = vi.spyOn(dialogRef, 'close');
            component.close();
            expect(closeSpy).toHaveBeenCalledOnce();
        });

        it('should close the numbered tour on Escape key', () => {
            component.step.set(1);
            const closeSpy = vi.spyOn(dialogRef, 'close');
            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
            expect(closeSpy).toHaveBeenCalledOnce();
        });
    });

    describe('template rendering', () => {
        it('should render welcome modal at step 0', async () => {
            component.step.set(0);
            await detectChanges();

            const welcomeModal = document.querySelector('.iris-onboarding__welcome');
            expect(welcomeModal).toBeTruthy();
        });

        it('should render tooltip when step position is ready', async () => {
            component.step.set(1);
            component.tooltipConfig.set({
                spotlight: { top: 100, left: 200, width: 280, height: 36 },
                coachMarkPosition: { top: 112, left: 334 },
                tooltipPosition: { top: 50, left: 200 },
                titleTranslationKey: 'artemisApp.iris.onboarding.step1.title',
                descriptionTranslationKey: 'artemisApp.iris.onboarding.step1.description',
                arrowDirection: 'down',
                currentStep: 1,
            });
            component.isStepPositionReady.set(true);
            await detectChanges();

            expect(fixture.nativeElement.querySelector('.iris-onboarding__tooltip')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('.iris-onboarding__coach-mark')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('.iris-onboarding__spotlight')).toBeTruthy();
        });

        it('should not render tooltip when position is not ready', async () => {
            component.step.set(1);
            component.isStepPositionReady.set(false);
            await detectChanges();

            expect(fixture.nativeElement.querySelector('.iris-onboarding__tooltip')).toBeFalsy();
        });

        it('keeps a taller translated tour card inside the viewport using its rendered height', async () => {
            vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(260);
            vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(280);
            Object.defineProperty(window, 'innerWidth', { value: 1200, configurable: true });
            Object.defineProperty(window, 'innerHeight', { value: 800, configurable: true });
            component.step.set(2);
            component.tooltipConfig.set({
                spotlight: { top: 650, left: 1100, width: 90, height: 40 },
                coachMarkPosition: { top: 664, left: 1139 },
                tooltipPosition: { top: 608, left: 908 },
                titleTranslationKey: 'artemisApp.iris.onboarding.step2.title',
                descriptionTranslationKey: 'artemisApp.iris.onboarding.step2.description',
                arrowDirection: 'up',
                currentStep: 2,
            });
            component.isStepPositionReady.set(true);
            await detectChanges();

            expect(component.tooltipConfig()?.tooltipPosition).toEqual({ top: 528, left: 908 });
        });

        it('should render tooltip with correct arrow direction class', async () => {
            component.step.set(3);
            component.tooltipConfig.set({
                spotlight: { top: 500, left: 50, width: 40, height: 40 },
                coachMarkPosition: { top: 514, left: 64 },
                tooltipPosition: { top: 320, left: 106 },
                titleTranslationKey: 'artemisApp.iris.onboarding.step3.title',
                descriptionTranslationKey: 'artemisApp.iris.onboarding.step3.description',
                arrowDirection: 'down',
                currentStep: 3,
            });
            component.isStepPositionReady.set(true);
            await detectChanges();

            const tooltip = fixture.nativeElement.querySelector('.iris-onboarding__tooltip');
            expect(tooltip.classList.contains('iris-onboarding__tooltip--down')).toBe(true);
        });

        it('should have correct ARIA attributes on tooltip', async () => {
            component.step.set(2);
            component.tooltipConfig.set({
                spotlight: { top: 400, left: 100, width: 24, height: 24 },
                coachMarkPosition: { top: 406, left: 106 },
                tooltipPosition: { top: 350, left: 120 },
                titleTranslationKey: 'artemisApp.iris.onboarding.step2.title',
                descriptionTranslationKey: 'artemisApp.iris.onboarding.step2.description',
                arrowDirection: 'up',
                currentStep: 2,
            });
            component.isStepPositionReady.set(true);
            await detectChanges();

            const tooltip = fixture.nativeElement.querySelector('.iris-onboarding__tooltip');
            expect(tooltip.getAttribute('role')).toBe('region');
            expect(tooltip.hasAttribute('aria-modal')).toBe(false);
            expect(tooltip.getAttribute('aria-labelledby')).toBe('onboarding-tooltip-title-2');
            expect(tooltip.getAttribute('aria-describedby')).toBe('onboarding-tooltip-desc-2');
        });

        it('should not render any step content for invalid step', async () => {
            component.step.set(99);
            await detectChanges();

            const welcomeModal = document.querySelector('.iris-onboarding__welcome');
            const tooltip = fixture.nativeElement.querySelector('.iris-onboarding__tooltip');
            expect(welcomeModal).toBeFalsy();
            expect(tooltip).toBeFalsy();
        });
    });

    describe('position calculations', () => {
        it('should calculate tooltip position for step 1 (context selector)', () => {
            vi.useFakeTimers();
            vi.spyOn(document, 'querySelectorAll').mockImplementation((selector: string) => {
                if (selector === '[data-onboarding-target="context-selector"]') {
                    return [createMockElement({ top: 500, left: 200, right: 480, bottom: 536, width: 280, height: 36 })] as unknown as NodeListOf<Element>;
                }
                return [] as unknown as NodeListOf<Element>;
            });
            Object.defineProperty(window, 'innerWidth', { value: 1200, configurable: true });
            Object.defineProperty(window, 'innerHeight', { value: 800, configurable: true });

            component.onStartTour();
            vi.advanceTimersByTime(200);

            expect(component.isStepPositionReady()).toBe(true);
            const config = component.tooltipConfig();
            expect(config).toBeTruthy();
            expect(config!.currentStep).toBe(1);
            expect(config!.arrowDirection).toBe('right');
            expect(config!.titleTranslationKey).toBe('artemisApp.iris.onboarding.step1.title');

            vi.useRealTimers();
        });

        it('keeps the second step card inside the viewport below the suggestion chips', () => {
            vi.useFakeTimers();
            vi.spyOn(document, 'querySelectorAll').mockImplementation((selector: string) => {
                if (selector === '[data-onboarding-target="suggestion-chips"]') {
                    return [createMockElement({ top: 650, left: 1100, right: 1190, bottom: 690, width: 90, height: 40 })] as unknown as NodeListOf<Element>;
                }
                return [] as unknown as NodeListOf<Element>;
            });
            Object.defineProperty(window, 'innerWidth', { value: 1200, configurable: true });
            Object.defineProperty(window, 'innerHeight', { value: 800, configurable: true });

            component.step.set(1);
            component.next();
            vi.advanceTimersByTime(200);

            expect(component.isStepPositionReady()).toBe(true);
            expect(component.tooltipConfig()).toMatchObject({
                currentStep: 2,
                arrowDirection: 'up',
                titleTranslationKey: 'artemisApp.iris.onboarding.step2.title',
                tooltipPosition: { top: 608, left: 908 },
            });
        });

        it('should calculate tooltip position for step 3 (info icon)', () => {
            vi.useFakeTimers();
            vi.spyOn(document, 'querySelectorAll').mockImplementation((selector: string) => {
                if (selector === '[data-onboarding-target="info-icon"]') {
                    return [createMockElement({ top: 600, left: 20, right: 60, bottom: 640, width: 40, height: 40 })] as unknown as NodeListOf<Element>;
                }
                return [] as unknown as NodeListOf<Element>;
            });
            Object.defineProperty(window, 'innerWidth', { value: 1200, configurable: true });
            Object.defineProperty(window, 'innerHeight', { value: 800, configurable: true });

            component.step.set(2);
            component.next();
            vi.advanceTimersByTime(200);

            expect(component.isStepPositionReady()).toBe(true);
            const config = component.tooltipConfig();
            expect(config).toBeTruthy();
            expect(config!.currentStep).toBe(3);
            expect(config!.arrowDirection).toBe('down');

            vi.useRealTimers();
        });

        it('should retry and leave the modal in a safe state when target element is not found', () => {
            vi.useFakeTimers();
            let rafCallback: FrameRequestCallback | undefined;
            vi.spyOn(window, 'requestAnimationFrame').mockImplementation((cb: FrameRequestCallback) => {
                rafCallback = cb;
                return 0;
            });
            vi.spyOn(document, 'querySelectorAll').mockReturnValue([] as unknown as NodeListOf<Element>);

            component.onStartTour();
            expect(component.isStepPositionReady()).toBe(false);

            rafCallback!(0);
            vi.advanceTimersByTime(20 * 200);

            expect(component.isStepPositionReady()).toBe(false);
            expect(component.tooltipConfig()).toBeUndefined();

            vi.useRealTimers();
        });

        it('should not calculate position if step has changed', () => {
            vi.useFakeTimers();
            vi.spyOn(document, 'querySelectorAll').mockReturnValue([] as unknown as NodeListOf<Element>);

            component.onStartTour();
            component.step.set(0);
            vi.advanceTimersByTime(20 * 200);

            expect(component.isStepPositionReady()).toBe(false);

            vi.useRealTimers();
        });
    });

    describe('component destroy', () => {
        it('should clean up timers on destroy', () => {
            vi.useFakeTimers();
            const querySpy = vi.spyOn(document, 'querySelectorAll').mockReturnValue([] as unknown as NodeListOf<Element>);

            component.onStartTour();
            fixture.destroy();
            querySpy.mockClear();
            vi.advanceTimersByTime(20 * 200);

            // The tour no longer looks for the element of its step
            expect(querySpy).not.toHaveBeenCalled();
            vi.useRealTimers();
        });

        it('should remove body attribute on destroy', () => {
            component.onStartTour();
            fixture.detectChanges();
            expect(document.body.getAttribute('data-onboarding-active-step')).toBe('1');
            fixture.destroy();
            expect(document.body.hasAttribute('data-onboarding-active-step')).toBe(false);
        });
    });

    describe('interactive onboarding events', () => {
        it('should advance from step 1 on contextChanged event', () => {
            component.step.set(1);
            const nextSpy = vi.spyOn(component, 'next');
            onboardingEventSubject.next({ type: 'contextChanged' });
            expect(nextSpy).toHaveBeenCalledOnce();
        });

        it('should not advance from step 2 on contextChanged event', () => {
            component.step.set(2);
            const nextSpy = vi.spyOn(component, 'next');
            onboardingEventSubject.next({ type: 'contextChanged' });
            expect(nextSpy).not.toHaveBeenCalled();
        });

        it('should advance from step 2 on quiz chip click regardless of context', () => {
            // All three contexts (course, lecture, exercise) emit the same shared
            // translationKey 'artemisApp.iris.chat.suggestions.quiz' for the Quiz chip.
            component.step.set(2);
            const nextSpy = vi.spyOn(component, 'next');
            onboardingEventSubject.next({ type: 'chipClicked', translationKey: 'artemisApp.iris.chat.suggestions.quiz' });
            expect(nextSpy).toHaveBeenCalledOnce();
        });

        it('should not advance from step 2 on non-quiz chip click', () => {
            component.step.set(2);
            const nextSpy = vi.spyOn(component, 'next');
            onboardingEventSubject.next({ type: 'chipClicked', translationKey: 'artemisApp.iris.chat.suggestions.learn' });
            expect(nextSpy).not.toHaveBeenCalled();
        });

        it('should finish from step 3 on aboutIrisOpened event', () => {
            component.step.set(3);
            const finishSpy = vi.spyOn(component, 'finish');
            onboardingEventSubject.next({ type: 'aboutIrisOpened' });
            expect(finishSpy).toHaveBeenCalledOnce();
        });

        it('should not finish from step 2 on aboutIrisOpened event', () => {
            component.step.set(2);
            const finishSpy = vi.spyOn(component, 'finish');
            onboardingEventSubject.next({ type: 'aboutIrisOpened' });
            expect(finishSpy).not.toHaveBeenCalled();
        });
    });

    describe('isInteractiveStep', () => {
        it('should return false for step 0', () => {
            component.step.set(0);
            expect(component.isInteractiveStep()).toBe(false);
        });

        it('should return true for steps 1-3', () => {
            component.step.set(1);
            expect(component.isInteractiveStep()).toBe(true);
            component.step.set(2);
            expect(component.isInteractiveStep()).toBe(true);
            component.step.set(3);
            expect(component.isInteractiveStep()).toBe(true);
        });
    });
});

import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BehaviorSubject } from 'rxjs';
import { JhiConnectionWarningComponent } from 'app/shared-ui/connection-warning/connection-warning.component';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { By } from '@angular/platform-browser';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';

describe('ConnectionWarning', () => {
    let fixture: ComponentFixture<JhiConnectionWarningComponent>;
    let component: JhiConnectionWarningComponent;
    let subject: BehaviorSubject<ConnectionState>;

    beforeEach(() => {
        vi.useFakeTimers();

        subject = new BehaviorSubject<ConnectionState>(new ConnectionState(true, true));
        TestBed.configureTestingModule({
            providers: [
                {
                    provide: WebsocketService,
                    useValue: {
                        connectionState: subject.asObservable(),
                        sessionEnded: signal(false),
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(JhiConnectionWarningComponent);
                component = fixture.componentInstance;
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.useRealTimers();
    });

    it('should show the indicator and popover on dropped connection', () => {
        fixture.detectChanges();

        expect(component.disconnected()).toBe(false);
        expect(component.isOpen()).toBe(false);

        const warningDiv = fixture.debugElement.query(By.css('.connection-warning'));
        expect(warningDiv).not.toBeNull();
        expect(warningDiv.classes['disconnected']).not.toBeTruthy();
        expect(warningDiv.nativeElement.getAttribute('aria-expanded')).toBe('false');

        subject.next(new ConnectionState(false, true));
        fixture.changeDetectorRef.detectChanges();

        expect(component.disconnected()).toBe(true);
        expect(warningDiv.classes['disconnected']).toBe(true);

        vi.advanceTimersByTime(300);
        fixture.detectChanges();
        expect(component.isOpen()).toBe(true);
        expect(warningDiv.nativeElement.getAttribute('aria-expanded')).toBe('true');

        subject.next(new ConnectionState(true, true));
        fixture.changeDetectorRef.detectChanges();

        vi.advanceTimersByTime(100);
        fixture.detectChanges();
        expect(component.disconnected()).toBe(false);
        expect(component.isOpen()).toBe(false);
        expect(warningDiv.nativeElement.getAttribute('aria-expanded')).toBe('false');
        expect(warningDiv.classes['disconnected']).not.toBeTruthy();
    });

    it('explains a remote sign-out instead of reporting a lost network connection', () => {
        fixture.detectChanges();
        TestBed.inject(WebsocketService).sessionEnded.set(true);
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(300);
        fixture.detectChanges();

        const panel = document.querySelector('[data-testid="connection-warning-panel"]');
        expect(panel?.querySelector('[jhiTranslate="artemisApp.sessionEndedAlert"]')).not.toBeNull();
        expect(panel?.querySelector('[jhiTranslate="artemisApp.disconnectedAlert"]')).toBeNull();
    });

    it('should keep a dismissed warning closed during the same disconnection', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(300);
        fixture.detectChanges();
        expect(component.isOpen()).toBe(true);

        component.close();
        vi.advanceTimersByTime(300);
        subject.next(new ConnectionState(false, true));
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(component.disconnected()).toBe(true);
        expect(component.isOpen()).toBe(false);

        // The indicator still lets the user inspect the warning manually.
        const warning = fixture.nativeElement.querySelector('[role="button"]') as HTMLElement;
        warning.click();
        fixture.detectChanges();
        expect(component.isOpen()).toBe(true);
    });

    it('should not reopen after manually opening and dismissing a pending warning', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        const warning = fixture.nativeElement.querySelector('[role="button"]') as HTMLElement;

        warning.click();
        vi.advanceTimersByTime(100);
        fixture.detectChanges();
        expect(component.isOpen()).toBe(true);
        warning.click();
        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(component.disconnected()).toBe(true);
        expect(component.isOpen()).toBe(false);
    });

    it('should warn again when the connection drops after a recovery', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(300);
        fixture.detectChanges();
        component.close();
        vi.advanceTimersByTime(300);

        subject.next(new ConnectionState(true, true));
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(300);
        fixture.detectChanges();

        expect(component.disconnected()).toBe(true);
        expect(component.isOpen()).toBe(true);
    });

    it('should cancel the pending warning when reconnecting before it opens', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(100);
        subject.next(new ConnectionState(false, true));
        subject.next(new ConnectionState(true, true));
        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(component.disconnected()).toBe(false);
        expect(component.isOpen()).toBe(false);
    });

    it('should clear the pending warning when destroyed', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        const timeout = component.openTimeout;
        const clearTimeoutSpy = vi.spyOn(globalThis, 'clearTimeout');

        fixture.destroy();

        expect(clearTimeoutSpy).toHaveBeenCalledWith(timeout);
    });

    it('should not warn before the first successful connection', () => {
        subject.next(new ConnectionState(false, false));
        fixture.detectChanges();
        subject.next(new ConnectionState(false, false));
        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(component.disconnected()).toBe(false);
        expect(component.isOpen()).toBe(false);
    });

    it('should render the warning as an alert panel that leaves the page interactive and remove it on close', () => {
        fixture.detectChanges();
        subject.next(new ConnectionState(false, true));
        vi.advanceTimersByTime(300);
        fixture.detectChanges();

        const panel = document.querySelector('[data-testid="connection-warning-panel"]');
        expect(panel).not.toBeNull();
        expect(panel!.getAttribute('role')).toBe('alert');
        expect(document.querySelector('.cdk-overlay-backdrop')).toBeNull();

        component.close();
        expect(document.querySelector('[data-testid="connection-warning-panel"]')).toBeNull();
    });

    it('should expose the popover state after keyboard toggles', () => {
        fixture.detectChanges();
        const warning = fixture.nativeElement.querySelector('.connection-warning') as HTMLElement;
        expect(warning.getAttribute('aria-expanded')).toBe('false');

        warning.dispatchEvent(new KeyboardEvent('keyup', { key: ' ', bubbles: true }));
        fixture.detectChanges();
        expect(component.isOpen()).toBe(true);
        expect(warning.getAttribute('aria-expanded')).toBe('true');

        warning.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        vi.advanceTimersByTime(100);
        fixture.detectChanges();
        expect(component.isOpen()).toBe(false);
        expect(warning.getAttribute('aria-expanded')).toBe('false');
    });
});

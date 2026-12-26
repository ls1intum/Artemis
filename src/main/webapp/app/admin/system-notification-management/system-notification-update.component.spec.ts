/**
 * Vitest tests for SystemNotificationManagementUpdateComponent.
 * Tests the create/update form for system notifications including
 * form validation and date constraints.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockProvider } from 'ng-mocks';
import dayjs from 'dayjs/esm';
import { SystemNotificationManagementUpdateComponent } from 'app/admin/system-notification-management/system-notification-management-update.component';
import { SystemNotification, SystemNotificationType } from 'app/admin/system-notification-management/system-notification.model';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { AdminSystemNotificationService } from 'app/core/notification/system-notification/admin-system-notification.service';

describe('SystemNotificationManagementUpdateComponent', () => {
    let fixture: ComponentFixture<SystemNotificationManagementUpdateComponent>;
    let component: SystemNotificationManagementUpdateComponent;
    let adminService: AdminSystemNotificationService;

    /** Sample notification data loaded from parent route */
    const testNotification = {
        id: 1,
        title: 'test',
        type: 'INFO',
        notificationDate: dayjs(),
        expireDate: dayjs().add(1, 'hour'),
    } as SystemNotification;

    /** Mock activated route with parent data containing notification */
    const mockRoute = {
        parent: {
            data: of({ notification: testNotification }),
        },
    } as unknown as ActivatedRoute;

    /** The error the form field shows below its input. */
    const errorOf = (id: string): string | undefined => {
        const error = fixture.nativeElement.querySelector(`#${id}`).closest('tumaet-ui-form-field').querySelector('.tumaet-ui-form-field-error');
        return error.hidden ? undefined : error.textContent;
    };

    beforeEach(async () => {
        mockRoute.parent!.data = of({ notification: testNotification });
        await TestBed.configureTestingModule({
            imports: [SystemNotificationManagementUpdateComponent],
            providers: [
                { provide: ActivatedRoute, useValue: mockRoute },
                MockProvider(ArtemisNavigationUtilService),
                { provide: Router, useClass: MockRouter },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(SystemNotificationManagementUpdateComponent);
        component = fixture.componentInstance;
        adminService = TestBed.inject(AdminSystemNotificationService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('keeps zero recipients visible and sends the maintenance selection only on creation', () => {
        mockRoute.parent!.data = of({});
        vi.spyOn(adminService, 'getMaintenanceRecipientsCount').mockReturnValue(of(0));
        const pending = new Subject<HttpResponse<SystemNotification>>();
        const create = vi.spyOn(adminService, 'create').mockReturnValue(pending);
        const goToOverview = vi.spyOn(component, 'goToOverview').mockImplementation(() => {});
        component.ngOnInit();
        expect(component.recipientCount()).toBe(0);
        component.form.patchValue({
            title: 'Maintenance',
            type: SystemNotificationType.INFO,
            notificationDate: testNotification.notificationDate,
            expireDate: testNotification.expireDate,
        });
        component.sendMaintenanceEmail.set(true);
        component.save();
        expect(create).toHaveBeenCalledWith(expect.objectContaining({ title: 'Maintenance', id: undefined }), true);
        expect(component.isSaving()).toBe(true);
        pending.next(new HttpResponse({ body: { id: 42 }, status: 201 }));
        expect(component.isSaving()).toBe(false);
        expect(goToOverview).toHaveBeenCalledOnce();
    });

    it('keeps an unavailable recipient count unknown', () => {
        mockRoute.parent!.data = of({});
        vi.spyOn(adminService, 'getMaintenanceRecipientsCount').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        component.ngOnInit();
        expect(component.recipientCount()).toBeUndefined();
    });

    it('resets saving on an update error and retains the entered dates for retry', () => {
        const pending = new Subject<HttpResponse<SystemNotification>>();
        const update = vi.spyOn(adminService, 'update').mockReturnValue(pending);
        const create = vi.spyOn(adminService, 'create');
        const goToOverview = vi.spyOn(component, 'goToOverview').mockImplementation(() => {});
        component.ngOnInit();
        component.sendMaintenanceEmail.set(true);
        component.save();
        expect(component.isSaving()).toBe(true);
        expect(update).toHaveBeenCalledWith(expect.objectContaining({ id: 1, notificationDate: testNotification.notificationDate, expireDate: testNotification.expireDate }));
        pending.error(new HttpErrorResponse({ status: 400 }));
        expect(component.isSaving()).toBe(false);
        expect(component.form.controls.notificationDate.value).toBe(testNotification.notificationDate);
        expect(goToOverview).not.toHaveBeenCalled();
        expect(create).not.toHaveBeenCalled();
    });

    it('should initialize component', () => {
        fixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('should navigate back when cancel button is clicked', async () => {
        const goToOverviewSpy = vi.spyOn(component, 'goToOverview');
        fixture.detectChanges();

        const cancelButton = fixture.debugElement.nativeElement.querySelector('#cancel-save');
        cancelButton.click();

        await vi.waitFor(() => {
            expect(goToOverviewSpy).toHaveBeenCalledOnce();
        });
    });

    it('should call save when save button is clicked', async () => {
        const saveSpy = vi.spyOn(component, 'save');
        vi.spyOn(adminService, 'update').mockReturnValue(of(new HttpResponse<SystemNotification>()));
        fixture.detectChanges();

        const saveButton = fixture.debugElement.nativeElement.querySelector('#save-entity');
        saveButton.click();

        await vi.waitFor(() => {
            expect(saveSpy).toHaveBeenCalledOnce();
        });
    });

    it.each([
        { name: 'title', exampleValue: 'A title' },
        { name: 'type', exampleValue: SystemNotificationType.INFO },
        { name: 'notificationDate', exampleValue: dayjs() },
        { name: 'expireDate', exampleValue: dayjs() },
    ])('should require $name field', ({ name, exampleValue }) => {
        fixture.detectChanges();

        const control = component.form.get(name);

        // Field should be required when empty
        control?.setValue(null);
        fixture.detectChanges();
        expect(control?.errors?.['required']).toBe(true);

        // Field should pass validation when value is provided
        control?.setValue(exampleValue);
        fixture.detectChanges();
        expect(control?.errors?.['required']).toBeUndefined();
    });

    it('should ensure notification date is before expire date', async () => {
        const saveSpy = vi.spyOn(component, 'save');
        fixture.detectChanges();

        // Set invalid dates: notification date after expire date
        component.form.get('notificationDate')?.setValue(dayjs());
        component.form.get('expireDate')?.setValue(dayjs().subtract(1, 'hour'));
        fixture.detectChanges();

        const saveButton = fixture.debugElement.nativeElement.querySelector('#save-entity');
        saveButton.click();

        await vi.waitFor(
            () => {
                // Save should not be called because dates are invalid
                expect(saveSpy).not.toHaveBeenCalled();
            },
            { timeout: 100 },
        );

        // Fix the dates: expire date after notification date
        component.form.get('expireDate')?.setValue(dayjs().add(1, 'hour'));
        fixture.detectChanges();
        saveButton.click();

        await vi.waitFor(() => {
            expect(saveSpy).toHaveBeenCalledOnce();
        });
    });

    describe('text field length validation', () => {
        beforeEach(() => {
            fixture.detectChanges();
        });

        it('should have no maxlength error when text is exactly 2000 characters', () => {
            const control = component.form.get('text');
            control?.setValue('a'.repeat(2000));
            control?.markAsDirty();
            fixture.detectChanges();

            expect(control?.hasError('maxlength')).toBe(false);
            expect(errorOf('text')).toBeUndefined();
        });

        it('should have a maxlength error when text exceeds 2000 characters', () => {
            const control = component.form.get('text');
            control?.setValue('a'.repeat(2001));
            control?.markAsDirty();
            fixture.detectChanges();

            expect(control?.hasError('maxlength')).toBe(true);
            expect(errorOf('text')).toContain('textMaxlength');
        });

        it('should disable the save button when text exceeds 2000 characters', () => {
            const control = component.form.get('text');
            control?.setValue('a'.repeat(2001));
            fixture.detectChanges();

            const saveButton = fixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;
            expect(saveButton.getAttribute('aria-disabled')).toBe('true');
        });

        it('should show the maxlength error even on an untouched field', () => {
            const control = component.form.get('text');
            control?.setValue('a'.repeat(2001));
            fixture.detectChanges();

            expect(errorOf('text')).toContain('textMaxlength');
        });

        it('should mark the text as invalid when it is too long', () => {
            component.form.get('text')?.setValue('a'.repeat(2001));
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#text').getAttribute('aria-invalid')).toBe('true');
        });
    });

    describe('title field length validation', () => {
        beforeEach(() => {
            fixture.detectChanges();
        });

        it('should have no maxlength error when title is exactly 255 characters', () => {
            const control = component.form.get('title');
            control?.setValue('a'.repeat(255));
            fixture.detectChanges();

            expect(control?.hasError('maxlength')).toBe(false);
            expect(errorOf('title')).toBeUndefined();
        });

        it('should have a maxlength error when title exceeds 255 characters', () => {
            const control = component.form.get('title');
            control?.setValue('a'.repeat(256));
            fixture.detectChanges();

            expect(control?.hasError('maxlength')).toBe(true);
            expect(errorOf('title')).toContain('titleMaxlength');
        });

        it('should disable the save button when title exceeds 255 characters', () => {
            const control = component.form.get('title');
            control?.setValue('a'.repeat(256));
            fixture.detectChanges();

            const saveButton = fixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;
            expect(saveButton.getAttribute('aria-disabled')).toBe('true');
        });

        it('should show the maxlength error even on an untouched title field', () => {
            const control = component.form.get('title');
            control?.setValue('a'.repeat(256));
            fixture.detectChanges();

            expect(errorOf('title')).toContain('titleMaxlength');
        });

        it('should mark the title as invalid when it is too long', () => {
            component.form.get('title')?.setValue('a'.repeat(256));
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#title').getAttribute('aria-invalid')).toBe('true');
        });
    });

    describe('date pickers', () => {
        const pickerInput = (id: string) => fixture.nativeElement.querySelector(`input#${id}`) as HTMLInputElement;
        const type = (id: string, text: string) => {
            const input = pickerInput(id);
            input.value = text;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };
        const saveButton = () => fixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;

        it('should show the dates of the loaded notification', () => {
            fixture.detectChanges();

            expect(pickerInput('notificationDate').value).toBe(testNotification.notificationDate!.format('DD.MM.YYYY HH:mm'));
            expect(pickerInput('expireDate').value).toBe(testNotification.expireDate!.format('DD.MM.YYYY HH:mm'));
        });

        it('should name each date field by a visible label bound to its input', () => {
            fixture.detectChanges();

            for (const id of ['notificationDate', 'expireDate']) {
                expect(fixture.nativeElement.querySelector(`label[for="${id}"]`)).not.toBeNull();
                expect(pickerInput(id)).not.toBeNull();
            }
        });

        it('should write a typed date to the form control', () => {
            fixture.detectChanges();

            type('notificationDate', '01.02.2030 10:15');

            expect(component.form.get('notificationDate')?.value?.format('YYYY-MM-DD HH:mm')).toBe('2030-02-01 10:15');
        });

        it('should block saving while a date field holds text that is not a date', () => {
            fixture.detectChanges();
            expect(saveButton().getAttribute('aria-disabled')).toBe('false');

            type('expireDate', '13.06.');

            expect(component.form.get('expireDate')?.hasError('invalidDate')).toBe(true);
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');

            type('expireDate', '01.02.2099 10:15');

            expect(saveButton().getAttribute('aria-disabled')).toBe('false');
        });

        it('should still ask for a date when the order is corrected but the typed text is not a date', () => {
            fixture.detectChanges();
            type('notificationDate', '02.02.2099 10:15');
            type('expireDate', '01.02.2099 10:15');
            type('expireDate', '13.06.');

            type('notificationDate', '31.01.2099 10:15');

            expect(component.form.get('expireDate')?.errors).toEqual({ invalidDate: true });
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');
        });

        it('should explain and mark the expire date when it is not after the notification date', () => {
            fixture.detectChanges();
            expect(errorOf('expireDate')).toBeUndefined();

            component.form.get('notificationDate')?.setValue(dayjs());
            component.form.get('expireDate')?.setValue(dayjs().subtract(1, 'hour'));
            fixture.detectChanges();

            expect(errorOf('expireDate')).toContain('systemNotificationNeedsNotificationBeforeExpiration');
            expect(component['invalidReasons']().map((reason) => reason.field?.elementId)).toEqual(['expireDate']);
            expect(pickerInput('expireDate').getAttribute('aria-invalid')).toBe('true');
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');
        });
    });
});

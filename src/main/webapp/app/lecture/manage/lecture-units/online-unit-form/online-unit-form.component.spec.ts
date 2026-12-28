import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { UnitFormChange } from 'app/lecture/manage/lecture-units/unit-form-change.model';
import dayjs from 'dayjs/esm';
import { OnlineUnitFormComponent, OnlineUnitFormData } from 'app/lecture/manage/lecture-units/online-unit-form/online-unit-form.component';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockPipe, MockProvider } from 'ng-mocks';
import { OnlineUnitApi } from 'app/openapi/api/online-unit-api';
import type { OnlineResource } from 'app/openapi/model/online-resource';
import { of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { ActivatedRoute } from '@angular/router';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';

describe('OnlineUnitFormComponent', () => {
    let onlineUnitFormComponentFixture: ComponentFixture<OnlineUnitFormComponent>;
    let onlineUnitFormComponent: OnlineUnitFormComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                ReactiveFormsModule,
                FormsModule,
                FontAwesomeTestingModule,
                OnlineUnitFormComponent,
                MockPipe(ArtemisTranslatePipe),
                MockComponent(CompetencySelectionComponent),
            ],
            providers: [
                MockProvider(OnlineUnitApi),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => null } } } },
                { provide: ProfileService, useClass: MockProfileService },
            ],
        }).compileComponents();

        onlineUnitFormComponentFixture = TestBed.createComponent(OnlineUnitFormComponent);
        onlineUnitFormComponent = onlineUnitFormComponentFixture.componentInstance;
        onlineUnitFormComponentFixture.componentRef.setInput('courseId', 42);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should not submit a form when name is missing', async () => {
        vi.spyOn(onlineUnitFormComponent, 'urlValidator').mockReturnValue(null);
        onlineUnitFormComponentFixture.detectChanges();
        const exampleDescription = 'lorem ipsum';
        onlineUnitFormComponent.descriptionControl!.setValue(exampleDescription);
        const exampleReleaseDate = dayjs().year(2010).month(3).date(5);
        onlineUnitFormComponent.releaseDateControl!.setValue(exampleReleaseDate);
        onlineUnitFormComponent.sourceControl!.setValue('https://www.example.com');
        onlineUnitFormComponentFixture.detectChanges();
        expect(onlineUnitFormComponent.form.invalid).toBe(true);

        const submitFormSpy = vi.spyOn(onlineUnitFormComponent, 'submitForm');
        const submitFormEventSpy = vi.spyOn(onlineUnitFormComponent.formSubmitted, 'emit');

        const submitButton = onlineUnitFormComponentFixture.debugElement.nativeElement.querySelector('#submitButton');
        submitButton.click();

        await onlineUnitFormComponentFixture.whenStable();
        expect(submitFormSpy).not.toHaveBeenCalled();
        expect(submitFormEventSpy).not.toHaveBeenCalled();
    });

    it('should not submit a form when source is missing', async () => {
        vi.spyOn(onlineUnitFormComponent, 'urlValidator').mockReturnValue(null);
        onlineUnitFormComponentFixture.detectChanges();
        const exampleName = 'test';
        onlineUnitFormComponent.nameControl!.setValue(exampleName);
        const exampleDescription = 'lorem ipsum';
        onlineUnitFormComponent.descriptionControl!.setValue(exampleDescription);
        const exampleReleaseDate = dayjs().year(2010).month(3).date(5);
        onlineUnitFormComponent.releaseDateControl!.setValue(exampleReleaseDate);
        onlineUnitFormComponentFixture.detectChanges();
        expect(onlineUnitFormComponent.form.invalid).toBe(true);

        const submitFormSpy = vi.spyOn(onlineUnitFormComponent, 'submitForm');
        const submitFormEventSpy = vi.spyOn(onlineUnitFormComponent.formSubmitted, 'emit');

        const submitButton = onlineUnitFormComponentFixture.debugElement.nativeElement.querySelector('#submitButton');
        submitButton.click();

        await onlineUnitFormComponentFixture.whenStable();
        expect(submitFormSpy).not.toHaveBeenCalled();
        expect(submitFormEventSpy).not.toHaveBeenCalled();
    });

    it('should submit valid form', async () => {
        vi.spyOn(onlineUnitFormComponent, 'urlValidator').mockReturnValue(null);
        onlineUnitFormComponentFixture.detectChanges();
        const exampleName = 'test';
        onlineUnitFormComponent.nameControl!.setValue(exampleName);
        const exampleDescription = 'lorem ipsum';
        onlineUnitFormComponent.descriptionControl!.setValue(exampleDescription);
        const exampleReleaseDate = dayjs().year(2010).month(3).date(5);
        onlineUnitFormComponent.releaseDateControl!.setValue(exampleReleaseDate);
        onlineUnitFormComponent.sourceControl!.setValue('https://www.example.com');
        onlineUnitFormComponentFixture.detectChanges();
        expect(onlineUnitFormComponent.form.valid).toBe(true);

        const submitFormSpy = vi.spyOn(onlineUnitFormComponent, 'submitForm');
        const submitFormEventSpy = vi.spyOn(onlineUnitFormComponent.formSubmitted, 'emit');

        const submitButton = onlineUnitFormComponentFixture.debugElement.nativeElement.querySelector('#submitButton');
        submitButton.click();

        await onlineUnitFormComponentFixture.whenStable();
        expect(submitFormSpy).toHaveBeenCalledTimes(1);
        expect(submitFormEventSpy).toHaveBeenCalledWith({
            name: exampleName,
            description: exampleDescription,
            releaseDate: exampleReleaseDate,
            competencyLinks: null,
            source: 'https://www.example.com',
        });

        submitFormSpy.mockRestore();
        submitFormEventSpy.mockRestore();
    });

    it('should correctly set form values in edit mode', () => {
        onlineUnitFormComponentFixture.componentRef.setInput('isEditMode', true);
        const formData: OnlineUnitFormData = {
            name: 'test',
            description: 'lorem ipsum',
            releaseDate: dayjs().year(2010).month(3).date(5),
            source: 'https://www.example.com',
        };
        onlineUnitFormComponentFixture.detectChanges();

        onlineUnitFormComponentFixture.componentRef.setInput('formData', formData);
        onlineUnitFormComponentFixture.detectChanges();

        expect(onlineUnitFormComponent.nameControl?.value).toEqual(formData.name);
        expect(onlineUnitFormComponent.releaseDateControl?.value).toEqual(formData.releaseDate);
        expect(onlineUnitFormComponent.descriptionControl?.value).toEqual(formData.description);
        expect(onlineUnitFormComponent.sourceControl?.value).toEqual(formData.source);
    });

    it('should update when link changes', () => {
        const onlineUnitApi = TestBed.inject(OnlineUnitApi);
        const resourceDto: OnlineResource = {
            title: 'Cum sociis natoque penatibus',
            description: 'Pellentesque habitant morbi tristique senectus et netus.',
        };
        const getOnlineResourceStub = vi.spyOn(onlineUnitApi, 'getOnlineResource').mockReturnValue(of(resourceDto));

        onlineUnitFormComponentFixture.detectChanges();
        onlineUnitFormComponentFixture.componentRef.setInput('isEditMode', true);
        onlineUnitFormComponentFixture.componentRef.setInput('formData', {
            source: 'example.com',
        });
        onlineUnitFormComponentFixture.detectChanges();

        // WHEN
        onlineUnitFormComponent.onLinkChanged();

        // THEN
        expect(getOnlineResourceStub).toHaveBeenCalledTimes(1);
        expect(getOnlineResourceStub).toHaveBeenCalledWith('https://example.com', 42);
        expect(onlineUnitFormComponent.sourceControl?.valid).toBe(true);
        expect(onlineUnitFormComponent.sourceControl?.value).toBe('https://example.com');
        expect(onlineUnitFormComponent.nameControl?.value).toEqual(resourceDto.title);
        expect(onlineUnitFormComponent.descriptionControl?.value).toEqual(resourceDto.description);
    });

    it.each([2048, 2049])('should validate a source with %i characters before submission', async (length) => {
        onlineUnitFormComponentFixture.detectChanges();
        onlineUnitFormComponent.nameControl!.setValue('Online resource');
        const prefix = 'https://example.com/';
        const source = prefix + 'a'.repeat(length - prefix.length);
        const sourceInput: HTMLInputElement = onlineUnitFormComponentFixture.nativeElement.querySelector('#source');
        sourceInput.value = source;
        sourceInput.dispatchEvent(new Event('input'));
        onlineUnitFormComponentFixture.detectChanges();
        await onlineUnitFormComponentFixture.whenStable();

        const overLimit = length > 2048;
        expect(onlineUnitFormComponent.sourceControl!.hasError('maxlength')).toBe(overLimit);
        expect(onlineUnitFormComponent.isFormValid()).toBe(!overLimit);
        const error = onlineUnitFormComponentFixture.nativeElement.querySelector('[jhiTranslate="artemisApp.onlineUnit.createOnlineUnit.sourceMaxLengthValidationError"]');
        expect(error !== null).toBe(overLimit);
        const submitButton: HTMLButtonElement = onlineUnitFormComponentFixture.nativeElement.querySelector('#submitButton');
        expect(submitButton.disabled).toBe(overLimit);
        const submitted = vi.spyOn(onlineUnitFormComponent.formSubmitted, 'emit');
        submitButton.click();
        if (overLimit) {
            expect(submitted).not.toHaveBeenCalled();
        } else {
            expect(submitted).toHaveBeenCalledWith(expect.objectContaining({ source }));
        }
    });

    it('should not fetch metadata for an overlong source and should recover at the limit', () => {
        const fetchMetadata = vi.spyOn(TestBed.inject(OnlineUnitApi), 'getOnlineResource').mockReturnValue(of({}));
        onlineUnitFormComponentFixture.detectChanges();
        const prefix = 'https://example.com/';
        const source = prefix + 'a'.repeat(2048 - prefix.length);
        onlineUnitFormComponent.sourceControl!.setValue(source + 'a');
        onlineUnitFormComponent.onLinkChanged();
        expect(fetchMetadata).not.toHaveBeenCalled();

        onlineUnitFormComponent.sourceControl!.setValue(source);
        onlineUnitFormComponent.onLinkChanged();
        expect(fetchMetadata).toHaveBeenCalledExactlyOnceWith(source, 42);
    });

    it('should reject an overlong source loaded for editing', () => {
        onlineUnitFormComponentFixture.componentRef.setInput('isEditMode', true);
        onlineUnitFormComponentFixture.componentRef.setInput('formData', { name: 'Online resource', source: 'https://example.com/' + 'a'.repeat(2049) });
        onlineUnitFormComponentFixture.detectChanges();

        expect(onlineUnitFormComponent.sourceControl!.hasError('maxlength')).toBe(true);
        expect(onlineUnitFormComponent.isFormValid()).toBe(false);
    });

    it('should know whether a new item holds input', () => {
        onlineUnitFormComponentFixture.detectChanges();
        expect(onlineUnitFormComponent.hasInput()).toBe(false);

        onlineUnitFormComponent.descriptionControl!.setValue('Chapter 3');
        expect(onlineUnitFormComponent.hasInput()).toBe(true);
    });

    describe('when the item saves itself', () => {
        let changes: UnitFormChange<OnlineUnitFormData>[];

        beforeEach(() => {
            changes = [];
            onlineUnitFormComponent.formChanged.subscribe((change) => changes.push(change));
            onlineUnitFormComponentFixture.componentRef.setInput('isEditMode', true);
            onlineUnitFormComponentFixture.componentRef.setInput('autosave', true);
            onlineUnitFormComponentFixture.componentRef.setInput('formData', { name: 'Artemis', description: 'Start here', source: 'https://artemis.tum.de' });
            onlineUnitFormComponentFixture.detectChanges();
        });

        it('should report typed text for saving after a pause and choices for saving at once, but not the data of the item', () => {
            expect(changes).toEqual([]);

            onlineUnitFormComponent.descriptionControl!.setValue('Read this first');
            onlineUnitFormComponent.sourceControl!.setValue('https://docs.artemis.tum.de');
            onlineUnitFormComponent.onReleaseDateChange(dayjs('2026-10-01T10:00:00Z'));

            expect(changes.map((change) => change.immediate)).toEqual([false, false, true]);
            expect(changes[2].data).toEqual(expect.objectContaining({ name: 'Artemis', description: 'Read this first', source: 'https://docs.artemis.tum.de' }));
            expect(changes[2].valid).toBe(true);
        });

        it('should offer no Submit button, since Enter in an item that saves itself saves through the page', () => {
            expect(onlineUnitFormComponentFixture.nativeElement.querySelector('#submitButton')).toBeNull();
        });

        it('should report an overlong source as invalid and recover at the limit', () => {
            const prefix = 'https://example.com/';
            const source = prefix + 'a'.repeat(2048 - prefix.length);
            onlineUnitFormComponent.sourceControl!.setValue(source + 'a');
            expect(changes).toHaveLength(1);
            expect(changes[0]).toEqual(expect.objectContaining({ valid: false, data: expect.objectContaining({ source: source + 'a' }) }));

            onlineUnitFormComponent.sourceControl!.setValue(source);
            expect(changes).toHaveLength(2);
            expect(changes[1]).toEqual(expect.objectContaining({ valid: true, data: expect.objectContaining({ source }) }));
        });

        it('should keep the name and description when the link changes and fill in only empty fields', () => {
            const resourceDto: OnlineResource = { title: 'Artemis documentation', description: 'Guides for students and instructors' };
            vi.spyOn(TestBed.inject(OnlineUnitApi), 'getOnlineResource').mockReturnValue(of(resourceDto));
            onlineUnitFormComponent.descriptionControl!.setValue('');

            onlineUnitFormComponent.sourceControl!.setValue('docs.artemis.tum.de');
            onlineUnitFormComponent.onLinkChanged();

            expect(onlineUnitFormComponent.nameControl?.value).toBe('Artemis');
            expect(onlineUnitFormComponent.descriptionControl?.value).toBe(resourceDto.description);
        });
    });
});

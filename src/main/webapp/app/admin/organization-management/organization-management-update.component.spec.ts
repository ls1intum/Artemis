/**
 * Vitest tests for OrganizationManagementUpdateComponent.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { provideHttpClientTesting } from '@angular/common/http/testing';

import { OrganizationManagementUpdateComponent } from 'app/admin/organization-management/organization-management-update.component';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { Organization } from 'app/admin/organization-management/organization.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('OrganizationManagementUpdateComponent', () => {
    let component: OrganizationManagementUpdateComponent;
    let fixture: ComponentFixture<OrganizationManagementUpdateComponent>;
    let organizationService: OrganizationManagementService;

    const organization1 = new Organization();
    organization1.id = 5;

    const parentRoute = {
        data: of({ organization: organization1 }),
    } as any as ActivatedRoute;
    const route = { parent: parentRoute } as any as ActivatedRoute;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [OrganizationManagementUpdateComponent],
            providers: [{ provide: ActivatedRoute, useValue: route }, provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        })
            .overrideTemplate(OrganizationManagementUpdateComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(OrganizationManagementUpdateComponent);
        component = fixture.componentInstance;
        organizationService = TestBed.inject(OrganizationManagementService);
    });

    beforeEach(() => {
        vi.restoreAllMocks();
    });

    describe('onInit', () => {
        it('should create', () => {
            expect(component).toBeTruthy();
        });

        it('should initialize and load organization from route if any', () => {
            organization1.name = 'orgOne';
            organization1.shortName = 'oO1';
            organization1.emailPattern = '.*1';

            vi.spyOn(organizationService, 'getOrganizationById').mockReturnValue(of(organization1));

            component.ngOnInit();

            expect(component.organization().id).toEqual(organization1.id);
            expect(component.form.value).toEqual(expect.objectContaining({ name: 'orgOne', shortName: 'oO1', emailPattern: '.*1' }));
        });
    });

    describe('Save', () => {
        it('should update the current edited organization', () => {
            component.organization.set(organization1);
            component.form.patchValue({ name: 'updatedName', shortName: 'oO1', emailPattern: '.*1' });
            vi.spyOn(organizationService, 'update').mockReturnValue(of(new HttpResponse<Organization>({ body: organization1 })));

            component.save();

            expect(organizationService.update).toHaveBeenCalledWith(expect.objectContaining({ id: 5, name: 'updatedName', shortName: 'oO1', emailPattern: '.*1' }));
            expect(component.isSaving()).toBe(false);
        });

        it('should add the current created organization', () => {
            const newOrganization = new Organization();
            newOrganization.name = 'newOrg';
            newOrganization.shortName = 'newO';
            newOrganization.emailPattern = '.*';

            component.form.patchValue(newOrganization);
            vi.spyOn(organizationService, 'add').mockReturnValue(of(new HttpResponse<Organization>({ body: newOrganization })));

            component.save();

            expect(organizationService.add).toHaveBeenCalledWith(newOrganization);
            expect(component.isSaving()).toBe(false);
        });

        it('should name the fields that are missing', () => {
            component.form.patchValue({ name: 'Technical University of Munich', shortName: 'T U M' });

            expect(component['invalidReasons']().map((reason) => reason.field?.elementId)).toEqual(['shortName', 'emailPattern']);

            component.form.patchValue({ shortName: 'TUM', emailPattern: '.*@tum\\.de' });

            expect(component['invalidReasons']()).toEqual([]);
        });
    });
});

describe('OrganizationManagementUpdateComponent email pattern', () => {
    it.each([
        ['patternCreateInfo', 'new', undefined],
        ['patternChangeWarning', 'existing', 5],
    ])('should explain with %s what the email pattern does for a %s organization', async (key, _description, id) => {
        const organization = new Organization();
        organization.id = id;
        await TestBed.configureTestingModule({
            imports: [OrganizationManagementUpdateComponent],
            providers: [
                { provide: ActivatedRoute, useValue: { parent: { data: of({ organization }) } } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        vi.spyOn(TestBed.inject(OrganizationManagementService), 'getOrganizationById').mockReturnValue(of(organization));
        const fixture = TestBed.createComponent(OrganizationManagementUpdateComponent);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(fixture.nativeElement.querySelector('[data-testid="email-pattern-effect"]').textContent).toContain(`artemisApp.organizationManagement.${key}`);
    });
});

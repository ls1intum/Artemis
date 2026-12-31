/**
 * Vitest tests for OrganizationManagementService.
 */
import { beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { Router } from '@angular/router';

import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { Organization } from 'app/admin/organization-management/organization.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { User } from 'app/account/user/user.model';
import { firstValueFrom } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { UserForRegistration } from 'app/shared-ui/user-registration-modal/user-for-registration.model';
import { deepClone } from 'app/foundation/util/deep-clone.util';

describe('Organization Service', () => {
    let service: OrganizationManagementService;
    let httpMock: HttpTestingController;
    let elemDefault: Organization;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: Router, useValue: { navigate: () => {} } },
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
            ],
        });
        service = TestBed.inject(OrganizationManagementService);
        httpMock = TestBed.inject(HttpTestingController);

        elemDefault = new Organization();
        elemDefault.id = 0;
        elemDefault.name = 'test';
        elemDefault.shortName = 'test';
        elemDefault.url = 'https://example.org';
        elemDefault.description = 'Test organization';
        elemDefault.emailPattern = '.*@test';
    });

    it('should return an Organization', async () => {
        const resultPromise = firstValueFrom(service.getOrganizationById(0));

        const req = httpMock.expectOne({ method: 'GET' });
        req.flush(elemDefault);

        const result = await resultPromise;
        expect(result).toMatchObject(elemDefault);
        expect(result.numberOfUsers).toBeUndefined();
        expect(result.numberOfCourses).toBeUndefined();
    });

    it('should return all Organizations a course is assigned to', async () => {
        const returnElement = createTestReturnElement();
        const resultPromise = firstValueFrom(service.getOrganizationsByCourse(1));

        // Asserting the URL and not only the method: this endpoint lives on the account resource, and a
        // method-only expectation let a stale legacy prefix through unnoticed.
        const req = httpMock.expectOne({ method: 'GET', url: '/api/account/organizations/courses/1' });
        req.flush(returnElement);

        const result = await resultPromise;
        expect(result).toEqual(returnElement);
    });

    it('should return all Organizations a user is assigned to', async () => {
        const returnElement = createTestReturnElement();
        const resultPromise = firstValueFrom(service.getOrganizationsByUser(1));

        const req = httpMock.expectOne({ method: 'GET' });
        req.flush(returnElement);

        const result = await resultPromise;
        expect(result).toEqual(returnElement);
    });

    it('should add a new Organization', async () => {
        const resultPromise = firstValueFrom(service.add(elemDefault));

        const req = httpMock.expectOne({ method: 'POST' });
        req.flush(elemDefault);

        const result = await resultPromise;
        expect(result.body).toMatchObject(elemDefault);
    });

    it('should update an Organization', async () => {
        const updatedElem = deepClone(elemDefault);
        updatedElem.name = 'updated';
        const resultPromise = firstValueFrom(service.update(updatedElem));

        const req = httpMock.expectOne({ method: 'PUT' });
        req.flush(updatedElem);

        const result = await resultPromise;
        expect(result.body).toMatchObject(updatedElem);
    });

    it('should delete an Organization', async () => {
        const resultPromise = firstValueFrom(service.deleteOrganization(elemDefault.id!));

        const req = httpMock.expectOne({ method: 'DELETE' });
        req.flush({ status: 200 });

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    it('should add a user to an Organization', async () => {
        const user1 = new User();
        user1.login = 'testUser';
        const resultPromise = firstValueFrom(service.addUserToOrganization(elemDefault.id!, user1.login));

        const req = httpMock.expectOne({ method: 'POST' });
        req.flush(elemDefault);

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    it('should delete a user from an Organization', async () => {
        const user1 = new User();
        user1.login = 'testUser';
        const resultPromise = firstValueFrom(service.removeUserFromOrganization(elemDefault.id!, user1.login));

        const req = httpMock.expectOne({ method: 'DELETE' });
        req.flush({ status: 200 });

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    it('should bulk-add users to an organization in one request', async () => {
        const resultPromise = firstValueFrom(service.addUsersToOrganization(elemDefault.id!, ['user1', 'user2']));

        const req = httpMock.expectOne((r) => r.url.endsWith(`${elemDefault.id}/users`) && r.method === 'POST');
        expect(req.request.body).toEqual({ logins: ['user1', 'user2'] });
        req.flush(null, { status: 200, statusText: 'OK' });

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    it('should search users for organization registration and map isRegistered flag', async () => {
        const orgId = 42;
        const mockUsers: UserForRegistration[] = [
            { id: 1, login: 'member', name: 'Member User', isRegistered: true },
            { id: 2, login: 'nonmember', name: 'Non Member', isRegistered: false },
        ];

        const resultPromise = firstValueFrom(service.searchUsersForOrganizationRegistration(orgId, 'member', 0, 10));

        const req = httpMock.expectOne((r) => r.url.includes(`${orgId}/users/search`) && r.method === 'GET');
        expect(req.request.params.get('loginOrName')).toBe('member');
        expect(req.request.params.get('pageIndex')).toBe('0');
        expect(req.request.params.get('pageSize')).toBe('10');
        req.flush(mockUsers, { headers: { 'X-Total-Count': '2' } });

        const result = await resultPromise;
        expect(result.content).toHaveLength(2);
        expect(result.totalElements).toBe(2);
        expect(result.content[0].isRegistered).toBe(true);
        expect(result.content[1].isRegistered).toBe(false);
    });

    it('should add a course to an Organization', async () => {
        const resultPromise = firstValueFrom(service.addCourseToOrganization(7, 42));

        const req = httpMock.expectOne({ method: 'POST', url: 'api/admin/organizations/7/courses/42' });
        req.flush({ status: 200 });

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    it('should remove a course from an Organization', async () => {
        const resultPromise = firstValueFrom(service.removeCourseFromOrganization(7, 42));

        const req = httpMock.expectOne({ method: 'DELETE', url: 'api/admin/organizations/7/courses/42' });
        req.flush({ status: 200 });

        const result = await resultPromise;
        expect(result.ok).toBe(true);
    });

    function createTestReturnElement() {
        const elem2 = new Organization();
        elem2.id = 1;
        elem2.name = 'test2';
        elem2.shortName = 'test2';
        return [elemDefault, elem2];
    }
});

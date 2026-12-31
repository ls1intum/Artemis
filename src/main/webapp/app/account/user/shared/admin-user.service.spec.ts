import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { User } from 'app/account/user/user.model';
import { CourseForRoleAssignment } from 'app/account/user/shared/user-course-role.model';
import { UserCourseRole } from 'app/openapi/model/user-course-role';
import { User as UserFromServer } from 'app/openapi/model/user';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AdminUserService } from 'app/account/user/shared/admin-user.service';
import { provideHttpClient } from '@angular/common/http';
import { AuthorityFilter, OriginFilter, RegistrationNumberFilter, StatusFilter, UserFilter } from 'app/admin/user-management/user-management.component';

describe('AdminUserService', () => {
    let adminService: AdminUserService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        adminService = TestBed.inject(AdminUserService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    describe('findUser', () => {
        it('should encode the login, which can be an email address', () => {
            adminService.findUser('a.b@tum.de').subscribe();

            httpMock.expectOne({ method: 'GET', url: '/api/account/admin/users/a.b%40tum.de' });
        });

        it('should keep the values of the user and leave out what the server left out', () => {
            const userFromServer: UserFromServer = {
                id: 7,
                login: 'user',
                name: 'First Last',
                firstName: 'First',
                lastName: 'Last',
                email: 'user@tum.de',
                activated: false,
                langKey: 'en',
                internal: true,
                isTestUser: true,
                testUser: true,
                authorities: ['ROLE_USER'],
                courseRoles: [{ courseId: 3, roles: ['STUDENT'] }],
                createdBy: 'admin',
                createdDate: '2026-01-02T03:04:05.678Z',
            };
            let received: User | undefined;
            adminService.findUser('user').subscribe((user) => (received = user));

            httpMock.expectOne({ method: 'GET' }).flush(userFromServer);

            // The edit form takes over a key with an undefined value, so a missing registration number must not become a key.
            expect(received).toStrictEqual({
                id: 7,
                login: 'user',
                name: 'First Last',
                firstName: 'First',
                lastName: 'Last',
                email: 'user@tum.de',
                activated: false,
                langKey: 'en',
                internal: true,
                isTestUser: true,
                testUser: true,
                authorities: ['ROLE_USER'],
                createdBy: 'admin',
                createdDate: new Date('2026-01-02T03:04:05.678Z'),
            });
        });

        it('should propagate not found response', () => {
            adminService.findUser('user').subscribe({
                error: (_error: any) => {
                    expect(_error.status).toBe(404);
                },
            });

            const req = httpMock.expectOne({ method: 'GET' });
            req.flush('Invalid request parameters', {
                status: 404,
                statusText: 'Bad Request',
            });
        });
    });

    describe('getCourseRoles', () => {
        it('should request the course roles of the user and return them', () => {
            const courseRoles: UserCourseRole[] = [{ courseId: 1, courseTitle: 'Algorithms', courseShortName: 'ALGO', role: 'STUDENT' }];
            let received: UserCourseRole[] | undefined;

            adminService.getCourseRoles('user').subscribe((roles) => (received = roles));

            const req = httpMock.expectOne({ method: 'GET' });
            expect(req.request.url).toBe('/api/account/admin/users/user/course-roles');
            expect(req.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            req.flush(courseRoles);
            expect(received).toEqual(courseRoles);
        });
    });

    describe('course role editing', () => {
        it('should search the courses by the given term and size', () => {
            let received: CourseForRoleAssignment[] | undefined;

            adminService.searchCoursesForRoleAssignment('algo', 5).subscribe((courses) => (received = courses));

            const req = httpMock.expectOne((request) => request.url === 'api/admin/courses/for-role-assignment');
            expect(req.request.method).toBe('GET');
            expect(req.request.params.get('searchTerm')).toBe('algo');
            expect(req.request.params.get('size')).toBe('5');
            req.flush([{ id: 1, title: 'Algorithms' }]);
            expect(received).toEqual([{ id: 1, title: 'Algorithms' }]);
        });

        it.each([
            ['INSTRUCTOR', 'instructors'],
            ['EDITOR', 'editors'],
            ['TEACHING_ASSISTANT', 'tutors'],
            ['STUDENT', 'students'],
        ] as const)('should add the %s role through the %s membership endpoint', (role, slug) => {
            adminService.addCourseRole('user', 7, role).subscribe();

            const req = httpMock.expectOne({ method: 'POST', url: `api/course/courses/7/${slug}/user` });
            req.flush(null);
        });

        it.each([
            ['INSTRUCTOR', 'instructors'],
            ['EDITOR', 'editors'],
            ['TEACHING_ASSISTANT', 'tutors'],
            ['STUDENT', 'students'],
        ] as const)('should remove the %s role through the %s membership endpoint', (role, slug) => {
            adminService.removeCourseRole('user', 7, role).subscribe();

            const req = httpMock.expectOne({ method: 'DELETE', url: `api/course/courses/7/${slug}/user` });
            req.flush(null);
        });
    });

    describe('create and update', () => {
        it.each([
            ['create', 'POST'],
            ['update', 'PUT'],
        ] as const)('should %s a user with only the values that an administrator can change', (action, method) => {
            const user = new User(
                7,
                'user',
                'First',
                'Last',
                'user@tum.de',
                true,
                'en',
                ['ROLE_USER'],
                'admin',
                new Date('2026-01-02T03:04:05Z'),
                'admin',
                new Date(),
                undefined,
                'image.png',
            );
            user.name = 'First Last';
            user.internal = true;
            user.isTestUser = true;
            user.visibleRegistrationNumber = '01234567';
            user.courseRoles = [{ courseId: 3, roles: ['STUDENT'] }];
            user.organizations = [{ id: 5, name: 'TUM' }];
            let received: User | undefined;

            adminService[action](user).subscribe((savedUser) => (received = savedUser));

            const req = httpMock.expectOne({ method, url: '/api/account/admin/users' });
            expect(JSON.parse(String(req.request.serializeBody()))).toEqual({
                id: 7,
                login: 'user',
                firstName: 'First',
                lastName: 'Last',
                email: 'user@tum.de',
                visibleRegistrationNumber: '01234567',
                activated: true,
                langKey: 'en',
                internal: true,
                isTestUser: true,
                authorities: ['ROLE_USER'],
                organizations: [{ id: 5, name: 'TUM' }],
            });
            req.flush({ id: 7, login: 'user', internal: true, lastModifiedDate: '2026-01-02T03:04:05Z' });
            expect(received).toStrictEqual({ id: 7, login: 'user', internal: true, lastModifiedDate: new Date('2026-01-02T03:04:05Z') });
        });
    });

    describe('query', () => {
        const baseUrl = '/api/account/admin/users';

        it('should send no filters for the default view', () => {
            adminService.query({ page: 0, pageSize: 50, searchTerm: '', sortingOrder: 'ASCENDING', sortedColumn: 'id' }, new UserFilter()).subscribe();

            const req = httpMock.expectOne({ method: 'GET' });
            expect(req.request.urlWithParams).toBe(`${baseUrl}?searchTerm=&page=0&pageSize=50&sortingOrder=ASCENDING&sortedColumn=id`);
        });

        it('should send every filter as one value with commas', () => {
            const filter = new UserFilter();
            filter.authorityFilter = new Set([AuthorityFilter.ADMIN, AuthorityFilter.TA]);
            filter.originFilter = new Set([OriginFilter.INTERNAL]);
            filter.statusFilter = new Set([StatusFilter.ACTIVATED]);
            filter.registrationNumberFilter = new Set([RegistrationNumberFilter.WITH_REG_NO]);

            adminService.query({ page: 2, pageSize: 100, searchTerm: 'a b+c&d', sortingOrder: 'DESCENDING', sortedColumn: 'login' }, filter).subscribe();

            const req = httpMock.expectOne({ method: 'GET' });
            expect(req.request.urlWithParams).toBe(
                `${baseUrl}?authorities=ADMIN%2CTA&origins=INTERNAL&status=ACTIVATED&registrationNumbers=WITH_REG_NO&searchTerm=a+b%2Bc%26d&page=2&pageSize=100&sortingOrder=DESCENDING&sortedColumn=login`,
            );
        });

        it('should filter by users without an authority instead of the chosen authorities', () => {
            const filter = new UserFilter();
            filter.authorityFilter.add(AuthorityFilter.ADMIN);
            filter.noAuthority = true;

            adminService.query({ page: 0, pageSize: 50, searchTerm: '', sortingOrder: 'ASCENDING', sortedColumn: 'id' }, filter).subscribe();

            const req = httpMock.expectOne({ method: 'GET' });
            expect(req.request.urlWithParams).toBe(`${baseUrl}?authorities=NO_AUTHORITY&searchTerm=&page=0&pageSize=50&sortingOrder=ASCENDING&sortedColumn=id`);
        });

        it('should keep the total number of users readable', () => {
            let total: string | null | undefined;
            let logins: (string | undefined)[] | undefined;
            adminService.query({ page: 0, pageSize: 1, searchTerm: '', sortingOrder: 'ASCENDING', sortedColumn: 'id' }, new UserFilter()).subscribe((response) => {
                total = response.headers.get('X-Total-Count');
                logins = response.body?.map((user) => user.login);
            });

            httpMock.expectOne({ method: 'GET' }).flush([{ login: 'user1' }], { headers: { 'X-Total-Count': '42' } });

            expect(total).toBe('42');
            expect(logins).toEqual(['user1']);
        });
    });

    describe('search', () => {
        it('should encode the search text', () => {
            let logins: (string | undefined)[] | undefined;
            adminService.search('a b+c&d#e').subscribe((users) => (logins = users.map((user) => user.login)));

            httpMock.expectOne({ method: 'GET', url: '/api/account/admin/users/search?loginOrName=a+b%2Bc%26d%23e' }).flush([{ login: 'user1' }]);
            expect(logins).toEqual(['user1']);
        });
    });
});

import { Service, inject } from '@angular/core';
import { HttpClient, HttpContext, HttpResponse } from '@angular/common/http';
import { Observable, map } from 'rxjs';

import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { User } from 'app/account/user/user.model';
import { COURSE_ROLE_SLUGS, CourseForRoleAssignment, CourseRoleName } from 'app/account/user/shared/user-course-role.model';
import { UserFilter } from 'app/admin/user-management/user-management.component';
import { AdminUserApi } from 'app/openapi/api/admin-user-api';
import { ManagedUser } from 'app/openapi/model/managed-user';
import { SortingOrder } from 'app/openapi/model/sorting-order';
import { User as UserFromServer } from 'app/openapi/model/user';
import { UserCourseRole } from 'app/openapi/model/user-course-role';

/** The page of the user list to load. */
export interface UserListSearch {
    page: number;
    pageSize: number;
    searchTerm: string;
    sortingOrder: SortingOrder;
    sortedColumn: string;
}

/**
 * Turns a user from the server into the client type.
 * A value that the server left out gets no key, because the edit form would replace its own empty value with undefined.
 * The course roles and the AI settings are left out, because the user administration does not read them from the user.
 */
function toUser(userFromServer: UserFromServer): User {
    const { createdDate, lastModifiedDate, courseRoles, selectedLLMUsage, selectedLLMUsageTimestamp, ...sameValues } = userFromServer;
    const user: User = cloneWith(sameValues, { internal: userFromServer.internal ?? false });
    if (createdDate) {
        user.createdDate = new Date(createdDate);
    }
    if (lastModifiedDate) {
        user.lastModifiedDate = new Date(lastModifiedDate);
    }
    return user;
}

/**
 * Turns a user of the edit form into the body that creates or updates a user.
 * It has only the values of the form. The server keeps the others, such as the picture, or sets them itself, such as the dates.
 */
function toManagedUser(user: User): ManagedUser {
    return {
        id: user.id,
        login: user.login ?? '',
        firstName: user.firstName,
        lastName: user.lastName,
        email: user.email,
        visibleRegistrationNumber: user.visibleRegistrationNumber,
        activated: user.activated,
        langKey: user.langKey,
        internal: user.internal,
        isTestUser: user.isTestUser,
        authorities: user.authorities,
        organizations: user.organizations,
        password: user.password,
        revokeCredentials: user.revokeCredentials,
    };
}

@Service()
export class AdminUserService {
    private readonly http = inject(HttpClient);
    private readonly adminUserApi = inject(AdminUserApi);

    private readonly courseResourceUrl = 'api/course/courses';

    /**
     * Create a user on the server.
     * @param user The user to create.
     * @return The created user.
     */
    create(user: User): Observable<User> {
        return this.adminUserApi.createUser(toManagedUser(user)).pipe(map(toUser));
    }

    /**
     * Update a user on the server: this should only be used when the authorities are included, otherwise they might be lost on the server
     * @param user The user to update.
     * @return The updated user.
     */
    update(user: User): Observable<User> {
        return this.adminUserApi.updateUser(toManagedUser(user)).pipe(map(toUser));
    }

    /**
     * Load one page of the user list.
     * @param search The page, the order and the text to search for.
     * @param filter The filters that restrict the list.
     * @return The users of the page. The header X-Total-Count has the number of users on all pages.
     */
    query(search: UserListSearch, filter: UserFilter): Observable<HttpResponse<User[]>> {
        const { page, pageSize, searchTerm, sortingOrder, sortedColumn } = search;
        return this.adminUserApi
            .getAllUsers(searchTerm, page, pageSize, sortingOrder, sortedColumn, filter.authorities, [...filter.originFilter], [...filter.statusFilter], undefined, [
                ...filter.registrationNumberFilter,
            ])
            .pipe(map((response) => response.clone({ body: (response.body ?? []).map(toUser) })));
    }

    /**
     * Search all users by login or name.
     * @param loginOrName The text to search for, at least three characters.
     */
    search(loginOrName: string): Observable<User[]> {
        return this.adminUserApi.searchAllUsers(loginOrName).pipe(map((response) => (response.body ?? []).map(toUser)));
    }

    /**
     * Find a user on the server.
     * @param login The login of the user to find.
     */
    findUser(login: string): Observable<User> {
        return this.adminUserApi.getUser(login).pipe(map(toUser));
    }

    /**
     * Get the courses in which a user holds a role, with one entry per course and role.
     * The caller shows a failure next to the course roles, so no separate error alert is raised.
     * @param login The login of the user.
     */
    getCourseRoles(login: string): Observable<UserCourseRole[]> {
        return this.adminUserApi.getCourseRoles(login, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) });
    }

    /**
     * Search the courses in which a course role can be assigned, by a part of their title or short name.
     * @param searchTerm The text to look for in the title and the short name of the courses.
     * @param size The maximum number of courses to return.
     * @return Observable<CourseForRoleAssignment[]> with the best matching courses, ordered by title.
     */
    searchCoursesForRoleAssignment(searchTerm: string, size = 10): Observable<CourseForRoleAssignment[]> {
        return this.http.get<CourseForRoleAssignment[]>('api/admin/courses/for-role-assignment', { params: { searchTerm, size } });
    }

    /**
     * Give a user a role in a course. The server also keeps the global authorities of the user in sync. Adding a role the user already has changes nothing.
     * @param login The login of the user.
     * @param courseId The id of the course.
     * @param role The role to grant.
     */
    addCourseRole(login: string, courseId: number, role: CourseRoleName): Observable<void> {
        return this.http.post<void>(`${this.courseResourceUrl}/${courseId}/${COURSE_ROLE_SLUGS[role]}/${login}`, null);
    }

    /**
     * Remove a role of a user in a course. The server also keeps the global authorities of the user in sync.
     * @param login The login of the user.
     * @param courseId The id of the course.
     * @param role The role to revoke.
     */
    removeCourseRole(login: string, courseId: number, role: CourseRoleName): Observable<void> {
        return this.http.delete<void>(`${this.courseResourceUrl}/${courseId}/${COURSE_ROLE_SLUGS[role]}/${login}`);
    }
}

export interface UserCredentials {
    username: string;
    password: string;
    /** Full display name (firstName + ' ' + lastName) as seeded in the e2e database. */
    displayName?: string;
}

export enum UserRole {
    Instructor = 'ROLE_INSTRUCTOR',
    Tutor = 'ROLE_TA',
    Student = 'ROLE_USER',
}

// Fixed user credentials — passwords equal usernames, except for the admin account: a prod-profile stack cannot use
// `artemis_admin` as its password, because ConfigurationValidator rejects both that published value and a password equal
// to the username. The harness passes the stack's actual credentials in ADMIN_USERNAME / ADMIN_PASSWORD (see
// deployment/docker/playwright.yml and the multi-node runner scripts); the fallbacks are what the dev-profile stacks use.
export const admin: UserCredentials = {
    username: process.env.ADMIN_USERNAME || 'artemis_admin',
    password: process.env.ADMIN_PASSWORD || 'artemis_admin',
};
export const studentOne: UserCredentials = { username: 'artemis_test_user_1', password: 'artemis_test_user_1', displayName: 'Student One' };
export const studentTwo: UserCredentials = { username: 'artemis_test_user_2', password: 'artemis_test_user_2', displayName: 'Student Two' };
export const studentThree: UserCredentials = { username: 'artemis_test_user_3', password: 'artemis_test_user_3', displayName: 'Student Three' };
export const studentFour: UserCredentials = { username: 'artemis_test_user_4', password: 'artemis_test_user_4', displayName: 'Student Four' };
export const tutor: UserCredentials = { username: 'artemis_test_user_6', password: 'artemis_test_user_6', displayName: 'Tutor User' };
export const instructor: UserCredentials = { username: 'artemis_test_user_16', password: 'artemis_test_user_16', displayName: 'Instructor User' };

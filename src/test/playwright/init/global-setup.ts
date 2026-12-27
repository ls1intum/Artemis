import fs from 'fs';
import path from 'path';
import { execSync } from 'child_process';
import { request, type FullConfig } from '@playwright/test';
import { waitForServerReadiness } from './server-readiness';
import { SSH_KEYS_PATH, SSH_KEY_NAMES } from '../support/pageobjects/exercises/programming/GitClient';
import { admin, studentOne, studentTwo, studentThree, studentFour, tutor, instructor, UserCredentials } from '../support/users';
import { SEED_COURSES } from '../support/seedData';

const AUTH_DIR = path.join(__dirname, '..', '.auth');
const JWT_TOKENS_PATH = path.join(AUTH_DIR, 'jwt-tokens.json');

async function globalSetup(config: FullConfig) {
    console.log('Running global setup...');

    // Set correct permissions to the SSH keys
    try {
        for (const keyName of Object.values(SSH_KEY_NAMES)) {
            const privateKeyPath = path.join(SSH_KEYS_PATH, keyName);
            const publicKeyPath = `${privateKeyPath}.pub`;

            fs.chmodSync(privateKeyPath, 0o600);
            fs.chmodSync(publicKeyPath, 0o644);
        }
    } catch (error) {
        console.error('Error during SSH key setup:', error);
    }

    const readinessContext = await request.newContext({ ignoreHTTPSErrors: true });
    try {
        // In the test container of the compose stacks this starts while the server is still booting, so it gets the time the health check of the server allows.
        await waitForServerReadiness(readinessContext, config.projects[0].use.baseURL ?? 'http://localhost:9000', process.env.MULTI_NODE_URLS, {
            timeoutMs: process.env.CI ? 600_000 : 120_000,
        });
    } finally {
        await readinessContext.dispose();
    }

    // Pre-authenticate all users and cache JWT tokens
    const adminJwt = await preAuthenticateUsers();

    // Warm up server caches (JIT, Hibernate, connection pools) by hitting a curated
    // set of slow read endpoints in parallel. Eliminates the 30-90s cold-start tail that
    // otherwise causes the first test of each feature area to hang on its initial waitForResponse.
    if (adminJwt) {
        await prewarmServer(adminJwt);
    }

    // Clean up accumulated test data (group chats, etc.) to prevent limit errors
    cleanupAccumulatedTestData();

    console.log('Global setup completed.');
}

function cleanupAccumulatedTestData() {
    try {
        // Clean up accumulated group chats from previous test runs via PostgreSQL.
        // Group chats have no delete API, so they accumulate and hit the 50 per-user-per-course limit.
        const sql = `
            DELETE FROM conversation_participant WHERE conversation_id IN (
                SELECT id FROM conversation WHERE discriminator = 'G' AND course_id IN (9003, 9004)
            );
            DELETE FROM post WHERE conversation_id IN (
                SELECT id FROM conversation WHERE discriminator = 'G' AND course_id IN (9003, 9004)
            );
            DELETE FROM conversation WHERE discriminator = 'G' AND course_id IN (9003, 9004);
        `;
        const result = execSync(`docker exec artemis-postgres psql -U Artemis -d Artemis -c "${sql.replace(/\n/g, ' ')}"`, {
            timeout: 10000,
            encoding: 'utf-8',
        });
        console.log('Cleaned up accumulated group chats:', result.trim());
    } catch (error) {
        // Docker/DB may not be available (e.g., CI with different setup) — skip silently
        console.log('Skipping DB cleanup (docker exec not available)');
    }
}

async function preAuthenticateUsers(): Promise<string | undefined> {
    const baseURL = process.env.BASE_URL ?? 'http://localhost:9000';
    const allUsers: UserCredentials[] = [admin, studentOne, studentTwo, studentThree, studentFour, tutor, instructor];

    const tokens: Record<string, { value: string; expires: number }> = {};

    console.log(`Pre-authenticating ${allUsers.length} users against ${baseURL}...`);

    const results = await Promise.allSettled(allUsers.map((user) => authenticate(baseURL, user)));
    const failures: string[] = [];
    results.forEach((result, index) => {
        const username = allUsers[index].username;
        if (result.status === 'fulfilled') {
            tokens[username] = result.value;
        } else {
            failures.push(`${username}: ${result.reason instanceof Error ? result.reason.message : 'request failed'}`);
        }
    });
    if (failures.length) {
        // Every test needs these accounts, so stop here with the reason instead of failing in the first tests.
        throw new Error(`Could not authenticate all test users against ${baseURL}:\n${failures.join('\n')}`);
    }

    // Save tokens to disk
    fs.mkdirSync(AUTH_DIR, { recursive: true });
    fs.writeFileSync(JWT_TOKENS_PATH, JSON.stringify(tokens, undefined, 2));
    console.log(`Saved ${Object.keys(tokens).length} JWT tokens to ${JWT_TOKENS_PATH}`);

    return tokens[admin.username]?.value;
}

/** Logs a user in with a request context of its own, so that the cookies of two users never mix. */
async function authenticate(baseURL: string, user: UserCredentials): Promise<{ value: string; expires: number }> {
    const context = await request.newContext({ baseURL, ignoreHTTPSErrors: true });
    try {
        const response = await context.post('api/core/public/authenticate', {
            data: { username: user.username, password: user.password, rememberMe: true },
        });
        if (!response.ok()) {
            throw new Error(`HTTP ${response.status()}`);
        }
        const jwtCookie = (await context.storageState()).cookies.find((cookie) => cookie.name === 'jwt');
        if (!jwtCookie) {
            throw new Error('no JWT cookie in the response');
        }
        return { value: jwtCookie.value, expires: jwtCookie.expires * 1000 };
    } finally {
        await context.dispose();
    }
}

/**
 * Pre-warm a curated set of read-only server endpoints with the admin JWT to force
 * JIT compilation of the Spring controller chain, populate Hibernate query plans and fill the JDBC
 * connection pool. All seed IDs come from `support/seedData.ts` so a single source of
 * truth defines what the warmer touches.
 *
 * Readiness is checked for every core node before pre-authentication. This pass is
 * deliberately soft: a missing seed entity must not be confused with an unavailable server.
 */
async function prewarmServer(adminJwt: string): Promise<void> {
    const baseURL = process.env.BASE_URL ?? 'http://localhost:9000';
    const ctx = await request.newContext({
        baseURL,
        ignoreHTTPSErrors: true,
        extraHTTPHeaders: { cookie: `jwt=${adminJwt}` },
    });
    try {
        // Soft warm pass — read endpoints against seed entities, no side effects
        const atlas = SEED_COURSES.atlas1.id;
        const examMgmt = SEED_COURSES.examManagement.id;
        const programmingMgmt = SEED_COURSES.programmingManagement.id;
        const quizPart = SEED_COURSES.quizParticipation.id;
        const exerciseMgmt = SEED_COURSES.exerciseManagement.id;
        const lectureMgmt = SEED_COURSES.lectureManagement.id;
        const endpoints = [
            'api/course/courses/for-dashboard',
            `api/course/courses/${atlas}/with-exercises-lectures-competencies`,
            `api/atlas/courses/${atlas}/course-competencies`,
            `api/atlas/courses/${atlas}/learning-paths`,
            `api/exam/courses/${examMgmt}/exams`,
            `api/programming/courses/${programmingMgmt}/programming-exercises`,
            `api/quiz/courses/${quizPart}/quiz-exercises`,
            `api/text/courses/${exerciseMgmt}/text-exercises`,
            `api/modeling/courses/${exerciseMgmt}/modeling-exercises`,
            `api/lecture/courses/${lectureMgmt}/lectures`,
        ];

        console.log(`[prewarm] warming ${endpoints.length} endpoints in parallel...`);
        const warmStart = Date.now();
        await Promise.allSettled(
            endpoints.map(async (url) => {
                const t0 = Date.now();
                try {
                    const resp = await ctx.get(url, { timeout: 60_000 });
                    const ms = Date.now() - t0;
                    if (resp.ok()) {
                        console.log(`[prewarm]   ${ms.toString().padStart(5)} ms  ${url}`);
                    } else {
                        console.log(`[prewarm]   skip (${resp.status()}) ${url}`);
                    }
                } catch (error) {
                    console.log(`[prewarm]   error ${url}: ${error}`);
                }
            }),
        );
        console.log(`[prewarm] warm pass finished in ${Date.now() - warmStart} ms`);
    } finally {
        await ctx.dispose();
    }
}

export default globalSetup;

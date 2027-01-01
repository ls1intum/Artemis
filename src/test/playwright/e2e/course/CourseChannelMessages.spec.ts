import { Locator, expect } from '@playwright/test';
import { test } from '../../support/fixtures';
import { admin, instructor, studentOne } from '../../support/users';
import { generateUUID, titleLowercase } from '../../support/utils';
import { Channel } from 'app/communication/shared/entities/conversation/channel.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { SEED_COURSES } from '../../support/seedData';
import { RELOAD_RENDER_TIMEOUT } from '../../support/timeouts';
import { trackWebsocketSubscriptions } from '../../support/websocketSubscriptions';
import { Commands } from '../../support/commands';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseManagementAPIRequests } from '../../support/requests/CourseManagementAPIRequests';
import { CommunicationAPIRequests } from '../../support/requests/CommunicationAPIRequests';
import { readUntil } from '../../support/polling';

// Use pre-seeded courses — no course creation needed
const readOnlyCourse = SEED_COURSES.channel1;
const writeCourse = SEED_COURSES.channel2;

test.describe('Channel messages', { tag: '@fast' }, () => {
    test.describe('Create channel', () => {
        test('Check for pre-created channels', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${readOnlyCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            await courseMessages.checkChannelsExists('tech-support');
            await courseMessages.checkChannelsExists('organization');
            await courseMessages.checkChannelsExists('random');
            await courseMessages.checkChannelsExists('announcement');
        });

        test('Instructor should be able to create a public announcement channel', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'pub-ann-' + generateUUID().slice(0, 8);
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await courseMessages.setDescription('A public announcement channel');
            await courseMessages.setPublic();
            await courseMessages.setAnnouncementChannel();
            await courseMessages.createChannel(true, true);
            await expect(courseMessages.getName()).toContainText(name);
        });

        test('Instructor should be able to create a private announcement channel', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'prv-ann-' + generateUUID().slice(0, 8);
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await courseMessages.setDescription('A private announcement channel');
            await courseMessages.setPrivate();
            await courseMessages.setAnnouncementChannel();
            await courseMessages.createChannel(true, false);
            await expect(courseMessages.getName()).toContainText(name);
        });

        test('Instructor should be able to create a public unrestricted channel', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'pub-unr-' + generateUUID().slice(0, 8);
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await courseMessages.setDescription('A public unrestricted channel');
            await courseMessages.setPublic();
            await courseMessages.setUnrestrictedChannel();
            await courseMessages.createChannel(false, true);
            await expect(courseMessages.getName()).toContainText(name);
        });

        test('Instructor should be able to create a public course-wide unrestricted channel', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'pub-cw-' + generateUUID().slice(0, 8);
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await courseMessages.setDescription('A public unrestricted channel');
            await courseMessages.setPublic();
            await courseMessages.setUnrestrictedChannel();
            await courseMessages.setCourseWideChannel();
            await courseMessages.createChannel(false, true);
            await expect(courseMessages.getName()).toContainText(name);
        });

        test('Instructor should be able to create a private unrestricted channel', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'prv-unr-' + generateUUID().slice(0, 8);
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await courseMessages.setDescription('A public unrestricted channel');
            await courseMessages.setPrivate();
            await courseMessages.setUnrestrictedChannel();
            await courseMessages.createChannel(false, false);
            await expect(courseMessages.getName()).toContainText(name);
        });

        test('Instructor should not be able to create a channel with uppercase name', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'Forbidden Name';
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await expect(courseMessages.getError()).toContainText('Names can only contain lowercase letters');
        });

        test('Instructor should not be able to create a channel with name longer than 20 chars', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            const name = 'way-way-way-too-long-channel-title';
            await courseMessages.createChannelButton();
            await courseMessages.setName(name);
            await expect(courseMessages.getError()).toContainText('Name can be max 20 characters long!');
        });

        test('Check that channel is created when a lecture is created', async ({ login, courseMessages, courseManagementAPIRequests }) => {
            await login(admin);
            const uid = generateUUID().slice(0, 6);
            await courseManagementAPIRequests.createLecture(writeCourse, uid);
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            await courseMessages.checkChannelsExists('lecture-' + uid);
        });

        test('Check that channel is created when an exercise is created', async ({ login, courseMessages, exerciseAPIRequests }) => {
            await login(admin);
            const uid = generateUUID().slice(0, 6);
            await exerciseAPIRequests.createTextExercise({ course: writeCourse }, uid);
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            await courseMessages.checkChannelsExists('exercise-' + uid);
        });

        test('Check that channel is created when an exam is created', async ({ login, courseMessages, examAPIRequests }) => {
            await login(admin);
            const examTitle = 'exam' + generateUUID();
            await examAPIRequests.createExam({ course: writeCourse, title: examTitle });
            await login(instructor, `/courses/${writeCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            await courseMessages.checkChannelsExists(titleLowercase(examTitle));
        });
    });

    test.describe('Edit channel', () => {
        let channel: Channel;

        test.beforeEach('Create channel', async ({ login, communicationAPIRequests }) => {
            await login(admin);
            const channelName = 'edit-ch-' + generateUUID().slice(0, 8);
            channel = await communicationAPIRequests.createCourseMessageChannel(writeCourse, channelName, 'Test Channel', true, true);
            await communicationAPIRequests.joinUserIntoChannel(writeCourse, channel.id!, instructor);
        });

        test('Instructor should be able to edit a channel', async ({ login, courseMessages, page, communicationAPIRequests }) => {
            // Login, three debounced edit flows, the server check and a full page reload share one test
            // budget, and the @fast project caps that at 60s. Lift it so the post-reload wait below can
            // actually run to completion instead of being cut short by the total timeout under CI load.
            test.slow();
            await login(instructor, `/courses/${writeCourse.id}/communication?conversationId=${channel.id}`);
            const newName = 'new-' + generateUUID().slice(0, 8);
            const topic = 'test-topic';
            const description = 'New Description';

            await courseMessages.editName(newName);
            await courseMessages.editTopic(topic);
            await courseMessages.editDescription(description);

            // Assert against the server first: this is what "the edits were saved" actually means, and it
            // holds regardless of how fast the client re-renders.
            const persisted = await communicationAPIRequests.getConversationById(writeCourse.id, channel.id!);
            expect(persisted?.name).toBe(newName);
            expect(persisted?.topic).toBe(topic);
            expect(persisted?.description).toBe(description);

            // Then confirm the reloaded UI shows them. A reload re-bootstraps the entire client, and
            // Playwright disables the HTTP cache per context, so the bundle is re-fetched from scratch —
            // on a loaded CI runner that can take longer than the default expect timeout. Wait on the
            // assertions themselves (they poll) rather than gating on an intermediate element within a
            // fixed window. Only the first assertion absorbs the re-bootstrap; the topic is rendered in
            // the same pass, so it keeps the default timeout and the two budgets cannot stack.
            // Restore the route after the reload: a lazy route chunk that fails to resolve sends the
            // router to the bare /courses fallback, where the channel header does not exist at all and
            // the assertion below waits out its whole budget on a page that can never satisfy it.
            await Commands.reloadAndRestoreRoute(page);
            await expect(courseMessages.getName()).toContainText(newName, { timeout: RELOAD_RENDER_TIMEOUT });
            await expect(courseMessages.getTopic()).toContainText(topic);
        });
    });

    test.describe('Join channel', async () => {
        let channel: Channel;

        test.beforeEach('Create channel', async ({ login, communicationAPIRequests }) => {
            await login(admin);
            const channelName = 'join-ch-' + generateUUID().slice(0, 8);
            channel = await communicationAPIRequests.createCourseMessageChannel(readOnlyCourse, channelName, 'Test Channel', true, true);
        });

        test('Student should be joined into pre-created channels automatically', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${readOnlyCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            const techSupportChannelId = Number(await courseMessages.getChannelIdByName('tech-support'));
            const techSupportJoinedBadge = courseMessages.getJoinedBadge(techSupportChannelId);
            await expect(techSupportJoinedBadge).toBeVisible();
            await expect(techSupportJoinedBadge).toContainText('Joined');

            const randomChannelId = Number(await courseMessages.getChannelIdByName('random'));
            const randomJoinedBadge = courseMessages.getJoinedBadge(randomChannelId);
            await expect(randomJoinedBadge).toBeVisible();
            await expect(randomJoinedBadge).toContainText('Joined');

            const announcementChannelId = Number(await courseMessages.getChannelIdByName('announcement'));
            const announcementJoinedBadge = courseMessages.getJoinedBadge(announcementChannelId);
            await expect(announcementJoinedBadge).toBeVisible();
            await expect(announcementJoinedBadge).toContainText('Joined');

            const organizationChannelId = Number(await courseMessages.getChannelIdByName('organization'));
            const organizationJoinedBadge = courseMessages.getJoinedBadge(organizationChannelId);
            await expect(organizationJoinedBadge).toBeVisible();
            await expect(organizationJoinedBadge).toContainText('Joined');
        });

        test('Student should be able to join a public channel', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${readOnlyCourse.id}/communication`);
            await courseMessages.browseChannelsButton();
            await courseMessages.joinChannel(channel.id!);
            const joinedBadge = courseMessages.getJoinedBadge(channel.id!);
            await expect(joinedBadge).toBeVisible();
            await expect(joinedBadge).toContainText('Joined');
        });

        test('Student should be able to leave a public channel', async ({ login, courseMessages, communicationAPIRequests }) => {
            await login(studentOne, `/courses/${readOnlyCourse.id}/communication`);
            await communicationAPIRequests.joinUserIntoChannel(readOnlyCourse, channel.id!, studentOne);
            await courseMessages.browseChannelsButton();
            await courseMessages.leaveChannel(channel.id!);
            await expect(courseMessages.getJoinedBadge(channel.id!)).toBeHidden();
        });
    });

    test.describe('Write/edit/delete message in channel', () => {
        let channel: Channel;

        test.beforeEach('Create channel', async ({ login, communicationAPIRequests }) => {
            await login(admin);
            const channelName = 'msg-ch-' + generateUUID().slice(0, 8);
            channel = await communicationAPIRequests.createCourseMessageChannel(writeCourse, channelName, 'Test Channel', false, true);
            await communicationAPIRequests.joinUserIntoChannel(writeCourse, channel.id!, studentOne);
        });

        test('Student should be able to write message in channel', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication?conversationId=${channel.id}`);
            const messageText = 'Student Test Message';
            await courseMessages.writeMessage(messageText);
            const message = await courseMessages.save();
            await courseMessages.checkMessage(message.id!, messageText);
        });

        test('Student should be able to edit message in channel', async ({ login, courseMessages, communicationAPIRequests }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication?conversationId=${channel.id!}`);
            const messageText = 'Student Edit Test Message';
            const message = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', messageText);
            const newMessage = 'Edited Text';
            await courseMessages.editMessage(message.id!, newMessage);
            await courseMessages.checkMessage(message.id!, newMessage);
            await expect(courseMessages.getSinglePost(message.id!).locator('.edited-text')).toBeVisible();
        });

        test('Student should be able to delete message in channel', async ({ login, courseMessages, communicationAPIRequests }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication?conversationId=${channel.id}`);
            const messageText = 'Student Edit Test Message';
            const message = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', messageText);
            await courseMessages.checkMessage(message.id!, messageText);
            await courseMessages.deleteMessage(message.id!);
            await expect(courseMessages.getSinglePost(message.id!)).not.toBeVisible();
        });

        test('Student should be able to delete a message by clicking next to the icon of the delete button in the toolbar', async ({
            login,
            page,
            courseMessages,
            communicationAPIRequests,
        }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication?conversationId=${channel.id}`);
            const messageText = 'Student Toolbar Click Message';
            const message = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', messageText);
            await courseMessages.checkMessage(message.id!, messageText);
            const post = courseMessages.getSinglePost(message.id!);
            await post.hover();

            const deleteButton = post.getByTestId('posting-reaction-delete');
            const button = deleteButton.getByRole('button');
            await expect(button).toBeVisible();
            const initialLabel = await button.getAttribute('aria-label');
            const pill = (await deleteButton.boundingBox())!;
            const icon = (await deleteButton.locator('fa-icon').boundingBox())!;
            // The button is larger than its icon, and all of it is clickable like the other buttons of the toolbar
            expect(icon.x - pill.x).toBeGreaterThanOrEqual(4);
            expect(pill.x + pill.width - (icon.x + icon.width)).toBeGreaterThanOrEqual(4);

            // The first click on the edge of the button asks for the confirmation, which changes what the button announces
            await page.mouse.click(pill.x + 2, pill.y + pill.height / 2);
            await expect(button).not.toHaveAttribute('aria-label', initialLabel!);
            await expect(post).toBeVisible();
            // and the second click on the opposite edge confirms it
            await page.mouse.click(pill.x + pill.width - 2, pill.y + pill.height / 2);
            await expect(post).not.toBeVisible();
        });
    });

    test.describe('Unread conversation navigation', () => {
        let course: Course | undefined;

        test.afterEach(({ cleanup }) => {
            cleanup.deleteCourse(course);
            course = undefined;
        });

        test('keeps the New separator when a live reply arrives while initial messages are pending', async ({ browser, page, login, communicationAPIRequests, courseMessages }) => {
            const authorContext = await browser.newContext({ baseURL: test.info().project.use.baseURL });
            try {
                const authorPage = await authorContext.newPage();
                await Commands.login(authorPage, admin);
                const courses = new CourseManagementAPIRequests(authorPage);
                const messages = new CommunicationAPIRequests(authorPage);
                course = await courses.createCourse({ courseName: 'Software Construction' });
                await courses.addStudentToCourse(course, studentOne);
                const target = await messages.createCourseMessageChannel(course, 'unread-navigation', 'Questions about specifications and representation invariants', false, true);
                const other = await messages.createCourseMessageChannel(course, 'other-navigation', 'Tutorial planning', false, true);
                await messages.joinUserIntoChannel(course, target.id!, studentOne);
                await messages.joinUserIntoChannel(course, other.id!, studentOne);
                const oldPost = await messages.createCourseMessage(course, target.id!, 'channel', 'Previously read lecture announcement');

                await login(studentOne, `/courses/${course.id}/exercises`);
                await communicationAPIRequests.acceptCodeOfConduct(course);
                await communicationAPIRequests.createCourseMessageReply(course, oldPost, 'Does this apply to both the lecture examples and the tutorial exercises?');
                await communicationAPIRequests.markConversationAsRead(course.id!, target.id!);
                const readConversation = await communicationAPIRequests.getConversationById(course.id!, target.id!);
                expect(readConversation?.lastReadDate).toBeTruthy();
                const unreadPost = await messages.createCourseMessage(course, target.id!, 'channel', 'New lecture question');
                expect(new Date(unreadPost.creationDate!.toString()).getTime()).toBeGreaterThan(new Date(readConversation!.lastReadDate!.toString()).getTime());
                const subscriptions = trackWebsocketSubscriptions(page);
                await page.goto(`/courses/${course.id}/communication?conversationId=${other.id}`);
                await expect(page.getByTestId('conversation-name')).toHaveText(other.name!);
                // The reply below is a live update: it is lost if the page has not subscribed yet.
                await subscriptions.waitFor('/notifications/conversations');
                // The unread badge is driven by a message addressed to the user, which every node has to be able to route to this session.
                await subscriptions.waitUntilKnownToAllNodes();
                const generalChannels = page.getByRole('button', { name: /^General \(/ });
                if ((await generalChannels.getAttribute('aria-expanded')) !== 'true') {
                    await generalChannels.click();
                }

                let releaseMessages!: () => void;
                let notifyRequest!: () => void;
                const messageGate = new Promise<void>((resolve) => (releaseMessages = resolve));
                const requestStarted = new Promise<void>((resolve) => (notifyRequest = resolve));
                await page.route(`**/api/communication/courses/${course.id}/messages?**`, async (route) => {
                    if (new URL(route.request().url()).searchParams.get('conversationIds') !== String(target.id)) {
                        await route.continue();
                        return;
                    }
                    notifyRequest();
                    await messageGate;
                    await route.continue();
                });
                try {
                    await page
                        .getByRole('link')
                        .filter({ has: page.getByTestId('sidebar-card-title').filter({ hasText: target.name! }) })
                        .click();
                    await requestStarted;
                    await expect(page).toHaveURL(new RegExp(`conversationId=${target.id}$`));
                    await expect(page.getByTestId('conversation-name')).toHaveText(target.name!);
                    await expect(courseMessages.getSinglePost(unreadPost.id!)).toHaveCount(0);
                    // A real reply notification marks the selected conversation read while its initial GET is held.
                    const markedRead = page.waitForResponse(
                        (response) => response.request().method() === 'PATCH' && response.url().endsWith(`/conversations/${target.id}/mark-as-read`),
                    );
                    await messages.createCourseMessageReply(course, oldPost, 'Yes. State the preconditions and postconditions for each example.');
                    expect((await markedRead).ok()).toBe(true);
                } finally {
                    releaseMessages();
                }

                await courseMessages.checkMessage(oldPost.id!, 'Previously read lecture announcement');
                await courseMessages.checkMessage(unreadPost.id!, 'New lecture question');
                const unreadLine = page.locator('#unread-post-line');
                await expect(unreadLine).toBeVisible();
                // The line belongs immediately before the unread post, not the older read post.
                const followingPost = unreadLine.locator('..').locator('+ *');
                await expect(followingPost.locator(`#item-${unreadPost.id}`)).toHaveCount(1);
                await expect(followingPost.locator(`#item-${oldPost.id}`)).toHaveCount(0);
            } finally {
                await authorContext.close();
            }
        });
    });

    test.describe('Infinite scroll in channel messages', () => {
        let channel: Channel;
        let oldestPost: Post;
        let newestPost: Post;
        // The message list loads 50 posts per page. Seeding three pages' worth puts the oldest post on the
        // THIRD page, so it can only appear after two successive scroll-ups — which is what exercises (and
        // regression-guards) chained paging in the in-house infinite-scroll directive: an earlier version
        // loaded the first older page but then stalled, because the post-load scroll nudge left the sentinel
        // inside the prefetch zone and produced no further IntersectionObserver callback.
        const messagesToSeed = 120;

        test.beforeEach('Create channel with three pages of messages', async ({ login, communicationAPIRequests }) => {
            await login(admin);
            const channelName = 'inf-scroll-' + generateUUID().slice(0, 8);
            channel = await communicationAPIRequests.createCourseMessageChannel(writeCourse, channelName, 'Infinite scroll channel', false, true);
            await communicationAPIRequests.joinUserIntoChannel(writeCourse, channel.id!, studentOne);

            // Seed the messages as the student who will view them: a user's own messages are not "unread", so the
            // conversation deterministically scrolls to the bottom on open (the newest page) instead of jumping to
            // the first unread post, which would otherwise auto-load earlier pages and make the assertions flaky.
            await login(studentOne);

            // Posted (and awaited) first, so it is guaranteed to be the oldest post and land on the last page.
            oldestPost = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', 'Oldest infinite scroll message');
            // Filler messages in between, posted in small parallel batches; their relative order is irrelevant
            // as long as they are newer than the oldest and older than the newest.
            const fillerCount = messagesToSeed - 2;
            for (let batchStart = 0; batchStart < fillerCount; batchStart += 20) {
                await Promise.all(
                    Array.from({ length: Math.min(20, fillerCount - batchStart) }, (_, index) =>
                        communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', `Infinite scroll filler message ${batchStart + index + 1}`),
                    ),
                );
            }
            // Posted (and awaited) last, so it is guaranteed to be the newest post and land on the first page.
            newestPost = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', 'Newest infinite scroll message');

            // Mark the conversation as read so it has no unread messages: otherwise the conversation may jump to
            // the first unread post on open and auto-load earlier pages, making "oldest absent initially" flaky.
            await communicationAPIRequests.markConversationAsRead(writeCourse.id, channel.id!);
        });

        test('Scrolling up repeatedly chain-loads earlier pages of older messages', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication?conversationId=${channel.id}`);

            // The conversation loads the newest page and scrolls to the bottom, so the newest post is shown.
            await courseMessages.checkMessage(newestPost.id!, 'Newest infinite scroll message');

            // The oldest post sits on the earliest page, several pages above the newest.
            await scrollUpUntilShown(
                courseMessages.getSinglePost(oldestPost.id!),
                () => courseMessages.getRenderedPostCount(),
                () => courseMessages.scrollMessagesToTop(),
            );
            await courseMessages.checkMessage(oldestPost.id!, 'Oldest infinite scroll message');
        });
    });

    test.describe('Infinite scroll in the exercise discussion section', () => {
        let exercise: TextExercise;
        let oldestPost: Post;
        let newestPost: Post;
        // The discussion section reuses the same infinite-scroll directive, so seed three pages here too and
        // verify chained paging works in this (different) consumer, which embeds the directive on the exercise page.
        const messagesToSeed = 120;

        test.beforeEach('Create an exercise channel with three pages of messages', async ({ page, login, exerciseAPIRequests, communicationAPIRequests }) => {
            await login(admin);
            // Keep the title short: the auto-created exercise channel is named `exercise-<title>` and channel
            // names are capped at 20 characters, so a long title would prevent the channel from being created.
            exercise = await exerciseAPIRequests.createTextExercise({ course: writeCourse }, generateUUID().slice(0, 8));
            // The server creates the channel of the exercise after it has answered the request.
            const channel = await readUntil(
                'the channel of the exercise',
                () => communicationAPIRequests.getExerciseChannel(writeCourse.id, exercise.id!),
                (exerciseChannel) => !!exerciseChannel?.id,
                { interval: 500, timeout: 15_000 },
            );
            await communicationAPIRequests.joinUserIntoChannel(writeCourse, channel.id!, studentOne);

            // Seeded as the student who will view them, as the channel setup does: a user's own messages are not
            // "unread", so the discussion opens at the newest page instead of jumping to the first unread post and
            // auto-loading earlier pages, which would let this test pass without ever chain-loading anything.
            await login(studentOne);

            oldestPost = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', 'Oldest discussion infinite scroll message');
            const fillerCount = messagesToSeed - 2;
            for (let batchStart = 0; batchStart < fillerCount; batchStart += 20) {
                await Promise.all(
                    Array.from({ length: Math.min(20, fillerCount - batchStart) }, (_, index) =>
                        communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', `Discussion filler message ${batchStart + index + 1}`),
                    ),
                );
            }
            newestPost = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', 'Newest discussion infinite scroll message');
            await communicationAPIRequests.markConversationAsRead(writeCourse.id, channel.id!);
        });

        test('Scrolling up repeatedly chain-loads earlier pages in the exercise discussion section', async ({ page, login, courseCommunication }) => {
            // With Iris enabled the exercise opens its chat first, and a new test account may still need to choose a model.
            await page.addLocatorHandler(page.getByTestId('llm-selection-modal'), async () => {
                await page.getByTestId('llm-selection-cloud-option').click();
            });
            await login(studentOne, `/courses/${writeCourse.id}/exercises/${exercise.id}`);
            await page.getByTestId('resizable-panel-tab').filter({ hasText: 'Communication' }).click();

            // The discussion section loads the newest page and scrolls to the bottom, so the newest post is shown.
            await courseCommunication.checkDiscussionPost(newestPost.id!, 'Newest discussion infinite scroll message');

            // The oldest post sits on the earliest page.
            await scrollUpUntilShown(
                courseCommunication.getDiscussionPost(oldestPost.id!),
                () => courseCommunication.getRenderedDiscussionPostCount(),
                () => courseCommunication.scrollDiscussionToTop(),
            );
            await courseCommunication.checkDiscussionPost(oldestPost.id!, 'Oldest discussion infinite scroll message');
        });
    });

    test.describe('Infinite scroll in course-wide search', () => {
        let oldestPost: Post;
        // A unique token placed in every seeded message so the search returns exactly this set of three pages.
        const searchToken = 'infscroll' + generateUUID().slice(0, 8);
        const messagesToSeed = 120;

        test.beforeEach('Create a channel with three pages of searchable messages', async ({ login, communicationAPIRequests }) => {
            await login(admin);
            const channelName = 'cws-' + generateUUID().slice(0, 8);
            const channel = await communicationAPIRequests.createCourseMessageChannel(writeCourse, channelName, 'Course-wide search channel', false, true);
            await communicationAPIRequests.joinUserIntoChannel(writeCourse, channel.id!, studentOne);

            // Seed as the student who will search, so the messages are part of their conversations and already read.
            await login(studentOne);
            oldestPost = await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', `${searchToken} oldest message`);
            const fillerCount = messagesToSeed - 2;
            for (let batchStart = 0; batchStart < fillerCount; batchStart += 20) {
                await Promise.all(
                    Array.from({ length: Math.min(20, fillerCount - batchStart) }, (_, index) =>
                        communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', `${searchToken} filler message ${batchStart + index + 1}`),
                    ),
                );
            }
            await communicationAPIRequests.createCourseMessage(writeCourse, channel.id!, 'channel', `${searchToken} newest message`);
            await communicationAPIRequests.markConversationAsRead(writeCourse.id, channel.id!);
        });

        test('Scrolling up repeatedly chain-loads earlier pages of course-wide search results', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${writeCourse.id}/communication`);
            await courseMessages.acceptCodeOfConductButton();

            // Search the whole course for the unique token; the first page of matching results renders.
            await courseMessages.searchCourseWide(searchToken);
            await expect.poll(() => courseMessages.getRenderedSearchResultCount(), { timeout: 30000 }).toBeGreaterThan(0);

            // The oldest match sits on the last result page.
            await scrollUpUntilShown(
                courseMessages.getSinglePost(oldestPost.id!),
                () => courseMessages.getRenderedSearchResultCount(),
                () => courseMessages.scrollMessagesToTop(),
            );
            await courseMessages.checkMessage(oldestPost.id!, `${searchToken} oldest message`);
        });
    });
});

/**
 * Scrolls to the top until the oldest posting is rendered. Every scroll has to load one more page, which shows as more postings: the paging once
 * stopped after the first older page. How many pages the view loads by itself at the start differs, so their number is not checked.
 */
async function scrollUpUntilShown(oldest: Locator, countRendered: () => Promise<number>, scrollToTop: () => Promise<void>) {
    while ((await oldest.count()) === 0) {
        const renderedBefore = await countRendered();
        await expect(async () => {
            await scrollToTop();
            await expect.poll(async () => (await countRendered()) > renderedBefore || (await oldest.count()) > 0, { timeout: 5_000 }).toBe(true);
        }).toPass({ timeout: 20_000 });
    }
    await expect(oldest).toHaveCount(1);
}

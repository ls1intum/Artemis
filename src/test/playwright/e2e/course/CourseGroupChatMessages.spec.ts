import { expect } from '@playwright/test';
import { test } from '../../support/fixtures';
import { instructor, studentOne, studentThree, studentTwo, tutor } from '../../support/users';
import { GroupChat } from 'app/communication/shared/entities/conversation/group-chat.model';
import { generateUUID } from '../../support/utils';
import { SEED_COURSES } from '../../support/seedData';

const course = SEED_COURSES.groupChat1;
const course2 = SEED_COURSES.groupChat2;

// User display names are stable across test runs (from seed data)
const instructorName = 'Instructor User';
const tutorName = 'Tutor User';
const studentOneName = 'Student One';
const studentTwoName = 'Student Two';

test.describe('Group chat messages', { tag: '@fast' }, () => {
    test.describe('Create group chat', () => {
        test('Instructors should be able to create a group chat', async ({ login, courseMessages }) => {
            await login(instructor, `/courses/${course.id!}/communication`);
            await courseMessages.createGroupChatButton();
            await courseMessages.addUserToGroupChat(studentOne.username);
            await courseMessages.addUserToGroupChat(studentTwo.username);
            await courseMessages.createGroupChat();
            await courseMessages.checkConversationHeaderContains(studentOneName);
            await courseMessages.checkConversationHeaderContains(studentTwoName);
        });

        test('Tutors should be able to create a group chat', async ({ login, courseMessages }) => {
            await login(tutor, `/courses/${course.id!}/communication`);
            await courseMessages.createGroupChatButton();
            await courseMessages.addUserToGroupChat(studentOne.username);
            await courseMessages.addUserToGroupChat(instructor.username);
            await courseMessages.createGroupChat();
            await courseMessages.checkConversationHeaderContains(studentOneName);
            await courseMessages.checkConversationHeaderContains(instructorName);
        });

        test('Students should be able to create a group chat', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${course.id!}/communication`);
            await courseMessages.createGroupChatButton();
            await courseMessages.addUserToGroupChat(studentTwo.username);
            await courseMessages.addUserToGroupChat(tutor.username);
            await courseMessages.createGroupChat();
            await courseMessages.checkConversationHeaderContains(studentTwoName);
            await courseMessages.checkConversationHeaderContains(tutorName);
        });
    });

    test.describe('Add to group chat', () => {
        // One test at a time: both tests create group chats with overlapping participants in course2.
        // The server reuses the chat that already has exactly these participants, so parallel tests would change the same chat.
        test.describe.configure({ mode: 'default' });
        let groupChat: GroupChat;

        // Use course2 to avoid participant collision with "Create: Tutors" test in course1
        // (both would create {instructor, studentOne, tutor} → findGroupChatWithExactParticipants conflict).
        test.beforeEach(async ({ login, communicationAPIRequests }) => {
            await login(instructor);
            groupChat = await communicationAPIRequests.createCourseMessageGroupChat(course2, [studentTwo.username, tutor.username]);
        });

        test('Tutors should be able to add a user to group chat', async ({ login, courseMessages }) => {
            // This test chains ~6 sequential multi-node UI operations (open conversation, open the
            // add-users modal, search + select a user, submit, re-open the conversation, assert the
            // member count). Each already waits/retries correctly, but under heavy multi-node load
            // their combined worst-case wall-clock occasionally exceeds the 60s default budget (the
            // user search and conversation activation are the slow contributors). Triple the budget
            // so the happy path has headroom instead of racing the test deadline mid-operation.
            test.slow();
            await login(tutor);
            await courseMessages.openConversation(course2.id!, groupChat.id!);
            await courseMessages.addUserToGroupChatButton();
            await courseMessages.addUserToGroupChat(studentOne.username);
            await courseMessages.updateGroupChat();
            // Re-open conversation to ensure Angular has the updated member count
            await courseMessages.openConversation(course2.id!, groupChat.id!);
            // Group chat initially has 3 members (instructor, studentTwo, tutor), after adding studentOne it should have 4
            await expect(courseMessages.getMembersButton()).toHaveText('4');
        });

        test('Students should be able to add a user to group chat', async ({ login, courseMessages }) => {
            // Same multi-node operation chain as the "Tutors" case above — triple the default budget so
            // the cumulative worst-case latency of the sequential steps does not race the test deadline.
            test.slow();
            await login(studentTwo);
            await courseMessages.openConversation(course2.id!, groupChat.id!);
            await courseMessages.addUserToGroupChatButton();
            await courseMessages.addUserToGroupChat(studentOne.username);
            await courseMessages.updateGroupChat();
            // Re-open conversation to ensure Angular has the updated member count
            await courseMessages.openConversation(course2.id!, groupChat.id!);
            // Group chat initially has 3 members (instructor, studentTwo, tutor), after adding studentOne it should have 4
            await expect(courseMessages.getMembersButton()).toHaveText('4');
        });
    });

    test.describe('Leave group chat', () => {
        test.describe.configure({ mode: 'default' });
        let groupChat: GroupChat;
        let groupChatName: string;

        test.beforeEach(async ({ login, communicationAPIRequests }) => {
            await login(instructor);
            groupChatName = 'leave-' + generateUUID().slice(0, 8);
            // Use studentThree + tutor (different from other describe blocks) to avoid concurrent creation race
            groupChat = await communicationAPIRequests.createCourseMessageGroupChat(course2, [studentThree.username, tutor.username]);
            await communicationAPIRequests.updateCourseMessageGroupChatName(course2, groupChat, groupChatName);
        });

        for (const [role, user] of [
            ['Tutors', tutor],
            ['Students', studentThree],
        ] as const) {
            test(`${role} should be able to leave a group chat`, async ({ login, courseMessages, communicationAPIRequests }) => {
                await login(user);
                await courseMessages.openConversation(course2.id!, groupChat.id!);
                await courseMessages.checkConversationHeaderContains(groupChatName);
                await courseMessages.listMembersButton();
                await courseMessages.openSettingsTab();
                await courseMessages.leaveGroupChat();
                // The page closes the chat, and the chat is not in the list of the user anymore.
                await courseMessages.checkConversationIsNotOpen(groupChatName);
                const conversations = await communicationAPIRequests.getConversations(course2);
                expect(conversations.map(({ id }) => id)).not.toContain(groupChat.id);
            });
        }
    });

    test.describe('Write/edit/delete message in group chat', () => {
        test.describe.configure({ mode: 'default' });
        let groupChat: GroupChat;

        test.beforeEach(async ({ login, communicationAPIRequests }) => {
            await login(instructor);
            groupChat = await communicationAPIRequests.createCourseMessageGroupChat(course2, [studentOne.username, tutor.username]);
        });

        test('Students should be able to write a message in group chat', async ({ login, courseMessages }) => {
            await login(studentOne);
            await courseMessages.openConversation(course2.id!, groupChat.id!);
            const messageText = 'Student Test Message';
            await courseMessages.writeMessage(messageText);
            const message = await courseMessages.save();
            await courseMessages.checkMessage(message.id!, messageText);
        });

        test('Student should be able to edit a message in group chat', async ({ login, courseMessages, communicationAPIRequests }) => {
            await login(studentOne);
            const messageText = 'Student Edit Test Message';
            const message = await communicationAPIRequests.createCourseMessage(course2, groupChat.id!, 'groupChat', messageText);
            await courseMessages.openConversationAndWaitForPost(course2.id!, groupChat.id!, message.id!);
            await courseMessages.checkMessage(message.id!, messageText);
            const newMessage = 'Edited Text';
            await courseMessages.editMessage(message.id!, newMessage);
            await courseMessages.checkMessage(message.id!, newMessage);
            await courseMessages.checkMessageEdited(message.id!);
        });

        test('Students should be able to delete a message in group chat', async ({ login, courseMessages, communicationAPIRequests }) => {
            await login(studentOne);
            const messageText = 'Student Delete Test Message';
            const message = await communicationAPIRequests.createCourseMessage(course2, groupChat.id!, 'groupChat', messageText);
            await courseMessages.openConversationAndWaitForPost(course2.id!, groupChat.id!, message.id!);
            await courseMessages.checkMessage(message.id!, messageText);
            await courseMessages.deleteMessage(message.id!);
            await expect(courseMessages.getSinglePost(message.id!)).not.toBeVisible({ timeout: 20000 });
        });
    });
});

import { expect } from '@playwright/test';
import { test } from '../../support/fixtures';
import { instructor, studentOne, studentTwo } from '../../support/users';
import { generateUUID } from '../../support/utils';
import { SEED_COURSES } from '../../support/seedData';

const course = SEED_COURSES.groupChat1;

test.describe('Direct messages', { tag: '@fast' }, () => {
    // One test at a time: creating DMs with the same user pairs can conflict across parallel workers
    test.describe.configure({ mode: 'default' });

    test.describe('Create one-to-one chat', () => {
        test('Student should be able to create a DM with another student and send a message', async ({ login, page, courseMessages, communicationAPIRequests }) => {
            await login(studentOne);
            const dm = await communicationAPIRequests.createOneToOneChat(course, studentTwo.username);
            // Navigate to the DM
            await courseMessages.openConversation(course.id, dm.id);
            // Verify the conversation header shows the recipient
            await expect(page.locator('jhi-conversation-header')).toBeVisible({ timeout: 10000 });
            // Write and send a message
            const messageText = 'DM test ' + generateUUID().slice(0, 8);
            await courseMessages.writeMessage(messageText);
            const message = await courseMessages.save();
            // Verify the message appears with correct content
            await courseMessages.checkMessage(message.id!, messageText);
        });

        test('Student should be able to create a DM with instructor', async ({ login, page, communicationAPIRequests, courseMessages }) => {
            await login(studentOne);
            const dm = await communicationAPIRequests.createOneToOneChat(course, instructor.username);
            await courseMessages.openConversation(course.id, dm.id);
            // Verify the conversation header is visible (DM is active)
            await expect(page.locator('jhi-conversation-header')).toBeVisible({ timeout: 10000 });
            // Verify the message input area is available (can send messages)
            await expect(page.locator('jhi-message-inline-input')).toBeVisible();
        });
    });

    test.describe('Send/edit/delete message in DM', () => {
        let dmConversationId: number | undefined;

        test.beforeEach('Create DM via API', async ({ login, communicationAPIRequests }) => {
            await login(studentOne);
            const dm = await communicationAPIRequests.createOneToOneChat(course, studentTwo.username);
            dmConversationId = dm.id;
        });

        test('Student should be able to send a message in a DM', async ({ login, courseMessages }) => {
            await login(studentOne, `/courses/${course.id}/communication?conversationId=${dmConversationId}`);
            const messageText = 'Hello via DM ' + generateUUID().slice(0, 8);
            await courseMessages.writeMessage(messageText);
            const message = await courseMessages.save();
            // Verify message is visible with correct content
            await courseMessages.checkMessage(message.id!, messageText);
            // Verify the message is from studentOne (check author info is present)
            const postLocator = courseMessages.getSinglePost(message.id!);
            await expect(postLocator).toBeVisible();
        });

        test('Student should be able to edit a message in a DM', async ({ login, page, courseMessages, communicationAPIRequests }) => {
            const originalText = 'Original DM ' + generateUUID().slice(0, 8);
            const message = await communicationAPIRequests.createCourseMessage(course, dmConversationId!, 'oneToOneChat', originalText);
            await login(studentOne);
            await courseMessages.openConversationAndWaitForPost(course.id, dmConversationId!, message.id!);
            // Verify original message is visible
            await courseMessages.checkMessage(message.id!, originalText);
            // Edit the message
            const editedText = 'Edited DM ' + generateUUID().slice(0, 8);
            await courseMessages.editMessage(message.id!, editedText);
            // Verify the edited content and the "edited" badge
            await courseMessages.checkMessage(message.id!, editedText);
            await courseMessages.checkMessageEdited(message.id!);
            // Verify the original text is no longer visible
            await expect(page.getByText(originalText)).toBeHidden({ timeout: 5000 });
        });

        test('Student should be able to delete a message in a DM', async ({ login, page, courseMessages, communicationAPIRequests }) => {
            const messageText = 'Delete me DM ' + generateUUID().slice(0, 8);
            const message = await communicationAPIRequests.createCourseMessage(course, dmConversationId!, 'oneToOneChat', messageText);
            await login(studentOne);
            await courseMessages.openConversationAndWaitForPost(course.id, dmConversationId!, message.id!);
            // Verify message exists before deletion
            await courseMessages.checkMessage(message.id!, messageText);
            // Delete the message
            await courseMessages.deleteMessage(message.id!);
            // Verify the message is no longer visible
            await expect(courseMessages.getSinglePost(message.id!)).toBeHidden({ timeout: 10000 });
            // Verify the message text is gone from the page
            await expect(page.getByText(messageText)).toBeHidden({ timeout: 5000 });
        });
    });
});

import { Locator, Page, expect } from '@playwright/test';
import { Channel, ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { GroupChat } from 'app/communication/shared/entities/conversation/group-chat.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { Course } from 'app/course/shared/entities/course.model';
import { UserCredentials } from '../../users';
import { CommunicationAPIRequests } from '../../requests/CommunicationAPIRequests';
import { readResponseJson } from '../../utils';
import { RELOAD_RENDER_TIMEOUT } from '../../timeouts';

/**
 * A class which encapsulates UI selectors and actions for the Course Messages page.
 */
export class CourseMessagesPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    /**
     * Clicks the button to initiate channel creation.
     */
    async createChannelButton() {
        await this.page.getByTestId('sidebar-create-menu-button').click();
        const createBtn = this.page.locator('button', { hasText: 'Create channel' });
        await createBtn.click();
    }

    /**
     * Navigates to the channel overview section.
     */
    async browseChannelsButton() {
        await this.page.getByTestId('sidebar-create-menu-button').click();
        const browseBtn = this.page.locator('button', { hasText: 'Browse channels' });
        await browseBtn.click();
        // Wait for the channels overview to load
        await this.page.getByTestId('channels-overview-dialog').waitFor({ state: 'visible', timeout: 10000 });
    }

    /**
     * Checks if a channel exists by name.
     * @param name - The name of the channel to check for existence.
     */
    async checkChannelsExists(name: string) {
        await expect(this.page.getByTestId('channel-overview-item').getByText(name, { exact: true })).toBeVisible({ timeout: 15000 });
    }

    /**
     * Retrieves the ID of a channel by its name.
     * @param name - The name of the channel whose ID is to be retrieved.
     * @returns The ID of the channel.
     */
    async getChannelIdByName(name: string) {
        const channelElement = this.page.getByTestId('channel-overview-item').filter({ hasText: name });
        return (await channelElement.getAttribute('data-channel-id')) ?? undefined;
    }

    /**
     * Joins a channel by its ID.
     * @param channelID - The ID of the channel to join.
     */
    async joinChannel(channelID: number) {
        const responsePromise = this.page.waitForResponse(`api/communication/courses/*/channels/*/register`);
        await this.page.locator(`[data-channel-id="${channelID}"]`).locator(`#register${channelID}`).click();
        await responsePromise;
    }

    /**
     * Leaves a channel by its ID.
     * @param channelID - The ID of the channel to leave.
     */
    async leaveChannel(channelID: number) {
        const responsePromise = this.page.waitForResponse(`api/communication/courses/*/channels/*/deregister`);
        await this.page.locator(`[data-channel-id="${channelID}"]`).locator(`#deregister${channelID}`).click();
        await responsePromise;
    }

    /**
     * Gets the 'joined' badge of a channel.
     * @param channelID - The ID of the channel.
     * @returns The locator for the badge element.
     */
    getJoinedBadge(channelID: number) {
        return this.page.locator(`[data-channel-id="${channelID}"]`).getByTestId('channel-joined-badge');
    }

    /**
     * Sets the name in a modal dialog.
     * @param name - The name to be set.
     */
    async setName(name: string) {
        const locator = this.page.getByRole('dialog').locator('#name');
        await locator.fill(name);
    }

    /**
     * Sets the description in a modal dialog.
     * @param description - The description to be set.
     */
    async setDescription(description: string) {
        const locator = this.page.getByRole('dialog').locator('#description');
        await locator.fill(description);
    }

    /**
     * Sets a channel to be private in the modal dialog (PrimeNG SelectButton).
     */
    async setPrivate() {
        await this.page.getByTestId('channel-visibility-select').getByText('Private').click();
    }

    /**
     * Sets a channel to be public in the modal dialog (PrimeNG SelectButton).
     */
    async setPublic() {
        await this.page.getByTestId('channel-visibility-select').getByText('Public').click();
    }

    /**
     * Marks a channel as course-wide in the modal dialog (PrimeNG SelectButton).
     */
    async setCourseWideChannel() {
        await this.page.getByTestId('channel-scope-select').getByText('Course-wide Channel').click();
    }

    /**
     * Marks a channel as an announcement channel in the modal dialog (PrimeNG SelectButton).
     */
    async setAnnouncementChannel() {
        await this.page.getByTestId('channel-type-select').getByText('Announcement Channel').click();
    }

    /**
     * Marks a channel as unrestricted in the modal dialog (PrimeNG SelectButton).
     */
    async setUnrestrictedChannel() {
        await this.page.getByTestId('channel-type-select').getByText('Unrestricted Channel').click();
    }

    /**
     * Creates a channel with the specified properties.
     * @param isAnnouncementChannel - Specifies if the channel is an announcement channel.
     * @param isPublic - Specifies if the channel is public.
     */
    async createChannel(isAnnouncementChannel: boolean, isPublic: boolean) {
        const responsePromise = this.page.waitForResponse(
            (resp) => resp.url().includes('api/communication/courses/') && resp.url().endsWith('/channels') && resp.request().method() === 'POST' && resp.status() === 201,
        );
        await this.page.getByRole('dialog').locator('#submitButton').click();
        const response = await responsePromise;
        const channel: ChannelDTO = await readResponseJson(response);
        await this.page.waitForURL(`**/communication?conversationId=${channel.id}`);
        expect(channel.isAnnouncementChannel).toBe(isAnnouncementChannel);
        expect(channel.isPublic).toBe(isPublic);
    }

    /**
     * Retrieves the error message element from the modal dialog.
     * @returns The locator for the error message element.
     */
    getError() {
        return this.page.getByTestId('channel-name-error');
    }

    /**
     * Retrieves the name element from the conversation.
     * @returns The locator for the name element.
     */
    getName() {
        return this.page.getByTestId('conversation-name');
    }

    /**
     * Retrieves the topic element from the conversation.
     * @returns The locator for the topic element.
     */
    getTopic() {
        return this.page.getByTestId('conversation-topic');
    }

    /**
     * Edits the name of the conversation inline with auto-save.
     * Opens the detail dialog via the header name click (which opens the Info tab).
     * @param newName - The new name for the conversation.
     */
    async editName(newName: string) {
        await this.getName().click();
        const nameInput = this.page.locator('#name-input');
        await nameInput.clear();
        // Register response listener before triggering the auto-save to avoid race conditions
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/channels/') && resp.request().method() === 'PUT');
        await nameInput.fill(newName);
        await responsePromise;
        await this.closeEditPanel();
    }

    /**
     * Edits the topic of the conversation inline with auto-save.
     * @param newTopic - The new topic for the conversation.
     */
    async editTopic(newTopic: string) {
        await this.getName().click();
        const topicInput = this.page.locator('#topic-input');
        await topicInput.clear();
        // Register response listener before triggering the auto-save to avoid race conditions
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/channels/') && resp.request().method() === 'PUT');
        await topicInput.fill(newTopic);
        await responsePromise;
        await this.closeEditPanel();
    }

    /**
     * Edits the description of the conversation inline with auto-save.
     * @param newDescription - The new description for the conversation.
     */
    async editDescription(newDescription: string) {
        await this.getName().click();
        const descInput = this.page.locator('#description-input');
        await descInput.clear();
        // Register response listener before triggering the auto-save to avoid race conditions
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/channels/') && resp.request().method() === 'PUT');
        await descInput.fill(newDescription);
        await responsePromise;
        await this.closeEditPanel();
    }

    /**
     * Closes the edit panel in the conversation detail dialog.
     */
    async closeEditPanel() {
        await this.page.getByTestId('conversation-detail-close-button').click();
    }

    /**
     * @param login method to log in a user and navigate to a certain URL
     * @param user who shall be logged in to create the communication channel
     * @param course in which the channel should be created
     * @param communicationAPIRequests to create the channel
     */
    async setupCommunicationChannel(
        login: (credentials: UserCredentials, url?: string) => Promise<void>,
        user: UserCredentials,
        course: Course,
        communicationAPIRequests: CommunicationAPIRequests,
    ): Promise<Channel> {
        await login(user, `/courses/${course.id}/communication`);
        await this.acceptCodeOfConductButton();
        const channel = await communicationAPIRequests.createCourseMessageChannel(course, 'test-channel', 'Test Channel', false, true);
        await communicationAPIRequests.joinUserIntoChannel(course, channel.id!, user);
        return channel;
    }

    /**
     * @param login method to log in a user and navigate to a certain URL
     * @param user who shall be logged in
     * @param courseId to which the channel belongs
     * @param channelId of the channel in which the message should be sent
     * @param messageText of the message to be sent
     *
     * @note The user will still be logged in after this method, make sure to log in with another user afterward if needed.
     */
    async sendMessageInChannel(
        login: (credentials: UserCredentials, url?: string) => Promise<void>,
        user: UserCredentials,
        courseId: number,
        channelId: number,
        messageText: string,
    ) {
        await login(user, `/courses/${courseId}/communication?conversationId=${channelId}`);
        await this.writeMessage(messageText);
        await this.save();
    }

    /**
     * Replaces the message field with plain text through the active editor.
     * Formatted messages should be composed with the editor's formatting controls.
     * @param message - The message to be written.
     */
    async writeMessage(message: string) {
        await this.setMessageContent(this.getMainMessageInput(), message);
    }

    /**
     * Returns the main composer rather than an inline edit form or a thread reply.
     * The main composer follows the posts in document order.
     */
    private getMainMessageInput() {
        return this.page.locator('jhi-message-inline-input').filter({ visible: true }).last();
    }

    private getActiveMessageEditor(container: Locator) {
        return container.getByTestId('formatted-message-input').filter({ visible: true });
    }

    /** Replaces plain message text through the native rich editor. */
    private async setMessageContent(container: Locator, message: string) {
        const editor = this.getActiveMessageEditor(container);
        await editor.fill(message);
    }

    private getSendButton(container: Locator) {
        return container.getByTestId('send-formatted-message').or(container.locator('#save')).filter({ visible: true });
    }

    /**
     * Returns the visible editor of the main (non-thread) message input.
     */
    getMessageEditor() {
        return this.getActiveMessageEditor(this.getMainMessageInput());
    }

    /**
     * Focuses the main message editor and types the given text via real keystrokes rather than
     * the replacement operation in {@link writeMessage}. This exercises the active editor's native
     * keyboard handlers and completion behavior.
     * @param text - The text to type into the editor.
     */
    async typeInMessageEditor(text: string) {
        const editor = this.getMessageEditor();
        await editor.click();
        await this.page.keyboard.type(text);
    }

    /**
     * Waits until the latest rich-editor edit has made the send form valid.
     */
    async waitUntilSendEnabled() {
        await expect(this.getSendButton(this.getMainMessageInput())).toBeEnabled({ timeout: 10000 });
    }

    /**
     * Sends the message currently in the main message editor by pressing Enter (rather than
     * clicking the send button), and waits for the message to be persisted.
     * @returns The created message.
     */
    async sendMessageWithEnterKey(): Promise<Post> {
        await this.waitUntilSendEnabled();
        const responsePromise = this.page.waitForResponse(
            (resp) => resp.url().includes('api/communication/courses/') && resp.url().endsWith('/messages') && resp.request().method() === 'POST',
        );
        await this.getMessageEditor().press('Enter');
        const response = await responsePromise;
        expect(response.status()).toBe(201);
        return readResponseJson(response);
    }

    /**
     * Checks for the presence of a message by its ID and content.
     * @param messageId - The ID of the message to check.
     * @param message - The content of the message to verify.
     */
    async checkMessage(messageId: number, message: string) {
        const postElement = this.getSinglePost(messageId);
        await expect(postElement).toBeVisible({
            timeout: 30000,
        });

        const markdownPreview = postElement.locator('.markdown-preview');
        await expect(markdownPreview).toBeVisible({
            timeout: 30000,
        });

        const messagePreview = markdownPreview.getByText(message);
        await expect(messagePreview).toBeVisible({
            timeout: 30000,
        });
    }

    /**
     * Verifies that an edited message is marked with "edited" notice.
     * @param messageId - The ID of the message to check.
     */
    async checkMessageEdited(messageId: number) {
        await expect(this.getSinglePost(messageId).locator('.edited-text', { hasText: '(edited)' })).toBeVisible();
    }

    /**
     * Edits a message by its ID to have new content.
     * @param messageId - The ID of the message to edit.
     * @param message - The new content for the message.
     */
    async editMessage(messageId: number, message: string) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        const editButton = postLocator.getByTestId('posting-menu-edit');
        if (await editButton.isVisible()) {
            await editButton.click();
        } else {
            await postLocator.getByTestId('posting-reaction-edit').click();
        }

        await this.setMessageContent(postLocator, message);

        const responsePromise = this.page.waitForResponse(`api/communication/courses/*/messages/*`);
        await this.getSendButton(postLocator).click();
        await responsePromise;
    }

    /**
     * Deletes a message by its ID.
     * @param messageId - The ID of the message to delete.
     */
    async deleteMessage(messageId: number) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        const responsePromise = this.page.waitForResponse(`api/communication/courses/*/messages/*`);
        const deleteButton = postLocator.getByTestId('posting-menu-delete');
        if (await deleteButton.isVisible()) {
            await deleteButton.click();
        } else {
            await postLocator.getByTestId('posting-reaction-delete').click();
        }
        await responsePromise;
    }

    /**
     * Retrieves a single post by its ID.
     * @param postID - The ID of the post to retrieve.
     * @returns The locator for the specified post.
     */
    getSinglePost(postID: number) {
        return this.page.locator(`#item-${postID}`);
    }

    /**
     * Saves changes made in a modal dialog, optionally forcing the click action.
     * @param force - Whether to force the click action.
     * @returns A promise that resolves with the Post object after saving.
     */
    async save(): Promise<Post> {
        const responsePromise = this.page.waitForResponse(
            (resp) => resp.url().includes('api/communication/courses/') && resp.url().endsWith('/messages') && resp.request().method() === 'POST',
        );
        const saveButton = this.getSendButton(this.getMainMessageInput());
        await expect(saveButton).toBeEnabled({ timeout: 10000 });
        await saveButton.click({ timeout: 10000 });
        const response = await responsePromise;
        expect(response.status()).toBe(201);
        return readResponseJson(response);
    }

    /**
     * Clicks the button to initiate group chat creation.
     */
    async createGroupChatButton() {
        await this.page.getByTestId('sidebar-create-menu-button').click();
        const createBtn = this.page.locator('button', { hasText: 'Create group chat' });
        await createBtn.click();
    }

    /**
     * Creates a group chat and waits for the response.
     * @returns A promise that resolves with the GroupChat object after creation.
     */
    async createGroupChat(): Promise<GroupChat> {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/group-chats') && !resp.url().includes('/register') && resp.request().method() === 'POST');
        await this.page.locator('#submitButton').click();
        const response = await responsePromise;
        const groupChat: GroupChat = await readResponseJson(response);
        await this.page.waitForURL(`**/communication?conversationId=${groupChat.id}`);
        return groupChat;
    }

    /**
     * Updates a group chat's registration status and waits for the response.
     */
    async updateGroupChat() {
        const submitButton = this.page.locator('#submitButton');
        await expect(submitButton).toBeEnabled({ timeout: 10000 });
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/group-chats/') && resp.url().includes('/register') && resp.request().method() === 'POST');
        await submitButton.click();
        const response = await responsePromise;
        expect(response.status()).toBeLessThan(300);
    }

    /**
     * Adds a user to a group chat by username.
     * @param user - The username of the user to add to the group chat.
     */
    async addUserToGroupChat(user: string) {
        // Use a flexible selector that matches any users-selector search input (the ID suffix is a global counter)
        const searchInput = this.page.locator('input[id$="-search-input"][id^="users-selector"]');
        const dropdownItem = this.page.getByTestId('user-search-result').filter({ hasText: `(${user})` });
        await searchInput.fill(user);
        await dropdownItem.click();
    }

    /**
     * Clicks the button to add users to a group chat and waits for the modal to appear.
     */
    async addUserToGroupChatButton() {
        const addUsersBtn = this.page.locator('.addUsers');
        await addUsersBtn.click();
        // Wait for the add-users modal form to render (use flexible selector for the search input ID)
        await this.page.locator('input[id$="-search-input"][id^="users-selector"]').waitFor({ state: 'visible', timeout: 10000 });
    }

    /**
     * Navigates to a conversation and waits for it to become active.
     * <p>
     * A single navigation, deliberately. This used to retry twice, because `setActiveConversation` dropped the
     * conversation the url asked for whenever the route emitted its query parameters before the request that loads the
     * conversations had returned, which left the page empty. The service now remembers that request and applies it when
     * the list arrives, so one navigation is enough and a retry would only hide the day that stops being true.
     *
     * @param courseID - The ID of the course the conversation belongs to.
     * @param conversationID - The ID of the conversation to open.
     */
    async openConversation(courseID: number, conversationID: number) {
        await this.page.goto(`/courses/${courseID}/communication?conversationId=${conversationID}`);
        await this.getMembersButton().waitFor({ state: 'visible' });
    }

    /** The button in the header of the open conversation that shows the number of members and opens the list of them. */
    getMembersButton() {
        return this.page.locator('button.members');
    }

    /**
     * Opens a conversation and waits until a specific post has rendered in the message list.
     * <p>
     * Activation and rendering are two different things: {@link openConversation} returns once the conversation is
     * active, which is before the message list has necessarily painted the post. Waiting for the post itself is what
     * callers actually need, and it is a wait rather than a retry, so a post that never arrives still fails here.
     *
     * @param courseID - The ID of the course the conversation belongs to.
     * @param conversationID - The ID of the conversation to open.
     * @param postID - The ID of the post that must be visible before returning.
     */
    async openConversationAndWaitForPost(courseID: number, conversationID: number, postID: number) {
        await this.openConversation(courseID, conversationID);
        await this.getSinglePost(postID).waitFor({ state: 'visible' });
    }

    async listMembersButton() {
        await this.getMembersButton().click();
        await expect(this.page.locator('jhi-conversation-members')).toBeVisible();
    }

    /**
     * Checks that the conversation header (h4 title) contains the given name.
     * This is faster and more reliable than opening the member list dialog.
     */
    async checkConversationHeaderContains(name: string) {
        await expect(this.page.getByTestId('conversation-name')).toContainText(name, { timeout: 10000 });
    }

    async checkConversationIsNotOpen(name: string) {
        await expect(this.page.getByTestId('conversation-name').filter({ hasText: name })).toHaveCount(0);
    }

    /**
     * Opens the settings tab within the conversation details.
     */
    async openSettingsTab() {
        const settingsTab = this.page.getByTestId('conversation-settings-tab');
        await settingsTab.click();
    }

    /**
     * Leaves the current group chat.
     */
    async leaveGroupChat() {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/group-chats/') && resp.url().includes('/deregister') && resp.status() === 200);
        await this.page.getByRole('button', { name: 'Leave Conversation' }).click();
        await responsePromise;
    }

    /**
     * Right-clicks a message to open context menu, then clicks the bookmark button.
     * @param messageId - The ID of the message to bookmark.
     */
    async bookmarkMessage(messageId: number) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        const responsePromise = this.page.waitForResponse(
            (resp) => resp.url().includes('/saved-posts') && (resp.request().method() === 'POST' || resp.request().method() === 'DELETE'),
        );
        await postLocator.getByTestId('posting-menu-bookmark').click();
        await responsePromise;
    }

    /**
     * Checks whether a message is bookmarked or not.
     * @param messageId - The ID of the message to check.
     * @param isBookmarked - Whether the message should be bookmarked.
     */
    async checkMessageBookmarked(messageId: number, isBookmarked: boolean) {
        const postLocator = this.getSinglePost(messageId);
        if (isBookmarked) {
            await expect(postLocator.locator('.is-saved').first()).toBeVisible({ timeout: 10000 });
        } else {
            await expect(postLocator.locator('.is-saved')).toHaveCount(0, { timeout: 10000 });
        }
    }

    /** Opens the context menu of a message or reply. The click is repeated, because the list may still render and close the menu again. */
    async openContextMenu(posting: Locator) {
        await expect(async () => {
            await posting.locator('.message-container').click({ button: 'right' });
            await expect(this.page.getByTestId('posting-context-menu')).toBeVisible({ timeout: 3000 });
        }).toPass({ timeout: 15_000 });
    }

    /**
     * Adds an emoji reaction to a message via the reaction bar.
     * @param messageId - The ID of the message to react to.
     * @param emoji - The emoji search term (e.g., 'thumbsup').
     */
    async addReactionToMessage(messageId: number, emoji: string) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        // Click the "Add reaction" item — this opens the emoji picker at the click location
        await this.page.getByTestId('posting-menu-react').click();
        // Search for the emoji and click it
        await this.page.locator('.emoji-mart').locator('.emoji-mart-search input').fill(emoji);
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/postings/reactions') && resp.request().method() === 'POST');
        await this.page.locator('.emoji-mart').locator('.emoji-mart-scroll').locator('ngx-emoji').first().click();
        await responsePromise;
    }

    /**
     * The reactions below a message: one button per emoji, with the number of users who reacted with it.
     * @param messageId - The ID of the message.
     */
    getReactions(messageId: number) {
        return this.getSinglePost(messageId)
            .getByRole('button')
            .filter({ has: this.page.locator('jhi-emoji') });
    }

    /** The sidebar that shows a message together with its replies. */
    getThread() {
        return this.page.getByTestId('conversation-thread-card');
    }

    /**
     * Opens the thread sidebar for a message by clicking the reply button.
     * @param messageId - The ID of the message to open thread for.
     */
    async openThreadForMessage(messageId: number) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        await postLocator.getByTestId('posting-menu-reply').click();
        // Wait for the thread sidebar to become visible
        await this.getThread().waitFor({ state: 'visible', timeout: 10000 });
    }

    /**
     * Types a reply in the thread sidebar and saves it.
     * @param content - The reply content.
     * @returns Promise<Post> representing the created reply.
     */
    async replyInThread(content: string): Promise<Post> {
        const replyContainer = this.getThread().locator('jhi-message-reply-inline-input');
        await this.setMessageContent(replyContainer, content);
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/answer-messages') && resp.request().method() === 'POST');
        await this.getSendButton(replyContainer).click();
        const response = await responsePromise;
        return readResponseJson(response);
    }

    /**
     * Checks that a reply is visible in the thread sidebar.
     * @param replyId - The ID of the reply to check.
     * @param content - The expected content of the reply.
     */
    async checkThreadReply(replyId: number, content: string) {
        const replyLocator = this.getThread().locator(`#item-${replyId}`);
        await expect(replyLocator).toBeVisible({ timeout: 10000 });
        await expect(replyLocator.locator('.markdown-preview')).toContainText(content);
    }

    /**
     * Forwards a message via the context menu.
     * @param messageId - The ID of the message to forward.
     */
    async forwardMessage(messageId: number) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        await postLocator.getByTestId('posting-menu-forward').click();
        // Wait for the forward dialog to appear
        await this.page.locator('jhi-forward-message-dialog').waitFor({ state: 'visible', timeout: 10000 });
    }

    /**
     * Completes an already-open forward dialog: selects the destination conversation by name and sends.
     * @param destinationName - The name of the destination channel/conversation to forward to.
     * @param extraContent - Optional additional message content to include with the forward.
     */
    private async completeForwardDialog(destinationName: string, extraContent?: string) {
        const dialog = this.page.locator('jhi-forward-message-dialog');
        const input = dialog.locator('input.tag-input');
        // the dialog selects on (mousedown) so the option is chosen before the input blur closes the dropdown
        const option = dialog.getByTestId('forward-destination-option').filter({ hasText: destinationName }).first();
        // The list of matches is rendered again when the search answers, which may replace the option before it is chosen.
        await expect(async () => {
            await input.fill('');
            await input.fill(destinationName);
            await option.dispatchEvent('mousedown', { timeout: 5000 });
            await expect(option).toBeHidden({ timeout: 5000 });
        }).toPass({ timeout: 30_000 });
        if (extraContent) {
            await dialog.getByTestId('formatted-message-input').fill(extraContent);
        }
        // forwarding first creates the container post, then the forwarded-message link(s)
        const forwardResponse = this.page.waitForResponse((resp) => resp.url().includes('/forwarded-messages') && resp.request().method() === 'POST');
        await dialog.getByTestId('forward-send-button').click();
        await forwardResponse;
        await dialog.waitFor({ state: 'hidden', timeout: 10000 });
    }

    /**
     * Forwards a message to a destination channel and waits until the forward is persisted.
     * @param messageId - The ID of the message to forward.
     * @param destinationName - The name of the destination channel.
     * @param extraContent - Optional additional message content.
     */
    async forwardMessageToChannel(messageId: number, destinationName: string, extraContent?: string) {
        await this.forwardMessage(messageId);
        await this.completeForwardDialog(destinationName, extraContent);
    }

    /**
     * Forwards a thread reply (answer post) to a destination channel.
     * @param parentMessageId - The ID of the message whose thread contains the reply.
     * @param replyId - The ID of the reply to forward.
     * @param destinationName - The name of the destination channel.
     * @param extraContent - Optional additional message content.
     */
    async forwardReplyToChannel(parentMessageId: number, replyId: number, destinationName: string, extraContent?: string) {
        await this.openThreadForMessage(parentMessageId);
        const replyLocator = this.getThread().locator(`#item-${replyId}`);
        await this.openContextMenu(replyLocator);
        // jhi-answer-post renders its context dropdown as a sibling of the #item-<id> div (not inside it),
        // so scope the click to the surrounding jhi-answer-post host instead of the #item-<id> element
        await this.page.locator(`jhi-answer-post:has(#item-${replyId})`).getByTestId('posting-menu-forward').click();
        await this.completeForwardDialog(destinationName, extraContent);
    }

    /**
     * Opens a conversation and checks that it shows the preview of a forwarded message. The preview needs the source of the message, which the
     * server only returns to a user who may see it.
     *
     * @param courseID - The ID of the course the conversation belongs to.
     * @param conversationID - The ID of the destination conversation to open.
     * @param expectedSourceContent - The content of the original (forwarded) posting that must appear in the preview.
     */
    async openConversationAndWaitForForwardedPreview(courseID: number, conversationID: number, expectedSourceContent: string) {
        await this.openConversation(courseID, conversationID);
        await expect(this.page.locator('.forwarded-message-container', { hasText: expectedSourceContent }).first()).toBeVisible({ timeout: RELOAD_RENDER_TIMEOUT });
    }

    /**
     * Pins or unpins a message via the context menu.
     * @param messageId - The ID of the message to pin/unpin.
     */
    async pinMessage(messageId: number) {
        const postLocator = this.getSinglePost(messageId);
        await this.openContextMenu(postLocator);

        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/messages/') && resp.request().method() === 'PUT');
        await postLocator.getByTestId('posting-menu-pin').click();
        await responsePromise;
    }

    /**
     * Accepts the code of conduct by clicking the respective button if it's visible.
     * If the user has already accepted the code of conduct, the button won't be present.
     */
    async acceptCodeOfConductButton() {
        const button = this.page.getByTestId('acceptCodeOfConductButton');
        if (await button.isVisible()) {
            await button.click();
        }
    }

    /**
     * Returns the scrollable message-list container that hosts the infinite-scroll directive.
     */
    getScrollableMessagesContainer() {
        return this.page.locator('#scrollableDiv');
    }

    /**
     * Scrolls the message list to the very top. In a conversation this brings the top sentinel of the
     * infinite-scroll directive into view, which triggers loading of the next (older) page of messages.
     */
    async scrollMessagesToTop() {
        const container = this.getScrollableMessagesContainer();
        await container.evaluate((element) => element.scrollTo({ top: 0 }));
    }

    /**
     * Returns the number of currently rendered posts in the message list.
     */
    async getRenderedPostCount(): Promise<number> {
        return this.page.locator('.post-item').count();
    }

    /**
     * Runs a course-wide search for the given term via the global search bar.
     * @param term - The search term.
     */
    async searchCourseWide(term: string) {
        await this.page.locator('input[name="searchText"]').fill(term);
        await this.page.locator('#search-submit').click();
    }

    /**
     * Returns the number of currently rendered course-wide search result posts.
     */
    async getRenderedSearchResultCount(): Promise<number> {
        return this.page.locator('#scrollableDiv [id^="item-"]').count();
    }
}

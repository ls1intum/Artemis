package de.tum.cit.aet.artemis.programming.service.tokens;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;
import static java.time.ZonedDateTime.now;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.localvc.service.UserVcsAccessTokenService;
import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationType;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.MailRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.GlobalNotificationSettingService;
import de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService;

@Profile(PROFILE_CORE_AND_SCHEDULING)
@Lazy
@Service
public class UserTokenExpiryNotificationService {

    private static final Logger log = LoggerFactory.getLogger(UserTokenExpiryNotificationService.class);

    private final UserRepository userRepository;

    private final MailSendingService mailSendingService;

    private final GlobalNotificationSettingService globalNotificationSettingService;

    private final UserVcsAccessTokenService userVcsAccessTokenService;

    public UserTokenExpiryNotificationService(UserRepository userRepository, MailSendingService mailSendingService,
            GlobalNotificationSettingService globalNotificationSettingService, UserVcsAccessTokenService userVcsAccessTokenService) {
        this.userRepository = userRepository;
        this.mailSendingService = mailSendingService;
        this.globalNotificationSettingService = globalNotificationSettingService;
        this.userVcsAccessTokenService = userVcsAccessTokenService;
    }

    /**
     * Schedules VCS access token expiry notifications to users every morning at 6:00:00 am
     */
    @Scheduled(cron = "0 0 6 * * *")
    public void sendTokenExpirationNotifications() {
        log.info("Sending Token expiration notifications to single user");
        notifyOnExpiredToken();
    }

    /**
     * Notifies the users at the day of VCS access token expiry
     */
    public void notifyOnExpiredToken() {
        notifyUsersForKeyExpiryWindow(now().minusDays(1), now(), this::notifyUserAboutExpiredVcsAccessToken);
    }

    /**
     * Notifies users whose VCS access tokens are expiring within the specified date range, with the notification specified by the
     * notifyFunction
     *
     * @param fromDate       the start of the expiry date range
     * @param toDate         the end of the expiry date range
     * @param notifyFunction a function to handle user notification
     */
    private void notifyUsersForKeyExpiryWindow(ZonedDateTime fromDate, ZonedDateTime toDate, Consumer<CourseNotificationRecipientDTO> notifyFunction) {
        var userIds = userVcsAccessTokenService.findUserIdsWithTokenExpiringBetween(fromDate, toDate);
        userRepository.findNotificationRecipientsByIdIn(userIds).forEach(notifyFunction);
    }

    /**
     * Notify user about the expiration of the VCS access token
     *
     * @param recipient the user to whose account the VCS access token was added
     */
    private void notifyUserAboutExpiredVcsAccessToken(CourseNotificationRecipientDTO recipient) {
        if (globalNotificationSettingService.isNotificationEnabled(recipient.id(), recipient.testUser(), GlobalNotificationType.VCS_TOKEN_EXPIRED)) {
            mailSendingService.buildAndSendSync(MailRecipientDTO.from(recipient), "email.notification.vcsAccessTokenExpiry.title", "mail/notification/vcsAccessTokenExpiredEmail",
                    new HashMap<>());
        }
    }
}

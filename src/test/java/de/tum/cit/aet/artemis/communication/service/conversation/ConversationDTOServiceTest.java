package de.tum.cit.aet.artemis.communication.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo;
import de.tum.cit.aet.artemis.communication.dto.UserConversationInfo;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.ChannelAuthorizationService;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationParticipantTestRepository;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;

class ConversationDTOServiceTest {

    @Test
    void channelListKeepsParticipantSettingsWhenTutorialGroupsAreDisabled() {
        var service = new ConversationDTOService(mock(UserRepository.class), mock(ConversationParticipantTestRepository.class), mock(ChannelAuthorizationService.class),
                Optional.empty(), mock(CourseRepository.class), mock(ChannelRepository.class));
        var viewer = new User();
        viewer.setId(1L);
        var channel = new Channel();
        channel.setId(2L);
        var settings = new UserConversationInfo(2L, 3L, false, true, false, false, null, 4L);
        var counts = new GeneralConversationInfo(2L, 12L);

        assertThat(service.convertChannelsForConversationList(viewer, 1L, List.of(new ChannelDTO(channel)), Map.of(2L, settings), Map.of(2L, counts))).singleElement()
                .satisfies(dto -> {
                    assertThat(dto.getTutorialGroupId()).isNull();
                    assertThat(dto.getTutorialGroupTitle()).isNull();
                    assertThat(dto.getIsFavorite()).isTrue();
                    assertThat(dto.getUnreadMessagesCount()).isEqualTo(4L);
                    assertThat(dto.getNumberOfMembers()).isEqualTo(12);
                });
    }
}

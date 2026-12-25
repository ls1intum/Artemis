package de.tum.cit.aet.artemis.communication.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;

class ConversationDTOServiceTest {

    private final ChannelRepository channels = mock(ChannelRepository.class);

    private final ConversationDTOService service = new ConversationDTOService(mock(UserRepository.class), mock(ConversationParticipantTestRepository.class),
            mock(ChannelAuthorizationService.class), Optional.empty(), mock(CourseRepository.class), channels);

    private static Channel channel(long id) {
        var channel = new Channel();
        channel.setId(id);
        var course = new Course();
        course.setId(3L);
        channel.setCourse(course);
        return channel;
    }

    @Test
    void skipsDeletedChannelsAndKeepsNonMembersInInputOrder() {
        var viewer = new User(1L);
        var first = new ChannelDTO(channel(5L));
        var last = new ChannelDTO(channel(2L));
        when(channels.findOverview(Set.of(2L, 4L, 5L), 1L)).thenReturn(List.of(new ChannelRepository.Overview(2L, 1L, null, null, null, null, null, null, null, 3L),
                new ChannelRepository.Overview(5L, 1L, 6L, false, true, false, false, null, 2L, 5L)));

        var result = service.convertChannelsToDTOs(viewer, 3L, List.of(first, new ChannelDTO(channel(4L)), last));

        assertThat(result).containsExactly(first, last);
        assertThat(first.getIsFavorite()).isTrue();
        assertThat(last.getIsMember()).isFalse();
        assertThat(last.getNumberOfMembers()).isEqualTo(3);
    }

    @Test
    void handlesChannelDeletedBetweenLookupAndConversion() {
        var viewer = new User(1L);
        var channel = channel(2L);
        when(channels.findOverview(Set.of(2L), 1L)).thenReturn(List.of());

        assertThat(service.findChannelDTO(viewer, channel)).isEmpty();
        assertThatThrownBy(() -> service.convertChannelToDTO(viewer, channel)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void membershipBroadcastStillReachesFormerMembersWhenAnotherRecipientDisappears() {
        var formerMember = new User(1L);
        var deleted = new User(4L);
        when(channels.findMembershipOverviews(2L, Set.of(1L, 4L))).thenReturn(List.of(new ChannelRepository.Overview(2L, 1L, null, null, null, null, null, null, null, 3L)));

        var updates = service.membershipUpdates(channel(2L), Set.of(formerMember, deleted));

        assertThat(updates.apply(deleted)).isEmpty();
        assertThat(updates.apply(formerMember)).hasValueSatisfying(dto -> assertThat(dto.getIsMember()).isFalse());
    }

    @Test
    void channelListKeepsParticipantSettingsWhenTutorialGroupsAreDisabled() {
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

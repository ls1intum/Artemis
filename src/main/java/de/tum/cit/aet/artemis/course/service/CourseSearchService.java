package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseMemberDTO;

/**
 * Service for searching users in a course.
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseSearchService {

    private final UserRepository userRepository;

    public CourseSearchService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Search the members of a course, with any course role, by login or name
     *
     * @param course     Course in which to search students
     * @param nameOfUser Login or name by which to search students
     * @return the matching users except the searching user
     */
    public List<CourseMemberDTO> searchOtherUsersNameInCourse(Course course, String nameOfUser) {
        return userRepository.searchByNameInCourse(course.getId(), nameOfUser, userRepository.getUserIdElseThrow());
    }
}

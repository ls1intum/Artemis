package de.tum.cit.aet.artemis.exam.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.dto.UserWithIdAndLoginDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExamSession;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionReason;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionsAnalysisOptions;
import de.tum.cit.aet.artemis.exam.dto.ExamSessionAnalysisDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamSessionDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamWithIdAndCourseDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithIdAndExamAndUserDTO;
import de.tum.cit.aet.artemis.exam.dto.SuspiciousExamSessionsDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamSessionRepository;
import inet.ipaddr.IPAddress;
import inet.ipaddr.IPAddressString;

/**
 * Service Implementation for managing ExamSession.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSessionService {

    private static final Logger log = LoggerFactory.getLogger(ExamSessionService.class);

    /**
     * Shared deliberately: {@link SecureRandom} is thread-safe, and constructing one re-seeds from the system
     * entropy source on every call.
     */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ExamSessionRepository examSessionRepository;

    public ExamSessionService(ExamSessionRepository examSessionRepository) {
        this.examSessionRepository = examSessionRepository;
    }

    /**
     * Creates and saves an exam session for given student exam
     *
     * @param studentExam student exam for which an exam session shall be created
     * @param fingerprint the browser fingerprint reported by the client, can be null
     * @param userAgent   the user agent of the client, can be null
     * @param instanceId  the instance id of the client, can be null
     * @param ipAddress   the ip address of the client, can be null
     * @return the newly create exam session
     */
    public ExamSession startExamSession(StudentExam studentExam, @Nullable String fingerprint, @Nullable String userAgent, @Nullable String instanceId,
            @Nullable IPAddress ipAddress) {
        log.debug("Exam session started");
        String sessionToken = generateSafeToken();
        ExamSession examSession = new ExamSession();
        examSession.setSessionToken(sessionToken);
        examSession.setStudentExam(studentExam);
        examSession.setBrowserFingerprintHash(fingerprint);
        examSession.setUserAgent(userAgent);
        examSession.setInstanceId(instanceId);
        examSession.setIpAddressFromIpAddress(ipAddress);
        examSession = examSessionRepository.save(examSession);
        return examSession;
    }

    private String generateSafeToken() {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String token = encoder.encodeToString(bytes);
        return token.substring(0, 16);
    }

    /**
     * Checks the number of exam sessions for student exam and decides if the current session is initial or not
     *
     * @param studentExamId student exam id which is associated with exam session
     * @return true if there is only one exam session for this student exam in the database, otherwise returns false
     */
    public boolean checkExamSessionIsInitial(Long studentExamId) {
        long examSessionCount = examSessionRepository.findExamSessionCountByStudentExamId(studentExamId);
        return (examSessionCount == 1);
    }

    /**
     * Retrieves all suspicious exam sessions for given exam id
     * For a detailed description of the criteria, see {@link SuspiciousSessionsAnalysisOptions}
     *
     * @param examId          id of the exam for which suspicious exam sessions shall be retrieved
     * @param analysisOptions options for the analysis of suspicious sessions
     * @param ipSubnet        subnet for the analysis of suspicious sessions
     * @return set of suspicious exam sessions
     */
    public Set<SuspiciousExamSessionsDTO> retrieveAllSuspiciousExamSessionsByExamId(long examId, SuspiciousSessionsAnalysisOptions analysisOptions, Optional<String> ipSubnet) {
        record SessionKey(long studentExamId, String fingerprint, String address, String agent) {
        }
        var seen = new HashSet<SessionKey>();
        var sessions = examSessionRepository.findForAnalysisByExamId(examId).stream()
                .filter(row -> seen.add(new SessionKey(row.studentExamId(), row.browserFingerprintHash(), row.ipAddress(), row.userAgent()))).toList();
        var groups = new HashSet<SuspiciousExamSessionsDTO>();
        boolean ip = analysisOptions.sameIpAddressDifferentStudentExams();
        boolean fingerprint = analysisOptions.sameBrowserFingerprintDifferentStudentExams();
        // Compare both fields first so that a more specific finding supersedes its subsets.
        Map<Long, List<Set<Long>>> reported = new HashMap<>();
        if (ip && fingerprint) {
            compareStudentExams(sessions, true, true, reported, groups);
        }
        if (fingerprint) {
            compareStudentExams(sessions, false, true, reported, groups);
        }
        if (ip) {
            compareStudentExams(sessions, true, false, reported, groups);
        }
        if (analysisOptions.differentIpAddressesSameStudentExam() || analysisOptions.differentBrowserFingerprintsSameStudentExam()) {
            var byStudentExam = sessions.stream().filter(row -> !Boolean.TRUE.equals(row.testRun())).collect(Collectors.groupingBy(ExamSessionAnalysisDTO::studentExamId));
            byStudentExam.values().forEach(rows -> compareWithinStudentExam(rows, analysisOptions, groups));
        }
        if (analysisOptions.ipAddressOutsideOfRange()) {
            var subnet = ipSubnet.orElseThrow();
            var matcher = new IpAddressMatcher(subnet);
            var outside = sessions.stream().filter(row -> row.ipAddress() != null && !checkIPIsInGivenRange(subnet, row.ipAddress(), matcher)).toList();
            if (!outside.isEmpty()) {
                groups.add(toGroup(outside, Set.of(SuspiciousSessionReason.IP_ADDRESS_OUTSIDE_OF_RANGE)));
            }
        }
        return groups;
    }

    private record Match(String ip, String fingerprint) {
    }

    private static void compareStudentExams(List<ExamSessionAnalysisDTO> sessions, boolean ip, boolean fingerprint, Map<Long, List<Set<Long>>> reported,
            Set<SuspiciousExamSessionsDTO> groups) {
        // Keep one deterministic representative per student exam. A missing filter value used to be a wildcard in the repository query.
        Map<Match, Map<Long, ExamSessionAnalysisDTO>> matches = new LinkedHashMap<>();
        for (var row : sessions) {
            matches.computeIfAbsent(new Match(ip ? row.ipAddress() : null, fingerprint ? row.browserFingerprintHash() : null), key -> new LinkedHashMap<>());
        }
        for (var row : sessions) {
            indexMatch(matches, new Match(ip ? row.ipAddress() : null, fingerprint ? row.browserFingerprintHash() : null), row);
            if (ip && fingerprint) {
                indexMatch(matches, new Match(row.ipAddress(), null), row);
                indexMatch(matches, new Match(null, row.browserFingerprintHash()), row);
            }
            indexMatch(matches, new Match(null, null), row);
        }
        matches.forEach((key, rows) -> {
            if (rows.size() < 2) {
                return;
            }
            var ids = rows.values().stream().map(ExamSessionAnalysisDTO::id).collect(Collectors.toSet());
            if (alreadyReported(ids, reported)) {
                return;
            }
            var reasons = EnumSet.noneOf(SuspiciousSessionReason.class);
            if (key.ip() != null && new IPAddressString(key.ip()).getAddress() != null) {
                reasons.add(SuspiciousSessionReason.DIFFERENT_STUDENT_EXAMS_SAME_IP_ADDRESS);
            }
            if (key.fingerprint() != null) {
                reasons.add(SuspiciousSessionReason.DIFFERENT_STUDENT_EXAMS_SAME_BROWSER_FINGERPRINT);
            }
            groups.add(toGroup(rows.values(), reasons));
            ids.forEach(id -> reported.computeIfAbsent(id, ignored -> new ArrayList<>()).add(ids));
        });
    }

    private static void indexMatch(Map<Match, Map<Long, ExamSessionAnalysisDTO>> matches, Match key, ExamSessionAnalysisDTO row) {
        var representatives = matches.get(key);
        if (representatives != null) {
            representatives.putIfAbsent(row.studentExamId(), row);
        }
    }

    private static boolean alreadyReported(Set<Long> ids, Map<Long, List<Set<Long>>> reported) {
        // The original check considers each session's peers, excluding the session itself. Any group covering
        // all but one member must contain at least one of the first two members.
        var covered = new HashSet<Long>();
        for (var id : ids.stream().limit(2).toList()) {
            for (var previous : reported.getOrDefault(id, List.of())) {
                var missing = ids.stream().filter(member -> !previous.contains(member)).limit(2).toList();
                if (missing.isEmpty()) {
                    return true;
                }
                if (missing.size() == 1) {
                    covered.add(missing.getFirst());
                }
            }
        }
        return covered.size() == ids.size();
    }

    private static void compareWithinStudentExam(List<ExamSessionAnalysisDTO> rows, SuspiciousSessionsAnalysisOptions options, Set<SuspiciousExamSessionsDTO> groups) {
        // If a field has two distinct values, every session differs from at least one other session.
        var first = rows.getFirst();
        var reasons = EnumSet.noneOf(SuspiciousSessionReason.class);
        if (options.differentIpAddressesSameStudentExam() && rows.stream().anyMatch(row -> !Objects.equals(first.ipAddress(), row.ipAddress()))) {
            reasons.add(SuspiciousSessionReason.SAME_STUDENT_EXAM_DIFFERENT_IP_ADDRESSES);
        }
        if (options.differentBrowserFingerprintsSameStudentExam() && rows.stream().anyMatch(row -> !Objects.equals(first.browserFingerprintHash(), row.browserFingerprintHash()))) {
            reasons.add(SuspiciousSessionReason.SAME_STUDENT_EXAM_DIFFERENT_BROWSER_FINGERPRINTS);
        }
        if (!reasons.isEmpty()) {
            groups.add(toGroup(rows, reasons));
        }
    }

    private static SuspiciousExamSessionsDTO toGroup(Collection<ExamSessionAnalysisDTO> rows, Set<SuspiciousSessionReason> reasons) {
        var sessions = new HashSet<ExamSessionDTO>();
        for (var row : rows) {
            var user = new UserWithIdAndLoginDTO(row.userId(), row.login());
            var exam = new ExamWithIdAndCourseDTO(row.examId(), new CourseWithIdDTO(row.courseId()));
            var studentExam = new StudentExamWithIdAndExamAndUserDTO(row.studentExamId(), exam, user);
            sessions.add(new ExamSessionDTO(row.id(), row.browserFingerprintHash(), row.ipAddress(), reasons, row.createdDate(), studentExam));
        }
        return new SuspiciousExamSessionsDTO(sessions);
    }

    private boolean checkIPIsInGivenRange(String ipSubnet, String ipAddress, IpAddressMatcher ipAddressMatcher) {
        // if they are not both IPv4 or IPv6, we cannot check if the address is in the subnet and return true
        if (!checkIfSubnetAndAddressHaveTheSameVersion(ipSubnet, ipAddress, IPAddress.IPVersion.IPV4)
                && !checkIfSubnetAndAddressHaveTheSameVersion(ipSubnet, ipAddress, IPAddress.IPVersion.IPV6)) {
            log.debug("IP address {} and subnet {} have different versions", ipAddress, ipSubnet);
            return true;
        }
        return ipAddressMatcher.matches(ipAddress);

    }

    private static boolean checkIfSubnetAndAddressHaveTheSameVersion(String ipSubnet, String ipAddress, IPAddress.IPVersion version) {
        var address = new IPAddressString(ipAddress).getAddress(version);
        var ipSubnetAddress = new IPAddressString(ipSubnet).getAddress(version);
        // return false if one of the addresses is null, not the expected version (IPv4 or IPv6)
        return address != null && ipSubnetAddress != null;
    }
}

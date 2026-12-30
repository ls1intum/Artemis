import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { TutorialGroupFreePeriod } from 'app/tutorialgroup/shared/entities/tutorial-group-free-day.model';
import { TutorialGroup } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { LegacyTutorialGroupSession, TutorialGroupSessionStatus } from 'app/tutorialgroup/shared/entities/tutorial-group-session.model';
import { TutorialGroupSchedule } from 'app/tutorialgroup/shared/entities/tutorial-group-schedule.model';
import { TutorialGroupSummary } from 'app/openapi/model/tutorial-group-summary';
import { TutorialGroupSummarySchedule } from 'app/openapi/model/tutorial-group-summary-schedule';
import { TutorialGroupSummarySession } from 'app/openapi/model/tutorial-group-summary-session';
import { TutorialGroupFreePeriod as TutorialGroupSummaryFreePeriod } from 'app/openapi/model/tutorial-group-free-period';
import { toChannelDTO } from 'app/communication/conversations/service/conversation-dto-mapper';
import { deepClone } from 'app/foundation/util/deep-clone.util';

function convertTutorialGroupSummaryFreePeriod(freePeriodSummary: TutorialGroupSummaryFreePeriod): TutorialGroupFreePeriod {
    const freePeriod = new TutorialGroupFreePeriod();
    freePeriod.id = freePeriodSummary.id;
    freePeriod.start = convertDateStringFromServer(freePeriodSummary.start);
    freePeriod.end = convertDateStringFromServer(freePeriodSummary.end);
    freePeriod.reason = freePeriodSummary.reason;
    return freePeriod;
}

function convertTutorialGroupSummarySession(sessionSummary: TutorialGroupSummarySession): LegacyTutorialGroupSession {
    const session = new LegacyTutorialGroupSession();
    session.id = sessionSummary.id;
    session.start = convertDateStringFromServer(sessionSummary.start);
    session.end = convertDateStringFromServer(sessionSummary.end);
    session.status =
        sessionSummary.status === 'ACTIVE' ? TutorialGroupSessionStatus.ACTIVE : sessionSummary.status === 'CANCELLED' ? TutorialGroupSessionStatus.CANCELLED : undefined;
    session.statusExplanation = sessionSummary.statusExplanation;
    session.location = sessionSummary.location;
    session.tutorialGroupFreePeriod = sessionSummary.tutorialGroupFreePeriod ? convertTutorialGroupSummaryFreePeriod(sessionSummary.tutorialGroupFreePeriod) : undefined;
    session.attendanceCount = sessionSummary.attendanceCount;
    return session;
}

function convertTutorialGroupSummarySchedule(scheduleSummary: TutorialGroupSummarySchedule): TutorialGroupSchedule {
    const schedule = new TutorialGroupSchedule();
    schedule.id = scheduleSummary.id;
    schedule.dayOfWeek = scheduleSummary.dayOfWeek;
    schedule.startTime = scheduleSummary.startTime;
    schedule.endTime = scheduleSummary.endTime;
    schedule.repetitionFrequency = scheduleSummary.repetitionFrequency;
    schedule.location = scheduleSummary.location;
    schedule.validFromInclusive = convertDateStringFromServer(scheduleSummary.validFromInclusive);
    schedule.validToInclusive = convertDateStringFromServer(scheduleSummary.validToInclusive);
    return schedule;
}

export function convertTutorialGroupSummaryArrayDatesFromServer(tutorialGroups: TutorialGroupSummary[]): TutorialGroup[] {
    return tutorialGroups.map((tutorialGroupSummary) => {
        const summary = deepClone(tutorialGroupSummary);
        const tutorialGroup = new TutorialGroup();
        tutorialGroup.id = summary.id;
        tutorialGroup.title = summary.title;
        tutorialGroup.capacity = summary.capacity;
        tutorialGroup.campus = summary.campus;
        tutorialGroup.language = summary.language;
        tutorialGroup.additionalInformation = summary.additionalInformation;
        tutorialGroup.isOnline = summary.isOnline;
        tutorialGroup.isUserRegistered = summary.isUserRegistered;
        tutorialGroup.isUserTutor = summary.isUserTutor;
        tutorialGroup.numberOfRegisteredUsers = summary.numberOfRegisteredUsers;
        tutorialGroup.capacityReached = summary.capacityReached;
        tutorialGroup.teachingAssistantName = summary.teachingAssistantName;
        tutorialGroup.teachingAssistantId = summary.teachingAssistantId;
        tutorialGroup.teachingAssistantImageUrl = summary.teachingAssistantImageUrl;
        tutorialGroup.courseTitle = summary.courseTitle;
        tutorialGroup.averageAttendance = summary.averageAttendance;
        tutorialGroup.attendancePercentage = summary.attendancePercentage;
        tutorialGroup.tutorialGroupSchedule = summary.tutorialGroupSchedule ? convertTutorialGroupSummarySchedule(summary.tutorialGroupSchedule) : undefined;
        tutorialGroup.tutorialGroupSessions = summary.tutorialGroupSessions?.map(convertTutorialGroupSummarySession);
        tutorialGroup.nextSession = summary.nextSession ? convertTutorialGroupSummarySession(summary.nextSession) : undefined;
        tutorialGroup.channel = summary.channel ? toChannelDTO(summary.channel) : undefined;
        return tutorialGroup;
    });
}

import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faAlignLeft } from '@fortawesome/free-solid-svg-icons/faAlignLeft';
import { faAward } from '@fortawesome/free-solid-svg-icons/faAward';
import { faBrain } from '@fortawesome/free-solid-svg-icons/faBrain';
import { faCalendarDays } from '@fortawesome/free-solid-svg-icons/faCalendarDays';
import { faChalkboardUser } from '@fortawesome/free-solid-svg-icons/faChalkboardUser';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCode } from '@fortawesome/free-solid-svg-icons/faCode';
import { faFileLines } from '@fortawesome/free-solid-svg-icons/faFileLines';
import { faHammer } from '@fortawesome/free-solid-svg-icons/faHammer';
import { faLayerGroup } from '@fortawesome/free-solid-svg-icons/faLayerGroup';
import { faLightbulb } from '@fortawesome/free-solid-svg-icons/faLightbulb';
import { faListAlt } from '@fortawesome/free-solid-svg-icons/faListAlt';
import { faListOl } from '@fortawesome/free-solid-svg-icons/faListOl';
import { faMagnifyingGlass } from '@fortawesome/free-solid-svg-icons/faMagnifyingGlass';
import { faSliders } from '@fortawesome/free-solid-svg-icons/faSliders';
import { faSquarePollVertical } from '@fortawesome/free-solid-svg-icons/faSquarePollVertical';
import { faToggleOn } from '@fortawesome/free-solid-svg-icons/faToggleOn';
import { faUserPlus } from '@fortawesome/free-solid-svg-icons/faUserPlus';
import { faUserShield } from '@fortawesome/free-solid-svg-icons/faUserShield';
import { faUsers } from '@fortawesome/free-solid-svg-icons/faUsers';
import { faVideo } from '@fortawesome/free-solid-svg-icons/faVideo';
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';

/** The icon of every section by the translation key of its title, so that a section looks the same in every form. */
const FORM_SECTION_ICONS: Partial<Record<string, IconDefinition>> = {
    [formSectionKey('general')]: faCircleInfo,
    [formSectionKey('problem')]: faFileLines,
    [formSectionKey('language')]: faCode,
    [formSectionKey('build')]: faHammer,
    [formSectionKey('participation')]: faUsers,
    [formSectionKey('solution')]: faLightbulb,
    [formSectionKey('questions')]: faListOl,
    [formSectionKey('schedule')]: faCalendarDays,
    [formSectionKey('grading')]: faAward,
    [formSectionKey('comprehension')]: faBrain,
    'artemisApp.course.form.sections.general': faCircleInfo,
    'artemisApp.course.form.sections.schedule': faCalendarDays,
    'artemisApp.course.form.sections.exercises': faListAlt,
    'artemisApp.course.form.sections.features': faToggleOn,
    'artemisApp.course.form.sections.enrollment': faUserPlus,
    'artemisApp.examManagement.sections.exercises': faListAlt,
    'artemisApp.examManagement.sections.results': faSquarePollVertical,
    'artemisApp.examManagement.sections.review': faMagnifyingGlass,
    'artemisApp.examManagement.sections.text': faAlignLeft,
    'artemisApp.iris.settings.generalTab': faCircleInfo,
    'artemisApp.iris.settings.behavior': faSliders,
    'artemisApp.iris.settings.proactiveHelp': faWandMagicSparkles,
    'artemisApp.iris.settings.adminSettings': faUserShield,
    'artemisApp.lecture.createSeries.lectures': faChalkboardUser,
    'artemisApp.lecture.sections.units': faLayerGroup,
    'artemisApp.tumLiveUpload.optionalRecording': faVideo,
    'artemisApp.pages.createOrEditTutorialGroup.sessionSchedule': faCalendarDays,
};

export const getFormSectionIcon = (title: string): IconDefinition => FORM_SECTION_ICONS[title] ?? faFileLines;

package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile(PROFILE_CORE)
@ConfigurationProperties(prefix = "artemis.compatible-versions")
public class ArtemisCompatibleVersionsConfiguration {

    private Platform android;

    private Platform ios;

    /**
     * The versions of the exam attendance checker app (ls1intum/ArtemisExamChecker), which has its own version numbers.
     */
    private Platform examAttendance;

    /**
     * The versions of the VS Code extension (ls1intum/artemis-extension), which has its own version numbers.
     */
    private Platform vscode;

    public Platform getAndroid() {
        return android;
    }

    public void setAndroid(Platform android) {
        this.android = android;
    }

    public Platform getIos() {
        return ios;
    }

    public void setIos(Platform ios) {
        this.ios = ios;
    }

    public Platform getExamAttendance() {
        return examAttendance;
    }

    public void setExamAttendance(Platform examAttendance) {
        this.examAttendance = examAttendance;
    }

    public Platform getVscode() {
        return vscode;
    }

    public void setVscode(Platform vscode) {
        this.vscode = vscode;
    }

    public static class Platform {

        private String min;

        private String recommended;

        public Platform() {
        }

        public String getMin() {
            return min;
        }

        public void setMin(String min) {
            this.min = min;
        }

        public String getRecommended() {
            return recommended;
        }

        public void setRecommended(String recommended) {
            this.recommended = recommended;
        }
    }
}

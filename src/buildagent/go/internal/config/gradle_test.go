package config

import "testing"

// The preparation is on unless the administrator turns it off.
func TestGradleCacheSwitch(t *testing.T) {
	const name = "ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_ENABLED"
	for value, want := range map[string]bool{"": true, "true": true, "false": false} {
		environment := map[string]string{"ARTEMIS_VERSIONCONTROL_URL": "https://core"}
		if value != "" {
			environment[name] = value
		}
		settings, err := fromEnv(environment, "test")
		if err != nil || settings.Docker.GradleCache != want {
			t.Errorf("%q: enabled %v, %v", value, settings.Docker.GradleCache, err)
		}
	}
	if _, err := fromEnv(map[string]string{"ARTEMIS_VERSIONCONTROL_URL": "https://core", name: "maybe"}, "test"); err == nil {
		t.Error("accepted an invalid value")
	}
}

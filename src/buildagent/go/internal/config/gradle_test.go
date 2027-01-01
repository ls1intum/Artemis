package config

import (
	"testing"
	"time"
)

// Preparation must be explicitly enabled on the agent.
func TestGradleCacheSwitch(t *testing.T) {
	const name = "ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_ENABLED"
	for value, want := range map[string]bool{"": false, "true": true, "false": false} {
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

func TestGradleCacheLimits(t *testing.T) {
	t.Parallel()
	const prefix = "ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_"
	for _, test := range []struct {
		size, minutes string
		bytes         int64
		expiry        time.Duration
	}{
		{"", "", 512 << 20, time.Hour},
		{"64", "15", 64 << 20, 15 * time.Minute},
		{"0", "1", 0, 0},
		{"1", "0", 0, 0},
		{"1", "650000000", 0, 0}, // overflows time.Duration
	} {
		environment := map[string]string{"ARTEMIS_VERSIONCONTROL_URL": "https://core"}
		if test.size != "" {
			environment[prefix+"MAXSIZEMB"] = test.size
		}
		if test.minutes != "" {
			environment[prefix+"EXPIRYMINUTES"] = test.minutes
		}
		settings, err := fromEnv(environment, "test")
		if test.bytes == 0 {
			if err == nil {
				t.Errorf("accepted invalid limits %v", test)
			}
		} else if err != nil || settings.Docker.GradleCacheBytes != test.bytes || settings.Docker.GradleCacheExpiry != test.expiry {
			t.Errorf("limits %v: got %d bytes for %s, error %v", test, settings.Docker.GradleCacheBytes, settings.Docker.GradleCacheExpiry, err)
		}
	}
}

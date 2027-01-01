package config

import (
	"strings"
	"testing"
)

func TestGradlePrewarmConfiguration(t *testing.T) {
	t.Parallel()
	const prefix = "ARTEMIS_CONTINUOUSINTEGRATION_GRADLEPREWARM_"
	for _, test := range []struct {
		size, image string
		want        int
		invalid     bool
	}{
		{"", "", 0, false},
		{"", "grader:1,grader:2", 0, false},
		{"2", "registry:5000/grader:1", 2, false},
		{"2", " grader:1 , registry:5000/grader:2 ", 2, false},
		{"2", "grader:1,registry:5000/grader", 0, false},
		{"2", "grader:1,grader@sha256:invalid", 0, false},
		{"2", "grader:1, ,grader:2", 0, false},
		{"2", "grader:1,", 0, false},
		{"0", "grader:1,grader:2", 0, false},
		{"7", "grader@sha256:423d2881c2633d81b7205fa198f91a3fdd1dcbd621d75ab5b534539aef368854", 3, false},
		{"1", "registry:5000/grader", 0, false},
		{"1", "", 0, false},
		{"-1", "grader:1", 0, true},
	} {
		env := map[string]string{"ARTEMIS_VERSIONCONTROL_URL": "https://core", "ARTEMIS_CONTINUOUSINTEGRATION_SPECIFYCONCURRENTBUILDS": "true", "ARTEMIS_CONTINUOUSINTEGRATION_CONCURRENTBUILDSIZE": "3"}
		if test.size != "" {
			env[prefix+"POOLSIZE"] = test.size
		}
		if test.image != "" {
			env[prefix+"IMAGE"] = test.image
		}
		settings, err := fromEnv(env, "test")
		wantImages := ""
		if test.want > 0 {
			wantImages = strings.ReplaceAll(test.image, " ", "")
		}
		if (err != nil) != test.invalid || settings.Docker.PrewarmSize != test.want || strings.Join(settings.Docker.PrewarmImages, ",") != wantImages {
			t.Errorf("%v: size %d, images %q, err %v", test, settings.Docker.PrewarmSize, settings.Docker.PrewarmImages, err)
		}
	}
}

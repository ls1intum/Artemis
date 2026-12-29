// Package config reads the environment used by the standalone buildagent
// profile. Property names are Spring's uppercase, underscore-separated form.
package config

import (
	"crypto/rand"
	"fmt"
	"net"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"
)

type Config struct {
	Name, DisplayName, Member, Revision string
	Port, Slots, FailureLimit           int
	PauseGrace, Timeout                 time.Duration
	LogLines, LogChars, FeedbackChars   int
	Redis                               Redis
	Git                                 Git
	Docker                              Docker
}

type Redis struct {
	Address, Username, Password string
	DB                          int
	TLS                         bool
}

type Git struct {
	URL                            *url.URL
	Path, Username, Password       string
	Timeout                        time.Duration
	SSH                            bool
	KeyDir, Template, Verification string
}

type Docker struct {
	Defaults                          Limits
	URI, Prefix, Architecture         string
	AllowedNetworks                   []string
	AllowEscalation                   bool
	MaxCPU, MaxMemory, MaxSwap        int
	StorageLimit                      string
	Proxy                             []string
	PullTimeout, StallTimeout         time.Duration
	Probe                             bool
	ProbeImage, DefaultNetwork        string
	ProbeTargets                      []string
	ContainerExpiry, ContainerCleanup time.Duration
	ImageCleanup                      bool
	ImageExpiry, DiskCheck            time.Duration
	DiskThreshold                     int
	CleanupSchedule                   string
	GradleCache                       bool // Prepare the Gradle state of an exercise while the agent is idle.
}

const (
	ci    = "ARTEMIS_CONTINUOUSINTEGRATION_"
	vc    = "ARTEMIS_VERSIONCONTROL_"
	redis = "SPRING_DATA_REDIS_"
)

var (
	shortName   = regexp.MustCompile("^[a-z0-9-]+$")
	prefix      = regexp.MustCompile("^[A-Za-z0-9][A-Za-z0-9_.-]*$")
	sizePattern = regexp.MustCompile("(?i)^([0-9]{1,12})([kmg]?)b?$")
)

func Read(revision string) (Config, error) {
	// A mounted profile or Spring configuration override can contain
	// resource limits. Refuse it instead of silently running without them.
	for _, directory := range []string{".", "config", "config/*"} {
		for _, ext := range []string{"yml", "yaml", "properties"} {
			files, _ := filepath.Glob(filepath.Join(directory, "application*."+ext))
			if len(files) > 0 {
				return Config{}, fmt.Errorf("unsupported Spring configuration %s, use environment variables", files[0])
			}
		}
	}
	env := map[string]string{}
	for _, entry := range os.Environ() {
		key, value, _ := strings.Cut(entry, "=")
		env[key] = value
	}
	return fromEnv(env, revision)
}

func fromEnv(env map[string]string, revision string) (Config, error) {
	// Shared with Java. Git itself checks out the remote HEAD and the
	// result always reports the branch supplied by the job.
	used := map[string]bool{vc + "DEFAULTBRANCH": true}
	c, err := parse(func(k string) (string, bool) {
		used[k] = true
		v, ok := env[k]
		return v, ok
	}, revision)
	if err != nil {
		return c, err
	}
	for k, v := range env {
		if k == "SPRING_APPLICATION_JSON" || strings.HasPrefix(k, "SPRING_CONFIG_") {
			return Config{}, fmt.Errorf("unsupported Spring configuration source %s", k)
		}
		// Spring also reads names with dots, dashes or another case, and an
		// underscore for each dash. Ignoring one could drop a restriction.
		name := strings.NewReplacer(".", "_", "-", "_").Replace(strings.ToUpper(k))
		name = strings.NewReplacer("CONTINUOUS_INTEGRATION", "CONTINUOUSINTEGRATION", "VERSION_CONTROL", "VERSIONCONTROL").Replace(name)
		if name != k && (strings.HasPrefix(name, ci) || strings.HasPrefix(name, vc) || strings.HasPrefix(name, redis)) {
			return Config{}, fmt.Errorf("unsupported spelling of agent setting %s, names start with %s, %s or %s", k, ci, vc, redis)
		}
		if strings.HasPrefix(k, ci) || strings.HasPrefix(k, vc) || strings.HasPrefix(k, redis) {
			if !used[k] {
				return Config{}, fmt.Errorf("unsupported agent setting %s", k)
			}
			if strings.Contains(v, "${") {
				return Config{}, fmt.Errorf("unresolved placeholder in %s", k)
			}
		}
	}
	return c, nil
}

func parse(lookup func(string) (string, bool), revision string) (Config, error) {
	var invalid error
	str := func(name, fallback string) string {
		if s, ok := lookup(name); ok {
			return s
		}
		return fallback
	}
	num := func(key string, fallback, minVal int) int {
		s, ok := lookup(key)
		if !ok {
			return fallback
		}
		n, err := strconv.ParseInt(s, 10, 32)
		if err != nil || n < int64(minVal) {
			invalid = fmt.Errorf("invalid %s", key)
			return fallback
		}
		return int(n)
	}
	flag := func(key string, fallback bool) bool {
		s, ok := lookup(key)
		if !ok {
			return fallback
		}
		b, err := strconv.ParseBool(s)
		if err != nil {
			invalid = fmt.Errorf("invalid %s", key)
		}
		return b
	}
	list := func(key string) []string {
		var values []string
		value, ok := lookup(key)
		for i := 0; ; i++ {
			part, found := lookup(fmt.Sprintf("%s_%d", key, i))
			if !found {
				break
			}
			if ok || strings.TrimSpace(part) == "" {
				invalid = fmt.Errorf("invalid indexed %s", key)
				break
			}
			values = append(values, strings.TrimSpace(part))
		}
		if ok {
			for _, s := range strings.Split(value, ",") {
				if s = strings.TrimSpace(s); s != "" {
					values = append(values, s)
				}
			}
			if len(values) == 0 {
				invalid = fmt.Errorf("empty %s", key)
			}
		}
		return values
	}
	seconds := func(key string, n int) time.Duration { return time.Duration(num(key, n, 1)) * time.Second }
	minutes := func(key string, n int) time.Duration { return time.Duration(num(key, n, 1)) * time.Minute }

	if !strings.EqualFold(str("ARTEMIS_DISTRIBUTEDDATA_PROVIDER", "Redis"), "Redis") || str(redis+"CLUSTER_NODES", "") != "" || str(redis+"SENTINEL_MASTER", "") != "" || str(redis+"SENTINEL_NODES", "") != "" || str(redis+"URL", "") != "" {
		return Config{}, fmt.Errorf("use a standalone Redis or Valkey endpoint via SPRING_DATA_REDIS_HOST and PORT")
	}
	if !strings.EqualFold(str(ci+"BUILDRUNNER", "docker"), "docker") {
		return Config{}, fmt.Errorf("this agent supports the Docker build runner only")
	}
	name := str(ci+"BUILDAGENT_SHORTNAME", "artemis-build-agent-1")
	display := str(ci+"BUILDAGENT_DISPLAYNAME", "Artemis Build Agent 1")
	if strings.TrimSpace(display) == "" {
		display = name
	}
	client := str(redis+"CLIENTNAME", "artemis-"+name)
	if !shortName.MatchString(name) || !strings.HasPrefix(strings.ToLower(client), "artemis") || strings.ContainsAny(client, " \r\n\t") {
		return Config{}, fmt.Errorf("invalid build agent short name or Redis client name")
	}
	var id [16]byte
	rand.Read(id[:])
	id[6] = id[6]&0x0f | 0x40
	id[8] = id[8]&0x3f | 0x80
	member := fmt.Sprintf("%s-%x-%x-%x-%x-%x", client, id[:4], id[4:6], id[6:8], id[8:10], id[10:])
	slots := max(1, (runtime.GOMAXPROCS(0)-2)/2)
	size := num(ci+"CONCURRENTBUILDSIZE", 1, 1)
	if flag(ci+"SPECIFYCONCURRENTBUILDS", false) {
		slots = size
	}
	if !flag(ci+"ASYNCHRONOUS", true) {
		slots = 1
	}
	origin, err := url.Parse(str(vc+"URL", "http://localhost:8000"))
	if err != nil || origin.Hostname() == "" || origin.User != nil || origin.RawQuery != "" || origin.Fragment != "" || (origin.Scheme != "https" && origin.Scheme != "http") {
		return Config{}, fmt.Errorf("invalid LocalVC URL")
	}
	c := Config{
		Name: name, DisplayName: display, Revision: revision, Member: member, Slots: slots,
		Port:         num("SERVER_PORT", 8080, 0),
		PauseGrace:   time.Duration(num(ci+"PAUSEGRACEPERIODSECONDS", 60, 0)) * time.Second,
		FailureLimit: num(ci+"PAUSEAFTERCONSECUTIVEFAILEDJOBS", 100, 1),
		Timeout:      seconds(ci+"BUILDTIMEOUTSECONDS_MAX", 240),
		LogLines:     min(100000, num(ci+"BUILDLOGS_MAXLINESPERJOB", 10000, 1)), LogChars: num(ci+"BUILDLOGS_MAXCHARSPERLINE", 1024, 1),
		FeedbackChars: num("ARTEMIS_FEEDBACK_MAXFEEDBACKLENGTH", 20000, 1),
		Redis: Redis{
			Address:  net.JoinHostPort(str(redis+"HOST", "localhost"), strconv.Itoa(num(redis+"PORT", 6379, 1))),
			Username: str(redis+"USERNAME", ""), Password: str(redis+"PASSWORD", ""), DB: num(redis+"DATABASE", 0, 0), TLS: flag(redis+"SSL_ENABLED", false),
		},
		Git: Git{
			URL: origin, Path: str("ARTEMIS_CHECKEDOUTREPOSPATH", "./checked-out-repos"),
			Username: str(vc+"BUILDAGENTGITUSERNAME", ""), Password: str(vc+"BUILDAGENTGITPASSWORD", ""),
			Timeout: seconds(vc+"BUILDAGENTCLONETIMEOUTSECONDS", 60),
			SSH:     flag(vc+"BUILDAGENTUSESSH", false), Template: str(vc+"SSHTEMPLATECLONEURL", ""), KeyDir: str(vc+"SSHPRIVATEKEYFOLDERPATH", ""),
			Verification: str(vc+"SSHHOSTKEYVERIFICATION", "if-available"),
		},
		Docker: Docker{
			URI:    str(ci+"DOCKERCONNECTIONURI", "unix:///var/run/docker.sock"),
			Prefix: str(ci+"BUILDCONTAINERPREFIX", "local-ci-"), Architecture: str(ci+"IMAGEARCHITECTURE", "amd64"),
			AllowedNetworks: list(ci + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS"),
			AllowEscalation: flag(ci+"ALLOWPRIVILEGEESCALATION", true),
			MaxCPU:          num(ci+"CONTAINERFLAGSLIMIT_MAXCPUCOUNT", 4, 0),
			MaxMemory:       num(ci+"CONTAINERFLAGSLIMIT_MAXMEMORY", 8096, 0),
			MaxSwap:         num(ci+"CONTAINERFLAGSLIMIT_MAXMEMORYSWAP", 8096, 0),
			PullTimeout:     seconds(ci+"IMAGEPULLTIMEOUTSECONDS", 300), StallTimeout: seconds(ci+"IMAGEPULLSTALLTIMEOUTSECONDS", 60),
			Probe: flag(ci+"NETWORKISOLATIONCHECK_ENABLED", true), ProbeImage: str(ci+"NETWORKISOLATIONCHECK_IMAGE", "busybox:1.37.0"),
			ProbeTargets: list(ci + "NETWORKISOLATIONCHECK_TARGETS"), DefaultNetwork: str(ci+"CONTAINERDEFAULTS_NETWORK", ""),
			ContainerExpiry: minutes(ci+"CONTAINERCLEANUP_EXPIRYMINUTES", 5), ContainerCleanup: minutes(ci+"CONTAINERCLEANUP_CLEANUPSCHEDULEMINUTES", 60),
			ImageCleanup:    flag(ci+"IMAGECLEANUP_ENABLED", false),
			ImageExpiry:     time.Duration(num(ci+"IMAGECLEANUP_EXPIRYDAYS", 2, 1)) * 24 * time.Hour,
			DiskCheck:       minutes(ci+"IMAGECLEANUP_DISKSPACECHECKINTERVALMINUTES", 60),
			DiskThreshold:   num(ci+"IMAGECLEANUP_DISKSPACETHRESHOLDMB", 2000, 0),
			CleanupSchedule: str(ci+"IMAGECLEANUP_CLEANUPSCHEDULETIME", "0 0 3 * * *"),
			GradleCache:     flag(ci+"GRADLECACHE_ENABLED", true),
		},
	}
	if !prefix.MatchString(c.Docker.Prefix) {
		return Config{}, fmt.Errorf("invalid container prefix")
	}
	if c.Git.SSH && (c.Git.KeyDir == "" || c.Git.Template == "" || (c.Git.Verification != "if-available" && c.Git.Verification != "required")) {
		return Config{}, fmt.Errorf("SSH needs a key directory, clone URL template and valid host key verification mode")
	}
	useProxy := flag(ci+"PROXIES_USESYSTEMPROXY", false)
	for _, k := range []string{"HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY"} {
		value := str(ci+"PROXIES_DEFAULT_"+strings.ReplaceAll(k, "_", ""), "")
		if useProxy {
			c.Docker.Proxy = append(c.Docker.Proxy, k+"="+value)
		}
	}
	c.Docker.Defaults, err = dockerLimits(lookup)
	if err != nil {
		return Config{}, err
	}
	if size := strings.TrimSpace(str(ci+"CONTAINERSTORAGELIMIT", "")); size != "" {
		bytes, err := parseSize(size)
		if err != nil {
			return Config{}, fmt.Errorf("invalid container storage limit: %w", err)
		}
		c.Docker.StorageLimit = strconv.FormatInt(bytes, 10)
	}
	return c, invalid
}

type Limits struct {
	CPUs, Memory, Swap, Pids int64
}

func DefaultLimits() Limits {
	return Limits{CPUs: 2, Memory: 2 << 30, Swap: 2 << 30, Pids: 1000}
}

func dockerLimits(lookup func(string) (string, bool)) (Limits, error) {
	limits := DefaultLimits()
	for i := 0; ; i++ {
		base := fmt.Sprintf("%sBUILD_DEFAULTDOCKERFLAGS_%d_", ci, i)
		name, hasFlag := lookup(base + "FLAG")
		value, hasValue := lookup(base + "VALUE")
		if !hasFlag && !hasValue {
			return limits, nil
		}
		if !hasFlag || !hasValue {
			return Limits{}, fmt.Errorf("incomplete Docker flag %d", i)
		}
		switch name {
		case "--cpus", "--pids-limit":
			n, err := strconv.ParseInt(value, 10, 32)
			if err != nil || n <= 0 {
				return Limits{}, fmt.Errorf("invalid %s", name)
			}
			if name == "--cpus" {
				limits.CPUs = n
			} else {
				limits.Pids = n
			}
		case "--memory", "--memory-swap":
			n, err := parseSize(value)
			if err != nil {
				return Limits{}, fmt.Errorf("invalid %s: %w", name, err)
			}
			if name == "--memory" {
				limits.Memory = n
			} else {
				limits.Swap = n
			}
		default:
			return Limits{}, fmt.Errorf("unsupported default Docker flag at index %d", i)
		}
	}
}

func parseSize(size string) (int64, error) {
	m := sizePattern.FindStringSubmatch(strings.ToLower(size))
	if m == nil {
		return 0, fmt.Errorf("expected a positive byte count or k, m or g suffix")
	}
	n, _ := strconv.ParseInt(m[1], 10, 64)
	shift := map[string]uint{"k": 10, "m": 20, "g": 30}[m[2]]
	if n <= 0 || n > (1<<63-1)>>shift {
		return 0, fmt.Errorf("size out of range")
	}
	return n << shift, nil
}

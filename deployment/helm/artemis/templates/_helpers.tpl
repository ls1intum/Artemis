{{/*
Expand the name of the chart.
*/}}
{{- define "artemis.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Fully qualified app name.
*/}}
{{- define "artemis.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride }}
{{- if contains $name .Release.Name }}
{{- .Release.Name | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
{{- end }}

{{- define "artemis.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Common labels
*/}}
{{- define "artemis.labels" -}}
helm.sh/chart: {{ include "artemis.chart" . }}
{{ include "artemis.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/*
Base selector labels (common to every resource in the release). Deliberately
does NOT include a component label so per-component resources can add their own.
*/}}
{{- define "artemis.selectorLabels" -}}
app.kubernetes.io/name: {{ include "artemis.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{/*
Selector labels for the Artemis core pods (leader + member). Used by the
Artemis StatefulSets and the http/ssh/headless Services so they only ever
select Artemis pods, never postgres/redis/broker.
*/}}
{{- define "artemis.coreSelectorLabels" -}}
{{ include "artemis.selectorLabels" . }}
app.kubernetes.io/component: artemis
{{- end }}

{{- define "artemis.serviceAccountName" -}}
{{- if .Values.serviceAccount.create }}
{{- default (include "artemis.fullname" .) .Values.serviceAccount.name }}
{{- else }}
{{- default "default" .Values.serviceAccount.name }}
{{- end }}
{{- end }}

{{/* ------------------------------------------------------------------ */}}
{{/* Resource names                                                     */}}
{{/* ------------------------------------------------------------------ */}}
{{- define "artemis.leaderName"   -}}{{ include "artemis.fullname" . }}-leader{{- end }}
{{- define "artemis.memberName"   -}}{{ include "artemis.fullname" . }}-member{{- end }}
{{- define "artemis.headlessName" -}}{{ include "artemis.fullname" . }}-headless{{- end }}
{{- define "artemis.httpName"     -}}{{ include "artemis.fullname" . }}-http{{- end }}
{{- define "artemis.sshName"      -}}{{ include "artemis.fullname" . }}-ssh{{- end }}
{{- define "artemis.configName"   -}}{{ include "artemis.fullname" . }}-config{{- end }}
{{- define "artemis.secretName"   -}}{{ include "artemis.fullname" . }}-secret{{- end }}
{{- define "artemis.hostkeySecretName" -}}{{ include "artemis.fullname" . }}-ssh-hostkey{{- end }}
{{- define "artemis.postgresName" -}}{{ include "artemis.fullname" . }}-postgres{{- end }}
{{- define "artemis.redisName" -}}{{ include "artemis.fullname" . }}-redis{{- end }}
{{- define "artemis.brokerName"   -}}{{ include "artemis.fullname" . }}-broker{{- end }}
{{- define "artemis.buildAgentName" -}}{{ include "artemis.fullname" . }}-build-agent{{- end }}

{{- /*
Renders "true" when the build agents are scaled automatically, and nothing otherwise. A values file that sets
buildAgents.autoscaling to null removes the map, which counts as autoscaling being off instead of failing the render.
*/ -}}
{{- define "artemis.buildAgentAutoscalingEnabled" -}}
{{- $autoscaling := .Values.buildAgents.autoscaling | default dict -}}
{{- if $autoscaling.enabled -}}true{{- end -}}
{{- end }}

{{- define "artemis.buildControllerServiceAccountName" -}}
{{- default (printf "%s-build-controller" (include "artemis.fullname" .)) .Values.buildAgents.controllerServiceAccountName -}}
{{- end }}

{{- define "artemis.workloadServiceAccountName" -}}
{{- default "artemis-localci-workload" .Values.buildAgents.workloadServiceAccountName -}}
{{- end }}

{{/* ------------------------------------------------------------------ */}}
{{/* Derived hostnames / ports                                          */}}
{{/* ------------------------------------------------------------------ */}}

{{/* Effective public server URL (falls back to https://<gateway.hostname>). */}}
{{- define "artemis.serverUrl" -}}
{{- if .Values.artemis.config.serverUrl -}}
{{- .Values.artemis.config.serverUrl -}}
{{- else -}}
https://{{ required "gateway.hostname (or artemis.config.serverUrl) is required" .Values.gateway.hostname }}
{{- end -}}
{{- end }}

{{/* Scaling a workload must keep it connected to the same data store. */}}
{{- define "artemis.redisEnabled" -}}
{{- if eq .Values.artemis.distributedDataProvider "Redis" -}}
true
{{- else if ne .Values.artemis.distributedDataProvider "Local" -}}
{{- fail "artemis.distributedDataProvider must be Redis or Local" -}}
{{- else if or (ne (int .Values.artemis.replicaCount) 1) .Values.buildAgents.enabled -}}
{{- fail "Local requires artemis.replicaCount=1 and buildAgents.enabled=false" -}}
{{- end -}}
{{- end }}

{{/* Database host: bundled service or external host. */}}
{{- define "artemis.dbHost" -}}
{{- if .Values.postgresql.deploy -}}
{{ include "artemis.postgresName" . }}
{{- else -}}
{{ required "postgresql.external.host is required when postgresql.deploy=false" .Values.postgresql.external.host }}
{{- end -}}
{{- end }}

{{- define "artemis.dbPort" -}}
{{- if .Values.postgresql.deploy -}}5432{{- else -}}{{ .Values.postgresql.external.port }}{{- end -}}
{{- end }}

{{- define "artemis.dbSslMode" -}}
{{- if .Values.postgresql.deploy -}}disable{{- else -}}{{ .Values.postgresql.external.sslmode }}{{- end -}}
{{- end }}

{{/* JDBC URL for PostgreSQL. */}}
{{- define "artemis.jdbcUrl" -}}
jdbc:postgresql://{{ include "artemis.dbHost" . }}:{{ include "artemis.dbPort" . }}/{{ .Values.postgresql.auth.database }}?sslmode={{ include "artemis.dbSslMode" . }}
{{- end }}

{{/* Broker STOMP address list. */}}
{{- define "artemis.brokerAddresses" -}}
{{- if .Values.broker.deploy -}}
{{ include "artemis.brokerName" . }}:{{ .Values.broker.stompPort }}
{{- else -}}
{{ required "broker.externalAddresses is required when broker.deploy=false" .Values.broker.externalAddresses }}
{{- end -}}
{{- end }}

{{/* Base Spring profiles shared by every core node. */}}
{{- define "artemis.baseProfiles" -}}
prod,core,artemis,localvc,localci
{{- range .Values.artemis.extraProfiles -}},{{ . }}{{- end -}}
{{- end }}

{{/* ------------------------------------------------------------------ */}}
{{/* Shared pod spec for leader and member StatefulSets.                */}}
{{/* Call with a dict: (dict "root" $ "extraProfiles" "scheduling")     */}}
{{/* ------------------------------------------------------------------ */}}
{{- define "artemis.podSpec" -}}
{{- $ := .root -}}
serviceAccountName: {{ include "artemis.serviceAccountName" $ }}
{{- with $.Values.imagePullSecrets }}
imagePullSecrets:
  {{- toYaml . | nindent 2 }}
{{- end }}
securityContext:
  {{- toYaml $.Values.artemis.podSecurityContext | nindent 2 }}
{{- with $.Values.artemis.nodeSelector }}
nodeSelector:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- with $.Values.artemis.affinity }}
affinity:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- with $.Values.artemis.tolerations }}
tolerations:
  {{- toYaml . | nindent 2 }}
{{- end }}
initContainers:
  # (a) Fix ownership of the shared volumes for uid/gid 1337 - many RWX
  # provisioners ignore fsGroup, so we chown as root before the app starts.
  - name: init-chown
    image: busybox:1.38
    securityContext:
      runAsUser: 0
      runAsNonRoot: false
    command:
      - sh
      - -c
      - |
        mkdir -p /opt/artemis/data /opt/artemis/local
        chown -R 1337:1337 /opt/artemis/data /opt/artemis/local
    volumeMounts:
      - name: artemis-data
        mountPath: /opt/artemis/data
      - name: artemis-local
        mountPath: /opt/artemis/local
  # (b) Wait for PostgreSQL and Valkey before booting.
  - name: init-wait-deps
    image: busybox:1.38
    command:
      - sh
      - -c
      - |
        until nc -z -w 2 {{ include "artemis.dbHost" $ }} {{ include "artemis.dbPort" $ }}; do
          echo "waiting for database {{ include "artemis.dbHost" $ }}:{{ include "artemis.dbPort" $ }}"; sleep 5; done
        {{- if include "artemis.redisEnabled" $ }}
        until nc -z -w 2 {{ include "artemis.redisName" $ }} 6379; do
          echo "waiting for Valkey"; sleep 5; done
        {{- end }}
        echo "dependencies are up"
{{- if .waitForLeader }}
  # (c) Members wait for the leader to be ready so concurrent Liquibase
  # migrations on a fresh DB don't race on the artemis_version primary key.
  - name: init-wait-leader
    image: busybox:1.38
    command:
      - sh
      - -c
      - |
        until wget -q -T 5 -O - http://{{ include "artemis.leaderName" $ }}-0.{{ include "artemis.headlessName" $ }}:8080/management/health/readiness | grep -q '"status":"UP"'; do
          echo "waiting for leader to be ready"; sleep 10; done
        echo "leader is ready"
{{- end }}
containers:
  - name: artemis
    image: "{{ $.Values.image.repository }}:{{ $.Values.image.tag | default $.Chart.AppVersion }}"
    imagePullPolicy: {{ $.Values.image.pullPolicy }}
    command: ["sh", "-c"]
    # The image ships the WAR exploded at /opt/artemis/app (thin jar + app/lib), see deployment/docker/artemis/Dockerfile.
    # The command is overridden only to give each role its own heap; keep the module flags in javaOpts in sync with that CMD.
    args: ["exec java $ARTEMIS_JAVA_OPTS -jar /opt/artemis/app/Artemis.jar"]
    securityContext:
      {{- toYaml $.Values.artemis.containerSecurityContext | nindent 6 }}
    env:
      {{- if $.Values.apollon.enabled }}
      - name: ARTEMIS_APOLLON_ENABLED
        value: "true"
      - name: ARTEMIS_APOLLON_CONVERSIONSERVICEURL
        value: "http://{{ include "artemis.fullname" $ }}-apollon:8000"
      {{- if $.Values.apollon.tokenSecret }}
      - name: ARTEMIS_APOLLON_TOKEN
        valueFrom:
          secretKeyRef: {name: {{ $.Values.apollon.tokenSecret | quote }}, key: token}
      {{- end }}
      {{- end }}
      - name: ARTEMIS_JAVA_OPTS
        value: {{ $.Values.artemis.javaOpts | quote }}
      - name: SPRING_PROFILES_ACTIVE
        value: "{{ include "artemis.baseProfiles" $ }}{{ if .extraProfiles }},{{ .extraProfiles }}{{ end }}"
      - name: ARTEMIS_INSTANCEID
        valueFrom:
          fieldRef:
            fieldPath: metadata.name
      {{- if include "artemis.redisEnabled" $ }}
      - name: SPRING_DATA_REDIS_CLIENTNAME
        value: "artemis-$(ARTEMIS_INSTANCEID)"
      {{- end }}
      {{- with $.Values.artemis.extraEnv }}
      {{- toYaml . | nindent 6 }}
      {{- end }}
    envFrom:
      - configMapRef:
          name: {{ include "artemis.configName" $ }}
      - secretRef:
          name: {{ include "artemis.secretName" $ }}
    ports:
      - name: http
        containerPort: 8080
      - name: ssh
        containerPort: 7921
    startupProbe:
      httpGet:
        path: /management/health/readiness
        port: http
      periodSeconds: {{ $.Values.artemis.probes.startup.periodSeconds }}
      failureThreshold: {{ $.Values.artemis.probes.startup.failureThreshold }}
      timeoutSeconds: {{ $.Values.artemis.probes.startup.timeoutSeconds }}
    readinessProbe:
      httpGet:
        path: /management/health/readiness
        port: http
      periodSeconds: {{ $.Values.artemis.probes.readiness.periodSeconds }}
      failureThreshold: {{ $.Values.artemis.probes.readiness.failureThreshold }}
      timeoutSeconds: {{ $.Values.artemis.probes.readiness.timeoutSeconds }}
    livenessProbe:
      httpGet:
        path: /management/health/liveness
        port: http
      periodSeconds: {{ $.Values.artemis.probes.liveness.periodSeconds }}
      failureThreshold: {{ $.Values.artemis.probes.liveness.failureThreshold }}
      timeoutSeconds: {{ $.Values.artemis.probes.liveness.timeoutSeconds }}
    resources:
      {{- toYaml $.Values.artemis.resources | nindent 6 }}
    volumeMounts:
      - name: artemis-data
        mountPath: /opt/artemis/data
      - name: artemis-local
        mountPath: /opt/artemis/local
      - name: ssh-hostkey
        mountPath: /opt/artemis/config/ssh-hostkey
        readOnly: true
volumes:
  - name: artemis-data
    persistentVolumeClaim:
      claimName: {{ $.Values.sharedStorage.existingClaim | default (printf "%s-data" (include "artemis.fullname" $)) }}
  - name: artemis-local
    emptyDir: {}
  - name: ssh-hostkey
    secret:
      secretName: {{ include "artemis.hostkeySecretName" $ }}
      defaultMode: 0400
{{- end }}

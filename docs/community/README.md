# Community Runtime Guide

## Supported Runtime

The supported deployment target is Linux x86_64 with Java 21. The server image
contains the AutoWonder service only; agent CLIs run in separately deployed
client runtimes. To connect an executor, follow the
[client Runtime guide (Chinese)](../runtime-usage.md).

SIGAR metrics are enabled on Linux x86_64 and degrade to an empty optional
capability when unavailable. Set `AUTOWONDER_SIGAR_ENABLED=false` to disable
them explicitly.

Required services are MySQL 8, Redis, and an OSS-compatible Alibaba Cloud OSS
bucket. OSS does not fall back to local memory. SLS is a supported public cloud
integration and is enabled with configuration rather than replaced by an
emulator. Aone is optional and disabled by default.

## Configuration

[application.env.example](application.env.example) is the environment variable
inventory. `docs/community/init-env.sh` copies it to `docs/community/.env`,
generates the three secrets below and never overwrites an existing `.env`. To do
the same by hand:

```bash
cp docs/community/application.env.example docs/community/.env
openssl rand -hex 24 # SPRING_DATASOURCE_PASSWORD: used by MySQL and the server
openssl rand -base64 32 # AUTOWONDER_SECRET_MASTER_KEY: exactly 32 decoded bytes
openssl rand -base64 48 # AUTOWONDER_JWT_SECRET
```

The master key encrypts persisted business credentials with AES-256-GCM. Keep it
stable across restarts and back it up outside the database. Losing or changing
it makes existing `enc:v1:` ciphertext unreadable. Never commit any of the
secrets. `SPRING_DATASOURCE_PASSWORD` is set once when MySQL first creates its
data directory; changing it in `.env` later does not change the password in the
database.

`OSS_ENDPOINT`, `OSS_PUBLIC_ENDPOINT`, `OSS_BUCKET`, `OSS_ACCESS_KEY_ID`, and
`OSS_ACCESS_KEY_SECRET` are mandatory. Use the regional public HTTPS endpoint
for `OSS_ENDPOINT` unless the server itself runs inside Alibaba Cloud in the
same region; the `-internal` endpoint is only reachable from there and fails
with connection timeouts everywhere else. Set `OSS_PUBLIC_ENDPOINT`
to the same regional public HTTPS endpoint used to create links consumed by
browsers and executor runtimes. Never replace the host after a URL is signed.
The server validates that these values are present but does not contact OSS at
startup, so a wrong endpoint or key only surfaces on the first upload.
`OSS_TASK_PKG_BUCKET`,
`OSS_ARTIFACT_BUCKET`, and `OSS_SKILL_BUCKET` may select separate buckets and
otherwise inherit `OSS_BUCKET`.

To enable SLS, set `AUTOWONDER_SLS_ENABLED=true` and configure its endpoint,
project, three logstores, and access key pair. Keep it false when SLS delivery is
not required.

## Database

Import `docs/autowonder-schema.sql` into a new database. This community fork does
not migrate internal KeyCenter ciphertext or legacy plaintext credential rows.
`docker-compose.yml` performs the import only when its MySQL data directory
(`docs/community/data/mysql`) is first created. The full schema already contains
the result of every script in `docs/migration/`, so the first start also records
those scripts as applied in `autowonder_schema_history`.

For an existing installation, follow the deployment Skill upgrade runbook and
apply only new immutable scripts from `docs/migration/`. Never re-import the full
schema during an upgrade. The database is backed up before any script runs, and
a script that drops data needs `--allow-destructive`.

`docs/community/upgrade-db.sh` does this for the Compose setup, and `build.sh`
runs it before it starts the new image. It lists the scripts the database has
not recorded, stops the server, saves a `mysqldump` of the database to
`docs/community/backups/` (the five newest are kept), and then applies the
scripts in version order, recording each checksum. It also installs the four
system squad templates from `docs/autowonder-community-templates.sql`. When you
start Compose without `build.sh`, run it yourself first:

```bash
docs/community/upgrade-db.sh
```

MySQL cannot roll back DDL. If a script fails, the upgrade stops, the failure
is recorded, and the next run refuses to continue. To go back, restore the
backup and start the previous image. The restore drops every table first, so
tables that a failed script created are removed as well:

```bash
docs/community/upgrade-db.sh --restore docs/community/backups/<backup file>
AUTOWONDER_IMAGE_TAG=<previous tag> docker compose -f docs/community/docker-compose.yml up -d --wait
```

A script with `DROP`, `TRUNCATE` or `RENAME` statements is applied only with
`--allow-destructive`. `V075__unify_status_kanban.sql` has manual steps in its
header and is never applied by the script. A database created before
`upgrade-db.sh` existed has no history; name the version whose checkout created
it, once. The script refuses a baseline whose schema has tables the database
lacks, so a version that is too new cannot skip migrations:

```bash
docs/community/upgrade-db.sh --baseline 1.4.1
```

For a server that runs on the host, start the dependencies alone:

```bash
docker compose -f docs/community/docker-compose.dependencies.yml up -d --wait
```

The dependency compose file intentionally provides only MySQL and Redis. Host
ports are `33060` and `63790`; containers on the `autowonder-community` network
use `mysql:3306` and `redis:6379`.

## Build And Run

The local deployment is one Compose file, `docs/community/docker-compose.yml`,
which starts MySQL, Redis, and the server. It needs Docker with Compose v2 and
Git on the host; the image is built from this checkout, so JDK and Maven are
not installed on the host.

```bash
git clone https://github.com/aliyun/alibabacloud-autowonder.git
cd alibabacloud-autowonder
docs/community/init-env.sh   # creates docs/community/.env with the three secrets
$EDITOR docs/community/.env  # fill in the five OSS_* values
docs/community/build.sh      # builds the image from this checkout and starts the stack
```

The first build compiles the application, which took 40 minutes on an Apple
silicon machine (the amd64 build runs emulated) and is faster on x86_64. `--wait`
is what makes `up` return once `http://localhost:7001` answers; without it
Compose returns as soon as the containers are started, and a server that never
turns healthy fails the command instead. Later runs reuse the image; run
`build.sh` again only after the source changed. Without `docs/community/.env`,
Compose stops before starting anything and names the missing step.

`.env` is read by the Compose file and is the environment of the server
container. MySQL takes `SPRING_DATASOURCE_PASSWORD` from the same file, so the
password is defined once. The file is ignored by Git. `init-env.sh` never
overwrites an existing `.env`: `AUTOWONDER_SECRET_MASTER_KEY` must stay the
same for as long as the database is used. Run it again after `git pull`: it
only appends the variables that `application.env.example` has gained since,
with their defaults, and names the new ones without a default that you have
to fill in before starting the new version.

The image build pulls `docker.io/docker/dockerfile:1`, `maven`, and
`eclipse-temurin` from Docker Hub and downloads Node and npm packages inside the
build. Where Docker Hub is slow or blocked, configure a registry mirror on the
daemon (`registry-mirrors` in Docker `daemon.json`, a `[[registry.mirror]]` in
Podman `registries.conf`) before building; `# syntax=docker/dockerfile:1` needs
it just like the base images. A builder that passes `http_proxy`/`https_proxy`
into the build container (Podman does by default) breaks the npm downloads when
that proxy is unreachable from the container. In that case build the image
first with `podman build --http-proxy=false --platform linux/amd64 -t
localhost/autowonder-community:"$(git describe --tags --always --dirty)" -f
APP-META/docker-config/Dockerfile .` and start it with
`AUTOWONDER_IMAGE_TAG="$(git describe --tags --always --dirty)" docker compose
-f docs/community/docker-compose.yml up -d --wait`, running
`docs/community/upgrade-db.sh` first to apply new database migrations. Keep the `localhost/`
prefix: it is the name the Compose file uses, and Podman resolves a short name
such as `autowonder-community:local` against its own candidate list, so a
differently tagged image can be started instead of the one just built.

After `up` returns, check:

```bash
curl --fail http://localhost:7001/checkpreload.htm
curl --fail http://localhost:7001/api/integrations/capabilities
```

To change configuration, edit `.env` and run the same `up -d --wait`. Compose
recreates the server container with the new values while MySQL keeps running.

## Local Data And Daily Commands

MySQL writes to `docs/community/data/mysql`; set `AUTOWONDER_DATA_DIR` in the
environment to place it elsewhere. `stop`, `down`, and `up` keep the directory,
and only deleting it removes the data. The server keeps no local state:
attachments live in OSS and logs go to `docker compose logs`. Redis is
ephemeral.

| Action | Command |
| --- | --- |
| Stop, keep everything | `docker compose -f docs/community/docker-compose.yml stop` |
| Start again | `docker compose -f docs/community/docker-compose.yml up -d --wait` |
| Follow server logs | `docker compose -f docs/community/docker-compose.yml logs -f autowonder` |
| Rebuild after `git pull` | `docs/community/init-env.sh`, then `docs/community/build.sh` (applies new database migrations before it starts) |
| Remove containers, keep data | `docker compose -f docs/community/docker-compose.yml down` |
| Start over | `down`, then delete `docs/community/data/mysql` and `docs/community/.env` |

## Upgrade And Rollback

`build.sh` builds the image, tags it with the Git version (`git describe`, for
example `1.4.1-12-gdf9d981`), and then starts the stack. Each build is kept
under its own tag; `docker images localhost/autowonder-community` lists them.
Older ones take disk space until they are removed with `docker image rm`.

To run an earlier build again, set `AUTOWONDER_IMAGE_TAG` to its tag. The image
already exists, so nothing is rebuilt:

```bash
AUTOWONDER_IMAGE_TAG=1.4.1-12-gdf9d981 docker compose -f docs/community/docker-compose.yml up -d --wait
```

This switches the application only. A rollback across a database migration
also needs the backup taken before it; see the Database section above.

The capability response reports `aoneEnabled: false` unless explicitly enabled.
Open `http://localhost:7001/register` to create the first user. After signing in,
create an organization from the organization selection page; the creator becomes
its owner and administrator.

## Release Checks

For a local release-image startup gate, target the exact pending-merge worktree:

```bash
./e2e-tests/verify.sh --start --project-root "$(pwd -P)" --mode image --keep-on-failure
# Perform any release-specific browser/API checks, then:
./e2e-tests/verify.sh --check --project-root "$(pwd -P)"
./e2e-tests/verify.sh --clean-up --project-root "$(pwd -P)"
```

The lifecycle automatically compiles and tests the code, builds the final image,
initializes a fresh schema, starts isolated MySQL/Redis/MinIO and Spring Boot,
resolves host-port conflicts, and publishes log paths and a non-secret runtime
manifest before returning control to the Agent. Credentials are available only
in the printed mode-`0600` `runtime.env`. See
[the Agent lifecycle guide](../../e2e-tests/AGENT_GUIDE.md).

The release gate supports macOS and CentOS verification hosts. It automatically
probes and installs Git, curl, Python 3, OpenSSL, JDK 21, Maven, Docker,
Compose v2, and Buildx, then starts Docker Desktop or Docker Engine when needed.
CentOS requires root or non-interactive sudo. Pass `--no-install` only for a
detection-only run. MySQL, Redis, MinIO and its client are repository-declared
image references pulled by Docker; the application image is built from the
exact pending-merge worktree. Every run publishes `BOOTSTRAP_LOG` before work
begins and ends with an explicit `LIFECYCLE|END|PASS` or `FAIL` record.

Run the complete matrix in [verification.md](verification.md). A release requires
the automated test and internal-reference gates, a Linux amd64 image build, an
OSS upload/read/presign test, a persisted-secret round trip, and SLS delivery
when SLS is enabled.

The community fork is periodically synchronized from `origin/master`. Follow the
[upstream sync guide](upstream-sync-guide.md) for constraints and procedure, and
use the [upstream sync log](upstream-sync-log.md) for the exact current master
baseline, merge history, decisions, and verification evidence.

The published `docs/` tree follows the
[community documentation policy](docs-policy.md); detailed Alibaba Cloud
deployment and operations guidance is maintained inside the deployment Skill.

## Community-Specific Defaults

Four defaults differ from the internal upstream product, which sets all four to
`false`. `AUTOWONDER_COMMUNITY_EDITION` defaults to `true` and is reported as
`communityEdition` by `GET /api/platform/branding/public`. When it is `true` the
frontend hides the 「更多客户端接入」 panel of the new-MCP-token dialog, which
lists integration snippets for client runtimes the community edition does not
ship. Set it to `false` only to restore that panel; nothing else depends on it.

`AUTOWONDER_SCHEDULED_TASK_ENABLED`,
`AUTOWONDER_SCHEDULED_TASK_SCANNER_ENABLED` and
`AUTOWONDER_SCHEDULED_TASK_CLUSTER_READY` also default to `true`. A fresh install
is ready immediately, but an upgrade of a deployment already serving traffic must
set all three to `false` until every node runs the new schema. Follow
[scheduled-task-operations.md](../scheduled-task-operations.md).

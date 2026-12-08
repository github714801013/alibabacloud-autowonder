# Local Deployment Quickstart

Run AutoWonder Community, MySQL, Redis, and RustFS on one machine with Docker
Compose. AutoWonder is built from your current checkout. RustFS provides the
local S3 API for attachments, skill packages, task packages, and artifacts.

## 1. Start the current checkout

Use a Linux, macOS, or WSL 2 shell with Git, Docker Engine running Linux
containers, Docker Compose 2.24.4 or later, OpenSSL, and curl. The deployment
script selects the native platform of the active Docker Engine. The image set
supports x86-64 (`linux/amd64`) and 64-bit ARM (`linux/arm64`). The first build
downloads images and build dependencies. [Docker Compose file merging](https://docs.docker.com/reference/compose-file/merge/)

If you already have a checkout, go to its repository root. Otherwise, clone
the repository first.

```bash
git clone https://github.com/aliyun/alibabacloud-autowonder.git
cd alibabacloud-autowonder
```

```bash
docs/community/local-s3.sh deploy
```

This command generates local credentials, builds the checkout, applies database
migrations, and starts the stack. AutoWonder waits for MySQL and Redis to
become healthy and for RustFS to create the private bucket. The local deployment
configuration is maintained in the repository alongside the application.
[Local S3 Compose configuration](docs/community/docker-compose.local-s3.yml)

## 2. Know the endpoints and credentials

| Service | Address |
| --- | --- |
| AutoWonder on the host | `http://127.0.0.1:7001` |
| RustFS on the host | `http://127.0.0.1:9000`, used by local S3 clients and signed download links |
| RustFS inside Compose | `http://rustfs:9000`, used by AutoWonder |
| MySQL and Redis inside Compose | `mysql:3306` and `redis:6379` |

To choose other host ports before deployment, run
`docs/community/local-s3.sh init`, then set `AUTOWONDER_APP_PORT` and
`AUTOWONDER_S3_PORT` in `docs/community/.env.local-s3`. The published endpoints
follow the port settings.

For simultaneous deployments from separate checkouts, give each one a distinct
`COMPOSE_PROJECT_NAME` and distinct host ports.

The deployment creates `docs/community/.env.local-s3` with mode `0600` and
reuses existing credentials on later runs.

| Variable | Purpose |
| --- | --- |
| `AUTOWONDER_LOCAL_S3_ACCESS_KEY_ID` and `AUTOWONDER_LOCAL_S3_ACCESS_KEY_SECRET` | Shared access key and secret key for AutoWonder and RustFS |
| `SPRING_DATASOURCE_PASSWORD` and `AUTOWONDER_LOCAL_MYSQL_ROOT_PASSWORD` | Passwords for the MySQL application and root users |
| `AUTOWONDER_SECRET_MASTER_KEY` and `AUTOWONDER_JWT_SECRET` | Credential encryption and login token signing |

Open the file locally to retrieve the access key and secret key. Use the
published RustFS endpoint, the private bucket `autowonder-local`, region
`us-east-1`, path-style addressing, and SigV4 signing in a local S3 client.
Keep credential values out of Git and logs.

The published endpoints default to loopback. If an executor runs elsewhere,
configure reachable addresses for the application and object storage. Use
signed URLs as issued. Changing the host or port invalidates the signature.
[Executor setup guide](docs/runtime-usage.md)

## 3. Verify the deployment

```bash
docs/community/local-s3.sh ps -a
docs/community/local-s3.sh logs rustfs-init

app_url="http://$(docs/community/local-s3.sh port autowonder 7001)"
s3_url="http://$(docs/community/local-s3.sh port rustfs 9000)"

curl --fail "$app_url/checkpreload.htm"
curl --fail "$app_url/api/integrations/capabilities"
curl --fail "$s3_url/health"
```

Expect AutoWonder, MySQL, Redis, and RustFS to report `healthy`. The one-time
`rustfs-init` container should report `Exited (0)` and log
`Bucket ready: autowonder-local`. The readiness probe returns `success`.

Open `/register` at the AutoWonder address. The first registered account becomes
the platform administrator. Create a workspace and a work item, then upload,
preview, and download a small Markdown attachment. Confirm the downloaded file
matches the original. Its URL should use the published RustFS endpoint and
include `X-Amz-Signature`. Accessing the same object without its signature
should return HTTP 403.

## 4. Restart, update, and preserve data

```bash
docs/community/local-s3.sh stop
docs/community/local-s3.sh up -d --wait
docs/community/local-s3.sh logs -f autowonder rustfs
```

To deploy updated source, update your checkout through your usual Git workflow,
then rerun `docs/community/local-s3.sh deploy`. This rebuilds from that checkout
and applies pending database migrations. The `up` command above resumes the
existing build.

Before upgrading, back up `docs/community/.env.local-s3`, MySQL data in
`docs/community/data/local-s3/mysql`, and the `rustfs-data` Compose volume.
Keep `AUTOWONDER_SECRET_MASTER_KEY` to read credentials stored in the database.
Use the same Compose project name to reopen your volume. Plain `down` preserves
the volume and database directory. `down -v` deletes the volume.

| Symptom | What to check |
| --- | --- |
| A host port is in use | Set `AUTOWONDER_APP_PORT` or `AUTOWONDER_S3_PORT` in the local environment file. |
| Docker cannot allocate a subnet | Check Docker's address pools and free up or configure an available private subnet. [Docker networking](https://docs.docker.com/engine/network/#subnet-allocation) |
| Docker cannot run the image | Check `docker version --format '{{.Server.Os}}/{{.Server.Arch}}'` and run `deploy` against a supported Linux engine. |
| The build runs out of space | Check free storage where Docker stores its images and build cache. |
| Bucket initialization or signature verification fails | Check `docs/community/local-s3.sh logs rustfs rustfs-init`. Confirm the application and RustFS use the same generated key pair, and get a fresh signed URL after changing the endpoint. |

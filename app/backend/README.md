# Cardwise Backend

Modular Go backend using Chi, Huma, PostgreSQL, pgx, sqlc, Goose, Zap and SeaweedFS.

## Getting started

Requirements: Go 1.27+, Docker Compose 5.3.0+, GNU Make and golangci-lint v2.14.0.

```sh
go install github.com/golangci/golangci-lint/v2/cmd/golangci-lint@v2.14.0
cp .env.example .env
openssl rand -hex 32
```

Set `AUTH_OTP_SECRET` to the generated secret and configure the database credentials in `.env`. Ensure the Go bin directory is on your PATH.

```sh
make up
make logs
```

API documentation: [localhost:8080/docs](http://localhost:8080/docs).

Documentation is enabled in development and disabled in production by default. Override with `API_DOCS_ENABLED`. Development logs OTP codes; production uses SMTP.

## Development

| Command | Description |
| --- | --- |
| `make generate` | Regenerate sqlc bindings |
| `make tidy` | Tidy dependencies |
| `make fmt` / `make fmt-check` | Format / check formatting |
| `make lint` / `make vet` | Static analysis |
| `make test` / `make test-race` | Unit tests / race detection |
| `make test-integration` | PostgreSQL integration tests |
| `make build` | Build the executable |
| `make up` / `make down` / `make logs` | Manage development containers |

Run `make generate` after modifying queries or migrations.

### Testing

Run unit tests with `make test`. For integration tests, start a disposable PostgreSQL container:

```sh
docker run --rm -d \
  --name cardwise-test-db \
  -e POSTGRES_DB=cardwise_test \
  -e POSTGRES_USER=cardwise \
  -e POSTGRES_PASSWORD=test-only \
  -p 127.0.0.1:5433:5432 \
  postgres:18.6-alpine

# Once PostgreSQL is ready:
export TEST_DATABASE_URL="postgres://cardwise:test-only@localhost:5433/cardwise_test?sslmode=disable"
make test-integration
make test-race
docker stop cardwise-test-db
```

Integration tests manage isolated schemas and migrations.

## Structure

```text
cmd/cardwise/       # CLI and dependency wiring
internal/
├── api/            # HTTP routing and middleware
├── catalog/        # TCGdex synchronization, search and snapshots
├── identity/       # Authentication and accounts
├── database/       # Transactions, SQL queries and generated bindings
├── storage/        # SeaweedFS
├── httpclient/     # Shared HTTP client
├── config/         # Environment configuration
├── token/          # JWT signing and verification
├── logging/        # Structured logging
└── integration/    # Integration tests
migrations/         # Embedded Goose migrations
traefik/            # Reverse proxy configuration
```

## Catalog

Compose runs `migrate`, `init` and `bootstrap` before starting the API. The first bootstrap imports the configured TCGdex locales; subsequent starts skip completed catalogs.

Scheduled synchronization refreshes metadata, records daily Cardmarket EUR observations per printing and retries missing images. Images and set logos are stored in SeaweedFS. Manual refresh:

```sh
docker compose exec backend /cardwise catalog-sync
```

| Variable | Default |
| --- | --- |
| `CATALOG_LOCALES` | `de` |
| `CATALOG_SYNC_ENABLED` | `true` |
| `CATALOG_SYNC_TIME` | `04:00` |
| `CATALOG_SYNC_TIMEZONE` | `UTC` |
| `CATALOG_SYNC_RETRY_INTERVAL` | `15m` |
| `CATALOG_REQUESTS_PER_SECOND` | `5` |
| `CATALOG_SNAPSHOT_URL` | Unset |
| `CATALOG_SNAPSHOT_SHA256` | Unset |

Catalog metadata and pricing require authentication; image endpoints are public. See the OpenAPI specification for endpoints and filters.

### Snapshots

Snapshots contain catalog metadata, price history and stored images, but no user data or credentials. They preserve UUIDs and are only imported into an empty catalog.

**Export and publish** after bootstrap completes (requires authenticated GitHub CLI):

```sh
docker compose exec -T backend /cardwise catalog-export > catalog-seed.tar.gz
sha256sum catalog-seed.tar.gz > catalog-seed.sha256

gh release create catalog-v3 catalog-seed.tar.gz catalog-seed.sha256 \
  --title "Catalog Snapshot v3" --notes "Catalog seed" \
  --prerelease --latest=false
```

Upload only data and artwork you may redistribute. Release assets must be under 2 GiB; do not commit archives to Git.

**Automatic import:** set the public release URL and optional checksum in `.env`:

```dotenv
CATALOG_SNAPSHOT_URL=https://github.com/jerohavaz/CardHub/releases/download/catalog-v3/catalog-seed.tar.gz
CATALOG_SNAPSHOT_SHA256=
```

Run `make up` (development) or the normal production startup. An empty catalog restores the snapshot instead of fetching from TCGdex. A failed configured restore prevents startup.

**Manual import** from a private release or a local archive:

```sh
gh release download catalog-v3 --pattern 'catalog-seed*'
sha256sum -c catalog-seed.sha256

docker compose up -d --wait postgres seaweedfs
docker compose build backend
docker compose -f compose.yaml -f compose.snapshot.yaml run --rm --no-deps -T backend migrate
docker compose -f compose.yaml -f compose.snapshot.yaml run --rm --no-deps -T backend catalog-import < catalog-seed.tar.gz
make up
```

Use the snapshot override only for one-off import commands. Scheduled synchronization resumes after startup.

## Authentication

Passwordless email authentication, rotating refresh sessions and two-step email changes. Optional policy settings in `.env`:

| Variable | Default |
| --- | --- |
| `AUTH_OTP_TTL` | `10m` |
| `AUTH_RESEND_COOLDOWN` | `1m` |
| `AUTH_MAX_ATTEMPTS` | `5` |
| `AUTH_RATE_WINDOW` | `1h` |
| `AUTH_MAX_REQUESTS_PER_EMAIL` | `5` |
| `AUTH_MAX_REQUESTS_GLOBAL` | `1000` |
| `AUTH_MAX_FAILURES_PER_EMAIL` | `15` |
| `AUTH_EMAIL_CHANGE_TTL` | `30m` |
| `AUTH_REFRESH_TTL` | `720h` |

## Production

Configure production database credentials, OTP secret, SMTP and the following settings in `.env`:

```dotenv
APP_ENV=production
API_IP=YOUR_PUBLIC_IPV4
ACME_EMAIL=admin@example.com
ACME_STAGING=false
```

Allow inbound TCP ports 80 and 443 and outbound HTTPS. Traefik and Certbot handle HTTPS and certificate renewal.

```sh
docker compose --profile production up -d --build
docker compose logs -f certbot traefik
curl -i https://YOUR_PUBLIC_IPV4/healthz
```

Traefik applies separate rate limits per source IP (token bucket):

| Route | Average per minute | Burst |
| --- | ---: | ---: |
| General API | 300 | 60 |
| GET card images (low/high) and set logos | 1200 | 100 |
| Authentication and email change | 30 | 10 |

Image requests do not consume the general API bucket. Authentication retains both the general and the stricter authentication middleware. These are starting values; monitor HTTP 429 responses, storage/database load and request latency before raising them further.

The example API module is no longer exposed. Its original Goose migration remains embedded to preserve existing migration history and stored data.

Keep TLS verification enabled. Back up PostgreSQL, SeaweedFS, JWT keys and certificate volumes. Never use the development override or `docker compose down -v` in production.

The current catalog migration is a fresh schema. Existing installations with an earlier applied schema need a data-preserving upgrade before deployment.
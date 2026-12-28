# Person API

Spring Boot 4 REST API (`/api/v1/persons`) backed by in-memory H2 (schema via Flyway), secured with OAuth2 / JWT (Spring Security resource server), shipping logs to Loki with a provisioned Grafana dashboard.

## Run on Docker Compose with Skaffold

```bash
make env     # creates .env with random secrets (JWT_SECRET, API_CLIENT_SECRET, GRAFANA_PASSWORD)
make run     # skaffold run --cache-artifacts=false: build image + docker compose up -d
make dev     # skaffold dev, rebuilding on changes; stack is stopped on exit
make down    # docker compose down (Loki/Grafana data kept in named volumes)
```

Skaffold builds `person-api` from the `Dockerfile`; an after-build hook runs `docker compose up -d` with `APP_IMAGE` set to the fresh tag. Skaffold has no native compose deployer (`deploy.docker.useCompose` is unsupported), so:
- the hook is skipped on an artifact cache hit, hence `--cache-artifacts=false` in the Makefile (Docker layers stay cached, so it is cheap);
- `skaffold delete` does **not** stop compose: use `make down`.

The app has **no default secrets**: it refuses to start without `JWT_SECRET` (>= 32 chars, not a placeholder) and `API_CLIENT_SECRET` (>= 16 chars), and compose refuses to start without `.env`.

| Service | URL |
|---|---|
| API | http://localhost:8080 (bound to 127.0.0.1) |
| Grafana (`admin` / `GRAFANA_PASSWORD`) | http://localhost:3000 (127.0.0.1) - dashboard **Person API - Logs by Level** |
| Loki | internal to the compose network only (no published port, no auth) |

## Use the API

```bash
set -a; . ./.env; set +a
TOKEN=$(curl -s -u "person-client:$API_CLIENT_SECRET" -d grant_type=client_credentials \
  localhost:8080/oauth2/token | jq -r .access_token)

curl -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"firstName":"Ada","lastName":"Lovelace","email":"ada@example.com"}' \
  localhost:8080/api/v1/persons
```

- `/oauth2/token` implements `client_credentials` (HTTP Basic or form body; credentials in the URL are rejected). It issues HS256 JWTs (`iss`, `aud=person-api`, `exp`, scopes `persons.read` / `persons.write`) and answers 429 after repeated failed attempts from one address.
- All `/api/**` endpoints require a valid bearer JWT with the right scope; only `/oauth2/token` and `/actuator/health` are public.
- `GET /api/v1/persons` is paginated (`page`, `size`, max 100). `PUT` accepts an optional `version` for optimistic locking. Emails are stored lowercased and are unique (409 on conflict).
- The built-in token endpoint is for demos; in production use Spring Authorization Server or an external IdP with asymmetric keys, and terminate TLS in front of the API.

## Development

```bash
make test                          # mvn verify
JWT_SECRET=$(openssl rand -base64 48) API_CLIENT_SECRET=$(openssl rand -hex 16) mvn spring-boot:run
```

Without a reachable Loki the log appender prints errors while retrying; the app keeps working.

CI (`.github/workflows/ci.yml`): build + tests, Trivy image scan, compose smoke test. Dependabot covers Maven, Docker and Actions.

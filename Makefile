# Skaffold has no native docker-compose deployer: the stack is started by an after-build hook, which is
# skipped when the artifact cache hits. Hence --cache-artifacts=false (cheap: Docker layers stay cached),
# and an explicit teardown, since `skaffold delete` does not know about compose.
.PHONY: env run dev down test

env: ## create .env with generated secrets (an existing .env is kept)
	@test -f .env || { \
	  sed -e "s|^JWT_SECRET=.*|JWT_SECRET=$$(openssl rand -base64 48 | tr -d '\n')|" \
	      -e "s|^API_CLIENT_SECRET=.*|API_CLIENT_SECRET=$$(openssl rand -hex 16)|" \
	      -e "s|^GRAFANA_PASSWORD=.*|GRAFANA_PASSWORD=$$(openssl rand -hex 12)|" .env.example > .env; \
	  echo ".env created"; }

run: env ## build with Skaffold and start the stack
	skaffold run --cache-artifacts=false

# Ctrl-C reaches make and the recipe shell together: make stops after the current line, so the
# teardown must live in the same shell, in an EXIT trap (INT/TERM exit first so the trap runs once).
dev: env ## rebuild on change; the stack is stopped on exit, including Ctrl-C
	@trap 'docker compose down' EXIT; trap 'exit 130' INT TERM; \
	skaffold dev --cache-artifacts=false

down: ## stop the stack (keeps Loki/Grafana volumes); `docker compose down -v` wipes them
	docker compose down

test:
	mvn -B verify

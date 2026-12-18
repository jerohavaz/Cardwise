SQLC_VERSION := v1.31.1
.PHONY: generate openapi tidy fmt fmt-check lint test test-integration test-race vet build up down logs

generate:
	go run github.com/sqlc-dev/sqlc/cmd/sqlc@$(SQLC_VERSION) generate

openapi:
	go run ./cmd/cardwise openapi > ../openapi/openapi.json

tidy:
	go mod tidy

fmt:
	golangci-lint fmt

fmt-check:
	@diff="$$(golangci-lint fmt --diff)" || exit 1; \
	if [ -n "$$diff" ]; then \
		printf '%s\n' "$$diff"; \
		exit 1; \
	fi

lint:
	golangci-lint run ./...

test:
	TEST_DATABASE_URL= go test ./...

test-integration:
	@test -n "$$TEST_DATABASE_URL" || (echo 'TEST_DATABASE_URL must point to a disposable PostgreSQL database' >&2; exit 1)
	go test -count=1 ./internal/integration

test-race:
	go test -race -count=1 ./...

vet:
	go vet ./...

build:
	go build -trimpath -o bin/cardwise ./cmd/cardwise

up:
	docker compose -f compose.yaml -f compose.dev.yaml up --build -d

down:
	docker compose down

logs:
	docker compose logs -f backend

<h1 align="center">StockSavvy</h1>

<p align="center">Multi-tenant inventory backend with an append-only stock ledger and schema-per-tenant isolation.</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-1F6FEB?style=flat-square&amp;logo=openjdk&amp;logoColor=white">
  <img alt="Spring Boot 4.1.2" src="https://img.shields.io/badge/Spring_Boot-4.1.2-1F6FEB?style=flat-square&amp;logo=springboot&amp;logoColor=white">
  <img alt="PostgreSQL 17" src="https://img.shields.io/badge/PostgreSQL-17-1F6FEB?style=flat-square&amp;logo=postgresql&amp;logoColor=white">
  <img alt="Hibernate 7.4.13" src="https://img.shields.io/badge/Hibernate-7.4.13-1F6FEB?style=flat-square&amp;logo=hibernate&amp;logoColor=white">
  <img alt="Flyway 12.4.0" src="https://img.shields.io/badge/Flyway-12.4.0-1F6FEB?style=flat-square&amp;logo=flyway&amp;logoColor=white">
  <img alt="JWT 0.12.6" src="https://img.shields.io/badge/JWT-0.12.6-1F6FEB?style=flat-square&amp;logo=jsonwebtokens&amp;logoColor=white">
  <img alt="OpenAPI 3.2.0" src="https://img.shields.io/badge/OpenAPI-3.2.0-1F6FEB?style=flat-square&amp;logo=swagger&amp;logoColor=white">
  <img alt="Maven 3.10.0" src="https://img.shields.io/badge/Maven-3.10.0-1F6FEB?style=flat-square&amp;logo=apachemaven&amp;logoColor=white">
  <img alt="Docker Compose" src="https://img.shields.io/badge/Docker_Compose-1F6FEB?style=flat-square&amp;logo=docker&amp;logoColor=white">
  <img alt="107 tests" src="https://img.shields.io/badge/Tests-107-1F6FEB?style=flat-square">
</p>

## Table of Contents

**Contents:** [What It Does](#what-it-does) | [Features](#features) | [Architecture](#architecture) | [Tech Stack](#tech-stack) | [Getting Started](#getting-started) | [API Reference](#api-reference) | [Security](#security) | [Testing](#testing) | [Project Structure](#project-structure) | [Roadmap](#roadmap)

---

## What It Does

- Stores each tenant's inventory in a separate PostgreSQL schema named `tenant_<code>`.
- Writes every stock change to an append-only ledger and projects the result into a locked balance row.
- Exposes a stateless JWT-authenticated REST API with per-endpoint role rules and OpenAPI documentation.

---

## Features

| Feature | Mechanism |
|---|---|
| Schema-per-tenant isolation | Hibernate resolver sets per-tenant `search_path` |
| JWT authentication | RS256 tokens with `tenant_id` and `role` claims |
| Tenant provisioning | Flyway runs tenant migrations on approval and startup |
| Role-based access | Method security with per-endpoint role rules |
| SKU management | Tenant-scoped CRUD, search, soft delete, unique reference |
| Append-only stock ledger | Immutable `stock_mvts` rows with reason and `balance_after` |
| Balance projection | One versioned `stock_balances` row per product |
| Oversell protection | Pessimistic row lock plus `on_hand >= 0` check |
| Stock receipts | IN movement with `PURCHASE_RECEIPT` reason and optional cost |
| Physical counts | Variance creates `COUNT_ADJUSTMENT` movement and count record |
| Low-stock query | `on_hand <= alert_threshold`, ordered by shortfall |
| Balance recompute | Rebuilds `on_hand` and `balance_after` from ledger |
| Ledger event | `StockMovementPostedEvent` published for every write |
| Audit columns | `created_by` and `updated_at` from JPA auditing |
| Soft delete | Flags products deleted; ledger rows remain unchanged |

---

## Architecture

### Request Flow

A request is authenticated before any tenant data is touched. The resolved tenant schema is applied to the JDBC connection for the duration of the request.

```mermaid
flowchart LR
    A[Client] --> B[JWT filter]
    B --> C[Tenant resolution]
    C --> D[Controller]
    D --> E[Service]
    E --> F[Repository]
    F --> G[(Tenant schema)]
```

### Multi-Tenancy

Platform identity lives in `public`. Every tenant receives an isolated schema with the same business tables.

```mermaid
flowchart TB
    subgraph Public["public schema"]
        T[tenants]
        U[users]
        H[flyway_schema_history]
    end

    subgraph TenantA["tenant_acme"]
        A1[categories]
        A2[products]
        A3[stock_mvts]
        A4[stock_balances]
        A5[stock_counts]
    end

    subgraph TenantB["tenant_other"]
        B1[same five tables]
    end
```

Each tenant schema also carries its own `flyway_schema_history` table, created by the per-schema Flyway run. `TenantSchemaResolver` rejects unknown, deleted, or non-`ACTIVE` tenants. `MultiTenantConnectionProviderImpl` quotes the validated schema name, runs `SET search_path` to that schema plus `public`, and resets or aborts the connection on release.

### Stock Domain

```mermaid
erDiagram
    CATEGORY ||--o{ PRODUCT : contains
    PRODUCT ||--o{ STOCK_MVT : records
    PRODUCT ||--o| STOCK_BALANCE : projects
    PRODUCT ||--o{ STOCK_COUNT : counted
    STOCK_MVT ||--o{ STOCK_COUNT : adjusts

    CATEGORY {
        varchar id PK
        varchar name
        text description
    }
    PRODUCT {
        varchar id PK
        varchar reference
        varchar name
        integer alert_threshold
        numeric price
        boolean active
        varchar category_id FK
    }
    STOCK_MVT {
        varchar id PK
        varchar product_id FK
        varchar type_mvt
        integer quantity
        varchar reason
        integer balance_after
        timestamptz occurred_at
    }
    STOCK_BALANCE {
        varchar product_id PK
        integer on_hand
        integer reserved
        bigint version
    }
    STOCK_COUNT {
        varchar id PK
        varchar product_id FK
        integer counted_qty
        integer system_qty
        integer variance
        varchar adjustment_movement_id FK
    }
```

### Posting an OUT Movement

The service locks the balance row before reading `on_hand`, then writes the ledger row and the projection in the same transaction.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant Ctl as StockController
    participant S as StockLedgerService
    participant DB as PostgreSQL
    participant E as Event publisher
    participant L as AFTER_COMMIT listener

    C->>Ctl: POST /api/v1/stock/movements (OUT)
    Ctl->>S: postMovement(request)
    S->>DB: SELECT ... FOR UPDATE on stock_balances
    DB-->>S: row locked, current on_hand
    alt on_hand < quantity
        S-->>Ctl: InsufficientStockException
        Ctl-->>C: 409 Conflict
    else sufficient stock
        S->>DB: INSERT stock_mvts
        S->>DB: UPDATE stock_balances
        S->>E: publish StockMovementPostedEvent
        Note over DB,E: transaction commits
        E->>L: deliver event
        S-->>Ctl: StockMovementResponse
        Ctl-->>C: 201 Created
    end
```

When no balance row exists, the service creates one at zero before applying the movement. `InsufficientStockException` extends `ConflictException`, which `GlobalExceptionHandler` maps to HTTP 409.

### Design Decisions

| Decision | Rationale |
|---|---|
| Append-only ledger with a balance projection | `stock_mvts` is the audit source of truth; `stock_balances` keeps current quantities cheap to read and lock. |
| Pessimistic lock plus `@Version` | `SELECT ... FOR UPDATE` serializes concurrent writers, `@Version` adds an optimistic guard, and the CHECK constraint rejects negative `on_hand`. |
| Adjustment movement for stock counts | A count never rewrites history; it writes a `COUNT_ADJUSTMENT` movement for the variance. |
| AFTER_COMMIT event delivery | Consumers using `@TransactionalEventListener(AFTER_COMMIT)` run only after commit, so they never observe rolled-back movements. |
| Soft delete that never touches ledger rows | Deleting a product only flags the product row; historical `stock_mvts` and `stock_counts` stay intact. |

---

## Tech Stack

| Layer | Technology | Version |
|---|---|---|
| Language | Java | 21 |
| Framework | Spring Boot | 4.1.2 |
| Web | Spring MVC | Boot-managed |
| Persistence | Spring Data JPA / Hibernate | 7.4.13.Final |
| Migrations | Flyway | 12.4.0 |
| Security | Spring Security | 7.1.2 |
| Tokens | JJWT | 0.12.6 |
| Database | PostgreSQL (pgvector image) | 17 |
| JDBC driver | PostgreSQL JDBC | 42.7.14 |
| API documentation | springdoc-openapi | 3.2.0 |
| Build | Maven Wrapper | 3.10.0 |
| Tests | JUnit 5, Mockito, Testcontainers | Testcontainers 1.20.6 |

---

## Getting Started

### Prerequisites

Java 21, Docker for PostgreSQL, and the included Maven wrapper.

### Database

The Compose file starts `pgvector/pgvector:pg17`, publishes port `5434`, and creates the `saas-app-db` database. Set `DB_PASSWORD` in `.env` to override the local default.

```bash
docker compose up -d
```

### Configuration

The application reads the standard environment variables below. Defaults in `application.yml` cover the local host, port, database name, and user.

```bash
export DB_HOST=localhost
export DB_PORT=5434
export DB_NAME=saas-app-db
export DB_USER=postgres
export DB_PASSWORD='<DB_PASSWORD>'
export PLATFORM_ADMIN_USERNAME='<ADMIN_USERNAME>'
export PLATFORM_ADMIN_EMAIL='<ADMIN_EMAIL>'
export PLATFORM_ADMIN_PASSWORD='<ADMIN_PASSWORD>'
```

> [!WARNING]
> The first startup requires the three `PLATFORM_ADMIN_*` variables when no platform admin exists. `PlatformAdminInitializer` throws `IllegalStateException` if any of them is blank.

The default profile is `dev` (`SPRING_PROFILES_ACTIVE` defaults to `dev`). There is no `application-dev.yml`; the defaults in `application.yml` apply to that profile.

### Run

```bash
./mvnw spring-boot:run
```

The API listens on port `8080`. Swagger UI: `http://localhost:8080/swagger-ui.html`.

### Tenant Schema Migrations

Common migrations under `db/migration/common` run against `public` at startup. Tenant migrations under `db/migration/tenant` run per schema when a tenant is approved and, at startup, for existing active tenants through `TenantSchemaMigrationRunner`. Set `TENANT_MIGRATIONS_ON_STARTUP=false` to disable the startup pass.

---

## API Reference

> [!IMPORTANT]
> `POST /api/v1/stock-mvts` was removed. The remaining `GET` endpoints under `/api/v1/stock-mvts` are read-only. All stock writes go through `/api/v1/stock/**`.

### Stock Operations

| Method | Path | Purpose | Roles |
|---|---|---|---|
| POST | `/api/v1/stock/movements` | Post an IN or OUT movement | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| POST | `/api/v1/stock/receipts` | Receive stock with optional PO reference and unit cost | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| POST | `/api/v1/stock/counts` | Record a physical count and adjust on variance | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/stock/products/{id}/movements` | Movement history with type and date filters | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/stock/products/{id}/balance` | Current balance for a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/stock/low-stock` | Products where `on_hand <= alert_threshold` | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| POST | `/api/v1/stock/products/{id}/recompute-balance` | Rebuild balance and `balance_after` from the ledger | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

<details>
<summary>All endpoint tables</summary>

#### Legacy Stock Movements (Read-Only)

| Method | Path | Purpose | Roles |
|---|---|---|---|
| GET | `/api/v1/stock-mvts` | Paginated ledger rows across products | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR` |
| GET | `/api/v1/stock-mvts/{stock-mvt-id}` | One ledger row | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR` |
| GET | `/api/v1/stock-mvts/product/{product-id}` | Paginated ledger rows for one product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |

The per-product legacy endpoint returns fewer fields than `GET /api/v1/stock/products/{id}/movements`; prefer the latter for reason, source, cost, and `balance_after`.

#### Categories

| Method | Path | Purpose | Roles |
|---|---|---|---|
| POST | `/api/v1/categories/create` | Create a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/categories/update/{id}` | Update a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/categories/{id}` | Get a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/categories` | List categories | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| DELETE | `/api/v1/categories/delete/{id}` | Soft-delete a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

#### Products

| Method | Path | Purpose | Roles |
|---|---|---|---|
| POST | `/api/v1/products` | Create a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/products/{product-id}` | Update a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/products/{product-id}` | Get a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/products` | List products with optional `search` | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| GET | `/api/v1/products/by-sku/{reference}` | Get a product by reference | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, `ROLE_USER` |
| DELETE | `/api/v1/products/{product-id}` | Soft-delete a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

#### Users

| Method | Path | Purpose | Roles |
|---|---|---|---|
| POST | `/api/v1/users` | Create a tenant user | `ROLE_COMPANY_ADMIN` |
| GET | `/api/v1/users` | List tenant users | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/users/{user-id}` | Get a tenant user | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/users/{user-id}` | Update a tenant user | `ROLE_COMPANY_ADMIN` |
| DELETE | `/api/v1/users/{user-id}` | Soft-delete a tenant user | `ROLE_COMPANY_ADMIN` |
| PUT | `/api/v1/users/{user-id}/enable` | Enable a tenant user | `ROLE_COMPANY_ADMIN` |
| PUT | `/api/v1/users/{user-id}/disable` | Disable a tenant user | `ROLE_COMPANY_ADMIN` |

#### Tenants

| Method | Path | Purpose | Roles |
|---|---|---|---|
| GET | `/api/v1/tenants` | List tenants | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/approve` | Approve a tenant and provision its schema | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/activate` | Activate a tenant | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/deactivate` | Deactivate a tenant | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/suspend` | Suspend a tenant | `ROLE_PLATFORM_ADMIN` |

#### Authentication

| Method | Path | Purpose | Roles |
|---|---|---|---|
| POST | `/api/v1/auth/login` | Exchange credentials for a JWT | Public |
| POST | `/api/v1/auth/register` | Register a pending tenant | Public |
| GET | `/api/v1/auth/me` | Return the current user profile | Authenticated |

</details>

---

## Security

| Role | Scope | Endpoint groups |
|---|---|---|
| `ROLE_PLATFORM_ADMIN` | `public` schema | `/api/v1/tenants/**` |
| `ROLE_COMPANY_ADMIN` | Tenant schema | Users, catalog and stock reads and writes, low-stock, recompute |
| `ROLE_ADMINISTRATOR` | Tenant schema | Catalog and stock reads and writes, low-stock, recompute, user reads |
| `ROLE_SALES_OPERATOR` | Tenant schema | Catalog and stock reads and writes, legacy movement reads |
| `ROLE_USER` | Tenant schema | Catalog and stock reads and writes, per-product legacy movement reads |

- Authentication is stateless. `JwtAuthenticationFilter` validates the Bearer token, sets `TenantContext`, and clears it in a `finally` block.
- Tokens carry `sub`, `tenant_id`, and `role` claims and are signed with RS256 keys loaded from the paths in `app.jwt.*`.
- Passwords are hashed with BCrypt.
- `TenantSchemaResolver` fails closed for unknown, deleted, or non-`ACTIVE` tenants.
- `PUT` and `DELETE` on `/api/v1/stock-mvts/**` are denied by `SecurityConfig`; the controller exposes only `GET` mappings.
- CORS currently allows all origins. Restrict `allowedOrigins` before a production deployment.

---

## Testing

```bash
./mvnw clean verify
```

The suite runs 107 tests with 0 failures, 0 errors, and 0 skipped.

| Layer | Coverage |
|---|---|
| Unit (Mockito) | Ledger posting, insufficient-stock rejection, receipts, counts, recompute, low-stock mapping |
| Mapper | `StockMvt`, `StockBalance`, `StockCount`, and `Product` response mapping |
| MockMvc | Status codes, validation errors, JSON shape, and legacy `POST /api/v1/stock-mvts` returning 405 |
| Testcontainers | Two migrated tenant schemas against `pgvector/pgvector:pg17` |

Integration coverage includes:

- Concurrency: two parallel OUT movements against `on_hand = 1`; exactly one succeeds and one receives `InsufficientStockException`.
- Tenant isolation: movements written in schema A are invisible from schema B.
- After-commit events: `StockMovementPostedEvent` is delivered after commit and suppressed when the transaction rolls back.
- Append-only history: soft-deleting a product leaves its `stock_mvts` rows unchanged.
- Balance reconciliation: `on_hand` matches the ledger sum after mixed IN and OUT operations.

> [!NOTE]
> Testcontainers requires a running Docker daemon. If Docker API negotiation fails locally, run `./mvnw clean verify -DargLine='-Dapi.version=1.43'`.

---

## Project Structure

<details>
<summary>Directory tree</summary>

```text
src/main/java/ali/ragab/saas_multi_tennant_app/
|-- auth/           Login, registration, and current-user endpoint
|-- common/         Base entity and page response
|-- config/         Tenant context, schema resolution, migrations, auditing, OpenAPI
|-- controllers/    REST controllers
|-- entities/       JPA entities and enums
|-- events/         Stock movement event
|-- exceptions/     Domain exceptions and global handler
|-- mappers/        Hand-written DTO mappers
|-- properties/     Typed configuration properties
|-- repositories/   Spring Data JPA repositories
|-- requests/       Request DTOs
|-- responses/      Response DTOs
|-- security/       JWT filter, token service, security configuration
`-- services/       Service interfaces and implementations

src/main/resources/
|-- application.yml
|-- certs/          RS256 key pair used by the JWT token service
`-- db/migration/
    |-- common/     Public schema migrations
    `-- tenant/     Per-tenant schema migrations
```

</details>

---

## Roadmap

| Capability | Status |
|---|---|
| Tenant registration and schema provisioning | Done |
| JWT authentication and tenant routing | Done |
| SKU management | Done |
| Stock ledger, balances, and stock operations | Done |
| Low-stock query | Done |
| Persona and RBAC completion | Planned |
| Low-stock dashboard | Planned |
| Vendors and pricing | Planned |
| Purchase orders | Planned |
| Approval queue and audit trail | Planned |
| RAG foundation | Planned |
| Forecasting agent | Planned |
| Reorder agent | Planned |
| Negotiation agent | Planned |
| Anomaly detection | Planned |
| End-to-end demo | Planned |

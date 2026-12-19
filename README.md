<h1 align="center">StockSavvy</h1>

<p align="center">
  <strong>Multi-tenant inventory management SaaS backend</strong><br/>
  Schema-per-tenant isolation · append-only stock ledger · JWT-secured REST API
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-1F6FEB?style=flat-square&amp;logo=openjdk&amp;logoColor=white">
  <img alt="Spring Boot 4.1.2" src="https://img.shields.io/badge/Spring_Boot-4.1.2-1F6FEB?style=flat-square&amp;logo=springboot&amp;logoColor=white">
  <img alt="PostgreSQL 17" src="https://img.shields.io/badge/PostgreSQL-17-1F6FEB?style=flat-square&amp;logo=postgresql&amp;logoColor=white">
  <img alt="Hibernate 7.4.13" src="https://img.shields.io/badge/Hibernate-7.4.13-1F6FEB?style=flat-square&amp;logo=hibernate&amp;logoColor=white">
  <img alt="Flyway 12.4.0" src="https://img.shields.io/badge/Flyway-12.4.0-1F6FEB?style=flat-square&amp;logo=flyway&amp;logoColor=white">
  <img alt="JWT 0.12.6" src="https://img.shields.io/badge/JWT-0.12.6-1F6FEB?style=flat-square&amp;logo=jsonwebtokens&amp;logoColor=white">
  <img alt="OpenAPI 3.2.0" src="https://img.shields.io/badge/OpenAPI-3.2.0-1F6FEB?style=flat-square&amp;logo=swagger&amp;logoColor=white">
  <img alt="Maven 3.10.0" src="https://img.shields.io/badge/Maven-3.10.0-1F6FEB?style=flat-square&amp;logo=apachemaven&amp;logoColor=white">
  <img alt="Tests 171" src="https://img.shields.io/badge/Tests-171-1F6FEB?style=flat-square">
  <img alt="Status active development" src="https://img.shields.io/badge/Status-active_development-1F6FEB?style=flat-square">
</p>

## Table of Contents

- [Overview](#overview)
- [Project Status](#project-status)
- [Architecture](#architecture)
- [Features](#features)
- [Screenshots and Demo](#screenshots-and-demo)
- [Technology Stack](#technology-stack)
- [Getting Started](#getting-started)
- [API Documentation](#api-documentation)
- [Testing](#testing)
- [Project Structure](#project-structure)
- [Security](#security)
- [Known Limitations and Production Hardening](#known-limitations-and-production-hardening)
- [Roadmap](#roadmap)
- [Contributing and Contact](#contributing-and-contact)
- [License](#license)

---

## Overview

**StockSavvy** is a backend platform for managing inventory across multiple warehouse businesses from a single SaaS deployment. It combines tenant administration, catalog management, stock movements, physical counts, current balances, low-stock monitoring, and vendor pricing in one JWT-secured REST API.

The project began from discovery conversations with warehouse operators in **Menoufia, Egypt**. Those conversations focused on how stock is actually received, counted, moved, and reordered. The recurring problems were practical:

- Stock levels kept in spreadsheets or disconnected tools, with no trustworthy movement history.
- Physical counts that adjust quantities without leaving an audit trail.
- Stockouts and overstock discovered too late because thresholds are not monitored consistently.
- Supplier prices and lead times scattered across messages, invoices, and personal notes.
- Multiple staff members needing different levels of access to the same inventory data.
- Different warehouse businesses needing their data separated even when they use the same platform.

StockSavvy models those workflows as explicit, transactional operations. Every quantity change is written to an append-only ledger, the current balance is maintained as a projection, and every tenant's business data lives in its own PostgreSQL schema.

### Who it is for

StockSavvy is designed for small and mid-sized warehouses, distributors, wholesalers, and back-office inventory teams that need a shared system without operating a separate deployment per customer.

The current role model supports:

- **Platform operator** — approves tenants and manages platform-level lifecycle operations.
- **Company administrator** — manages the tenant's users, catalog, stock operations, and vendor records.
- **Administrator / inventory manager** — manages catalog, stock, vendors, and low-stock views.
- **Sales operator** — reads the catalog and vendors, and records stock operations.
- **Warehouse user** — reads the catalog and vendors, and records stock operations.

### Why a multi-tenant SaaS design?

StockSavvy uses a **schema-per-tenant** model instead of adding a `tenant_id` column to every business table.

- Platform identity (`tenants`, `users`) lives in the shared `public` schema.
- Each tenant gets a dedicated PostgreSQL schema named `tenant_<company_code>`.
- Every tenant schema contains the same business tables and its own Flyway history.
- Tenant identity comes from the authenticated JWT, never from a client-supplied header or request field.
- Requests are routed to the correct schema by Hibernate and a validated PostgreSQL `search_path`.

This provides strong data separation, keeps tenant queries simple, and allows each tenant schema to evolve through the same versioned migration stream. The trade-off is operational: migrations must fan out across schemas, and cross-tenant reporting is intentionally harder than it would be in a shared-table design.

The repository is the **backend implementation** of this concept. It does not claim production deployment or customer adoption.

---

## Project Status

| Area | Status |
|---|---|
| Tenant registration, approval, schema provisioning, lifecycle | Implemented |
| JWT authentication and role-based authorization | Implemented |
| Schema-per-tenant routing and isolation | Implemented |
| Categories and products / SKUs | Implemented |
| Append-only stock ledger and balance projection | Implemented |
| Receipts, issues, physical counts, history, balance recompute | Implemented |
| Low-stock dashboard query | Implemented |
| Vendor management, vendor catalog, negotiation profile | Implemented |
| Vendor paid-price history from purchase orders | Implemented |
| Purchase orders, approval queue, agent audit trail | Implemented |
| RAG foundation: ingestion, chunking, embeddings, pgvector, `/api/v1/knowledge/**` | Implemented |
| RAG chat assistant, forecasting, reorder, negotiation, anomaly agents | Planned |
| Frontend application | Not included |
| Public demo deployment or demo video | Not available |

The verified isolated suite contains **290 tests** (excluding `ApplicationTests`, which targets the local development database) and passes with `0` failures, `0` errors, and `0` skipped when run with Docker available.

> **Scope note:** StockSavvy is currently an API-first backend. Swagger UI is the only browser interface in the repository. Features are listed as implemented only when the controller, service, persistence, and relevant tests exist.

---

## Architecture

StockSavvy is a modular Spring Boot monolith with a clear separation between platform identity, tenant resolution, application services, and tenant-scoped persistence.

### System context

```mermaid
flowchart TB
    Client["Client<br/>HTTP / Swagger UI"]

    subgraph App["Spring Boot application"]
        Security["Spring Security<br/>stateless filter chain"]
        JwtFilter["JwtAuthenticationFilter<br/>RS256 bearer token"]
        Resolver["TenantSchemaResolver<br/>fail-closed tenant lookup"]
        Cache["tenantSchemas cache<br/>in-memory"]
        Context["TenantContext<br/>ThreadLocal tenant + schema"]
        Controllers["REST controllers<br/>auth · tenants · users · catalog · stock · vendors · dashboard"]
        Services["Application services<br/>transactions · ledger · balances · vendors"]
        JPA["Spring Data JPA / Hibernate"]
        HResolver["CurrentTenantIdentifierResolver"]
        Conn["MultiTenantConnectionProvider<br/>SET search_path"]
        Flyway["Flyway<br/>common and per-tenant migrations"]
    end

    subgraph DB["PostgreSQL 17"]
        Public[("public schema<br/>tenants · users · flyway history")]
        TenantA[("tenant_acme<br/>business tables")]
        TenantB[("tenant_other<br/>same business tables")]
    end

    Client --> Security --> JwtFilter
    JwtFilter --> Resolver
    Resolver --> Cache
    Resolver --> Public
    JwtFilter --> Context
    Context --> Controllers
    Controllers --> Services --> JPA
    JPA --> HResolver --> Conn
    Conn --> TenantA
    Conn --> TenantB
    Controllers -. "platform admin operations" .-> Public
    Flyway --> Public
    Flyway --> TenantA
    Flyway --> TenantB
```

There is no Redis, message broker, email provider, payment integration, or external AI service wired into the current implementation. The only cache is an in-memory `ConcurrentMapCacheManager` used for resolved tenant schemas.

### Request and tenant routing

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant S as Spring Security
    participant J as JwtAuthenticationFilter
    participant R as TenantSchemaResolver
    participant T as TenantContext
    participant H as Hibernate
    participant P as PostgreSQL

    C->>S: Request + Bearer JWT
    S->>J: Filter chain
    J->>J: Validate signature and expiry
    J->>R: resolveTenantSchema(tenant_id)
    R->>P: SELECT company_code, status FROM public.tenants
    P-->>R: tenant code + ACTIVE status
    R-->>J: tenant_acme (example)
    J->>T: Store tenant id + resolved schema
    J->>S: Authenticated principal
    S->>H: Controller and service invocation
    H->>P: SET search_path TO "tenant_acme", public
    H->>P: SQL against tenant-scoped tables
    P-->>C: JSON response
    Note over J,T: TenantContext is cleared in a finally block
```

The important routing rules are:

1. `POST /api/v1/auth/login` authenticates the user and issues a signed JWT containing `sub`, `tenant_id`, `role`, `iss`, `iat`, and `exp`.
2. `JwtAuthenticationFilter` validates the token, resolves the tenant schema, stores the tenant id and schema in `TenantContext`, and creates the Spring Security authentication.
3. `TenantSchemaResolver` queries `public.tenants` and rejects unknown, deleted, or non-`ACTIVE` tenants. It caches successful schema resolutions by tenant id.
4. `CurrentTenantIdentifierResolverImpl` supplies the schema to Hibernate. Platform administration resolves to `public`; a business request with a tenant id but no resolved schema fails rather than falling back to shared data.
5. `MultiTenantConnectionProviderImpl` quotes the validated schema name and runs `SET search_path TO "tenant_<code>", public`.
6. On connection release, the provider resets the `search_path` to `public`. If the reset fails, the connection is aborted instead of being returned to the pool.
7. The filter clears `TenantContext` in a `finally` block to prevent tenant state from leaking between requests.

Tenant selection is **not** accepted from request headers, query parameters, or request bodies. The tenant comes from the JWT issued at login.

### Schema-per-tenant isolation

```mermaid
flowchart TB
    subgraph Public["public schema"]
        T[tenants]
        U[users]
        FH1[flyway_schema_history]
    end

    subgraph TenantA["tenant_acme"]
        A1[categories]
        A2[products]
        A3[stock_mvts]
        A4[stock_balances]
        A5[stock_counts]
        A6[vendors]
        A7[vendor_products]
        A8[vendor_negotiation_profiles]
        FH2[flyway_schema_history]
    end

    subgraph TenantB["tenant_other"]
        B1[same business tables]
        FH3[flyway_schema_history]
    end

    Public -->|platform identity| TenantA
    Public -->|platform identity| TenantB
```

| Schema | Contents | Purpose |
|---|---|---|
| `public` | `tenants`, `users`, platform indexes, common Flyway history | Platform identity and tenant administration |
| `tenant_<code>` | Categories, products, stock ledger, balances, counts, vendors, tenant Flyway history | Fully isolated tenant business data |

Schema names are derived from a normalized company code and validated against `^[a-z0-9_]{1,50}$` before any SQL identifier is built. Tenant business tables do not carry a `tenant_id` column; the schema itself is the isolation boundary.

Provisioning is handled by `ProvisioningServiceImpl`: it creates the tenant schema, runs tenant migrations with a schema-scoped Flyway instance, and only then marks the tenant `ACTIVE`. `TenantSchemaMigrationRunner` re-applies pending tenant migrations to active tenants at startup when `TENANT_MIGRATIONS_ON_STARTUP=true`.

### Stock ledger model

The stock domain separates the **source of truth** from the **current projection**:

- `stock_mvts` is the append-only ledger. It records movement type, quantity, reason, timestamp, source, unit cost, and the resulting balance.
- `stock_balances` is a one-row-per-product projection containing `on_hand`, `reserved`, and an optimistic-lock `version`.
- `stock_counts` records a physical count, the system quantity at the time, the variance, and the adjustment movement when the variance is non-zero.
- `StockMovementPostedEvent` is published for every ledger write and is delivered after commit through `@TransactionalEventListener`.

```mermaid
erDiagram
    CATEGORY ||--o{ PRODUCT : contains
    PRODUCT ||--o{ STOCK_MVT : records
    PRODUCT ||--o| STOCK_BALANCE : projects
    PRODUCT ||--o{ STOCK_COUNT : counted
    STOCK_COUNT }o--o| STOCK_MVT : "adjustment movement"
    VENDOR ||--o{ VENDOR_PRODUCT : offers
    PRODUCT ||--o{ VENDOR_PRODUCT : sourced_by
    VENDOR ||--o| VENDOR_NEGOTIATION_PROFILE : configures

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
        varchar unit_of_measure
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
        numeric unit_cost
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
    VENDOR {
        varchar id PK
        varchar code
        varchar name
        varchar currency
        boolean active
    }
    VENDOR_PRODUCT {
        varchar id PK
        varchar vendor_id FK
        varchar product_id FK
        numeric unit_price
        varchar currency
        integer lead_time_days
        integer min_order_qty
        boolean active
    }
    VENDOR_NEGOTIATION_PROFILE {
        varchar vendor_id PK
        integer max_rounds_default
        boolean active
    }
```

Key invariants:

- A movement is never overwritten or deleted through the API. The legacy `/api/v1/stock-mvts` endpoints are read-only.
- An `OUT` movement is rejected with `409 Conflict` when it would make `on_hand` negative, except for an explicit physical-count adjustment.
- The balance row is locked with `SELECT ... FOR UPDATE` before a movement is applied. `@Version` adds an optimistic guard, and the database enforces `on_hand >= 0`.
- A physical count does not rewrite history; it writes a `COUNT_ADJUSTMENT` movement for the variance and links the count record to that movement.
- Soft-deleting a product hides it from catalog queries but preserves its historical ledger and count rows.
- `POST /api/v1/stock/products/{id}/recompute-balance` recalculates `on_hand` and `balance_after` from the ledger.

### Design decisions

| Decision | Rationale |
|---|---|
| Schema-per-tenant isolation | Stronger separation than a shared table, no tenant filter on every query, and a natural per-tenant migration boundary. |
| `public` for platform identity only | Tenant administration and authentication state are deliberately separated from business data. |
| Tenant identity from JWT only | Prevents a client from selecting another tenant through headers, query parameters, or request bodies. |
| Fail-closed tenant resolution | Unknown, deleted, or non-`ACTIVE` tenants never fall through to a shared schema. |
| Per-schema Flyway migrations | Each tenant schema has its own migration history and can be upgraded independently. |
| Append-only ledger plus balance projection | The ledger preserves auditability; the projection keeps current balances cheap to read and lock. |
| Pessimistic lock plus `@Version` plus CHECK constraint | Concurrency safety is enforced at both application and database layers. |
| After-commit movement events | Subscribers never observe a movement that was rolled back. |
| Soft delete for master data | Historical stock movements remain intact while products, categories, users, and vendors disappear from active queries. |
| In-memory tenant schema cache | Avoids repeated `public.tenants` lookups in a single-instance deployment. It is not a distributed cache. |

---

## Features

The sections below reflect the code in this repository. A feature is listed as implemented only when the relevant endpoint, service, persistence, and tests exist.

### Implemented Features

#### Authentication and authorization

- `POST /api/v1/auth/login` authenticates with username and password and returns a Bearer JWT.
- `POST /api/v1/auth/register` registers a new tenant in `PENDING` state and creates a disabled tenant administrator.
- `GET /api/v1/auth/me` returns the authenticated user's profile without password data.
- Passwords are hashed with BCrypt.
- JWTs are signed with RS256 and contain `sub`, `tenant_id`, and `role` claims.
- The security chain is stateless; `JwtAuthenticationFilter` validates the token on each request.
- Login rejects disabled users and users whose tenant is not `ACTIVE`.
- Authorization is enforced at both URL level in `SecurityConfig` and method level with `@PreAuthorize`.
- 401 and 403 responses use the shared JSON `ErrorResponse` shape.
- The five current authorities are `ROLE_PLATFORM_ADMIN`, `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR`, and `ROLE_USER`.

#### Tenant lifecycle and platform administration

- Public tenant registration creates a `PENDING` tenant and a disabled `ROLE_COMPANY_ADMIN` user.
- Platform administrators can list tenants and trigger `approve`, `activate`, `deactivate`, and `suspend` lifecycle operations.
- Approval is the provisioning path: it creates the tenant schema, runs per-tenant Flyway migrations, enables the tenant administrator, and marks the tenant `ACTIVE`.
- `PlatformAdminInitializer` idempotently creates the first platform administrator from `PLATFORM_ADMIN_*` environment variables.
- Active tenant schemas are checked for pending migrations at startup unless `TENANT_MIGRATIONS_ON_STARTUP=false`.

#### Multi-tenant data isolation

- Tenant identity is resolved from the JWT, not from a client-selected header or field.
- Each tenant's business data lives in a dedicated `tenant_<company_code>` schema.
- `TenantSchemaResolver` fails closed for unknown, deleted, or non-`ACTIVE` tenants.
- `MultiTenantConnectionProviderImpl` validates and quotes the schema identifier, sets `search_path`, resets it on release, and aborts dirty connections.
- Platform administration uses the `public` schema.
- Tenant context is cleared after every request.
- Integration tests exercise cross-tenant isolation for products, stock operations, low-stock queries, and vendors.

#### User management

- Tenant-scoped user creation, listing, lookup, update, soft delete, enable, and disable.
- Username and email uniqueness checks.
- `ROLE_PLATFORM_ADMIN` cannot be assigned through the tenant user API.
- Last active company administrator protection prevents demotion, deletion, or disabling of the final active admin.
- Users cannot delete or disable their own account through the management endpoints.

#### Catalog management

- Categories: create, update, get by id, paginated list, and soft delete.
- Category names are unique per tenant (case-insensitive).
- Deleting a category detaches its products before the category is soft-deleted.
- Products / SKUs: create, update, get by id, paginated list, lookup by SKU, and soft delete.
- Product search matches name or reference, case-insensitively.
- Product fields include reference, name, description, price, alert threshold, unit of measure, active flag, and optional category.
- Product references are unique per tenant among non-deleted products.
- Product soft delete preserves historical stock movement rows.

#### Stock ledger, balances, and stock operations

- Post an `IN` or `OUT` movement with a reason, optional timestamp, and comment.
- Receive stock through the dedicated receipt endpoint with optional purchase-order reference and unit cost.
- Record a physical count and automatically create a `COUNT_ADJUSTMENT` movement when the counted quantity differs from the system quantity.
- Query a product's movement history with movement-type and date-range filters plus pagination.
- Query the current balance for a product, including `on_hand`, `reserved`, and `available`.
- Recompute a product balance and movement `balance_after` values from the ledger.
- Oversell protection uses a pessimistic row lock, an optimistic `@Version`, and a database `on_hand >= 0` check.
- A concurrency test verifies that two simultaneous `OUT` movements cannot drive the balance negative.

#### Low-stock monitoring

- `GET /api/v1/dashboard/low-stock` returns products where `on_hand <= alert_threshold`.
- `GET /api/v1/stock/low-stock` exposes the same data through the stock API.
- Products without a balance row are treated as `on_hand = 0`.
- Results are sorted by severity using the on-hand to reorder-point ratio.
- An optional `limit` parameter restricts the response.
- Access is restricted to `ROLE_COMPANY_ADMIN` and `ROLE_ADMINISTRATOR`.
- Forecast-related fields (`daysOfCover`, `forecastDailyRate`, `trendPct`, `suggestedOrderQty`) exist in the response contract but are intentionally `null` until the forecasting phase is implemented.

#### Vendor management and pricing

- Vendor master records with name, code, email, phone, default lead time, currency, active flag, and notes.
- Vendor listing with pagination and an optional active filter.
- Vendor create, update, and soft delete.
- Vendor product catalog with unit price, currency, lead time, minimum order quantity, active flag, and validity dates.
- Duplicate vendor codes and duplicate vendor/product catalog entries are rejected.
- Vendor product validity ranges are validated in the service, DTO, and database.
- Price history returns the catalog list price, currency, and validity dates; `poPrices` is currently an empty list until purchase orders exist.
- Vendor negotiation profiles store floor price ratio, concession rate, and default maximum rounds. The response deliberately omits the floor price ratio and concession rate.
- Vendor reads are available to all tenant roles; writes, price history, and negotiation-profile changes are manager-only.

#### Cross-cutting platform behavior

- JPA auditing populates `created_at`, `created_by`, `updated_at`, and `updated_by`; background writes fall back to `SYSTEM`.
- Master-data soft delete is implemented with Hibernate `@SQLDelete` and `@SQLRestriction`.
- Pagination uses the shared `PageResponse<T>` contract.
- Centralized error handling maps validation, authentication, authorization, missing resources, conflicts, unsupported media types, and method errors to JSON responses.
- OpenAPI documentation includes a global Bearer authentication scheme.
- The PostgreSQL image includes the `pgvector` extension (`pgvector/pgvector:pg17`), `common/V2__enable_pgvector.sql` enables `vector` once in `public`, and tenant migrations `V9`–`V10` provision schema-isolated RAG storage (`knowledge_documents`, `knowledge_chunks` with `public.vector(768)`, and `rag_queries`).

#### RAG Knowledge Foundation (P4-T1)

- **Ingestion & Chunking:** Managers can upload `CONTRACT` documents (`PDF`, `DOCX`, `TXT`, up to `10 MB`) via `/api/v1/knowledge/documents` (extracted with Apache Tika and split with `SectionChunker`), while `VENDOR_CATALOG`, `PURCHASE_ORDER_PRICE`, and weekly `STOCK_REPORT` sources are ingested automatically after commit via `RecordChunker`.
- **Embeddings & Schema Isolation:** Uses Spring AI Ollama `EmbeddingModel` (`nomic-embed-text`, `app.rag.embedding-dimension: 768` locked to `public.vector(768)`). Changing the embedding dimension requires a new Flyway migration and full reindex (`POST /api/v1/knowledge/reindex`). Vector inserts/searches use schema-qualified `JdbcTemplate` queries validated via `TenantSchemaName` rather than Spring AI's single-schema `PgVectorStore`.
- **Retrieval Logging & Reconciliation:** `SimilaritySearchService` logs retrieved chunk IDs, filters, latency, and model in `rag_queries`. `KnowledgeStockReportReconciliationScheduler` reconciles weekly stock reports (including deleted products) daily at `02:15 UTC`.
- **Retention & Safety Policy:** Do not upload secrets or unnecessary personal data; uploads are capped at `10 MB`, soft-deleting a knowledge document removes its chunks, and failed re-ingestion preserves the previous `READY` chunks.

#### Legacy stock movement reads

- `GET /api/v1/stock-mvts`, `GET /api/v1/stock-mvts/{id}`, and `GET /api/v1/stock-mvts/product/{product-id}` remain available as read-only views.
- `PUT` and `DELETE` under `/api/v1/stock-mvts/**` are explicitly denied.
- New stock writes go through `/api/v1/stock/movements`, `/api/v1/stock/receipts`, and `/api/v1/stock/counts`.

### Planned Features

These capabilities are **not yet implemented** in the repository today (no LLM chat/gateway, forecasting, reorder, negotiation, or anomaly agents exist yet).

| Planned capability | Intended business value | Current state |
|---|---|---|
| **RAG retrieval & grounded chat (P4-T2)** | Retrieve relevant passages, query exact prices, and answer manager questions with citations. | Planned. Foundation ingestion, embeddings, vector search, and `rag_queries` logging (`P4-T1`) are implemented. |
| **Demand Forecasting Agent** | Estimate future demand, days of cover, trend, and suggested reorder quantity from movement history. | Planned. Low-stock response fields are reserved but return `null`. |
| **Reorder Agent** | Combine low-stock signals, forecasts, vendor terms, and lead times into a draft purchase order for human approval. | Planned; depends on purchase orders, forecasting, and approvals. |
| **Supplier Negotiation Agent** | Run a bounded, multi-round negotiation grounded in vendor price history and contract terms, with human approval for outbound messages. | Planned. Only the vendor negotiation-profile storage exists. |
| **Anomaly Detection Agent** | Flag unusual movements such as after-hours adjustments or repeated small count corrections, with a readable explanation. | Planned; read-only with respect to stock. |
| **Aggregate management dashboard** | Provide a single view of stock health, low-stock items, vendor exposure, and operational KPIs. | Planned. Only the low-stock view exists. |
| **Demo data, frontend, and defense artifacts** | Make the end-to-end workflow demonstrable for reviewers and users. | Planned. No frontend, seeder, or demo recording is included. |
| **Persona and RBAC completion** | Add manager/staff demo personas and richer role annotations on top of the current five authorities. | Planned. The current role model is the legacy five-role model. |

The four AI capabilities are intentionally separated by responsibility: forecasting is numeric and does not require approval; reordering drafts spend and must be approved; negotiation is a multi-step external workflow with per-message approval; anomaly detection observes and flags but never writes stock. This separation is part of the intended architecture, not a claim that those agents exist today.

---

## Screenshots and Demo

### Current availability

**No application screenshots, screen recordings, or public demo links are committed to this repository.** There is also no frontend application in the repository. The only browser-based interface currently available is the locally generated Swagger UI described in [API Documentation](#api-documentation).

### Suggested screenshots for a future update

When the demo and UI work is ready, the most useful captures would be:

1. Swagger UI with the global **Authorize** button and the endpoint groups visible.
2. Tenant registration and platform approval flow.
3. Product catalog search and SKU detail.
4. Stock receipt followed by the product's movement history.
5. A physical count with a non-zero variance and its linked adjustment movement.
6. Low-stock dashboard JSON or UI sorted by severity.
7. Vendor catalog and price-history view.
8. A future approval queue and negotiation transcript once those features exist.

### Demo video / live demo

No public demo URL or video is available. When one is recorded, it should show the local setup, tenant onboarding, stock receipt, stock issue, physical count, low-stock result, and vendor catalog without requiring manual database edits.

Do not treat the absence of screenshots as evidence that the API is incomplete; the backend is exercised through automated tests and Swagger UI. Conversely, no screenshot should be added until it reflects the actual running application.

---

## Technology Stack

| Category | Technology | Version / notes |
|---|---|---|
| Language | Java | 21 |
| Framework | Spring Boot | 4.1.2 |
| Web | Spring MVC | 7.0.10 (Boot-managed) |
| Persistence | Spring Data JPA / Hibernate | Hibernate 7.4.13.Final |
| Database | PostgreSQL | 17, via `pgvector/pgvector:pg17` |
| JDBC driver | PostgreSQL JDBC | 42.7.14 |
| Database migrations | Flyway | 12.4.0, common and per-tenant locations |
| Security | Spring Security | 7.1.2 |
| Tokens | JJWT | 0.12.6, RS256 |
| Password hashing | BCrypt | Spring Security `BCryptPasswordEncoder` |
| API documentation | springdoc-openapi | 3.2.0, Swagger UI enabled |
| Caching | Spring Cache abstraction | In-memory `ConcurrentMapCacheManager` for `tenantSchemas`; no Redis |
| Validation | Jakarta Bean Validation | Spring Boot starter validation |
| Boilerplate reduction | Lombok | Annotation processing configured in `pom.xml` |
| Testing | JUnit 5, Mockito, MockMvc, Spring Security Test | Boot-managed test starters |
| Integration testing | Testcontainers | 1.20.6, PostgreSQL 17 with pgvector |
| AI / Document Parsing | Spring AI Ollama, Apache Tika | `spring-ai-bom` `2.0.3` (`nomic-embed-text`, 768 dims), Tika `3.4.0` |
| Build | Maven Wrapper | Maven 3.10.0, wrapper 3.3.4 |
| Local infrastructure | Docker Compose | PostgreSQL only; no application container |
| Frontend | None | Swagger UI is the only browser interface |

The `pgvector` extension is enabled by `src/main/resources/db/migration/common/V2__enable_pgvector.sql`, and tenant-scoped RAG ingestion, chunking, embeddings, schema-qualified vector search, and `rag_queries` logging are implemented in `V9`/`V10` and `agents/rag/`. Grounded RAG chat (`P4-T2`) is planned next.

---

## Getting Started

### Prerequisites

- **JDK 21** (`java -version`)
- **Docker** with Docker Compose, for the local PostgreSQL container and Testcontainers
- **Git**
- The included **Maven Wrapper** (no separate Maven installation required)
- Free local ports **5434** for PostgreSQL and **8080** for the application

Optional but useful: `curl`, `psql`, or a PostgreSQL client for inspecting schemas and migration history.

### 1. Clone the repository

```bash
git clone https://github.com/Ali-Ragab214/smart-inventory-management.git
cd smart-inventory-management
```

The Maven artifact name and the Java package retain the historical spelling `saas-multi-tennant-app` / `saas_multi_tennant_app`. This is intentional; the README uses **StockSavvy** as the product name.

### 2. Start PostgreSQL

The Compose file starts a PostgreSQL 17 container with the pgvector extension available, publishes port `5434`, and creates the `saas-app-db` database.

```bash
docker compose up -d
docker compose ps
```

The defaults in `docker-compose.yml` are suitable for local development. The `postgres_data` volume persists data between restarts. To start from a completely clean database:

```bash
docker compose down -v
docker compose up -d
```

> **Warning:** `docker compose down -v` deletes the local database volume. Use it only when you intend to discard local data.

If you prefer an existing PostgreSQL 17 instance, create the database, make the `vector` extension available, and set the `DB_*` environment variables described below.

**Redis is not required.** The project has no Redis dependency, no Redis configuration, and no Redis service. Tenant schema resolution uses an in-process cache.

### 3. Generate local JWT keys

The application loads an RS256 private/public key pair from the classpath. The key files are intentionally **gitignored** and are not present in a fresh clone.

Create a local development key pair under `src/main/resources/certs/`:

```bash
mkdir -p src/main/resources/certs

openssl genpkey \
  -algorithm RSA \
  -pkeyopt rsa_keygen_bits:2048 \
  -out src/main/resources/certs/private_key.pem

openssl rsa \
  -pubout \
  -in src/main/resources/certs/private_key.pem \
  -out src/main/resources/certs/public_key.pem
```

The default configuration expects `certs/private_key.pem` and `certs/public_key.pem` on the classpath. If you use different paths, set `JWT_PRIVATE_KEY_PATH` and `JWT_PUBLIC_KEY_PATH` to classpath-relative resource names.

> **Security:** Never commit the generated private key. Use a managed secret store and rotated keys outside local development.

### 4. Configure environment variables

The application imports an optional local `.env` file and also reads standard environment variables. The Compose file uses the same `DB_*` variables.

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring profile |
| `SERVER_PORT` | `8080` | HTTP port |
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5434` | PostgreSQL port |
| `DB_NAME` | `saas-app-db` | Database name |
| `DB_USER` | `postgres` | Database user |
| `DB_PASSWORD` | `postgres` | Local development password; override outside local use |
| `JWT_PRIVATE_KEY_PATH` | `certs/private_key.pem` | Classpath-relative private key |
| `JWT_PUBLIC_KEY_PATH` | `certs/public_key.pem` | Classpath-relative public key |
| `JWT_ACCESS_TOKEN_EXPIRATION` | `86400000` | Token lifetime in milliseconds (24 hours) |
| `PLATFORM_ADMIN_USERNAME` | empty | Initial platform admin username |
| `PLATFORM_ADMIN_EMAIL` | empty | Initial platform admin email |
| `PLATFORM_ADMIN_PASSWORD` | empty | Initial platform admin password |
| `TENANT_MIGRATIONS_ON_STARTUP` | `true` | Run pending tenant migrations on startup |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Ollama base URL for `nomic-embed-text` (768-dim) embeddings |

A minimal local `.env` can look like this. The `.env` file is gitignored.

```bash
DB_HOST=localhost
DB_PORT=5434
DB_NAME=saas-app-db
DB_USER=postgres
DB_PASSWORD='<local-db-password>'
```

The first startup also needs a platform administrator when none exists. Set the three variables before running the application:

```bash
export PLATFORM_ADMIN_USERNAME='platform_admin'
export PLATFORM_ADMIN_EMAIL='platform-admin@example.com'
export PLATFORM_ADMIN_PASSWORD='<strong-local-password>'
```

`PlatformAdminInitializer` only creates the admin when no `ROLE_PLATFORM_ADMIN` user exists. If one already exists, these values are not needed. If no platform admin exists and any of the three values is blank, startup fails with an `IllegalStateException`.

If your local `.env` contains a different database password than the exported `DB_PASSWORD`, keep the Compose container and the application aligned. Environment variables take precedence over the imported `.env` file.

### 5. Run the application

```bash
./mvnw spring-boot:run
```

The API starts on `http://localhost:8080` by default.

For a packaged run:

```bash
./mvnw clean package -DskipTests
java -jar target/saas-multi-tennant-app-0.0.1-SNAPSHOT.jar
```

### 6. Open Swagger UI

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`

Use the **Authorize** button with `Bearer <access-token>` after logging in.

### 7. First-run smoke test

A typical first run is:

1. Register a tenant with `POST /api/v1/auth/register`.
2. Log in as the configured platform administrator with `POST /api/v1/auth/login`.
3. List tenants with `GET /api/v1/tenants` and approve the new tenant with `POST /api/v1/tenants/{id}/approve`.
4. Log in as the tenant administrator.
5. Create categories, products, stock receipts, and stock movements under the tenant account.

Example login request:

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{
    "username": "platform_admin",
    "password": "<platform-password>"
  }'
```

The response contains `accessToken` and `tokenType`. Send the token on subsequent requests:

```bash
curl http://localhost:8080/api/v1/tenants \
  -H "Authorization: Bearer <access-token>"
```

### Database migrations

Flyway runs automatically at startup. Common migrations are applied to `public`; tenant migrations are applied per schema.

| Scope | Version | Purpose |
|---|---|---|
| Common | `V1` | Creates `public.tenants` and `public.users` with indexes and constraints |
| Common | `V2` | Enables the PostgreSQL `vector` extension |
| Tenant | `V1` | Creates `categories`, `products`, and the original `stock_mvts` table |
| Tenant | `V2` | Adds product unit-of-measure, active flag, and supporting index |
| Tenant | `V3` | Extends the stock ledger and creates `stock_balances` and `stock_counts` |
| Tenant | `V4` | Adds low-stock dashboard indexes |
| Tenant | `V5` | Creates vendors, vendor products, and vendor negotiation profiles |
| Tenant | `V6` | Adds case-insensitive vendor-code uniqueness and additional check constraints |
| Tenant | `V7` | Creates purchase orders, lines, and tenant-scoped PO sequence |
| Tenant | `V8` | Creates `agent_runs`, `agent_run_logs`, and `approval_requests` |
| Tenant | `V9` | Creates `knowledge_documents`, `knowledge_chunks` (`public.vector(768)`), and `rag_queries` |
| Tenant | `V10` | Adds optimistic `version` and `ingestion_attempt_id` to `knowledge_documents` |

Do not edit an already-applied migration. Add a new version instead. If you changed a migration locally after it was applied and see a checksum mismatch, reset the local volume (for disposable data) or use a Flyway repair workflow; do not rewrite migration history in a shared database.

### Troubleshooting

| Symptom | Likely cause | Resolution |
|---|---|---|
| `Private key not found` or JWT startup failure | `src/main/resources/certs/` is missing or empty | Generate the local RS256 key pair as shown above. |
| `Missing or invalid platform admin configuration` | No platform admin exists and `PLATFORM_ADMIN_*` is blank | Export the three variables or create the admin through a controlled migration/seed process. |
| Flyway checksum mismatch | An applied migration file was edited | Reset the disposable local database or repair the history; add a new migration for real changes. |
| Testcontainers Docker API negotiation error | Client/server API version mismatch | Run tests with `-DargLine='-Dapi.version=1.43'`. |
| Connection refused on `5434` | PostgreSQL container is not running | Run `docker compose up -d` and check `docker compose ps`. |

---

## API Documentation

### Interactive documentation

Swagger UI is enabled by `springdoc.swagger-ui.enabled: true` and is publicly reachable in the current security configuration.

- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- **Authentication scheme:** global HTTP Bearer JWT (`bearerAuth`)

There is no publicly hosted Swagger instance. The URLs above are local development URLs only.

### Authentication

```http
Authorization: Bearer <access-token>
```

The token is returned by `POST /api/v1/auth/login`. The JWT is signed with RS256 and includes the user id, tenant id, and role. A platform administrator has no tenant id; tenant users must belong to an `ACTIVE` tenant to log in.

### Endpoint groups

<details>
<summary><strong>Authentication</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| POST | `/api/v1/auth/login` | Exchange credentials for a JWT | Public |
| POST | `/api/v1/auth/register` | Register a pending tenant and its admin user | Public |
| GET | `/api/v1/auth/me` | Return the current user's profile | Authenticated |

</details>

<details>
<summary><strong>Tenant administration</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| GET | `/api/v1/tenants` | List tenants with pagination | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/approve` | Approve a tenant and provision its schema | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/activate` | Activate a pending tenant | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/deactivate` | Mark an active tenant inactive | `ROLE_PLATFORM_ADMIN` |
| POST | `/api/v1/tenants/{id}/suspend` | Suspend an active tenant | `ROLE_PLATFORM_ADMIN` |

> Approval is the path that provisions a schema. The separate activate endpoint only changes status; use approval for a new tenant that needs a database schema.

</details>

<details>
<summary><strong>User management</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| POST | `/api/v1/users` | Create a tenant user | `ROLE_COMPANY_ADMIN` |
| GET | `/api/v1/users` | List tenant users | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/users/{user-id}` | Get a tenant user | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/users/{user-id}` | Update a tenant user | `ROLE_COMPANY_ADMIN` |
| DELETE | `/api/v1/users/{user-id}` | Soft-delete a tenant user | `ROLE_COMPANY_ADMIN` |
| PUT | `/api/v1/users/{user-id}/enable` | Enable a tenant user | `ROLE_COMPANY_ADMIN` |
| PUT | `/api/v1/users/{user-id}/disable` | Disable a tenant user | `ROLE_COMPANY_ADMIN` |

</details>

<details>
<summary><strong>Catalog: categories and products</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| POST | `/api/v1/categories/create` | Create a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/categories/update/{id}` | Update a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/categories/{id}` | Get a category | All tenant roles |
| GET | `/api/v1/categories` | List categories with pagination | All tenant roles |
| DELETE | `/api/v1/categories/delete/{id}` | Soft-delete a category | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| POST | `/api/v1/products` | Create a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/products/{product-id}` | Update a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/products/{product-id}` | Get a product | All tenant roles |
| GET | `/api/v1/products` | List products; supports `search`, `page`, `size` | All tenant roles |
| GET | `/api/v1/products/by-sku/{reference}` | Get a product by SKU / reference | All tenant roles |
| DELETE | `/api/v1/products/{product-id}` | Soft-delete a product | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

</details>

<details>
<summary><strong>Stock operations</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| POST | `/api/v1/stock/movements` | Post an `IN` or `OUT` movement | All tenant roles |
| POST | `/api/v1/stock/receipts` | Receive stock with optional PO reference and unit cost | All tenant roles |
| POST | `/api/v1/stock/counts` | Record a physical count and adjust on variance | All tenant roles |
| GET | `/api/v1/stock/products/{id}/movements` | Movement history with `type`, `from`, `to`, `page`, `size` | All tenant roles |
| GET | `/api/v1/stock/products/{id}/balance` | Current balance for a product | All tenant roles |
| GET | `/api/v1/stock/low-stock` | Low-stock list; alias of the dashboard endpoint | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| POST | `/api/v1/stock/products/{id}/recompute-balance` | Rebuild balance and `balance_after` from the ledger | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

</details>

<details>
<summary><strong>Legacy stock movement reads</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| GET | `/api/v1/stock-mvts` | Paginated ledger rows across products | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR` |
| GET | `/api/v1/stock-mvts/{stock-mvt-id}` | One ledger row | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR`, `ROLE_SALES_OPERATOR` |
| GET | `/api/v1/stock-mvts/product/{product-id}` | Paginated ledger rows for one product | All tenant roles |

These endpoints are read-only. The per-product response is intentionally smaller than the newer `/api/v1/stock/products/{id}/movements` response.

</details>

<details>
<summary><strong>Vendors and pricing</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| GET | `/api/v1/vendors` | List vendors; supports `active`, `page`, `size` | All tenant roles |
| GET | `/api/v1/vendors/{vendor-id}` | Get a vendor | All tenant roles |
| POST | `/api/v1/vendors` | Create a vendor | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/vendors/{vendor-id}` | Update a vendor | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| DELETE | `/api/v1/vendors/{vendor-id}` | Soft-delete a vendor | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/vendors/{vendor-id}/products` | List a vendor's catalog entries | All tenant roles |
| POST | `/api/v1/vendors/{vendor-id}/products` | Add a product to a vendor catalog | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/vendors/{vendor-id}/products/{product-id}` | Update a vendor catalog entry | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/vendors/{vendor-id}/products/{product-id}/price-history` | Catalog price plus PO-based history (PO history empty for now) | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| PUT | `/api/v1/vendors/{vendor-id}/negotiation-profile` | Create or update negotiation simulation parameters | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

</details>

<details>
<summary><strong>Knowledge &amp; RAG ingestion</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| POST | `/api/v1/knowledge/documents` | Upload and ingest a `CONTRACT` (`PDF`/`DOCX`/`TXT`, max 10 MB) | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/knowledge/documents` | List knowledge documents (`sourceType`, `vendorId`, `sku`, `page`, `size`) | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| GET | `/api/v1/knowledge/documents/{id}` | Get document metadata, status, error, and chunk count | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| DELETE | `/api/v1/knowledge/documents/{id}` | Delete chunks and soft-delete the document | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| POST | `/api/v1/knowledge/documents/{id}/reingest` | Re-chunk and re-embed a document safely | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |
| POST | `/api/v1/knowledge/reindex` | Reindex tenant knowledge sources (optional `sourceType`) | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

</details>

<details>
<summary><strong>Dashboard</strong></summary>

| Method | Path | Purpose | Access |
|---|---|---|---|
| GET | `/api/v1/dashboard/low-stock` | Low-stock items sorted by severity; optional `limit` | `ROLE_COMPANY_ADMIN`, `ROLE_ADMINISTRATOR` |

The dashboard currently exposes only the low-stock view. Aggregate KPIs and a full management dashboard are planned.

</details>

### Error format

Errors use a consistent JSON shape:

```json
{
  "timestamp": "2026-01-01T12:00:00",
  "status": 409,
  "error": "Conflict",
  "message": "Insufficient stock for product SKU-118: on_hand=2, requested=5",
  "path": "/api/v1/stock/movements"
}
```

The mapped status codes include `400`, `401`, `403`, `404`, `405`, `409`, `415`, and `500`.

---

## Testing

Run the isolated verification suite against Testcontainers (`pgvector/pgvector:pg17`) with:

```bash
./mvnw -o -Daether.syncContext.named.factory=noop clean verify -Dtest=!ApplicationTests -DargLine='-Dapi.version=1.43'
```

At the time of writing, this runs **290 tests** with `0` failures, `0` errors, and `0` skipped (`ApplicationTests` is excluded so verification never touches the local development database).

The test suite covers:

| Layer | Coverage |
|---|---|
| Unit tests | Stock ledger posting, insufficient-stock rejection, receipts, counts, recompute, low-stock mapping, user rules |
| Mapper tests | Product, stock movement, stock balance, stock count, vendor responses, and serialization |
| Controller / security tests | Status codes, validation errors, role enforcement, 401/403 behavior, legacy stock-movement write denial |
| Testcontainers integration tests | Two independently migrated tenant schemas, cross-tenant isolation, concurrency, after-commit events, append-only history, vendor constraints, low-stock boundaries |

Specific integration scenarios include:

- Two parallel `OUT` movements against `on_hand = 1`; exactly one succeeds and the other is rejected.
- Data written under tenant schema A is invisible from tenant schema B.
- `StockMovementPostedEvent` is delivered after commit and suppressed on rollback.
- Soft-deleting a product leaves its historical `stock_mvts` rows unchanged.
- `on_hand` matches the ledger sum after mixed `IN` and `OUT` operations.
- Low-stock queries include boundary values and products with no balance row.
- Vendor codes and catalog entries remain tenant-scoped, and database constraints reject invalid prices, lead times, MOQ values, and date ranges.

> **Docker requirement:** Testcontainers uses `pgvector/pgvector:pg17` and requires a running Docker daemon. Integration tests are annotated with `@Testcontainers(disabledWithoutDocker = true)`, so they are skipped when Docker is unavailable. On Docker versions where the client API negotiation fails, use the `-DargLine='-Dapi.version=1.43'` command shown above.
>
> The Spring context test also expects the local PostgreSQL container to be available. Start it with `docker compose up -d` before running the suite.

---

## Project Structure

```text
src/main/java/ali/ragab/saas_multi_tennant_app/
|-- auth/             Login, registration, and current-user endpoint
|-- common/           Base entity and page response
|-- config/           Tenant context, schema resolution, migrations, auditing,
|                     caching, platform admin initialization, OpenAPI
|-- controllers/      REST controllers
|-- entities/         JPA entities and enums
|-- events/           Stock movement domain event
|-- exceptions/       Domain exceptions and global handler
|-- mappers/          Hand-written DTO mappers
|-- properties/       Typed configuration properties
|-- repositories/     Spring Data JPA repositories
|-- requests/         Request DTOs
|-- responses/        Response DTOs
|-- security/         JWT filter, token service, security configuration
`-- services/         Service interfaces and implementations

src/main/resources/
|-- application.yml
|-- certs/            Local RS256 key pair (gitignored; generate locally)
`-- db/migration/
    |-- common/       Public schema migrations
    `-- tenant/       Per-tenant schema migrations

src/test/java/ali/ragab/saas_multi_tennant_app/
|-- auth/             Authentication tests
|-- config/           Tenant resolver, context, connection provider, admin tests
|-- controllers/      MockMvc and security tests
|-- exceptions/       Error mapping tests
|-- integration/      Testcontainers integration tests
|-- mappers/          DTO mapping tests
|-- responses/        Serialization tests
|-- security/         Authentication entry-point tests
`-- services/         Service unit tests
```

Key implementation files:

- [SecurityConfig.java](src/main/java/ali/ragab/saas_multi_tennant_app/security/SecurityConfig.java)
- [JwtAuthenticationFilter.java](src/main/java/ali/ragab/saas_multi_tennant_app/security/JwtAuthenticationFilter.java)
- [TenantSchemaResolver.java](src/main/java/ali/ragab/saas_multi_tennant_app/config/TenantSchemaResolver.java)
- [MultiTenantConnectionProviderImpl.java](src/main/java/ali/ragab/saas_multi_tennant_app/config/MultiTenantConnectionProviderImpl.java)
- [StockLedgerServiceImpl.java](src/main/java/ali/ragab/saas_multi_tennant_app/services/impl/StockLedgerServiceImpl.java)
- [VendorServiceImpl.java](src/main/java/ali/ragab/saas_multi_tennant_app/services/impl/VendorServiceImpl.java)
- [DashboardServiceImpl.java](src/main/java/ali/ragab/saas_multi_tennant_app/services/impl/DashboardServiceImpl.java)
- [application.yml](src/main/resources/application.yml)
- [docker-compose.yml](docker-compose.yml)

---

## Security

### Role matrix

| Role | Scope | Main access |
|---|---|---|
| `ROLE_PLATFORM_ADMIN` | `public` schema | Tenant listing and lifecycle administration |
| `ROLE_COMPANY_ADMIN` | tenant schema | Full tenant management: users, catalog, stock, vendors, low-stock dashboard |
| `ROLE_ADMINISTRATOR` | tenant schema | Catalog, stock, vendors, low-stock dashboard, user reads |
| `ROLE_SALES_OPERATOR` | tenant schema | Catalog and stock operations, vendor reads, legacy movement reads |
| `ROLE_USER` | tenant schema | Catalog and stock operations, vendor reads, per-product legacy movement reads |

### Authentication and isolation controls

- Stateless JWT authentication with RS256 signatures.
- BCrypt password hashing.
- Tenant users can log in only while their tenant is `ACTIVE`.
- Tenant id and role are carried in the signed token, not trusted from request data.
- Unknown, deleted, or inactive tenants fail closed during schema resolution.
- The database connection's `search_path` is set per request and reset on release.
- Dirty connections are aborted rather than returned to the pool.
- `PUT` and `DELETE` on the legacy stock-movement paths are explicitly denied.
- All other unmatched requests are denied by the `anyRequest().denyAll()` rule.

### Development security defaults to review before deployment

The current configuration is development-oriented:

- CORS allows all origins in `SecurityConfig`.
- SQL logging is enabled globally with `spring.jpa.show-sql: true`.
- Swagger UI and `/v3/api-docs` are publicly accessible.
- The local database password is a development default.
- JWT keys are generated locally and are not managed by a secret store.
- Token refresh, revocation, rate limiting, and audit logging of failed authentication are not implemented.

Before a production deployment, restrict CORS, disable verbose SQL logging, protect or disable Swagger, use managed secrets and rotated RSA keys, require HTTPS, and add the operational controls appropriate for the deployment environment.

---

## Known Limitations and Production Hardening

| Limitation | Current behavior |
|---|---|
| Backend only | No frontend application is included; Swagger UI is the only browser interface. |
| No production deployment | No public demo URL, hosted environment, or demo video is available. |
| Tenant activation vs. provisioning | Approval provisions a schema. The separate activate endpoint only changes status; use approval for a new tenant. |
| Purchase orders | No purchase-order entity or workflow exists. Receipts store an optional PO reference as a source value only. |
| Vendor paid-price history | Price history returns catalog data; PO-based paid prices are empty until purchase orders are implemented. |
| Forecasting fields | Low-stock `daysOfCover`, `forecastDailyRate`, `trendPct`, and `suggestedOrderQty` are always `null` until forecasting is implemented. |
| AI and RAG | No agent, LLM gateway, embedding, retrieval, scheduler, approval, or audit-run implementation exists. |
| Tenant cache | Schema resolution uses an in-memory cache. It is not distributed and should be reviewed when tenant status changes or when running multiple application instances. |
| Production hardening | CORS, SQL logging, Swagger exposure, secret management, TLS, rate limiting, and token revocation need to be addressed before production use. |
| License | No license file is currently present in the repository. |

---

## Roadmap

| Phase | Capability | Status |
|---|---|---|
| Foundation | Tenant registration, approval, provisioning, JWT auth, RBAC, schema isolation | Implemented |
| Phase 1 | Products / SKUs and category management | Implemented |
| Phase 1 | Append-only stock ledger, balances, receipts, issues, counts, history | Implemented |
| Phase 1 | Low-stock dashboard query | Implemented |
| Phase 2 | Vendor management and vendor catalog | Implemented |
| Phase 2 | Vendor paid-price history from purchase orders | Implemented |
| Phase 2 | Purchase orders and receipt linkage | Implemented |
| Phase 3 | Approval queue and agent audit trail | Implemented |
| Phase 4 | RAG foundation: ingestion, chunking, embeddings, pgvector retrieval | Implemented |
| Phase 4 | Grounded chat / retrieval API | Planned |
| Phase 5 | Demand Forecasting Agent | Planned |
| Phase 6 | Reorder / Restock Automation Agent | Planned |
| Phase 7 | Vendor Negotiation Agent (flagship) | Planned |
| Phase 8 | Anomaly / Fraud Detection Agent | Planned |
| Phase 9 | Aggregate dashboard, demo data, UI, and defense artifacts | Planned |
| Cross-cutting | Manager/staff persona completion and richer role annotations | Planned |

The sequencing follows a dependency chain: tenant isolation and the stock ledger must be trustworthy before forecasting, reordering, negotiation, or anomaly detection can be meaningful. Human approval is an architectural requirement implemented in Phase 3 (`ApprovalService` / `AgentRunService`) before any agent commits spend or sends external messages.

---

## Contributing and Contact

Bug reports, design feedback, and focused pull requests are welcome. For substantial changes, open an issue first so the schema-per-tenant model, append-only ledger invariants, and migration conventions remain consistent.

This repository does not currently include a `CONTRIBUTING.md`, a code of conduct, or a license file. Please avoid assuming reuse rights until a license is added.

**Maintainer:** Ali Ragab

- GitHub: [@Ali-Ragab214](https://github.com/Ali-Ragab214)
- Repository: [Ali-Ragab214/smart-inventory-management](https://github.com/Ali-Ragab214/smart-inventory-management)

---

## License

No license file is currently included in this repository. Until a license is added, the source is provided for viewing and evaluation; reuse and redistribution rights are not granted by default.

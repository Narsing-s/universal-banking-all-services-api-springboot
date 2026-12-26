# Universal Banking — Spring Boot API

A Java 17 / Spring Boot reimplementation of the MuleSoft Universal Banking All Services API. This repository is a separate implementation; it does not modify the MuleSoft project.

## Architecture

```text
Postman / Web / Mobile clients
            |
            v
Spring Boot REST API (port 8081)
            |
            +-- Controllers + request validation
            +-- Banking service / transaction boundaries
            +-- JDBC + PostgreSQL JSONB records
            |
            v
Supabase PostgreSQL
  bank_accounts | bank_transactions
  banking_records | otp_challenges
```

## Database: Supabase instead of Snowflake

Yes. Supabase PostgreSQL is the operational database for this application. It supports relational constraints, indexes, JSONB, SQL transactions and row locking. This is a better fit for account balances and transactional banking workflows than a Snowflake analytics warehouse.

Create/use a Supabase project, then copy its **direct or session-pooler PostgreSQL JDBC connection string** from Project Settings → Database. The app uses JDBC, not the Supabase browser API. Keep the database password server-side.

Set environment variables (PowerShell example):

```powershell
$env:SPRING_DATASOURCE_URL="jdbc:postgresql://db.<project-ref>.supabase.co:5432/postgres?sslmode=require"
$env:SPRING_DATASOURCE_USERNAME="postgres"
$env:SPRING_DATASOURCE_PASSWORD="<your-database-password>"
```

For networks that cannot reach the direct database host, use Supabase's session pooler connection details and its supplied host/port/user format. Do not use a transaction pooler for long-lived JDBC sessions unless configured appropriately.

Flyway creates the initial schema on startup from `src/main/resources/db/migration`.

## Run locally

Requirements: JDK 17+, Maven 3.9+, Supabase PostgreSQL project.

```bash
git clone https://github.com/Narsing-s/universal-banking-all-services-api-springboot.git
cd universal-banking-all-services-api-springboot
mvn spring-boot:run
```

Health: `GET http://localhost:8081/health`

Build/test: `mvn clean verify`

## API catalogue

| Capability | Endpoints |
|---|---|
| Health | `GET /health` |
| OTP | `POST /auth/otp/generate`, `POST /auth/otp/verify` |
| Accounts | `GET/POST /accounts`, `GET/PATCH/DELETE /accounts/{accountNumber}` |
| Cash operations | `POST /accounts/{accountNumber}/deposit`, `POST /accounts/{accountNumber}/withdraw` |
| Statements | `GET /accounts/{accountNumber}/transactions` |
| Payments | `POST /payments/upi`, `/imps`, `/neft`, `/rtgs` |
| Cards | `GET/POST /cards` |
| Loans | `GET/POST /loans`, `GET /loans/{applicationId}` |
| Deposits | `GET/POST /fixed-deposits`, `GET/POST /recurring-deposits` |
| Beneficiaries | `GET/POST /beneficiaries`, `GET/DELETE /beneficiaries/{id}` |
| Transfers | `GET/POST /money-transfer` |
| Salary | `GET/POST /salary`, `GET /salary/{salaryId}` |
| Assistance | `POST /assistance/whatsapp` |

## Important implementation notes

- Account deposits, withdrawals and internal demo transfers use database transactions and row locks to prevent lost balance updates.
- Every account movement writes a transaction ledger row.
- OTP values are stored as bcrypt hashes in PostgreSQL and are not returned in API responses. An SMS/email delivery adapter must be configured before OTP can be used end-to-end.
- Card, loan, deposit, beneficiary and salary requests are currently persisted as typed JSONB records. Product-specific lifecycle rules, approvals, interest calculations, card tokenization and soft deletion are follow-up implementation work.
- UPI/IMPS/NEFT/RTGS endpoints currently demonstrate an internal ledger transfer only. They are **not connected to NPCI, a bank, or live payment rails**.
- WhatsApp is an adapter placeholder. Provider credentials must be stored as server-side secrets.
- This is a development/demo foundation, not a production banking platform. Add authentication/authorization, rate limiting, idempotency keys, audit controls, fraud checks, encryption/key management, monitoring, and compliance review before any real customer or money use.

## Security

Never commit database passwords, Supabase secret/service-role keys, OTPs, SMTP app passwords, payment credentials or customer data. Use environment variables or a secrets manager. Do not expose the PostgreSQL connection string in browser code. Use synthetic test data only.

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

# Optional SMTP delivery for OTP email (Gmail example)
$env:MAIL_HOST="smtp.gmail.com"
$env:MAIL_PORT="587"
$env:MAIL_USERNAME="your-email@gmail.com"
$env:MAIL_PASSWORD="<gmail-app-password>"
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
- OTP values are stored as bcrypt hashes in PostgreSQL, expire after five minutes, and are never returned in API responses. When SMTP is configured, the API emails the OTP to the active customer email on file; otherwise the response reports `emailStatus: NOT_SENT`. Never accept a client-supplied OTP delivery address.
- Card, loan, deposit, beneficiary and salary requests are currently persisted as typed JSONB records. Product-specific lifecycle rules, approvals, interest calculations, card tokenization and soft deletion are follow-up implementation work.
- UPI/IMPS/NEFT/RTGS endpoints currently demonstrate an internal ledger transfer only. They are **not connected to NPCI, a bank, or live payment rails**.
- WhatsApp is an adapter placeholder. Provider credentials must be stored as server-side secrets.
- This is a development/demo foundation, not a production banking platform. Add authentication/authorization, rate limiting, idempotency keys, audit controls, fraud checks, encryption/key management, monitoring, and compliance review before any real customer or money use.

## OTP email setup

For Gmail, enable 2-Step Verification and create an App Password. Set `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME` and `MAIL_PASSWORD` as deployment environment variables (not in Git). The app attempts email delivery after storing the hashed OTP challenge. The original Mule flow also used WhatsApp/SMS branches; those external providers are intentionally not called until their server-side credentials and consent/compliance configuration are supplied.

## Security

Never commit database passwords, Supabase secret/service-role keys, OTPs, SMTP app passwords, payment credentials or customer data. Use environment variables or a secrets manager. Do not expose the PostgreSQL connection string in browser code. Use synthetic test data only.

## Expanded banking operations

The original RAML routes remain in the API catalogue above. Additional routes are available:

| Capability | Endpoint |
|---|---|
| Account lifecycle | `POST /accounts/{accountNumber}/freeze`, `/unfreeze`, `/activate`, `/deactivate`, `/close` |
| Transaction lookup | `GET /transactions/{transactionId}` |
| Statements | `GET /statements?accountNumber=...&from=YYYY-MM-DD&to=YYYY-MM-DD&page=0&size=50` |
| Loan affordability | `POST /loans/eligibility` |
| Loan schedule | `GET /loans/{applicationId}/repayment-schedule` |
| Record a loan repayment | `POST /loans/{applicationId}/repayments` |
| Card lifecycle | `POST /cards/{cardId}/block`, `/unblock`, `/activate` |
| Deposit closure | `POST /fixed-deposits/{depositId}/close`, `POST /recurring-deposits/{depositId}/close` |
| UPI handle management | `POST/GET /upi/handles`, `DELETE /upi/handles/{id}` |

### Business rules added in this iteration

- Account creation validates required identity/contact fields and checks Aadhaar hash, email and mobile duplicates. The raw Aadhaar number is not persisted.
- Beneficiaries validate IFSC format and reject duplicate beneficiary accounts.
- Card applications validate card type and network and return a masked demo number.
- Loan applications validate amount/income/tenure and calculate a demo EMI and total repayment estimate.
- FD/RD opening checks available balance, debits the initial funding/first installment and writes a ledger movement.
- Salary credit checks for a duplicate employer/month, credits the account and stores the transaction reference.
- UPI transfers resolve only UPI handles registered against an account in this application's own database.
- Soft-deleted beneficiaries are excluded from normal list results.

### Supabase persistence

Flyway migrations V1 and V2 create the core PostgreSQL schema, account lifecycle constraints, privacy-preserving Aadhaar hash, UPI handles, audit events and duplicate-prevention indexes. The application uses the server-side PostgreSQL connection; it does not expose Supabase service credentials to clients.

See [MIGRATION_COVERAGE.md](MIGRATION_COVERAGE.md) for the source-flow mapping and known gaps.

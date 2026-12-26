# MuleSoft → Spring Boot migration coverage

Source of truth: `Narsing-s/universal-banking-all-services-api`, RAML contract and the Mule XML files under `src/main/mule`.

## Original API route coverage

| MuleSoft route | Spring Boot route | Implementation |
|---|---|---|
| GET /health | GET /health | Health response |
| POST /auth/otp/generate | POST /auth/otp/generate | OTP challenge hash + expiry; delivery adapter pending |
| POST /auth/otp/verify | POST /auth/otp/verify | OTP verification |
| POST /accounts | POST /accounts | Account creation |
| GET /accounts | GET /accounts | Status-filtered listing |
| GET /accounts/{accountNumber} | GET /accounts/{accountNumber} | Account lookup |
| PATCH /accounts/{accountNumber} | PATCH /accounts/{accountNumber} | Account update |
| DELETE /accounts/{accountNumber} | DELETE /accounts/{accountNumber} | Guarded account deletion |
| POST /accounts/{accountNumber}/deposit | same | Transactional credit |
| POST /accounts/{accountNumber}/withdraw | same | Transactional debit + insufficient-funds check |
| GET /accounts/{accountNumber}/transactions | same | Transaction ledger |
| POST /payments/{upi,imps,neft,rtgs} | same | Internal-only demonstration transfer; no external rails |
| POST/GET /cards | same | Card application/list persistence |
| POST/GET /loans; GET /loans/{applicationId} | same | Loan application persistence/detail |
| POST/GET /fixed-deposits | same | FD request/list persistence |
| POST/GET /recurring-deposits | same | RD request/list persistence |
| POST/GET /beneficiaries; GET/DELETE /beneficiaries/{id} | same | Beneficiary management |
| POST/GET /money-transfer | same | Internal transfer + history |
| POST/GET /salary; GET /salary/{salaryId} | same | Salary request/history persistence |
| POST /assistance/whatsapp | same | Provider adapter placeholder |

## Additional endpoints introduced

- Account lifecycle: freeze, unfreeze, activate, deactivate, close.
- Transaction inquiry: GET /transactions/{transactionId}; paginated/date-filtered GET /statements.
- Loan eligibility estimate, EMI repayment schedule and repayment record.
- Card block, unblock and activate.
- FD/RD closure workflow.
- Audit event storage and uniqueness constraints for duplicate beneficiaries and monthly salary credits.

## Flow-by-flow migration notes

The source Mule implementation includes account creation with duplicate customer checks and email notification; beneficiary creation with account existence/duplicate checks plus email/WhatsApp; card creation with customer/account lookup and notification; deposit/withdraw with balance mutation and email/SMS/WhatsApp; FD/RD balance sufficiency and maturity handling; loan checks using salary/income and EMI; money transfer source/beneficiary/balance checks; OTP expiry/verification; salary duplicate-credit checks; and channel-specific UPI/IMPS/NEFT/RTGS flows.

The Spring Boot code must be treated as a development migration until the remaining domain rules and notification adapters are verified against the original XML and test fixtures. Generic JSONB persistence is not a substitute for a full production ledger, KYC, card processor, loan servicing or real payment network integration.

## Security boundary

No MuleSoft secrets are copied. Rotate any credentials that were committed to the source repository and configure replacements as server-side environment variables. Never place database credentials, provider tokens, OTPs or customer data in Git.

-- Extend the demo schema for account lifecycle and additional banking workflows.
ALTER TABLE bank_accounts DROP CONSTRAINT IF EXISTS bank_accounts_status_check;
ALTER TABLE bank_accounts ADD CONSTRAINT bank_accounts_status_check
  CHECK (status IN ('ACTIVE','INACTIVE','FROZEN','CLOSED'));

ALTER TABLE banking_records ADD COLUMN IF NOT EXISTS external_reference VARCHAR(100);
ALTER TABLE bank_accounts ADD COLUMN IF NOT EXISTS aadhaar_hash CHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_accounts_aadhaar_hash ON bank_accounts(aadhaar_hash) WHERE aadhaar_hash IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_beneficiary_account_pair
  ON banking_records (account_number, (data->>'beneficiaryAccount'))
  WHERE record_type='BENEFICIARY' AND status <> 'DELETED';
CREATE UNIQUE INDEX IF NOT EXISTS uq_salary_month_employer
  ON banking_records (account_number, (data->>'employerName'), (left(data->>'salaryDate',7)))
  WHERE record_type='SALARY' AND status <> 'DELETED';
CREATE INDEX IF NOT EXISTS idx_records_external_reference ON banking_records(external_reference);

CREATE TABLE IF NOT EXISTS bank_audit_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  actor VARCHAR(120) NOT NULL DEFAULT 'SYSTEM',
  action VARCHAR(100) NOT NULL,
  resource_type VARCHAR(60) NOT NULL,
  resource_id VARCHAR(120),
  account_number VARCHAR(12),
  details JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_audit_account_date ON bank_audit_events(account_number,created_at DESC);

CREATE TABLE IF NOT EXISTS bank_idempotency_keys (
  idempotency_key VARCHAR(120) PRIMARY KEY,
  request_hash VARCHAR(128) NOT NULL,
  response_body JSONB,
  http_status INTEGER,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL DEFAULT now()+interval '24 hours'
);

CREATE TABLE IF NOT EXISTS bank_upi_handles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  account_number VARCHAR(12) NOT NULL REFERENCES bank_accounts(account_number),
  upi_id VARCHAR(100) NOT NULL UNIQUE,
  status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','INACTIVE')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_upi_handles_account ON bank_upi_handles(account_number);

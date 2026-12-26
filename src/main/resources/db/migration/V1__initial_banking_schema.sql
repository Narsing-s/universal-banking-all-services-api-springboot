CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS bank_accounts (
  account_number VARCHAR(12) PRIMARY KEY,
  full_name VARCHAR(120) NOT NULL,
  date_of_birth DATE,
  mobile_number VARCHAR(15) NOT NULL,
  email VARCHAR(255) NOT NULL,
  address TEXT,
  bank_name VARCHAR(80) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
  balance NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_accounts_mobile ON bank_accounts(mobile_number);
CREATE INDEX IF NOT EXISTS idx_accounts_email ON bank_accounts(email);

CREATE TABLE IF NOT EXISTS bank_transactions (
  transaction_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  account_number VARCHAR(12) NOT NULL REFERENCES bank_accounts(account_number),
  transaction_type VARCHAR(30) NOT NULL,
  amount NUMERIC(18,2) NOT NULL CHECK (amount > 0),
  balance_after NUMERIC(18,2) NOT NULL,
  reference_id VARCHAR(80),
  remarks TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_transactions_account_date ON bank_transactions(account_number, created_at DESC);

CREATE TABLE IF NOT EXISTS banking_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  record_type VARCHAR(40) NOT NULL,
  account_number VARCHAR(12),
  status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  data JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_records_type_account ON banking_records(record_type, account_number);
CREATE INDEX IF NOT EXISTS idx_records_data ON banking_records USING GIN(data);

CREATE TABLE IF NOT EXISTS otp_challenges (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  mobile_number VARCHAR(15) NOT NULL,
  otp_hash TEXT NOT NULL,
  purpose VARCHAR(30) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  verified_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_otp_mobile_created ON otp_challenges(mobile_number, created_at DESC);

-- Public API access is not granted. Spring Boot connects using its server-side database credentials.
-- Keep the service-role/secret key and database password out of browser code and source control.

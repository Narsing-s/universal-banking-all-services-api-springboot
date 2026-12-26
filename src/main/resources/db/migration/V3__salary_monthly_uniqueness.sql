-- Align salary idempotency with the Mule flow: one salary credit per account per calendar month,
-- regardless of employer name. The application performs the same check before inserting.
DROP INDEX IF EXISTS uq_salary_month_employer;
CREATE UNIQUE INDEX IF NOT EXISTS uq_salary_month_account
  ON banking_records (account_number, (left(data->>'salaryDate',7)))
  WHERE record_type='SALARY' AND status <> 'DELETED';

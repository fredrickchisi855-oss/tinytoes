-- Tiny Toes remote management database schema
-- Applied to Cloudflare D1 database: tinytoes-management
-- Additive schema: does not alter the original receipt-app HTML or localStorage keys.

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS branches (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  address TEXT,
  phone TEXT,
  email TEXT,
  status TEXT NOT NULL DEFAULT 'active' CHECK(status IN ('active','inactive')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS users (
  id TEXT PRIMARY KEY,
  full_name TEXT NOT NULL,
  username TEXT NOT NULL UNIQUE,
  email TEXT UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL CHECK(role IN ('owner','administrator','branch_manager','accountant','cashier','teacher','parent')),
  branch_id TEXT REFERENCES branches(id),
  learner_id TEXT REFERENCES learners(id),
  active INTEGER NOT NULL DEFAULT 1,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS learners (
  id TEXT PRIMARY KEY,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  full_name TEXT NOT NULL,
  date_of_birth TEXT,
  guardian_name TEXT,
  guardian_phone TEXT,
  class_name TEXT,
  enrollment_date TEXT,
  status TEXT NOT NULL DEFAULT 'active',
  notes TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS staff (
  id TEXT PRIMARY KEY,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  full_name TEXT NOT NULL,
  job_title TEXT,
  phone TEXT,
  email TEXT,
  status TEXT NOT NULL DEFAULT 'active',
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS attendance (
  id TEXT PRIMARY KEY,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  learner_id TEXT NOT NULL REFERENCES learners(id),
  attendance_date TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN ('present','absent','late','excused')),
  notes TEXT,
  recorded_by TEXT REFERENCES users(id),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(learner_id, attendance_date)
);

CREATE TABLE IF NOT EXISTS payments (
  id TEXT PRIMARY KEY,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  learner_id TEXT NOT NULL REFERENCES learners(id),
  amount_minor INTEGER NOT NULL CHECK(amount_minor >= 0),
  currency TEXT NOT NULL DEFAULT 'USD',
  payment_method TEXT,
  reference TEXT,
  paid_at TEXT NOT NULL,
  recorded_by TEXT REFERENCES users(id),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS receipts (
  id TEXT PRIMARY KEY,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  learner_id TEXT REFERENCES learners(id),
  payment_id TEXT REFERENCES payments(id),
  receipt_number TEXT NOT NULL,
  amount_minor INTEGER NOT NULL CHECK(amount_minor >= 0),
  currency TEXT NOT NULL DEFAULT 'USD',
  fee_type TEXT,
  issued_at TEXT NOT NULL,
  issued_by TEXT REFERENCES users(id),
  voided_at TEXT,
  voided_by TEXT REFERENCES users(id),
  void_reason TEXT,
  UNIQUE(branch_id, receipt_number)
);

CREATE TABLE IF NOT EXISTS audit_logs (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id),
  branch_id TEXT REFERENCES branches(id),
  action TEXT NOT NULL,
  entity_type TEXT,
  entity_id TEXT,
  details_json TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Authentication sessions are stored as hashes only; raw session tokens stay in HttpOnly cookies.
CREATE TABLE IF NOT EXISTS sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Durable, versioned offline-first records used by the sync API.
CREATE TABLE IF NOT EXISTS app_records (
  entity_type TEXT NOT NULL,
  record_id TEXT NOT NULL,
  branch_id TEXT REFERENCES branches(id),
  data_json TEXT NOT NULL DEFAULT '{}',
  revision INTEGER NOT NULL DEFAULT 1,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_by TEXT REFERENCES users(id),
  deleted_at TEXT,
  PRIMARY KEY (entity_type, record_id)
);

CREATE TABLE IF NOT EXISTS app_record_versions (
  id TEXT PRIMARY KEY,
  op_id TEXT NOT NULL UNIQUE,
  entity_type TEXT NOT NULL,
  record_id TEXT NOT NULL,
  branch_id TEXT REFERENCES branches(id),
  action TEXT NOT NULL CHECK(action IN ('upsert','delete')),
  payload_json TEXT,
  client_updated_at TEXT,
  server_received_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  user_id TEXT REFERENCES users(id)
);

CREATE INDEX IF NOT EXISTS idx_sessions_user_expiry ON sessions(user_id, expires_at);
CREATE INDEX IF NOT EXISTS idx_app_records_branch_updated ON app_records(branch_id, updated_at);
CREATE INDEX IF NOT EXISTS idx_app_record_versions_record ON app_record_versions(entity_type, record_id, server_received_at);

CREATE INDEX IF NOT EXISTS idx_learners_branch ON learners(branch_id);
CREATE INDEX IF NOT EXISTS idx_staff_branch ON staff(branch_id);
CREATE INDEX IF NOT EXISTS idx_attendance_branch_date ON attendance(branch_id, attendance_date);
CREATE INDEX IF NOT EXISTS idx_payments_branch_date ON payments(branch_id, paid_at);
CREATE INDEX IF NOT EXISTS idx_receipts_branch_date ON receipts(branch_id, issued_at);
CREATE INDEX IF NOT EXISTS idx_audit_branch_date ON audit_logs(branch_id, created_at);

-- Additive receipt void policy and approval audit records.
CREATE TABLE IF NOT EXISTS void_settings (
  id INTEGER PRIMARY KEY CHECK(id=1),
  auto_limit_minor INTEGER NULL CHECK(auto_limit_minor IS NULL OR auto_limit_minor>=0),
  updated_by TEXT REFERENCES users(id),
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT OR IGNORE INTO void_settings (id,auto_limit_minor) VALUES (1,NULL);
CREATE TABLE IF NOT EXISTS cashier_void_daily (
  cashier_id TEXT NOT NULL REFERENCES users(id),
  harare_day TEXT NOT NULL,
  first_request_id TEXT NOT NULL,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(cashier_id,harare_day)
);
CREATE TABLE IF NOT EXISTS receipt_void_requests (
  id TEXT PRIMARY KEY,
  receipt_id TEXT NOT NULL,
  branch_id TEXT NOT NULL REFERENCES branches(id),
  cashier_id TEXT NOT NULL REFERENCES users(id),
  harare_day TEXT NOT NULL,
  amount_minor INTEGER NOT NULL CHECK(amount_minor>0),
  reason TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN ('pending','approved','rejected')),
  auto_approved INTEGER NOT NULL DEFAULT 0,
  decided_by TEXT REFERENCES users(id),
  decision_reason TEXT,
  created_at TEXT NOT NULL,
  decided_at TEXT
);
CREATE INDEX IF NOT EXISTS idx_void_requests_branch_status ON receipt_void_requests(branch_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_void_requests_cashier_day ON receipt_void_requests(cashier_id,harare_day);

-- Weekly Admin branch performance reminders and in-app review history.
CREATE TABLE IF NOT EXISTS admin_weekly_notifications (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  week_key TEXT NOT NULL,
  title TEXT NOT NULL,
  message TEXT NOT NULL,
  report_json TEXT NOT NULL,
  created_at TEXT NOT NULL,
  read_at TEXT,
  UNIQUE(user_id,week_key)
);
CREATE INDEX IF NOT EXISTS idx_admin_weekly_notifications_user_date ON admin_weekly_notifications(user_id,created_at);

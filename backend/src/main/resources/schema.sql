CREATE TABLE IF NOT EXISTS app_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(20) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  CHECK (role IN ('ADMIN', 'USER'))
);

CREATE TABLE IF NOT EXISTS equipment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(50) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL,
  category VARCHAR(100) NOT NULL,
  location VARCHAR(100) NOT NULL,
  status VARCHAR(20) NOT NULL,
  CHECK (status IN ('AVAILABLE', 'MAINTENANCE', 'DISABLED'))
);

CREATE TABLE IF NOT EXISTS booking (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  equipment_id BIGINT NOT NULL,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  purpose VARCHAR(500) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  review_note VARCHAR(500) NOT NULL DEFAULT '',
  reviewer VARCHAR(50),
  reviewed_at DATETIME,
  used_at DATETIME,
  returned_at DATETIME,
  created_at DATETIME NOT NULL,
  FOREIGN KEY (user_id) REFERENCES app_user(id),
  FOREIGN KEY (equipment_id) REFERENCES equipment(id),
  CHECK (end_time > start_time),
  CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED','IN_USE','COMPLETED')),
  INDEX idx_booking_equipment_time (equipment_id, status, start_time, end_time),
  INDEX idx_booking_user (user_id, created_at)
);

CREATE TABLE IF NOT EXISTS maintenance_ticket (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  equipment_id BIGINT NOT NULL,
  reporter VARCHAR(50) NOT NULL,
  description VARCHAR(1000) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  handler VARCHAR(50),
  result_note VARCHAR(1000) NOT NULL DEFAULT '',
  previous_status VARCHAR(20),
  created_at DATETIME NOT NULL,
  started_at DATETIME,
  closed_at DATETIME,
  FOREIGN KEY (equipment_id) REFERENCES equipment(id),
  CHECK (status IN ('OPEN','PROCESSING','RESOLVED','DISMISSED')),
  INDEX idx_ticket_equipment (equipment_id, status)
);

CREATE TABLE IF NOT EXISTS user_profile (
  user_id BIGINT PRIMARY KEY,
  role VARCHAR(20) NOT NULL,
  FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE,
  CHECK (role IN ('STUDENT','TEACHER','ADMIN'))
);

CREATE TABLE IF NOT EXISTS booking_approval (
  booking_id BIGINT PRIMARY KEY,
  teacher_id BIGINT NOT NULL,
  teacher_note VARCHAR(500) NOT NULL DEFAULT '',
  teacher_decision VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  teacher_reviewed_at DATETIME,
  FOREIGN KEY (booking_id) REFERENCES booking(id) ON DELETE CASCADE,
  FOREIGN KEY (teacher_id) REFERENCES app_user(id),
  CHECK (teacher_decision IN ('PENDING','APPROVED','REJECTED'))
);

CREATE TABLE IF NOT EXISTS equipment_asset (
  equipment_id BIGINT PRIMARY KEY,
  model VARCHAR(100) NOT NULL DEFAULT '',
  serial_number VARCHAR(100) NOT NULL DEFAULT '',
  manufacturer VARCHAR(100) NOT NULL DEFAULT '',
  purchased_on DATE,
  asset_value DECIMAL(12,2),
  custodian VARCHAR(100) NOT NULL DEFAULT '',
  description VARCHAR(1000) NOT NULL DEFAULT '',
  FOREIGN KEY (equipment_id) REFERENCES equipment(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS violation (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL,
  detected_at DATETIME NOT NULL,
  minutes_late BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  resolved_at DATETIME,
  note VARCHAR(500) NOT NULL DEFAULT '',
  FOREIGN KEY (booking_id) REFERENCES booking(id) ON DELETE CASCADE,
  UNIQUE (booking_id,kind),
  CHECK (kind IN ('OVERDUE_RETURN','NO_SHOW')),
  CHECK (status IN ('OPEN','RESOLVED','WAIVED'))
);

CREATE TABLE IF NOT EXISTS account_security (
  user_id BIGINT PRIMARY KEY,
  credential_version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS app_setting (
  setting_key VARCHAR(80) PRIMARY KEY,
  setting_value VARCHAR(100) NOT NULL
);

INSERT INTO app_setting(setting_key,setting_value)
SELECT 'account.names.lock','1'
WHERE NOT EXISTS (SELECT 1 FROM app_setting WHERE setting_key='account.names.lock');

CREATE TABLE IF NOT EXISTS account_alias (
  username VARCHAR(50) PRIMARY KEY,
  user_id BIGINT NOT NULL,
  FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE
);

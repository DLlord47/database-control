-- V4: timezone-aware timestamps, unsigned numeric columns, dictionary table
-- for equipment statuses and email format validation.

-- 1. Equipment statuses are stored in a dictionary table (like roles and
--    categories), so the list of statuses lives in data, not in a CHECK list.
CREATE TABLE equipment_statuses (
    name VARCHAR(16) NOT NULL,
    CONSTRAINT pk_equipment_statuses PRIMARY KEY (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

INSERT INTO equipment_statuses (name) VALUES ('ACTIVE'), ('WRITTEN_OFF');

ALTER TABLE roles
    DROP CONSTRAINT chk_roles_name;

ALTER TABLE categories
    DROP CONSTRAINT chk_categories_name;

ALTER TABLE equipment
    DROP CONSTRAINT chk_equipment_status;

ALTER TABLE equipment
    ADD CONSTRAINT fk_equipment_status FOREIGN KEY (status) REFERENCES equipment_statuses (name)
        ON UPDATE RESTRICT ON DELETE RESTRICT;

-- 2. All moments in time are stored as TIMESTAMP(6) in UTC. The server and
--    application sessions use time_zone = '+00:00', so values are converted
--    from/to the client time zone instead of being stored as timezone-less
--    DATETIME values.
ALTER TABLE users
    MODIFY COLUMN registration_datetime TIMESTAMP(6) NOT NULL;

ALTER TABLE log_entries
    MODIFY COLUMN log_datetime TIMESTAMP(6) NOT NULL;

ALTER TABLE equipment
    MODIFY COLUMN written_off_at TIMESTAMP(6) NULL;

-- 3. Non-negative numbers are UNSIGNED; money keeps DECIMAL(12, 2).
ALTER TABLE equipment
    DROP CONSTRAINT chk_equipment_price,
    MODIFY COLUMN price DECIMAL(12, 2) UNSIGNED NOT NULL,
    MODIFY COLUMN is_used TINYINT(1) UNSIGNED NOT NULL DEFAULT 0;

-- 4. Email must match a basic email format.
ALTER TABLE users
    ADD CONSTRAINT chk_users_email_format CHECK (
        email REGEXP '^[A-Za-z0-9._%+''-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}$'
    );

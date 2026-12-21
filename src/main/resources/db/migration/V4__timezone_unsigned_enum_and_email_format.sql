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

ALTER TABLE users
    MODIFY COLUMN registration_datetime TIMESTAMP(6) NOT NULL;

ALTER TABLE log_entries
    MODIFY COLUMN log_datetime TIMESTAMP(6) NOT NULL;

ALTER TABLE equipment
    MODIFY COLUMN written_off_at TIMESTAMP(6) NULL;

ALTER TABLE equipment
    DROP CONSTRAINT chk_equipment_price,
    MODIFY COLUMN price DECIMAL(12, 2) UNSIGNED NOT NULL,
    MODIFY COLUMN is_used TINYINT(1) UNSIGNED NOT NULL DEFAULT 0;

ALTER TABLE users
    ADD CONSTRAINT chk_users_email_format CHECK (
        email REGEXP '^[A-Za-z0-9._%+''-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}$'
    );

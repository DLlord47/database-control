-- Initial database schema for Application-Export.
-- All entities are normalized: roles and categories are dictionaries,
-- equipment and log entries reference users by foreign keys.

CREATE TABLE roles (
    name VARCHAR(32) NOT NULL,
    CONSTRAINT pk_roles PRIMARY KEY (name),
    CONSTRAINT chk_roles_name CHECK (name IN ('User', 'Admin', 'Manager'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE categories (
    name VARCHAR(32) NOT NULL,
    CONSTRAINT pk_categories PRIMARY KEY (name),
    CONSTRAINT chk_categories_name CHECK (name IN ('Монитор', 'ПК', 'Телефон', 'Принтер', 'Другое'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE users (
    id CHAR(36) NOT NULL,
    name VARCHAR(255) NOT NULL,
    registration_datetime DATETIME(6) NOT NULL,
    email VARCHAR(255) NOT NULL,
    position VARCHAR(255) NOT NULL,
    role_name VARCHAR(32) NOT NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT fk_users_role FOREIGN KEY (role_name) REFERENCES roles (name)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT chk_users_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT chk_users_email_not_blank CHECK (CHAR_LENGTH(TRIM(email)) > 0),
    CONSTRAINT chk_users_position_not_blank CHECK (CHAR_LENGTH(TRIM(position)) > 0),
    INDEX idx_users_name (name, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE equipment (
    id CHAR(36) NOT NULL,
    equipment VARCHAR(255) NOT NULL,
    category VARCHAR(32) NOT NULL,
    guarantee_date DATE NOT NULL,
    price DECIMAL(12, 2) NOT NULL,
    location VARCHAR(255) NOT NULL,
    responsible_person CHAR(36) NOT NULL,
    user_id CHAR(36) NULL,
    -- Denormalized flag kept consistent with user_id by a CHECK constraint:
    -- equipment is in use exactly when a user is assigned to it.
    is_used TINYINT(1) NOT NULL DEFAULT 0,
    CONSTRAINT pk_equipment PRIMARY KEY (id),
    CONSTRAINT fk_equipment_category FOREIGN KEY (category) REFERENCES categories (name)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_equipment_responsible FOREIGN KEY (responsible_person) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_equipment_user FOREIGN KEY (user_id) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT chk_equipment_price CHECK (price >= 0),
    CONSTRAINT chk_equipment_used_consistency CHECK (
        (user_id IS NULL AND is_used = 0)
        OR (user_id IS NOT NULL AND is_used = 1)
    ),
    CONSTRAINT chk_equipment_name_not_blank CHECK (CHAR_LENGTH(TRIM(equipment)) > 0),
    CONSTRAINT chk_equipment_location_not_blank CHECK (CHAR_LENGTH(TRIM(location)) > 0),
    INDEX idx_equipment_category_id (category, id),
    INDEX idx_equipment_user (user_id),
    INDEX idx_equipment_responsible (responsible_person),
    INDEX idx_equipment_guarantee (guarantee_date, category, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE log_entries (
    id CHAR(36) NOT NULL,
    equipment_id CHAR(36) NOT NULL,
    responsible_person CHAR(36) NOT NULL,
    operation VARCHAR(255) NOT NULL,
    `text` TEXT NOT NULL,
    log_datetime DATETIME(6) NOT NULL,
    CONSTRAINT pk_log_entries PRIMARY KEY (id),
    CONSTRAINT fk_log_equipment FOREIGN KEY (equipment_id) REFERENCES equipment (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_log_responsible FOREIGN KEY (responsible_person) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT chk_log_operation_not_blank CHECK (CHAR_LENGTH(TRIM(operation)) > 0),
    INDEX idx_log_equipment_datetime (equipment_id, log_datetime DESC, id),
    INDEX idx_log_responsible (responsible_person)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Reference data (dictionaries).
INSERT INTO roles (name) VALUES ('User'), ('Admin'), ('Manager');
INSERT INTO categories (name) VALUES ('Монитор'), ('ПК'), ('Телефон'), ('Принтер'), ('Другое');

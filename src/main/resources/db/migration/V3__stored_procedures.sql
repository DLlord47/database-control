-- Stored procedures for complex/repeated operations executed on the DB server.

DELIMITER $$

-- Creates an equipment item together with its initial log entry atomically.
CREATE PROCEDURE sp_create_equipment_with_log(
    IN p_equipment_id CHAR(36),
    IN p_equipment VARCHAR(255),
    IN p_category VARCHAR(32),
    IN p_guarantee_date DATE,
    IN p_price DECIMAL(12, 2),
    IN p_location VARCHAR(255),
    IN p_responsible_person CHAR(36),
    IN p_user_id CHAR(36),
    IN p_log_id CHAR(36),
    IN p_operation VARCHAR(255),
    IN p_text TEXT,
    IN p_log_datetime DATETIME(6)
)
BEGIN
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;

    INSERT INTO equipment (
        id, equipment, category, guarantee_date, price, location, responsible_person, user_id, is_used
    ) VALUES (
        p_equipment_id, p_equipment, p_category, p_guarantee_date, p_price, p_location,
        p_responsible_person, p_user_id, IF(p_user_id IS NULL, 0, 1)
    );

    INSERT INTO log_entries (id, equipment_id, responsible_person, operation, `text`, log_datetime)
    VALUES (p_log_id, p_equipment_id, p_responsible_person, p_operation, p_text, p_log_datetime);

    COMMIT;
END$$

-- Marks an equipment item as written off and writes the corresponding log entry
-- in one transaction. Row locking makes concurrent write-offs safe.
CREATE PROCEDURE sp_write_off_equipment(
    IN p_equipment_id CHAR(36),
    IN p_actor_id CHAR(36),
    IN p_log_id CHAR(36),
    IN p_operation VARCHAR(255),
    IN p_text TEXT,
    IN p_log_datetime DATETIME(6)
)
BEGIN
    DECLARE v_status VARCHAR(16) DEFAULT NULL;
    DECLARE v_found TINYINT(1) DEFAULT 0;

    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_found = 0;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;

    SET v_found = 1;
    SELECT status INTO v_status
    FROM equipment
    WHERE id = p_equipment_id
    FOR UPDATE;

    IF v_found = 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'EQUIPMENT_NOT_FOUND';
    END IF;

    IF v_status = 'WRITTEN_OFF' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'EQUIPMENT_ALREADY_WRITTEN_OFF';
    END IF;

    UPDATE equipment
    SET status = 'WRITTEN_OFF', written_off_at = p_log_datetime
    WHERE id = p_equipment_id;

    INSERT INTO log_entries (id, equipment_id, responsible_person, operation, `text`, log_datetime)
    VALUES (p_log_id, p_equipment_id, p_actor_id, p_operation, p_text, p_log_datetime);

    COMMIT;
END$$

-- Aggregated statistics by category are calculated on the server.
CREATE PROCEDURE sp_get_statistics_by_category()
BEGIN
    SELECT
        e.category AS category,
        COUNT(*) AS item_count,
        SUM(e.price) AS total_price,
        COUNT(DISTINCT e.user_id) AS users_count
    FROM equipment e
    WHERE e.status = 'ACTIVE'
    GROUP BY e.category
    ORDER BY e.category;
END$$

-- Aggregated statistics by responsible person are calculated on the server.
CREATE PROCEDURE sp_get_statistics_by_person()
BEGIN
    SELECT
        u.id AS responsible_person,
        u.name AS responsible_person_name,
        COUNT(*) AS item_count,
        SUM(e.price) AS total_price,
        COUNT(DISTINCT e.user_id) AS users_count
    FROM equipment e
    INNER JOIN users u ON u.id = e.responsible_person
    WHERE e.status = 'ACTIVE'
    GROUP BY u.id, u.name
    ORDER BY u.name, u.id;
END$$

DELIMITER ;

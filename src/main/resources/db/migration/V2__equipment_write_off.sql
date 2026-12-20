-- Schema evolution: equipment is not physically deleted (log entries must keep
-- referencing it), it is marked as written off instead.

ALTER TABLE equipment
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' AFTER is_used,
    ADD COLUMN written_off_at DATETIME(6) NULL AFTER status,
    ADD CONSTRAINT chk_equipment_status CHECK (status IN ('ACTIVE', 'WRITTEN_OFF')),
    ADD CONSTRAINT chk_equipment_written_off CHECK (
        (status = 'ACTIVE' AND written_off_at IS NULL)
        OR (status = 'WRITTEN_OFF' AND written_off_at IS NOT NULL)
    ),
    ADD INDEX idx_equipment_status_category_id (status, category, id);

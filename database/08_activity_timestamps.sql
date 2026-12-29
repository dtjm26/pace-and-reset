-- 08_activity_timestamps.sql
-- Add activity intervals without modifying existing records.

USE pace_and_reset;

-- Add start_at if missing.
SET @has_start := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'pace_and_reset'
      AND TABLE_NAME = 'activities'
      AND COLUMN_NAME = 'start_at'
);

SET @sql := IF(
    @has_start = 0,
    'ALTER TABLE activities ADD COLUMN start_at DATETIME NULL',
    'SELECT ''skip: start_at exists'''
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Add end_at if missing.
SET @has_end := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'pace_and_reset'
      AND TABLE_NAME = 'activities'
      AND COLUMN_NAME = 'end_at'
);

SET @sql := IF(
    @has_end = 0,
    'ALTER TABLE activities ADD COLUMN end_at DATETIME NULL',
    'SELECT ''skip: end_at exists'''
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Index for overlap searches.
SET @has_index := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = 'pace_and_reset'
      AND TABLE_NAME = 'activities'
      AND INDEX_NAME = 'ix_activities_user_interval'
);

SET @sql := IF(
    @has_index = 0,
    'CREATE INDEX ix_activities_user_interval
     ON activities (user_id, start_at, end_at)',
    'SELECT ''skip: interval index exists'''
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
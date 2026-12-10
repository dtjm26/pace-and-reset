-- Pace & Reset — Milestone 2 migration
--
-- Generalises the single-purpose `runs` table into an `activities` table that
-- holds both runs and sleep records, while preserving all existing run rows.
-- Every step is a metadata/in-place change (no data copy, no drops), so this is
-- the smallest migration that supports both record types.
--
-- Run with:  mysql -u <user> -p < database/03_milestone2_activities.sql
--
-- Idempotency: if `activities` already exists the script does nothing, so it is
-- safe to run more than once. The per-step changes below apply only to the
-- pre-migration `runs` table.

USE pace_and_reset;

SET @already_migrated := (
  SELECT COUNT(*) FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = 'pace_and_reset' AND TABLE_NAME = 'activities');

-- Guard: when already migrated, every statement below becomes a harmless SELECT.

-- 1) Add a type discriminator. Existing rows become 'run'.
SET @sql := IF(@already_migrated = 0,
  "ALTER TABLE runs ADD COLUMN type VARCHAR(10) NOT NULL DEFAULT 'run' AFTER user_id",
  "SELECT 'skip: already migrated'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- 2) Sleep records have no distance, so distance_km must allow NULL.
SET @sql := IF(@already_migrated = 0,
  "ALTER TABLE runs MODIFY distance_km DECIMAL(6,2) NULL",
  "SELECT 'skip: already migrated'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- 3) Rename run_date -> activity_date (both record types have a date).
SET @sql := IF(@already_migrated = 0,
  "ALTER TABLE runs CHANGE run_date activity_date DATE NOT NULL",
  "SELECT 'skip: already migrated'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- 4) Rename the index for clarity (do this before the table rename).
SET @sql := IF(@already_migrated = 0,
  "ALTER TABLE runs RENAME INDEX ix_runs_user_date TO ix_activities_user_date",
  "SELECT 'skip: already migrated'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- 5) Rename the table runs -> activities (preserves all rows).
SET @sql := IF(@already_migrated = 0,
  "RENAME TABLE runs TO activities",
  "SELECT 'skip: already migrated'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- Final shape:
--   activities(id, user_id, type ['run'|'sleep'], activity_date,
--              distance_km NULL, duration_min, created_at)
-- Runs:  distance_km set, duration_min = minutes.
-- Sleep: distance_km NULL, duration_min = minutes asleep.

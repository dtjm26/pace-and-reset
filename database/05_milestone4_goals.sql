-- Pace & Reset — Milestone 4 migration
--
-- Adds a per-user running goal (and optional race date) to the users table.
-- Adding columns does not touch activities or chat_interactions, so every
-- existing run, sleep, and chat record is preserved.
--
-- Run with:  mysql -u <user> -p < database/05_milestone4_goals.sql
--
-- Idempotency: each column is added only if it is missing, so the script is safe
-- on the existing Docker volume and on a fresh database alike.

USE pace_and_reset;

-- goal_type: 'general' | '5k' | '10k' | 'half' | 'full'. Default 'general'.
SET @has_goal := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'pace_and_reset' AND TABLE_NAME = 'users' AND COLUMN_NAME = 'goal_type');
SET @sql := IF(@has_goal = 0,
  "ALTER TABLE users ADD COLUMN goal_type VARCHAR(20) NOT NULL DEFAULT 'general'",
  "SELECT 'skip: goal_type exists'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- race_date: optional target race date; NULL when not set.
SET @has_race := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'pace_and_reset' AND TABLE_NAME = 'users' AND COLUMN_NAME = 'race_date');
SET @sql := IF(@has_race = 0,
  "ALTER TABLE users ADD COLUMN race_date DATE NULL",
  "SELECT 'skip: race_date exists'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- Existing users keep all their records; they simply default to the 'general'
-- goal with no race date until they choose otherwise.

-- Pace & Reset — Milestone 6 migration (Analyse My Sleep agent)
--
-- Adds the storage the "Analyse My Sleep" tool-calling agent needs:
--   1. users.sleep_target_minutes — the user's chosen nightly sleep target in
--      minutes. Defaults to 480 (8 hours). This is a personal demo target the
--      user picks, NOT medical advice.
--   2. sleep_recommendations — one row per saved general-wellness recommendation
--      produced by the agent, owned by a user. The agent may save at most one
--      recommendation per analysis, and only when its policy allows (e.g. the
--      user is below their own target and there is enough data).
--
-- Adding a column and a new table does not touch existing runs, sleep records,
-- chat interactions, or goals, so all existing data is preserved.
--
-- Run with:  mysql -u <user> -p < database/06_milestone6_sleep_agent.sql
--
-- Idempotency: the column is added only if missing and the table uses
-- CREATE TABLE IF NOT EXISTS, so this is safe on the existing Docker volume and
-- on a fresh database alike.

USE pace_and_reset;

-- 1. Per-user nightly sleep target in minutes. Default 480 = 8 hours.
SET @has_target := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'pace_and_reset' AND TABLE_NAME = 'users'
    AND COLUMN_NAME = 'sleep_target_minutes');
SET @sql := IF(@has_target = 0,
  "ALTER TABLE users ADD COLUMN sleep_target_minutes INT NOT NULL DEFAULT 480",
  "SELECT 'skip: sleep_target_minutes exists'");
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- 2. Saved general-wellness recommendations from the agent, owned by a user.
--    analysis_summary: the short plain-language summary the agent produced.
--    recommendation:   the single general-wellness suggestion that was saved.
--    model:            which Ollama model drove the analysis.
--    tool_trace:       JSON array of the tool calls the agent made, for the demo.
CREATE TABLE IF NOT EXISTS sleep_recommendations (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id          BIGINT UNSIGNED NOT NULL,
  analysis_summary TEXT            NOT NULL,
  recommendation   TEXT            NOT NULL,
  model            VARCHAR(100)    NOT NULL,
  tool_trace       MEDIUMTEXT      NULL,
  created_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_sleep_rec_user_created (user_id, created_at),
  CONSTRAINT fk_sleep_rec_user FOREIGN KEY (user_id)
    REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Existing users keep all their records; they simply default to an 8-hour
-- target with no saved recommendations until they run an analysis.

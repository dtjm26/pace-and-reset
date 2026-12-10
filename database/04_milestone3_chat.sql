-- Pace & Reset — Milestone 3 migration
--
-- Adds a chat_interactions table that stores each successful Assistant
-- question/reply under the authenticated user. Creating a new table does not
-- touch users, sessions, or activities, so all existing data is preserved.
--
-- Run with:  mysql -u <user> -p < database/04_milestone3_chat.sql
--
-- Idempotency: CREATE TABLE IF NOT EXISTS makes this safe to run on the existing
-- Docker volume and on a fresh database alike.

USE pace_and_reset;

CREATE TABLE IF NOT EXISTS chat_interactions (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id    BIGINT UNSIGNED NOT NULL,
  question   TEXT            NOT NULL,
  reply      MEDIUMTEXT      NOT NULL,
  model      VARCHAR(100)    NOT NULL,      -- which Ollama model answered
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_chat_user_created (user_id, created_at),
  CONSTRAINT fk_chat_user FOREIGN KEY (user_id)
    REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

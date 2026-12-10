-- Pace & Reset — Milestone 1 schema
-- Creates a dedicated database. Existing databases are left unchanged.
-- Run with:  mysql -u <user> -p < database/01_schema.sql

CREATE DATABASE IF NOT EXISTS pace_and_reset
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE pace_and_reset;

-- Demo account lives here. Registration is out of scope for Milestone 1.
CREATE TABLE IF NOT EXISTS users (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  email         VARCHAR(255)    NOT NULL,
  display_name  VARCHAR(100)    NOT NULL,
  password_hash VARCHAR(255)    NOT NULL,
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_users_email (email)
) ENGINE=InnoDB;

-- Simple expiring, revocable server-side sessions (opaque tokens, not JWT).
CREATE TABLE IF NOT EXISTS sessions (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  token      CHAR(64)        NOT NULL,          -- 32 random bytes, hex-encoded
  user_id    BIGINT UNSIGNED NOT NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at DATETIME        NOT NULL,
  revoked_at DATETIME        NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_sessions_token (token),
  KEY ix_sessions_user (user_id),
  CONSTRAINT fk_sessions_user FOREIGN KEY (user_id)
    REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- One row per saved run. Pace is derived later, not stored.
CREATE TABLE IF NOT EXISTS runs (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id      BIGINT UNSIGNED NOT NULL,
  run_date     DATE            NOT NULL,
  distance_km  DECIMAL(6,2)    NOT NULL,        -- e.g. 6.00
  duration_min INT UNSIGNED    NOT NULL,        -- e.g. 38
  created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_runs_user_date (user_id, run_date),
  CONSTRAINT fk_runs_user FOREIGN KEY (user_id)
    REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

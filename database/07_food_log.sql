-- Pace & Reset — Food log migration
-- Author: Quek Xin Xian
--
-- Adds a food_logs table: one row per food item a user ate, with calories and
-- optional macros. Existing tables are not touched.
--
-- Run with:  mysql -u <user> -p < database/07_food_log.sql
--
-- Idempotency: CREATE TABLE IF NOT EXISTS, so it is safe to run more than once.

USE pace_and_reset;

CREATE TABLE IF NOT EXISTS food_logs (
  id         BIGINT UNSIGNED  NOT NULL AUTO_INCREMENT,
  user_id    BIGINT UNSIGNED  NOT NULL,
  log_date   DATE             NOT NULL,
  meal_type  VARCHAR(10)      NOT NULL,          -- breakfast | lunch | dinner | snack
  food_name  VARCHAR(200)     NOT NULL,          -- e.g. 'Chicken rice'
  serving    VARCHAR(100)     NULL,              -- free text, e.g. '1 plate'
  calories   INT UNSIGNED     NOT NULL,          -- kcal, 0–10000
  protein_g  DECIMAL(6,1)     NULL,
  carbs_g    DECIMAL(6,1)     NULL,
  fat_g      DECIMAL(6,1)     NULL,
  created_at DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_food_logs_user_date (user_id, log_date),
  CONSTRAINT fk_food_logs_user FOREIGN KEY (user_id)
    REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;

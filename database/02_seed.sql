-- Pace & Reset — Milestone 1 seed (OPTIONAL / reference)
--
-- The API seeds the demo user automatically on startup using ASP.NET Core's
-- PasswordHasher, so you normally do NOT need to run this file. It is kept as a
-- reference and for environments where you want to seed by hand.
--
-- The password_hash below is a PLACEHOLDER. A valid PBKDF2 hash produced by the
-- API looks like a long base64 string (≈ 84 chars). Replace the placeholder
-- with a real hash printed by the API's seeding log if you seed manually.
--
-- Demo credentials (plaintext, for sign-in testing only):
--   email:    demo@paceandreset.app
--   password: Demo1234!

USE pace_and_reset;

INSERT INTO users (email, display_name, password_hash)
SELECT 'demo@paceandreset.app', 'Demo Runner', 'REPLACE_WITH_REAL_PBKDF2_HASH'
WHERE NOT EXISTS (
  SELECT 1 FROM users WHERE email = 'demo@paceandreset.app'
);

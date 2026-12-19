# Food Log — Design

Author: Quek Xin Xian · 2026-12-19 · Status: approved

## Intent
Let a signed-in user log what they eat from the Android app so they can track
their diet and daily calories.

## Goals
- Log, view, edit and delete food entries (own records only).
- See a day's totals: calories and macros, overall and per meal.

## Non-goals (for now)
- Saved/reusable foods, barcode scanning, photos, external nutrition databases.
- A daily calorie target.

## Approaches
1. **User types calories per entry** (chosen) — one table, simplest; a saved-foods
   table can be added later without changing it.
2. Saved foods catalogue — two tables; faster logging over time, more work now.
3. External nutrition lookup — easiest for users, adds a third-party dependency.

## Design
- Table `food_logs` (migration `database/07_food_log.sql`, idempotent):
  `id, user_id (FK users, cascade), log_date DATE, meal_type
  (breakfast|lunch|dinner|snack), food_name VARCHAR(200), serving VARCHAR(100) NULL,
  calories INT 0–10000, protein_g / carbs_g / fat_g DECIMAL(6,1) NULL, created_at`.
  Index on `(user_id, log_date)`.
- Follows the existing pattern: entity in `Entities.cs`, DTOs in `Dtos.cs`,
  `FoodLogService` (Dapper, every query scoped by user id), `FoodController`
  with `[RequireSession]`. The empty `Models/Food.cs` is removed.
- Endpoints:
  - `GET /food?date=` or `?from=&to=` — entries, newest first (no filter = all)
  - `GET /food/{id}`, `POST /food`, `PUT /food/{id}`, `DELETE /food/{id}`
  - `GET /food/summary?date=` — totals for the day plus per-meal totals
- Another user's entry looks like it does not exist (404).
- Every new class/method carries an author comment for Quek Xin Xian.

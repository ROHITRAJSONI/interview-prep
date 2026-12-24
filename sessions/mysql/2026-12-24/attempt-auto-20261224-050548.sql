-- Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

-- Longest streak of consecutive active days per customer (gaps and islands), MySQL 8.0
CREATE TABLE card_txn (
  txn_id      BIGINT PRIMARY KEY,
  customer_id INT NOT NULL,
  txn_ts      DATETIME NOT NULL,
  amount      DECIMAL(12,2) NOT NULL,
  KEY idx_cust_ts (customer_id, txn_ts)
);

INSERT INTO card_txn VALUES
 (1,1,'2026-12-01 09:00:00',10.00),
 (2,1,'2026-12-01 18:30:00',20.00),
 (3,1,'2026-12-02 10:00:00',15.00),
 (4,1,'2026-12-03 11:00:00',12.00),
 (5,1,'2026-12-06 08:00:00',50.00),
 (6,1,'2026-12-07 08:00:00',60.00),
 (7,2,'2026-12-10 12:00:00',5.00),
 (8,2,'2026-12-12 12:00:00',7.00),
 (9,3,'2026-12-20 12:00:00',9.00),
 (10,3,'2026-12-21 12:00:00',9.00),
 (11,3,'2026-12-22 12:00:00',9.00),
 (12,3,'2026-12-23 12:00:00',9.00);

WITH daily AS (                       -- 1. collapse to one row per customer per day
  SELECT customer_id, DATE(txn_ts) AS d, COUNT(*) AS txns, SUM(amount) AS total
  FROM card_txn
  GROUP BY customer_id, DATE(txn_ts)
),
grp AS (                              -- 2. constant within a run of consecutive days
  SELECT customer_id, d, txns, total,
         DATE_SUB(d, INTERVAL ROW_NUMBER() OVER (PARTITION BY customer_id ORDER BY d) DAY) AS island
  FROM daily
),
streaks AS (                          -- 3. one row per island
  SELECT customer_id, MIN(d) AS streak_start, MAX(d) AS streak_end,
         COUNT(*) AS days, SUM(total) AS streak_total
  FROM grp
  GROUP BY customer_id, island
),
ranked AS (                           -- 4. longest first; ties -> most recent
  SELECT s.*, ROW_NUMBER() OVER (PARTITION BY customer_id ORDER BY days DESC, streak_end DESC) AS rn
  FROM streaks s
)
SELECT customer_id, streak_start, streak_end, days, streak_total
FROM ranked
WHERE rn = 1 AND days >= 3
ORDER BY customer_id;

-- Expected:
-- customer_id | streak_start | streak_end | days | streak_total
-- 1           | 2026-12-01   | 2026-12-03 | 3    | 57.00
-- 3           | 2026-12-20   | 2026-12-23 | 4    | 36.00
-- customer 2 (gap of a day) has max streak 1 and is filtered out.

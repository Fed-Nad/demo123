-- 擁有者：唯一可新增、刪除其他管理者的帳號。
-- 既有資料庫以最早建立的管理者作為擁有者。
ALTER TABLE admin_users
    ADD COLUMN is_owner BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE admin_users
SET is_owner = TRUE
WHERE id = (SELECT first_id FROM (SELECT MIN(id) AS first_id FROM admin_users) AS t);

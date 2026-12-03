ALTER TABLE profiles ADD COLUMN review_confirmed BOOLEAN NOT NULL DEFAULT false;

UPDATE profiles f
SET review_confirmed = true
WHERE f.approval_status <> 'DRAFT'
  AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id);

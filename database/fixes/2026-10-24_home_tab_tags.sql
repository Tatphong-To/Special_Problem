-- แก้ tag ของเมนูในแท็บหน้าแรก (เจ้าของอนุมัติ 2026-10-24) — ผ่านชั้นทับ recipe_override เท่านั้น (ไม่แตะตาราง recipe)
--   1) ติด tag สัญชาติให้เมนูต่างชาติที่ยังไม่มี (แท็บ "เมนูอาหารไทย" ตัด อาหารเกาหลี/ญี่ปุ่น/ฝรั่ง/เม็กซิกัน ด้วย excludeTags)
--   2) เอา tag "อาหารตามสั่ง" ออก 5 เมนู และ "เมนูกับข้าว" ออก 4 เมนู (ไม่เข้ากลุ่มแท็บ)
-- แต่ละแถว: tag ที่ใช้ตอนนี้ (override ถ้ามี ไม่งั้นของ recipe) − remove + add → เขียน override + audit log (admin_id NULL = script)
-- รันซ้ำได้: แถวที่ tag ตรงกับที่ต้องการแล้วข้าม (ไม่สร้าง override / audit ซ้ำ); ชื่อเมนูไม่ตรงกับ name_like → ข้าม + แจ้ง
--
-- ทดลอง (ROLLBACK):  psql -v ON_ERROR_STOP=1 -f 2026-10-24_home_tab_tags.sql
-- จริง   (COMMIT):    psql -v ON_ERROR_STOP=1 -v apply=1 -f 2026-10-24_home_tab_tags.sql
-- หลัง COMMIT: เปิด backend ใหม่ (RecipeOverrides โหลดชั้นทับตอนเริ่ม/ตอนแอดมินแก้ผ่านเว็บเท่านั้น)

\set ON_ERROR_STOP on
\if :{?apply}
\else
  \set apply 0
\endif

BEGIN;

CREATE TEMP TABLE tag_fix (menu_id uuid PRIMARY KEY, name_like text NOT NULL, add_tags text[] NOT NULL,
                           remove_tags text[] NOT NULL, reason text NOT NULL) ON COMMIT DROP;
INSERT INTO tag_fix VALUES
  ('a63f44d8-fa07-4fb3-a0cf-f0168388a832', '%สปาเก็ตตี้คาโบนาร่า%', '{อาหารฝรั่ง}', '{}',
   'สคริปต์ 2026-10-24: ติด tag สัญชาติ (อาหารฝรั่ง) — แท็บเมนูอาหารไทยไม่แสดงเมนูต่างชาติ'),
  ('5360f5e9-cf42-4215-957e-8d964d9e6e7b', '%ทาโก้%', '{อาหารเม็กซิกัน}', '{}',
   'สคริปต์ 2026-10-24: ติด tag สัญชาติ (อาหารเม็กซิกัน) — แท็บเมนูอาหารไทยไม่แสดงเมนูต่างชาติ'),
  ('5784e9db-ac15-4529-8e33-9da430e81bff', '%ผัดหมี่ซั่ว สไตล์ฮ่องกง%', '{อาหารจีน}', '{}',
   'สคริปต์ 2026-10-24: ติด tag สัญชาติ (อาหารจีน)'),
  ('9b539cb1-31a8-423b-80fb-179f815397f5', '%สปาเก็ตตี้ซอสมะเขือเทศ%', '{}', '{อาหารตามสั่ง}',
   'สคริปต์ 2026-10-24: เอา tag อาหารตามสั่ง ออก — อาหารฝรั่ง ไม่ใช่เมนูร้านตามสั่ง'),
  ('1e59a37e-ec23-491d-8cf9-48150684405d', '%แกงกะหรี่ หมูทอดทงคัตสึ%', '{}', '{อาหารตามสั่ง}',
   'สคริปต์ 2026-10-24: เอา tag อาหารตามสั่ง ออก — อาหารญี่ปุ่น ไม่ใช่เมนูร้านตามสั่ง'),
  ('f1da1fb6-46fc-4f84-b282-517a2e78c4a4', '%เส้นก๋วยจั๊บ%', '{}', '{อาหารตามสั่ง}',
   'สคริปต์ 2026-10-24: เอา tag อาหารตามสั่ง ออก — สูตรทำเส้น ไม่ใช่จานอาหาร'),
  ('b68ffdf8-010e-46d7-accd-cd9155fe04eb', '%ไข่ดาวน้ำ%', '{}', '{อาหารตามสั่ง,เมนูกับข้าว}',
   'สคริปต์ 2026-10-24: เอา tag อาหารตามสั่ง และ เมนูกับข้าว ออก — ไข่ดาวน้ำ (Poached Egg) เป็นเมนูอาหารเช้า'),
  ('cc4abb63-2c1f-4638-a481-87b247e6d3a9', '%ซุปหางวัว%', '{}', '{อาหารตามสั่ง}',
   'สคริปต์ 2026-10-24: เอา tag อาหารตามสั่ง ออก — เมนูเฉพาะร้าน ไม่ใช่เมนูร้านตามสั่ง'),
  ('3992b338-9717-4f8f-92c6-0c76f98e8688', '%ไข่คน%', '{}', '{เมนูกับข้าว}',
   'สคริปต์ 2026-10-24: เอา tag เมนูกับข้าว ออก — ไข่คนแบบโรงแรมเป็นเมนูอาหารเช้า'),
  ('af7bed3f-bacc-4375-802e-d44c80c8c7ea', '%ไข่เค็ม%', '{}', '{เมนูกับข้าว}',
   'สคริปต์ 2026-10-24: เอา tag เมนูกับข้าว ออก — สูตรทำไข่เค็ม (วัตถุดิบ/เครื่องเคียง) ไม่ใช่กับข้าว'),
  ('c6e79a5d-65e3-4fea-9022-1808b5f92585', '%แคปหมู%', '{}', '{เมนูกับข้าว}',
   'สคริปต์ 2026-10-24: เอา tag เมนูกับข้าว ออก — ของทานเล่น/กับแกล้ม ไม่ใช่กับข้าว');

-- เมนูที่ไม่พบ หรือชื่อไม่ตรง → ไม่แก้ (แจ้งไว้)
SELECT f.menu_id, f.name_like, CASE WHEN r.menu_id IS NULL THEN 'ไม่พบเมนู' ELSE 'ชื่อไม่ตรง' END AS skipped
FROM tag_fix f LEFT JOIN recipe r ON r.menu_id = f.menu_id
WHERE r.menu_id IS NULL OR r.menu_name NOT LIKE f.name_like;

CREATE TEMP TABLE tag_plan ON COMMIT DROP AS
WITH cur AS (
    SELECT f.*, r.menu_name, o.menu_id IS NOT NULL AS has_override, o.short_name,
           coalesce(o.tags, r.tags, '[]'::jsonb) AS old_tags
    FROM tag_fix f
    JOIN recipe r ON r.menu_id = f.menu_id AND r.menu_name LIKE f.name_like
    LEFT JOIN recipe_override o ON o.menu_id = f.menu_id
)
SELECT c.*,
       (SELECT coalesce(jsonb_agg(t ORDER BY ord), '[]'::jsonb) FROM (
            SELECT e AS t, i AS ord FROM jsonb_array_elements_text(c.old_tags) WITH ORDINALITY x(e, i)
            WHERE NOT (e = ANY (c.remove_tags))
            UNION ALL
            SELECT a, 1000 + j FROM unnest(c.add_tags) WITH ORDINALITY y(a, j)
            WHERE NOT (c.old_tags ? a)
        ) z) AS new_tags
FROM cur c;

-- ที่จะเปลี่ยนจริง (tag ไม่ตรงกับที่ต้องการ)
DELETE FROM tag_plan WHERE old_tags = new_tags;

SELECT left(menu_name, 45) AS menu, array_to_string(remove_tags, ',') AS remove, array_to_string(add_tags, ',') AS add,
       jsonb_array_length(old_tags) || ' → ' || jsonb_array_length(new_tags) AS tag_count,
       CASE WHEN has_override THEN 'อัปเดต override' ELSE 'สร้าง override' END AS how
FROM tag_plan ORDER BY menu_name;

WITH up AS (
    INSERT INTO recipe_override (menu_id, tags, updated_by, updated_at)
    SELECT menu_id, new_tags, NULL, now() FROM tag_plan
    ON CONFLICT (menu_id) DO UPDATE SET tags = EXCLUDED.tags, updated_by = NULL, updated_at = now()
    RETURNING menu_id
), audit AS (
    INSERT INTO admin_audit_log (admin_id, action, target_type, target_id, before, after, reason)
    SELECT NULL, 'RECIPE_EDIT', 'RECIPE', p.menu_id::text,
           jsonb_build_object('tags', p.old_tags, 'shortName', p.short_name),
           jsonb_build_object('tags', p.new_tags, 'shortName', p.short_name),
           p.reason
    FROM tag_plan p JOIN up USING (menu_id)
    RETURNING 1
)
SELECT (SELECT count(*) FROM up) AS overrides_written, (SELECT count(*) FROM audit) AS audit_rows;

\if :apply
COMMIT;
\echo '>>> COMMIT แล้ว — เปิด backend ใหม่ให้โหลดชั้นทับ (docker compose restart backend)'
\else
ROLLBACK;
\echo '>>> โหมดทดลอง: ROLLBACK (ยังไม่เปลี่ยนอะไร) — รันจริงด้วย -v apply=1'
\endif

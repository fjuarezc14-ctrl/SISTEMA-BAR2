-- Auditoría de esquema PostgreSQL 16 (31 tablas, FKs sin índice, tipos numéricos, constraints y huérfanos)
\pset pager off

SELECT '1_TOTAL_TABLES' AS check_name, count(*) AS value
FROM information_schema.tables
WHERE table_schema = 'public' AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history';

SELECT '2_NON_NUMERIC_MONETARY_COLUMNS' AS check_name, table_name, column_name, data_type
FROM information_schema.columns
WHERE table_schema = 'public'
  AND (column_name ~ '(monto|precio|costo|total|subtotal|igv|diferencia|fondo|vuelto|amount|price|deposit|credit|float|tolerance|consumption|adjustment)')
  AND data_type NOT IN ('numeric', 'decimal');

SELECT '3_UNIQUE_CONSTRAINTS_CRITICAL' AS check_name, conrelid::regclass::text AS tbl, conname, pg_get_constraintdef(oid) AS def
FROM pg_constraint
WHERE connamespace = 'public'::regnamespace AND contype IN ('u', 'c')
ORDER BY tbl, conname;

SELECT '4_EXPLICIT_INDEXES' AS check_name, tablename, indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public' AND indexname NOT LIKE '%_pkey'
ORDER BY tablename, indexname;

SELECT '5_FKS_WITHOUT_CHILD_INDEX' AS check_name,
       c.conrelid::regclass::text AS child_table,
       a.attname AS fk_column,
       c.confrelid::regclass::text AS parent_table
FROM pg_constraint c
JOIN LATERAL unnest(c.conkey) WITH ORDINALITY AS k(attnum, ord) ON true
JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.attnum
WHERE c.contype = 'f' AND c.connamespace = 'public'::regnamespace
  AND NOT EXISTS (
    SELECT 1 FROM pg_index i
    WHERE i.indrelid = c.conrelid AND i.indisvalid
      AND i.indkey[0] = k.attnum
  )
ORDER BY child_table, fk_column;

-- Le rang de chaque catégorie : il dit qu'une catégorie est au-dessus d'une autre.
-- Le reclassement s'en sert pour ne proposer que de monter : un agent garde sa
-- catégorie quand son diplôme le plus élevé correspond à une catégorie inférieure.
-- Le code (I à X) n'est qu'un libellé, et l'ordre des numéros internes ne compte pas.

ALTER TABLE categorie ADD COLUMN IF NOT EXISTS rang SMALLINT;

UPDATE categorie
   SET rang = CASE code
                  WHEN 'I' THEN 1
                  WHEN 'II' THEN 2
                  WHEN 'III' THEN 3
                  WHEN 'IV' THEN 4
                  WHEN 'V' THEN 5
                  WHEN 'VI' THEN 6
                  WHEN 'VII' THEN 7
                  WHEN 'VIII' THEN 8
                  WHEN 'IX' THEN 9
                  WHEN 'X' THEN 10
              END
 WHERE rang IS NULL;

-- Une catégorie au code inconnu fait échouer la migration : son rang doit être choisi.
ALTER TABLE categorie ALTER COLUMN rang SET NOT NULL;

ALTER TABLE categorie DROP CONSTRAINT IF EXISTS ck_categorie_rang;
ALTER TABLE categorie ADD CONSTRAINT ck_categorie_rang CHECK (rang > 0);

ALTER TABLE categorie DROP CONSTRAINT IF EXISTS uq_categorie_rang;
ALTER TABLE categorie ADD CONSTRAINT uq_categorie_rang UNIQUE (rang);

COMMENT ON COLUMN categorie.rang IS
    'Rang de la catégorie, du plus bas (1) au plus haut : un reclassement ne fait que monter.';

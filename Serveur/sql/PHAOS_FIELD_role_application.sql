-- =====================================================================
-- PHAOS FIELD - Utilisateur de base de données dédié à l'application (moindre privilège)
-- L'application ne se connecte plus avec le compte propriétaire de Neon, mais avec phaos_app :
--   - lire, ajouter, modifier les données du schéma phaos ;
--   - PAS de suppression de table, PAS de changement de structure, PAS d'accès aux autres schémas.
-- Le compte propriétaire reste réservé aux mises à jour du schéma (scripts SQL).
--
-- À exécuter UNE FOIS sur Neon avec le compte propriétaire.
-- À ADAPTER : remplacer MOT_DE_PASSE_FORT_A_CHOISIR (au moins 20 caractères, généré par le coffre de mots de passe).
-- Ce mot de passe va ensuite UNIQUEMENT dans la variable DB_PASSWORD du serveur, et dans le coffre.
-- Ne jamais enregistrer ce fichier modifié dans Git.
-- Sur Neon, on peut aussi créer le rôle depuis la console (Roles → New role) puis exécuter seulement les GRANT.
-- =====================================================================
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'phaos_app') THEN
    CREATE ROLE phaos_app LOGIN PASSWORD 'MOT_DE_PASSE_FORT_A_CHOISIR';
  END IF;
END $$;

GRANT USAGE ON SCHEMA phaos TO phaos_app;
GRANT USAGE ON SCHEMA public TO phaos_app;                       -- fonctions PostGIS et pgcrypto
GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA phaos TO phaos_app;
REVOKE DELETE, TRUNCATE ON ALL TABLES IN SCHEMA phaos FROM phaos_app;   -- l'application ne supprime rien
-- Tables créées plus tard par le propriétaire : mêmes droits automatiquement
ALTER DEFAULT PRIVILEGES IN SCHEMA phaos GRANT SELECT, INSERT, UPDATE ON TABLES TO phaos_app;

-- Vérification
SELECT table_name, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS droits
FROM information_schema.role_table_grants
WHERE grantee = 'phaos_app' AND table_schema = 'phaos'
GROUP BY table_name ORDER BY table_name LIMIT 5;

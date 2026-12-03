-- =====================================================================
-- PHAOS FIELD - Mise à jour V2 : administration des comptes
-- À exécuter UNE FOIS sur Neon (avec le compte propriétaire), après PHAOS_FIELD_MPD_v1.sql.
-- Ne supprime aucune donnée. Peut être relancé sans risque.
-- =====================================================================
SET search_path TO phaos, public;

-- Mot de passe temporaire : l'utilisateur doit le changer à sa première connexion
ALTER TABLE utilisateur ADD COLUMN IF NOT EXISTS doit_changer_mdp BOOLEAN NOT NULL DEFAULT false;

SELECT 'V2 appliquée : colonne doit_changer_mdp présente' AS resultat
FROM information_schema.columns
WHERE table_schema = 'phaos' AND table_name = 'utilisateur' AND column_name = 'doit_changer_mdp';

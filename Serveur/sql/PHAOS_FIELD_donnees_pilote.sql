-- =====================================================================
-- PHAOS FIELD - Données de référence du cas pilote (à exécuter APRÈS PHAOS_FIELD_MPD_v1.sql)
-- L'import Kobo a besoin de ces lignes : il retrouve la mission (code_mission), le site (code_site),
-- l'enquêteur (compte Kobo = _submitted_by) et le formulaire (uid de l'asset Kobo).
-- Le script peut être relancé : les lignes déjà présentes sont ignorées.
--
-- À ADAPTER AVANT EXÉCUTION (3 endroits marqués « À ADAPTER ») :
--   1. l'uid Kobo du formulaire phaos_env_site (dans l'URL du formulaire sur kf.kobotoolbox.org) ;
--   2. les comptes Kobo des enquêteurs (ceux qui envoient les soumissions) ;
--   3. les coordonnées du site pilote si tu les connais.
-- Aucun mot de passe ni jeton dans ce script.
-- =====================================================================
SET search_path TO phaos, public;

INSERT INTO projet (code_projet, nom, type_projet, date_debut, date_fin, statut)
VALUES ('PRJ-2026-001', 'Pilote PHAOS FIELD - questionnaire environnemental', 'Étude environnementale',
        '2026-11-16', '2026-12-15', 'actif')
ON CONFLICT (code_projet) DO NOTHING;

INSERT INTO mission (code_mission, nom, type_mission, zone, date_debut_prevue, date_fin_prevue, statut, id_projet)
SELECT 'MIS-2026-001', 'Mission pilote - site TNR-001', 'Enquête environnementale', 'Antananarivo',
       '2026-11-23', '2026-12-11', 'en_cours', id_projet
FROM projet WHERE code_projet = 'PRJ-2026-001'
ON CONFLICT (code_mission) DO NOTHING;

-- À ADAPTER (3) : coordonnées du centre du site pilote
INSERT INTO site (code_site, nom, type_site, localite, region, latitude, longitude, id_projet)
SELECT 'TNR-001', 'Site pilote Antananarivo', 'Site urbain', 'Antananarivo', 'Analamanga',
       -18.9137000, 47.5361000, id_projet
FROM projet WHERE code_projet = 'PRJ-2026-001'
ON CONFLICT (code_site) DO NOTHING;

INSERT INTO couvrir (id_mission, id_site)
SELECT m.id_mission, s.id_site FROM mission m, site s
WHERE m.code_mission = 'MIS-2026-001' AND s.code_site = 'TNR-001'
ON CONFLICT DO NOTHING;

-- À ADAPTER (1) : remplacer UID_ASSET_PHAOS_ENV_SITE par l'uid du formulaire (ex. aB12cd34Ef56gh78Ij90kL)
INSERT INTO formulaire (code_formulaire, titre, type_mission, uid_asset_kobo)
VALUES ('phaos_env_site', 'PHAOS - Questionnaire environnemental du site (pilote)',
        'Enquête environnementale', 'UID_ASSET_PHAOS_ENV_SITE')
ON CONFLICT (code_formulaire) DO NOTHING;

-- À ADAPTER (2) : un utilisateur par compte Kobo qui envoie des soumissions
INSERT INTO utilisateur (nom, prenom, email, nom_utilisateur_kobo, id_role_global)
SELECT v.nom, v.prenom, v.email, v.compte, NULL
FROM (VALUES
  ('Enquêteur 01', NULL, 'phaos_enq01@phaos-field.test', 'phaos_enq01'),
  ('Enquêteur 02', NULL, 'phaos_enq02@phaos-field.test', 'phaos_enq02'),
  ('Compte de test', 'Sarobidy', 'didy05@phaos-field.test', 'didy05')
) AS v(nom, prenom, email, compte)
ON CONFLICT DO NOTHING;

-- Superviseur de la mission pilote (auteur des corrections et des validations, sans compte Kobo)
INSERT INTO utilisateur (nom, prenom, email, nom_utilisateur_kobo, id_role_global)
VALUES ('Superviseur', 'Test', 'superviseur@phaos-field.test', NULL, NULL)
ON CONFLICT DO NOTHING;

INSERT INTO participer (id_utilisateur, id_mission, id_role)
SELECT u.id_utilisateur, m.id_mission, r.id_role
FROM utilisateur u, mission m, role r
WHERE u.email = 'superviseur@phaos-field.test' AND m.code_mission = 'MIS-2026-001' AND r.code_role = 'SUPERVISEUR'
ON CONFLICT DO NOTHING;

INSERT INTO participer (id_utilisateur, id_mission, id_role)
SELECT u.id_utilisateur, m.id_mission, r.id_role
FROM utilisateur u, mission m, role r
WHERE u.nom_utilisateur_kobo IN ('phaos_enq01', 'phaos_enq02', 'didy05')
  AND m.code_mission = 'MIS-2026-001' AND r.code_role = 'ENQUETEUR'
ON CONFLICT DO NOTHING;

-- Vérification
SELECT (SELECT count(*) FROM projet)      AS projets,
       (SELECT count(*) FROM mission)     AS missions,
       (SELECT count(*) FROM site)        AS sites,
       (SELECT count(*) FROM formulaire)  AS formulaires,
       (SELECT count(*) FROM utilisateur) AS utilisateurs,
       (SELECT uid_asset_kobo FROM formulaire WHERE code_formulaire = 'phaos_env_site') AS uid_formulaire;

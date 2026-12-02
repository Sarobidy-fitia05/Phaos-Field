-- =====================================================================
-- PHAOS FIELD - Règles de contrôle automatique du formulaire pilote (phaos_env_site)
-- À exécuter sur Neon après PHAOS_FIELD_MPD_v1.sql. Peut être relancé sans risque.
-- type_controle : champ_manquant | hors_plage | doublon_metier | gps_hors_zone | incoherence
-- gravite       : info | mineure | majeure | bloquante
-- champ         : nom de la question XLSForm (cherché aussi dans les groupes : grp_x/champ)
-- =====================================================================
SET search_path TO phaos, public;

INSERT INTO regle_controle (code_regle, libelle, type_controle, champ, parametres, gravite) VALUES
 ('QC-ENV-001', 'Point GPS hors de la zone du site',                 'gps_hors_zone',  'gps_site',           '{"rayon_m": 500}',            'majeure'),
 ('QC-ENV-002', 'Précision GPS insuffisante',                        'hors_plage',     'gps_site',           '{"index": 3, "max": 15, "unite": "m"}', 'mineure'),
 ('QC-ENV-003', 'Deuxième photo du site manquante',                  'champ_manquant', 'photo_site_2',       NULL,                          'mineure'),
 ('QC-ENV-004', 'Superficie du site non renseignée',                 'champ_manquant', 'superficie',         NULL,                          'mineure'),
 ('QC-ENV-005', 'Distance au village inhabituelle',                  'hors_plage',     'distance_village_m', '{"max": 20000, "unite": "m"}', 'info'),
 ('QC-ENV-006', 'Durée de saisie trop courte',                       'incoherence',    NULL,                 '{"duree_min_minutes": 10}',   'mineure'),
 ('QC-ENV-007', 'Doublon : même site, même enquêteur, même jour',    'doublon_metier', NULL,                 NULL,                          'majeure')
ON CONFLICT (code_regle) DO NOTHING;

SELECT code_regle, libelle, gravite, active FROM regle_controle ORDER BY code_regle;

-- =====================================================================
-- PHAOS FIELD - Modèle physique de données (MPD) v1
-- Cible : PostgreSQL 16 + PostGIS (Neon)
-- Source : MCD v3 (13/11/2026) - 19 entités, sans lot
-- Auteur : RAHELINIAINA Sarobidy Fitia - 19/11/2026
--
-- Exécution : coller tout le script dans l'éditeur SQL de Neon, puis Run.
-- Le script peut être relancé : il supprime d'abord le schéma phaos.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS postgis;     -- géométrie (points GPS)
CREATE EXTENSION IF NOT EXISTS pgcrypto;    -- gen_random_uuid()

DROP SCHEMA IF EXISTS phaos CASCADE;
CREATE SCHEMA phaos;
SET search_path TO phaos, public;

-- ---------------------------------------------------------------------
-- 1. Utilisateurs et sécurité
-- ---------------------------------------------------------------------
CREATE TABLE role (
  id_role        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_role      VARCHAR(40)  NOT NULL UNIQUE,
  libelle        VARCHAR(100) NOT NULL,
  portee         VARCHAR(10)  NOT NULL CHECK (portee IN ('global', 'mission'))
);

CREATE TABLE utilisateur (
  id_utilisateur        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  nom                   VARCHAR(100) NOT NULL,
  prenom                VARCHAR(100),
  email                 VARCHAR(250) NOT NULL UNIQUE,
  telephone             VARCHAR(20),
  mot_de_passe_hash     VARCHAR(255),               -- jamais le mot de passe en clair
  nom_utilisateur_kobo  VARCHAR(150) UNIQUE,         -- = _submitted_by dans Kobo
  statut                VARCHAR(10)  NOT NULL DEFAULT 'actif' CHECK (statut IN ('actif', 'inactif')),
  date_creation         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  id_role_global        UUID REFERENCES role (id_role)   -- HABILITER (0,1)
);

CREATE TABLE journal_audit (
  id_journal      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  date_heure      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  action          VARCHAR(100) NOT NULL,
  type_entite     VARCHAR(50),
  id_entite       UUID,
  resultat        VARCHAR(20)  CHECK (resultat IN ('succes', 'echec', 'refus')),
  adresse_ip      INET,
  details         JSONB,
  id_utilisateur  UUID REFERENCES utilisateur (id_utilisateur)   -- TRACER (0,1) : NULL = action du système
);

-- ---------------------------------------------------------------------
-- 2. Projet et terrain
-- ---------------------------------------------------------------------
CREATE TABLE projet (
  id_projet    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_projet  VARCHAR(30)  NOT NULL UNIQUE,
  nom          VARCHAR(250) NOT NULL,
  client       VARCHAR(250),
  description  TEXT,
  type_projet  VARCHAR(100),
  date_debut   DATE,
  date_fin     DATE,
  statut       VARCHAR(15) NOT NULL DEFAULT 'actif' CHECK (statut IN ('actif', 'termine', 'archive')),
  CHECK (date_fin IS NULL OR date_debut IS NULL OR date_fin >= date_debut)
);

CREATE TABLE mission (
  id_mission         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_mission       VARCHAR(30)  NOT NULL UNIQUE,
  nom                VARCHAR(250) NOT NULL,
  objectif           TEXT,
  type_mission       VARCHAR(100) NOT NULL,
  zone               VARCHAR(100),
  date_debut_prevue  DATE,
  date_fin_prevue    DATE,
  statut             VARCHAR(15) NOT NULL DEFAULT 'planifiee' CHECK (statut IN ('planifiee', 'en_cours', 'cloturee')),
  id_projet          UUID NOT NULL REFERENCES projet (id_projet),   -- ORGANISER (1,1)
  CHECK (date_fin_prevue IS NULL OR date_debut_prevue IS NULL OR date_fin_prevue >= date_debut_prevue)
);

CREATE TABLE site (
  id_site    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_site  VARCHAR(30)  NOT NULL UNIQUE,
  nom        VARCHAR(250) NOT NULL,
  type_site  VARCHAR(100),
  localite   VARCHAR(100),
  region     VARCHAR(100),
  latitude   NUMERIC(10,7) CHECK (latitude  BETWEEN -90  AND 90),
  longitude  NUMERIC(10,7) CHECK (longitude BETWEEN -180 AND 180),
  geom       GEOMETRY(Point, 4326) GENERATED ALWAYS AS
             (CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
                   THEN ST_SetSRID(ST_MakePoint(longitude::float8, latitude::float8), 4326) END) STORED,
  statut     VARCHAR(10) NOT NULL DEFAULT 'actif' CHECK (statut IN ('actif', 'inactif')),
  id_projet  UUID NOT NULL REFERENCES projet (id_projet)        -- RATTACHER (1,1)
);

CREATE TABLE unite_observee (
  id_unite          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_unite        VARCHAR(40)  NOT NULL UNIQUE,
  type_unite        VARCHAR(50)  NOT NULL,
  nom               VARCHAR(200),
  caracteristiques  JSONB,
  id_site           UUID NOT NULL REFERENCES site (id_site)      -- SITUER (1,1)
);

CREATE TABLE equipe (
  id_equipe    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_equipe  VARCHAR(30)  NOT NULL,
  nom          VARCHAR(100) NOT NULL,
  id_mission   UUID NOT NULL REFERENCES mission (id_mission),   -- COMPOSER (1,1)
  UNIQUE (id_mission, code_equipe)
);

-- Associations N-N du domaine terrain
CREATE TABLE couvrir (            -- MISSION 1,N - SITE 0,N
  id_mission  UUID REFERENCES mission (id_mission),
  id_site     UUID REFERENCES site (id_site),
  PRIMARY KEY (id_mission, id_site)
);

CREATE TABLE planifier (          -- MISSION 0,N - UNITE_OBSERVEE 0,N
  id_mission          UUID REFERENCES mission (id_mission),
  id_unite            UUID REFERENCES unite_observee (id_unite),
  nb_passages_prevus  INTEGER NOT NULL DEFAULT 1 CHECK (nb_passages_prevus > 0),
  PRIMARY KEY (id_mission, id_unite)
);

CREATE TABLE participer (         -- UTILISATEUR, MISSION, ROLE (ternaire)
  id_utilisateur    UUID REFERENCES utilisateur (id_utilisateur),
  id_mission        UUID REFERENCES mission (id_mission),
  id_role           UUID REFERENCES role (id_role),
  date_affectation  DATE NOT NULL DEFAULT current_date,
  PRIMARY KEY (id_utilisateur, id_mission, id_role)
);

CREATE TABLE appartenir (         -- UTILISATEUR 0,N - EQUIPE 1,N
  id_utilisateur  UUID REFERENCES utilisateur (id_utilisateur),
  id_equipe       UUID REFERENCES equipe (id_equipe),
  PRIMARY KEY (id_utilisateur, id_equipe)
);

-- ---------------------------------------------------------------------
-- 3. Formulaires (référence vers Kobo)
-- ---------------------------------------------------------------------
CREATE TABLE formulaire (
  id_formulaire    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_formulaire  VARCHAR(30)  NOT NULL UNIQUE,
  titre            VARCHAR(200) NOT NULL,
  description      TEXT,
  type_mission     VARCHAR(100),
  uid_asset_kobo   VARCHAR(50)  NOT NULL UNIQUE      -- ex. aG2X4e66sQZQC7LHNijRSg
);

CREATE TABLE version_formulaire (
  id_version         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  numero_version     VARCHAR(20) NOT NULL,
  uid_version_kobo   VARCHAR(50) NOT NULL UNIQUE,     -- = __version__ dans Kobo
  hash_xlsform       VARCHAR(64),
  statut             VARCHAR(10) NOT NULL DEFAULT 'active' CHECK (statut IN ('brouillon', 'active', 'retiree')),
  date_publication   TIMESTAMPTZ,
  note_modification  TEXT,
  id_formulaire      UUID NOT NULL REFERENCES formulaire (id_formulaire),  -- POSSEDER (1,1)
  UNIQUE (id_formulaire, numero_version)
);

CREATE TABLE affecter (           -- MISSION 0,N - VERSION_FORMULAIRE 0,N
  id_mission        UUID REFERENCES mission (id_mission),
  id_version        UUID REFERENCES version_formulaire (id_version),
  date_affectation  DATE    NOT NULL DEFAULT current_date,
  active            BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id_mission, id_version)
);

-- ---------------------------------------------------------------------
-- 4. Collecte (reçue de Kobo)
-- ---------------------------------------------------------------------
CREATE TABLE import_kobo (        -- entité IMPORT du MCD (nom évitant le mot-clé SQL IMPORT)
  id_import       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  mode            VARCHAR(15) NOT NULL CHECK (mode IN ('rest_service', 'planifie', 'manuel')),
  date_debut      TIMESTAMPTZ NOT NULL DEFAULT now(),
  date_fin        TIMESTAMPTZ,
  statut          VARCHAR(10) NOT NULL DEFAULT 'en_cours' CHECK (statut IN ('en_cours', 'succes', 'echec')),
  nb_recues       INTEGER NOT NULL DEFAULT 0 CHECK (nb_recues   >= 0),
  nb_nouvelles    INTEGER NOT NULL DEFAULT 0 CHECK (nb_nouvelles >= 0),
  nb_doublons     INTEGER NOT NULL DEFAULT 0 CHECK (nb_doublons  >= 0),
  message_erreur  TEXT
);

CREATE TABLE soumission (
  id_soumission         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  instance_id           VARCHAR(64)  NOT NULL UNIQUE,   -- RG-02 : meta/instanceID, anti-doublon technique
  id_kobo               BIGINT UNIQUE,                  -- _id
  reference             VARCHAR(40),                    -- ex. SOU-023
  date_debut_saisie     TIMESTAMPTZ,                    -- start
  date_fin_saisie       TIMESTAMPTZ,                    -- end
  date_soumission_kobo  TIMESTAMPTZ NOT NULL,           -- _submission_time
  date_reception        TIMESTAMPTZ NOT NULL DEFAULT now(),
  latitude              NUMERIC(10,7) CHECK (latitude  BETWEEN -90  AND 90),
  longitude             NUMERIC(10,7) CHECK (longitude BETWEEN -180 AND 180),
  precision_gps         NUMERIC(8,2)  CHECK (precision_gps >= 0),
  geom                  GEOMETRY(Point, 4326) GENERATED ALWAYS AS
                        (CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
                              THEN ST_SetSRID(ST_MakePoint(longitude::float8, latitude::float8), 4326) END) STORED,
  identifiant_appareil  VARCHAR(100),
  donnees_brutes        JSONB NOT NULL,                 -- RG-01 : JSON reçu de Kobo, jamais modifié
  statut                VARCHAR(12) NOT NULL DEFAULT 'collecte'
                        CHECK (statut IN ('collecte', 'a_verifier', 'corrige', 'valide', 'rejete')),
  id_version            UUID NOT NULL REFERENCES version_formulaire (id_version),  -- UTILISER (1,1)
  id_mission            UUID NOT NULL REFERENCES mission (id_mission),            -- RELEVER (1,1)
  id_site               UUID NOT NULL REFERENCES site (id_site),                  -- LOCALISER (1,1)
  id_unite              UUID REFERENCES unite_observee (id_unite),                -- OBSERVER (0,1)
  id_enqueteur          UUID NOT NULL REFERENCES utilisateur (id_utilisateur),    -- COLLECTER (1,1)
  id_import             UUID NOT NULL REFERENCES import_kobo (id_import)          -- APPORTER (1,1)
);

CREATE TABLE media (
  id_media          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  champ             VARCHAR(100) NOT NULL,            -- nom de la question (ex. photo_panneaux)
  nom_fichier       VARCHAR(255) NOT NULL,
  type_mime         VARCHAR(100),
  url_kobo          TEXT,
  chemin_stockage   TEXT,
  taille_octets     BIGINT CHECK (taille_octets >= 0),
  empreinte_sha256  CHAR(64),
  date_prise        TIMESTAMPTZ,
  id_soumission     UUID NOT NULL REFERENCES soumission (id_soumission),  -- JOINDRE (1,1)
  UNIQUE (id_soumission, nom_fichier)
);

-- ---------------------------------------------------------------------
-- 5. Qualité, correction et historique
-- ---------------------------------------------------------------------
CREATE TABLE regle_controle (
  id_regle       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code_regle     VARCHAR(30)  NOT NULL UNIQUE,
  libelle        VARCHAR(250) NOT NULL,
  type_controle  VARCHAR(20)  NOT NULL
                 CHECK (type_controle IN ('champ_manquant', 'hors_plage', 'doublon_metier', 'gps_hors_zone', 'incoherence')),
  champ          VARCHAR(100),
  parametres     JSONB,                               -- ex. {"min": 0, "max": 15}
  gravite        VARCHAR(10) NOT NULL CHECK (gravite IN ('info', 'mineure', 'majeure', 'bloquante')),
  active         BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE controle (
  id_controle    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  date_controle  TIMESTAMPTZ NOT NULL DEFAULT now(),
  resultat       VARCHAR(10) NOT NULL CHECK (resultat IN ('conforme', 'anomalies')),
  nb_anomalies   INTEGER NOT NULL DEFAULT 0 CHECK (nb_anomalies >= 0),
  id_soumission  UUID NOT NULL REFERENCES soumission (id_soumission)    -- SUBIR (1,1)
);

CREATE TABLE anomalie (
  id_anomalie      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  champ            VARCHAR(100),
  description      TEXT NOT NULL,
  gravite          VARCHAR(10) NOT NULL CHECK (gravite IN ('info', 'mineure', 'majeure', 'bloquante')),
  statut           VARCHAR(10) NOT NULL DEFAULT 'ouverte' CHECK (statut IN ('ouverte', 'resolue', 'ignoree')),
  date_detection   TIMESTAMPTZ NOT NULL DEFAULT now(),
  date_resolution  TIMESTAMPTZ,
  id_controle      UUID NOT NULL REFERENCES controle (id_controle),       -- DETECTER (1,1)
  id_regle         UUID NOT NULL REFERENCES regle_controle (id_regle),    -- DECLENCHER (1,1)
  CHECK (date_resolution IS NULL OR date_resolution >= date_detection)
);

CREATE TABLE correction (
  id_correction    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  champ            VARCHAR(100) NOT NULL,
  valeur_avant     JSONB,
  valeur_apres     JSONB,
  motif            TEXT NOT NULL,
  source           VARCHAR(15) NOT NULL CHECK (source IN ('superviseur', 'kobo_enketo', 'enqueteur')),
  date_correction  TIMESTAMPTZ NOT NULL DEFAULT now(),
  id_soumission    UUID NOT NULL REFERENCES soumission (id_soumission),     -- CORRIGER (1,1)
  id_auteur        UUID NOT NULL REFERENCES utilisateur (id_utilisateur),   -- EFFECTUER (1,1)
  id_anomalie      UUID UNIQUE REFERENCES anomalie (id_anomalie)            -- RESOUDRE (0,1)-(0,1)
);

CREATE TABLE historique_statut (
  id_historique    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  ancien_statut    VARCHAR(12),
  nouveau_statut   VARCHAR(12) NOT NULL,
  commentaire      TEXT,
  date_changement  TIMESTAMPTZ NOT NULL DEFAULT now(),
  id_soumission    UUID NOT NULL REFERENCES soumission (id_soumission),   -- SUIVRE (1,1)
  id_utilisateur   UUID REFERENCES utilisateur (id_utilisateur)           -- DECIDER (0,1) : NULL = système
);

-- ---------------------------------------------------------------------
-- 6. Exploitation
-- ---------------------------------------------------------------------
CREATE TABLE export_donnees (     -- entité EXPORT du MCD
  id_export           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  format              VARCHAR(5)  NOT NULL CHECK (format IN ('csv', 'xlsx', 'json')),
  filtres             JSONB,
  nb_enregistrements  INTEGER NOT NULL DEFAULT 0 CHECK (nb_enregistrements >= 0),
  chemin_fichier      TEXT,
  statut              VARCHAR(10) NOT NULL DEFAULT 'en_cours' CHECK (statut IN ('en_cours', 'succes', 'echec')),
  date_export         TIMESTAMPTZ NOT NULL DEFAULT now(),
  id_demandeur        UUID NOT NULL REFERENCES utilisateur (id_utilisateur)  -- DEMANDER (1,1)
);

CREATE TABLE exporter (           -- EXPORT 1,N - SOUMISSION 0,N
  id_export      UUID REFERENCES export_donnees (id_export),
  id_soumission  UUID REFERENCES soumission (id_soumission),
  PRIMARY KEY (id_export, id_soumission)
);

-- ---------------------------------------------------------------------
-- 7. Règles de gestion appliquées par la base (triggers)
-- ---------------------------------------------------------------------
-- RG-01 : la donnée brute reçue de Kobo n'est jamais modifiée
CREATE FUNCTION rg01_brut_immuable() RETURNS trigger AS $$
BEGIN
  IF NEW.donnees_brutes IS DISTINCT FROM OLD.donnees_brutes THEN
    RAISE EXCEPTION 'RG-01 : donnees_brutes ne peut pas être modifié (passer par CORRECTION)';
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = phaos, public;
CREATE TRIGGER trg_rg01 BEFORE UPDATE ON soumission FOR EACH ROW EXECUTE FUNCTION rg01_brut_immuable();

-- RG-05 : validation impossible tant qu'une anomalie est ouverte
CREATE FUNCTION rg05_validation() RETURNS trigger AS $$
BEGIN
  IF NEW.statut = 'valide' AND OLD.statut IS DISTINCT FROM 'valide' AND EXISTS (
       SELECT 1 FROM anomalie a JOIN controle c ON c.id_controle = a.id_controle
       WHERE c.id_soumission = NEW.id_soumission AND a.statut = 'ouverte') THEN
    RAISE EXCEPTION 'RG-05 : la soumission % a encore des anomalies ouvertes', NEW.reference;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = phaos, public;
CREATE TRIGGER trg_rg05 BEFORE UPDATE OF statut ON soumission FOR EACH ROW EXECUTE FUNCTION rg05_validation();

-- RG-08 : si une unité est observée, elle est située sur le site de la soumission
CREATE FUNCTION rg08_unite_site() RETURNS trigger AS $$
BEGIN
  IF NEW.id_unite IS NOT NULL AND NOT EXISTS (
       SELECT 1 FROM unite_observee u WHERE u.id_unite = NEW.id_unite AND u.id_site = NEW.id_site) THEN
    RAISE EXCEPTION 'RG-08 : l''unité observée n''est pas située sur le site de la soumission';
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = phaos, public;
CREATE TRIGGER trg_rg08 BEFORE INSERT OR UPDATE OF id_unite, id_site ON soumission FOR EACH ROW EXECUTE FUNCTION rg08_unite_site();

-- Une soumission validée est verrouillée (seul un changement de statut reste possible)
CREATE FUNCTION verrou_valide() RETURNS trigger AS $$
BEGIN
  IF OLD.statut = 'valide' AND (NEW.id_site, NEW.id_unite, NEW.id_mission, NEW.latitude, NEW.longitude)
       IS DISTINCT FROM (OLD.id_site, OLD.id_unite, OLD.id_mission, OLD.latitude, OLD.longitude) THEN
    RAISE EXCEPTION 'Soumission validée verrouillée : modification refusée';
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = phaos, public;
CREATE TRIGGER trg_verrou BEFORE UPDATE ON soumission FOR EACH ROW EXECUTE FUNCTION verrou_valide();

-- ---------------------------------------------------------------------
-- 8. Index (recherches de la supervision et de la carte)
-- ---------------------------------------------------------------------
CREATE INDEX idx_soumission_statut   ON soumission (statut);
CREATE INDEX idx_soumission_mission  ON soumission (id_mission);
CREATE INDEX idx_soumission_site     ON soumission (id_site);
CREATE INDEX idx_soumission_enq      ON soumission (id_enqueteur);
CREATE INDEX idx_soumission_date     ON soumission (date_soumission_kobo);
CREATE INDEX idx_soumission_geom     ON soumission USING GIST (geom);
CREATE INDEX idx_site_geom           ON site USING GIST (geom);
CREATE INDEX idx_anomalie_statut     ON anomalie (statut);
CREATE INDEX idx_controle_soumission ON controle (id_soumission);
CREATE INDEX idx_historique_soum     ON historique_statut (id_soumission);
CREATE INDEX idx_journal_date        ON journal_audit (date_heure);

-- ---------------------------------------------------------------------
-- 9. Données de référence
-- ---------------------------------------------------------------------
INSERT INTO role (code_role, libelle, portee) VALUES
  ('ADMIN',        'Administrateur',   'global'),
  ('DIRECTION',    'Direction / RTO',  'global'),
  ('DATA_MANAGER', 'Data manager',     'global'),
  ('CHEF_MISSION', 'Chef de mission',  'mission'),
  ('SUPERVISEUR',  'Superviseur',      'mission'),
  ('ENQUETEUR',    'Enquêteur / technicien', 'mission'),
  ('ANALYSTE',     'Analyste',         'mission');

-- Fin du script
SELECT 'PHAOS FIELD : ' || count(*) || ' tables créées' AS resultat
FROM information_schema.tables WHERE table_schema = 'phaos';

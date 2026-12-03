-- =====================================================================
-- PHAOS FIELD - Comptes de connexion (MVP)
-- Donne un mot de passe et un rôle global à un utilisateur existant.
-- Le mot de passe est haché en BCrypt par la base (pgcrypto) : il n'est jamais stocké en clair.
-- À ADAPTER : remplacer MOT_DE_PASSE_A_CHOISIR par un vrai mot de passe (au moins 10 caractères),
-- l'exécuter dans Neon, puis NE PAS enregistrer ce fichier modifié dans Git.
-- =====================================================================
SET search_path TO phaos, public;

-- Superviseur de test
UPDATE utilisateur
SET mot_de_passe_hash = crypt('MOT_DE_PASSE_A_CHOISIR', gen_salt('bf', 10)),
    id_role_global = (SELECT id_role FROM role WHERE code_role = 'SUPERVISEUR')
WHERE email = 'superviseur@phaos-field.test';

-- Vérification : le hachage commence par $2a$ ou $2b$ (BCrypt)
SELECT email, left(mot_de_passe_hash, 7) AS debut_hachage, r.code_role
FROM utilisateur u LEFT JOIN role r ON r.id_role = u.id_role_global
WHERE mot_de_passe_hash IS NOT NULL;

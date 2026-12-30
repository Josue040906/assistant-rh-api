-- =====================================================================
-- PRÉPARATION PRÉSENTATION — données de démonstration et de test, rejouables.
--
-- But : que CHAQUE fonctionnalité soit testable le jour même. Toutes les
-- dates sont calculées depuis CURRENT_DATE : le script se rejoue n'importe
-- quel jour (SAUVEGARDE pg_dump AVANT).
--
-- Crée 64 agents fictifs en activité (matricules DEMO-001 à DEMO-065) dans
-- toutes les directions, et 10 anciens agents (DEMO-090 à DEMO-099), avec
-- une carrière complète, des diplômes, des langues, des compétences et des
-- congés. Les autres agents (comptes de connexion, TEST-*, Directeur
-- Général…) ne sont pas touchés. Rejouer le script efface puis recrée tous
-- les agents DEMO-* et ce qui les concerne.
--
-- Ensuite :
--   python scripts/preparation-presentation.py   (demandes, décisions,
--          relève, pièces, établissements proposés : par l'API, qui tourne)
--   python scripts/photos-profils-essai.py --fictifs   (portraits dessinés)
--   python scripts/documents-demo.py               (pièces scannées)
-- Le relevé des scénarios est dans la table demo_scenario.
-- =====================================================================
\set ON_ERROR_STOP on
-- Le jour de SYGPERS (celui de l'API), quel que soit le réglage du serveur.
SET TIME ZONE 'Indian/Antananarivo';
BEGIN;

-- ---------------------------------------------------------------------
-- 0. Les agents DEMO-* d'une préparation précédente disparaissent, avec
--    tout ce qui les concerne.
-- ---------------------------------------------------------------------
CREATE TEMP TABLE anciens_demo AS SELECT id FROM employe WHERE matricule LIKE 'DEMO-%';
CREATE TEMP TABLE documents_demo AS SELECT id FROM document WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM operation_piece WHERE operation_id IN
    (SELECT id FROM operation_rh WHERE employe_id IN (SELECT id FROM anciens_demo));
DELETE FROM operation_rh WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM piece_scannee WHERE cible_type = 'DOCUMENT' AND cible_id IN (SELECT id FROM documents_demo);
DELETE FROM conge WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM document WHERE id IN (SELECT id FROM documents_demo);
DELETE FROM decision_programmee WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM notification WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM message_agent WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM plan_releve WHERE successeur_id IN (SELECT id FROM anciens_demo)
    OR poste_id IN (SELECT a.poste_id FROM affectation a WHERE a.employe_id IN (SELECT id FROM anciens_demo));
DELETE FROM depart_agent WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM avancement WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM reclassement WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM activite WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM employe_diplome WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM employe_langue WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM employe_competence WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM employe_formation WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM historique_carriere WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM affectation WHERE employe_id IN (SELECT id FROM anciens_demo);
DELETE FROM employe WHERE id IN (SELECT id FROM anciens_demo);
-- Les établissements proposés par la préparation précédente.
DELETE FROM etablissement WHERE statut_validation <> 'VALIDE'
    AND nom IN ('Institut National des Sciences Comptables', 'École Supérieure Polytechnique de Mahajanga')
    AND id NOT IN (SELECT etablissement_id FROM employe_diplome WHERE etablissement_id IS NOT NULL);

-- ---------------------------------------------------------------------
-- 1. Les agents : identité, puis le profil de carrière voulu.
-- ---------------------------------------------------------------------
INSERT INTO employe (matricule, nom, prenom, sexe, cin, telephone, lieu_naissance, type_emploi_id,
                     email, situation_matrimoniale, nombre_enfants, date_embauche)
SELECT v.*, CURRENT_DATE FROM (VALUES
    ('DEMO-001', 'RAKOTOARIMANANA', 'Rivo', 'M', '100121007919', '0331213711', 'Antsirabe', 1, 'rivo.rakotoarimanana@dgbf.mg', 'MARIE', 1),
    ('DEMO-002', 'RANDRIANASOLO', 'Lalaina', 'F', '200221015838', '0341227422', 'Fianarantsoa', 1, 'lalaina.randrianasolo@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-003', 'RAZAFIMAHEFA', 'Mamy', 'M', '100321023757', '0321241133', 'Toamasina', 1, 'mamy.razafimahefa@dgbf.mg', 'MARIE', 3),
    ('DEMO-004', 'RASOAMANANA', 'Nirina', 'F', '200421031676', '0331254844', 'Mahajanga', 1, 'nirina.rasoamanana@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-005', 'RAVELOJAONA', 'Haingo', 'F', '200521039595', '0341268555', 'Ambositra', 2, 'haingo.ravelojaona@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-006', 'ANDRIANARIVELO', 'Sitraka', 'M', '100621047514', '0321282266', 'Antananarivo', 6, 'sitraka.andrianarivelo@dgbf.mg', 'MARIE', 2),
    ('DEMO-007', 'RAHARIMALALA', 'Hanta', 'F', '200721055433', '0331295977', 'Moramanga', 1, 'hanta.raharimalala@dgbf.mg', 'VEUF', 3),
    ('DEMO-008', 'RAMAROSON', 'Fanja', 'F', '200821063352', '0341309688', 'Antananarivo', 1, 'fanja.ramaroson@dgbf.mg', 'MARIE', 0),
    ('DEMO-009', 'RAMANANTSOA', 'Toky', 'M', '100921071271', '0321323399', 'Toliara', 1, 'toky.ramanantsoa@dgbf.mg', 'MARIE', 1),
    ('DEMO-010', 'RAZAKAMANANA', 'Voninahitra', 'F', '201021079190', '0331337110', 'Ambatondrazaka', 1, 'voninahitra.razakamanana@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-011', 'RAJAONARISON', 'Andry', 'M', '101121087109', '0341350821', 'Antsiranana', 1, 'andry.rajaonarison@dgbf.mg', 'MARIE', 3),
    ('DEMO-012', 'RASOLOFONIRINA', 'Mialy', 'F', '201221095028', '0321364532', 'Antananarivo', 1, 'mialy.rasolofonirina@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-013', 'RANDRIANJAKA', 'Holy', 'F', '201321102947', '0331378243', 'Antsirabe', 1, 'holy.randrianjaka@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-014', 'RAKOTOZAFY', 'Feno', 'M', '101421110866', '0341391954', 'Fianarantsoa', 2, 'feno.rakotozafy@dgbf.mg', 'MARIE', 2),
    ('DEMO-015', 'RANDRIAMBOLOLONA', 'Solofo', 'M', '101521118785', '0321405665', 'Toamasina', 1, 'solofo.randriambololona@dgbf.mg', 'VEUF', 3),
    ('DEMO-016', 'RAZAFINDRABE', 'Ny Aina', 'M', '101621126704', '0331419376', 'Mahajanga', 1, 'nyaina.razafindrabe@dgbf.mg', 'MARIE', 0),
    ('DEMO-018', 'RAKOTONDRAMANANA', 'Tsiry', 'M', '101821142542', '0321446798', 'Antananarivo', 1, 'tsiry.rakotondramanana@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-019', 'RANDRIANARISON', 'Herizo', 'M', '101921150461', '0331460509', 'Moramanga', 1, 'herizo.randrianarison@dgbf.mg', 'MARIE', 3),
    ('DEMO-020', 'RAMIANDRISOA', 'Onja', 'F', '202021158380', '0341474220', 'Antananarivo', 1, 'onja.ramiandrisoa@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-021', 'ANDRIAMAHEFA', 'Rado', 'M', '102121166299', '0321487931', 'Toliara', 1, 'rado.andriamahefa@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-022', 'RAZAFIARISOA', 'Kanto', 'F', '202221174218', '0331501642', 'Ambatondrazaka', 1, 'kanto.razafiarisoa@dgbf.mg', 'MARIE', 2),
    ('DEMO-023', 'RAKOTOARIVONY', 'Mahery', 'M', '102321182137', '0341515353', 'Antsiranana', 6, 'mahery.rakotoarivony@dgbf.mg', 'VEUF', 3),
    ('DEMO-024', 'RATSIMBAZAFY', 'Lanto', 'M', '102421190056', '0321529064', 'Antananarivo', 2, 'lanto.ratsimbazafy@dgbf.mg', 'MARIE', 0),
    ('DEMO-025', 'RAMANANA', 'Tahiry', 'M', '102521197975', '0331542775', 'Antsirabe', 1, 'tahiry.ramanana@dgbf.mg', 'MARIE', 1),
    ('DEMO-026', 'RAKOTOMANGA', 'Faniry', 'M', '102621205894', '0341556486', 'Fianarantsoa', 1, 'faniry.rakotomanga@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-027', 'RAHARINIRINA', 'Fitia', 'F', '202721213813', '0321570197', 'Toamasina', 1, 'fitia.raharinirina@dgbf.mg', 'MARIE', 3),
    ('DEMO-028', 'RANDRIAMIHAJA', 'Joël', 'M', '102821221732', '0331583908', 'Mahajanga', 1, 'joel.randriamihaja@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-029', 'RAZANAKOTO', 'Tolotra', 'M', '102921229651', '0341597619', 'Ambositra', 1, 'tolotra.razanakoto@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-030', 'RANAIVOSON', 'Elysé', 'M', '103021237570', '0321611330', 'Antananarivo', 2, 'elyse.ranaivoson@dgbf.mg', 'MARIE', 2),
    ('DEMO-031', 'RAKOTONDRAINIBE', 'Jean', 'M', '103121245489', '0331625041', 'Moramanga', 1, 'jean.rakotondrainibe@dgbf.mg', 'VEUF', 3),
    ('DEMO-032', 'RAJAONAH', 'Liva', 'M', '103221253408', '0341638752', 'Antananarivo', 1, 'liva.rajaonah@dgbf.mg', 'MARIE', 0),
    ('DEMO-033', 'RAKOTONIAINA', 'Volatiana', 'F', '203321261327', '0321652463', 'Toliara', 1, 'volatiana.rakotoniaina@dgbf.mg', 'MARIE', 1),
    ('DEMO-034', 'RASOLONDRAIBE', 'Herilala', 'M', '103421269246', '0331666174', 'Ambatondrazaka', 1, 'herilala.rasolondraibe@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-017', 'ANDRIANJAFY', 'Miora', 'F', '201721134623', '0341433087', 'Ambositra', 1, 'miora.andrianjafy@dgbf.mg', 'MARIE', 1),
    ('DEMO-035', 'RAKOTOMAVO', 'Zo', 'M', '103521277165', '0341679885', 'Antsiranana', 1, 'zo.rakotomavo@dgbf.mg', 'MARIE', 3),
    ('DEMO-036', 'RAZAFINDRAMANANA', 'Hasina', 'F', '203621285084', '0321693596', 'Antananarivo', 1, 'hasina.razafindramanana@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-037', 'ANDRIANTSOA', 'Ravaka', 'F', '203721293003', '0331707307', 'Antsirabe', 1, 'ravaka.andriantsoa@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-038', 'RAKOTOBE', 'Mirindra', 'M', '103821300922', '0341721018', 'Fianarantsoa', 1, 'mirindra.rakotobe@dgbf.mg', 'MARIE', 2),
    ('DEMO-039', 'RASOARIMANANA', 'Nathalie', 'F', '203921308841', '0321734729', 'Toamasina', 2, 'nathalie.rasoarimanana@dgbf.mg', 'VEUF', 3),
    ('DEMO-040', 'RANDRIANTSOA', 'Fy', 'M', '104021316760', '0331748440', 'Mahajanga', 6, 'fy.randriantsoa@dgbf.mg', 'MARIE', 0),
    ('DEMO-041', 'RAMAROJAONA', 'Patrick', 'M', '104121324679', '0341762151', 'Ambositra', 1, 'patrick.ramarojaona@dgbf.mg', 'MARIE', 1),
    ('DEMO-042', 'RAHAJARIMANANA', 'Noro', 'F', '204221332598', '0321775862', 'Antananarivo', 1, 'noro.rahajarimanana@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-043', 'RANDRIANARIVONY', 'Dina', 'M', '104321340517', '0331789573', 'Moramanga', 1, 'dina.randrianarivony@dgbf.mg', 'MARIE', 3),
    ('DEMO-044', 'RAVELOMANANA', 'Tsiky', 'F', '204421348436', '0341803284', 'Antananarivo', 1, 'tsiky.ravelomanana@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-045', 'RASAMIMANANA', 'Bako', 'F', '204521356355', '0321816995', 'Toliara', 1, 'bako.rasamimanana@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-064', 'RAKOTOARISON', 'Tiavina', 'M', '106421506816', '0332077504', 'Mahajanga', 1, 'tiavina.rakotoarison@dgbf.mg', 'MARIE', 0),
    ('DEMO-046', 'ANDRIAMASINORO', 'Haja', 'M', '104621364274', '0331830706', 'Antananarivo', 1, 'haja.andriamasinoro@dgbf.mg', 'MARIE', 2),
    ('DEMO-047', 'RAZAFIMANDIMBY', 'Soa', 'F', '204721372193', '0341844417', 'Antsiranana', 1, 'soa.razafimandimby@dgbf.mg', 'VEUF', 3),
    ('DEMO-048', 'RAKOTOVELO', 'Heriniaina', 'M', '104821380112', '0321858128', 'Antananarivo', 1, 'heriniaina.rakotovelo@dgbf.mg', 'MARIE', 0),
    ('DEMO-049', 'RABENANDRASANA', 'Mamisoa', 'M', '104921388031', '0331871839', 'Antsirabe', 1, 'mamisoa.rabenandrasana@dgbf.mg', 'MARIE', 1),
    ('DEMO-050', 'RAKOTONDRASOA', 'Tantely', 'F', '205021395950', '0341885550', 'Fianarantsoa', 1, 'tantely.rakotondrasoa@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-051', 'RAHARISOA', 'Domoina', 'F', '205121403869', '0321899261', 'Toamasina', 1, 'domoina.raharisoa@dgbf.mg', 'MARIE', 3),
    ('DEMO-052', 'RAMAMONJISOA', 'Fenitra', 'M', '105221411788', '0331912972', 'Mahajanga', 1, 'fenitra.ramamonjisoa@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-053', 'RAJAONARIVELO', 'Vola', 'F', '205321419707', '0341926683', 'Ambositra', 1, 'vola.rajaonarivelo@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-054', 'RAKOTOARIJAONA', 'Rindra', 'M', '105421427626', '0321940394', 'Antananarivo', 1, 'rindra.rakotoarijaona@dgbf.mg', 'MARIE', 2),
    ('DEMO-055', 'RASOLOMANANA', 'Nantenaina', 'M', '105521435545', '0331954105', 'Moramanga', 1, 'nantenaina.rasolomanana@dgbf.mg', 'VEUF', 3),
    ('DEMO-056', 'RAZAFINIMANANA', 'Mbolatiana', 'F', '205621443464', '0341967816', 'Antananarivo', 1, 'mbolatiana.razafinimanana@dgbf.mg', 'MARIE', 0),
    ('DEMO-057', 'RAMBELOSON', 'Sandratra', 'M', '105721451383', '0321981527', 'Toliara', 2, 'sandratra.rambeloson@dgbf.mg', 'MARIE', 1),
    ('DEMO-058', 'RANDRIANANTENAINA', 'Hary', 'M', '105821459302', '0331995238', 'Ambatondrazaka', 1, 'hary.randrianantenaina@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-059', 'ANDRIAMIHARISOA', 'Tiana', 'F', '205921467221', '0342008949', 'Antsiranana', 1, 'tiana.andriamiharisoa@dgbf.mg', 'MARIE', 3),
    ('DEMO-060', 'RAZAFINDRAIBE', 'Mendrika', 'F', '206021475140', NULL, 'Antananarivo', 1, 'mendrika.razafindraibe@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-061', 'RAVELOSON', 'Ando', 'M', NULL, NULL, 'Antsirabe', 1, 'ando.raveloson@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-062', 'RAHARIJAONA', 'Lantoniaina', 'F', '206221490978', '0342050082', 'Fianarantsoa', 1, 'lantoniaina.raharijaona@dgbf.mg', 'MARIE', 2),
    ('DEMO-063', 'RAKOTONINDRINA', 'Harivelo', 'M', '106321498897', '0322063793', 'Toamasina', 1, 'harivelo.rakotonindrina@dgbf.mg', 'VEUF', 3),
    ('DEMO-065', 'RAOELINA', 'Nambinina', 'F', '206521514735', '0342091215', 'Ambositra', 1, 'nambinina.raoelina@dgbf.mg', 'MARIE', 1),
    ('DEMO-090', 'RAZAFINDRAZAKA', 'Jeannine', 'F', '209021712710', '0322433990', 'Antananarivo', 1, 'jeannine.razafindrazaka@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-091', 'RAMANOELINA', 'Gérard', 'M', '109121720629', '0332447701', 'Moramanga', 1, 'gerard.ramanoelina@dgbf.mg', 'MARIE', 3),
    ('DEMO-092', 'RAHARISON', 'Lydia', 'F', '209221728548', '0342461412', 'Antananarivo', 1, 'lydia.raharison@dgbf.mg', 'DIVORCE', 0),
    ('DEMO-093', 'RAKOTOSON', 'Tovo', 'M', '109321736467', '0322475123', 'Toliara', 2, 'tovo.rakotoson@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-094', 'RAZAFIARIVONY', 'Mampionona', 'M', '109421744386', '0332488834', 'Ambatondrazaka', 1, 'mampionona.razafiarivony@dgbf.mg', 'MARIE', 2),
    ('DEMO-095', 'RAVAOARISOA', 'Sahondra', 'F', '209521752305', '0342502545', 'Antsiranana', 1, 'sahondra.ravaoarisoa@dgbf.mg', 'VEUF', 3),
    ('DEMO-096', 'RAKOTOMAHANINA', 'Victor', 'M', '109621760224', '0322516256', 'Antananarivo', 1, 'victor.rakotomahanina@dgbf.mg', 'MARIE', 0),
    ('DEMO-097', 'RASOAZANANY', 'Olivia', 'F', '209721768143', '0332529967', 'Antsirabe', 2, 'olivia.rasoazanany@dgbf.mg', 'MARIE', 1),
    ('DEMO-098', 'RANDRIAMANANTENA', 'Hasimbola', 'M', '109821776062', '0342543678', 'Fianarantsoa', 1, 'hasimbola.randriamanantena@dgbf.mg', 'CELIBATAIRE', 0),
    ('DEMO-099', 'RAZAFIMBELO', 'Ialy', 'F', '209921783981', '0322557389', 'Toamasina', 6, 'ialy.razafimbelo@dgbf.mg', 'MARIE', 3)
) AS v(matricule, nom, prenom, sexe, cin, telephone, lieu_naissance, type_emploi_id,
         email, situation_matrimoniale, nombre_enfants);

-- Le profil voulu : échelon actuel (ou au départ), depuis quand, catégorie, poste.
-- La date d'embauche et toute la carrière se déduisent en remontant les durées minimales.
CREATE TEMP TABLE profil (
    matricule TEXT PRIMARY KEY,
    echelon_code TEXT NOT NULL,
    depuis DATE NOT NULL,
    categorie_id INTEGER NOT NULL,
    poste_id INTEGER NOT NULL,
    niveau_id INTEGER NOT NULL,
    domaine_id INTEGER NOT NULL,
    ancien_poste_id INTEGER,
    ancien_depuis_ans INTEGER,
    depart DATE,
    motif_depart TEXT,
    scenario TEXT
);
INSERT INTO profil VALUES
    ('DEMO-001', 'EC3E', (CURRENT_DATE + interval '-1 year -2 months')::date, 6, 64, 2, 5, 1, 4, NULL, NULL, 'Directeur, dernier échelon (aucun avancement possible) ; 33 ans de service : retraite possible ; relève en préparation'),
    ('DEMO-002', 'PC2E', (CURRENT_DATE + interval '-1 year')::date, 6, 1, 2, 5, 2, 4, NULL, NULL, 'Cheffe du Service de l''Administration Générale ; successeur pressenti du Directeur (relève)'),
    ('DEMO-003', '1C2E', (CURRENT_DATE + interval '-1 year -6 months')::date, 5, 2, 3, 5, 3, 4, NULL, NULL, 'Chef de division'),
    ('DEMO-004', '2C2E', (CURRENT_DATE + interval '-8 months')::date, 3, 4, 5, 5, NULL, NULL, NULL, NULL, 'Avancement pas encore possible : refus avec la date où il le sera'),
    ('DEMO-005', 'A14E', (CURRENT_DATE + interval '-1 year')::date, 3, 4, 5, 3, NULL, NULL, NULL, NULL, 'Contractuelle : titularisation pas encore possible (durée de l''échelon)'),
    ('DEMO-006', 'ST01E', (CURRENT_DATE + interval '-1 year -45 days')::date, 3, 4, 5, 3, NULL, NULL, NULL, NULL, 'Stagiaire : titularisation possible aujourd''hui'),
    ('DEMO-007', 'PC2E', (CURRENT_DATE + interval '-1 year -7 months')::date, 3, 3, 5, 5, NULL, NULL, NULL, NULL, 'Retraite proche : 25 ans de service dans 5 mois'),
    ('DEMO-008', '1C1E', (CURRENT_DATE + interval '-2 years -1 month')::date, 5, 6, 3, 5, 7, 3, NULL, NULL, 'Cheffe de division ; avancement d''échelon possible aujourd''hui'),
    ('DEMO-009', '1C3E', (CURRENT_DATE + interval '-2 years')::date, 6, 11, 2, 5, 52, 5, NULL, NULL, 'Chef du Service de la Formation'),
    ('DEMO-010', '2C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 52, 3, 5, 12, 3, NULL, NULL, 'Cheffe de division'),
    ('DEMO-011', '2C1E', (CURRENT_DATE + interval '-1 year')::date, 5, 12, 3, 5, NULL, NULL, NULL, NULL, 'Reclassement inutile (Licence, déjà en catégorie V) : refus expliqué'),
    ('DEMO-012', '3C3E', (CURRENT_DATE + interval '-2 years')::date, 3, 12, 3, 2, NULL, NULL, NULL, NULL, 'Reclassement possible : Licence (catégorie V) obtenue il y a un an, pour une catégorie III'),
    ('DEMO-013', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 4, 13, 4, 5, NULL, NULL, NULL, NULL, 'En congé en ce moment'),
    ('DEMO-014', 'A13E', (CURRENT_DATE + interval '-6 months')::date, 3, 14, 5, 5, NULL, NULL, NULL, NULL, 'Agent contractuel'),
    ('DEMO-015', 'PC1E', (CURRENT_DATE + interval '-1 year')::date, 6, 65, 2, 6, 15, 5, NULL, NULL, 'Directeur des Systèmes d''Information'),
    ('DEMO-016', '1C2E', (CURRENT_DATE + interval '-1 year')::date, 6, 15, 2, 6, 54, 4, NULL, NULL, 'Chef du Service du Développement'),
    ('DEMO-018', '2C3E', (CURRENT_DATE + interval '-2 years')::date, 5, 54, 3, 6, 16, 3, NULL, NULL, 'Chef de division'),
    ('DEMO-019', '2C1E', (CURRENT_DATE + interval '-2 years -1 month')::date, 5, 16, 3, 6, NULL, NULL, NULL, NULL, 'Avancement direct enregistré aujourd''hui par la préparation : pièces justificatives à fournir'),
    ('DEMO-020', '3C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 16, 3, 6, NULL, NULL, NULL, NULL, 'Congé accepté, à venir'),
    ('DEMO-021', '1C1E', (CURRENT_DATE + interval '-1 year')::date, 5, 55, 3, 6, NULL, NULL, NULL, NULL, 'Chef de division'),
    ('DEMO-022', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 4, 18, 4, 6, NULL, NULL, NULL, NULL, 'Demande de congé sans réponse'),
    ('DEMO-023', 'ST01E', (CURRENT_DATE + interval '-4 months')::date, 3, 18, 5, 3, NULL, NULL, NULL, NULL, 'Stagiaire depuis 4 mois : titularisation pas encore possible (refus daté)'),
    ('DEMO-024', 'A15E', (CURRENT_DATE + interval '-2 years -2 months')::date, 3, 18, 5, 3, NULL, NULL, NULL, NULL, 'Contractuel : titularisation possible aujourd''hui'),
    ('DEMO-025', '1C1E', (CURRENT_DATE + interval '-1 year')::date, 6, 19, 2, 6, NULL, NULL, NULL, NULL, 'Chef du Service des Infrastructures'),
    ('DEMO-026', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 56, 3, 6, NULL, NULL, NULL, NULL, 'Chef de division'),
    ('DEMO-027', '3C2E', (CURRENT_DATE + interval '-2 years +15 days')::date, 5, 20, 3, 6, NULL, NULL, NULL, NULL, 'Ancienneté atteinte dans 15 jours : alerte « dans un mois », décision à programmer'),
    ('DEMO-028', '2C1E', (CURRENT_DATE + interval '-1 year')::date, 4, 21, 4, 6, NULL, NULL, NULL, NULL, 'Demande de congé refusée'),
    ('DEMO-029', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 3, 22, 4, 6, NULL, NULL, NULL, NULL, 'Reclassement direct enregistré aujourd''hui par la préparation (Bac +2, catégorie IV) : une pièce reçue, les autres manquent'),
    ('DEMO-030', 'A12E', (CURRENT_DATE + interval '-6 months')::date, 3, 22, 5, 3, NULL, NULL, NULL, NULL, 'Agent contractuel'),
    ('DEMO-031', 'PC3E', (CURRENT_DATE + interval '-1 year')::date, 3, 22, 5, 3, NULL, NULL, NULL, NULL, 'Retraite possible (26 ans de service) : décision directe à tester'),
    ('DEMO-032', 'PC2E', (CURRENT_DATE + interval '-6 months')::date, 6, 66, 2, 4, 23, 6, NULL, NULL, 'Directeur Financier'),
    ('DEMO-033', '1C3E', (CURRENT_DATE + interval '-1 year')::date, 6, 23, 2, 2, 58, 4, NULL, NULL, 'Cheffe du Service du Budget'),
    ('DEMO-034', '2C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 58, 3, 4, 24, 4, NULL, NULL, 'Chef de division'),
    ('DEMO-017', '3C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 24, 3, 4, NULL, NULL, NULL, NULL, 'Pièce scannée : lettre manuscrite de demande de congé'),
    ('DEMO-035', '2C2E', (CURRENT_DATE + interval '-2 years -10 days')::date, 5, 24, 3, 4, NULL, NULL, NULL, NULL, 'Demande d''avancement acceptée et appliquée aujourd''hui, puis archivée'),
    ('DEMO-036', '1C1E', (CURRENT_DATE + interval '-1 year')::date, 5, 24, 3, 4, NULL, NULL, NULL, NULL, 'Mutation acceptée vers Gestionnaire RH (effet dans 14 jours) : son poste se libère ; toute autre opération est refusée (gel)'),
    ('DEMO-037', '2C1E', (CURRENT_DATE + interval '-1 year')::date, 5, 25, 3, 2, NULL, NULL, NULL, NULL, 'Échange de postes possible avec Tiavina RAKOTOARISON (deux postes complets)'),
    ('DEMO-038', '3C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 59, 3, 4, NULL, NULL, NULL, NULL, 'Chef de division'),
    ('DEMO-039', 'A16E', (CURRENT_DATE + interval '-1 year')::date, 3, 26, 5, 5, NULL, NULL, NULL, NULL, 'Agente contractuelle'),
    ('DEMO-040', 'ST01E', (CURRENT_DATE + interval '-1 year -20 days')::date, 3, 26, 5, 5, NULL, NULL, NULL, NULL, 'Stagiaire : demande de titularisation acceptée, effet dans 5 jours'),
    ('DEMO-041', '1C1E', (CURRENT_DATE + interval '-1 year')::date, 6, 27, 2, 4, NULL, NULL, NULL, NULL, 'Chef du Service de la Comptabilité'),
    ('DEMO-042', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 60, 3, 4, NULL, NULL, NULL, NULL, 'Cheffe de division'),
    ('DEMO-043', '2C3E', (CURRENT_DATE + interval '-3 years -20 days')::date, 5, 28, 3, 4, NULL, NULL, NULL, NULL, 'Passage de classe possible aujourd''hui (2e classe vers 1re classe)'),
    ('DEMO-044', '3C1E', (CURRENT_DATE + interval '-6 months')::date, 5, 28, 3, 4, NULL, NULL, NULL, NULL, 'Premier échelon depuis 6 mois : avancement pas encore possible, rétrogradation impossible'),
    ('DEMO-045', 'PC3E', (CURRENT_DATE + interval '-1 year -6 months')::date, 3, 30, 5, 5, NULL, NULL, NULL, NULL, 'Demande de retraite sans réponse'),
    ('DEMO-064', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 3, 30, 5, 5, NULL, NULL, NULL, NULL, 'Échange de postes possible avec Ravaka ANDRIANTSOA (deux postes complets)'),
    ('DEMO-046', '1C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 29, 3, 4, NULL, NULL, NULL, NULL, 'Pièce scannée : Master en finance à ajouter, puis reclassement en catégorie VI'),
    ('DEMO-047', '1C1E', (CURRENT_DATE + interval '-2 years -15 days')::date, 5, 29, 3, 5, NULL, NULL, NULL, NULL, 'Demande d''avancement acceptée, effet dans 5 jours'),
    ('DEMO-048', 'PC1E', (CURRENT_DATE + interval '-1 year')::date, 5, 29, 3, 4, NULL, NULL, NULL, NULL, 'Rétrogradation possible (à tester)'),
    ('DEMO-049', 'PC1E', (CURRENT_DATE + interval '-1 year')::date, 6, 67, 2, 1, 31, 5, NULL, NULL, 'Directeur des Affaires Juridiques'),
    ('DEMO-050', '1C2E', (CURRENT_DATE + interval '-1 year')::date, 6, 31, 2, 1, 62, 3, NULL, NULL, 'Cheffe du Service Juridique'),
    ('DEMO-051', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 62, 3, 1, 32, 3, NULL, NULL, 'Cheffe de division'),
    ('DEMO-052', '3C2E', (CURRENT_DATE + interval '-2 years +25 days')::date, 5, 32, 3, 1, NULL, NULL, NULL, NULL, 'Ancienneté atteinte dans 25 jours : avancement programmé à cette date (décision programmée)'),
    ('DEMO-053', 'PC2E', (CURRENT_DATE + interval '-1 year -9 months')::date, 5, 32, 3, 1, NULL, NULL, NULL, NULL, 'Retraite proche : 25 ans de service dans 3 mois ; relève prête'),
    ('DEMO-054', '2C1E', (CURRENT_DATE + interval '-1 year')::date, 5, 32, 3, 1, NULL, NULL, NULL, NULL, 'Juriste'),
    ('DEMO-055', '2C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 63, 3, 1, NULL, NULL, NULL, NULL, 'Chef de division'),
    ('DEMO-056', '3C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 33, 3, 1, NULL, NULL, NULL, NULL, 'Successeure pressentie de Vola RAJAONARIVELO (relève prête)'),
    ('DEMO-057', 'A12E', (CURRENT_DATE + interval '-1 year')::date, 3, 34, 5, 3, NULL, NULL, NULL, NULL, 'Agent contractuel'),
    ('DEMO-058', '1C1E', (CURRENT_DATE + interval '-1 year')::date, 6, 69, 2, 5, NULL, NULL, NULL, NULL, 'Chef du Service de la Communication'),
    ('DEMO-059', '3C3E', (CURRENT_DATE + interval '-1 year')::date, 5, 75, 3, 5, NULL, NULL, NULL, NULL, 'Pièce scannée : certificat d''allemand (Goethe B2) à ajouter au profil'),
    ('DEMO-060', '3C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 75, 2, 5, NULL, NULL, NULL, NULL, 'Demande de reclassement sans réponse (Master obtenu il y a 8 mois : catégorie VI) ; téléphone manquant (dossier incomplet)'),
    ('DEMO-061', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 4, 77, 4, 5, NULL, NULL, NULL, NULL, 'Dossier incomplet : CIN et téléphone manquants'),
    ('DEMO-062', '1C2E', (CURRENT_DATE + interval '-1 year')::date, 6, 70, 2, 4, NULL, NULL, NULL, NULL, 'Cheffe du Service de l''Audit Interne'),
    ('DEMO-063', '2C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 79, 3, 4, NULL, NULL, NULL, NULL, 'Auditeur financier'),
    ('DEMO-065', '3C2E', (CURRENT_DATE + interval '-1 year')::date, 5, 81, 3, 2, NULL, NULL, NULL, NULL, 'Demande de congé, puis démission hier : demande devenue impossible, à annuler'),
    ('DEMO-090', 'PC3E', (CURRENT_DATE + interval '-7 years' - interval '1 year')::date, 3, 26, 5, 5, NULL, NULL, (CURRENT_DATE + interval '-7 years')::date, 'RETRAITE', NULL),
    ('DEMO-091', 'PC3E', (CURRENT_DATE + interval '-3 years' - interval '2 years')::date, 5, 28, 3, 4, NULL, NULL, (CURRENT_DATE + interval '-3 years')::date, 'RETRAITE', NULL),
    ('DEMO-092', '2C1E', (CURRENT_DATE + interval '-2 years' - interval '1 year')::date, 5, 16, 3, 6, NULL, NULL, (CURRENT_DATE + interval '-2 years')::date, 'DEMISSION', NULL),
    ('DEMO-093', 'A13E', (CURRENT_DATE + interval '-1 year -3 months' - interval '1 year')::date, 3, 22, 5, 3, NULL, NULL, (CURRENT_DATE + interval '-1 year -3 months')::date, 'FIN_CONTRAT', NULL),
    ('DEMO-094', '1C2E', (CURRENT_DATE + interval '-8 months' - interval '1 year')::date, 6, 24, 2, 2, NULL, NULL, (CURRENT_DATE + interval '-8 months')::date, 'DETACHEMENT', NULL),
    ('DEMO-095', '2C2E', (CURRENT_DATE + interval '-5 months' - interval '1 year')::date, 4, 13, 4, 5, NULL, NULL, (CURRENT_DATE + interval '-5 months')::date, 'DISPONIBILITE', NULL),
    ('DEMO-096', 'PC1E', (CURRENT_DATE + interval '-4 years' - interval '1 year')::date, 3, 3, 5, 5, NULL, NULL, (CURRENT_DATE + interval '-4 years')::date, 'DECES', NULL),
    ('DEMO-097', 'A12E', (CURRENT_DATE + interval '-2 years -6 months' - interval '1 year')::date, 3, 30, 5, 5, NULL, NULL, (CURRENT_DATE + interval '-2 years -6 months')::date, 'LICENCIEMENT', NULL),
    ('DEMO-098', 'PC3E', (CURRENT_DATE + interval '-1 year' - interval '1 year')::date, 5, 32, 3, 1, NULL, NULL, (CURRENT_DATE + interval '-1 year')::date, 'RETRAITE', NULL),
    ('DEMO-099', 'ST01E', (CURRENT_DATE + interval '-10 months' - interval '6 months')::date, 3, 18, 5, 3, NULL, NULL, (CURRENT_DATE + interval '-10 months')::date, 'DEMISSION', NULL);

-- Le parcours de chaque agent : les échelons dans l'ordre, jusqu'à l'échelon voulu.
CREATE TEMP TABLE chemin AS
WITH echelons AS (
    SELECT ec.id AS echelon_id, ec.code, COALESCE(ec.duree_min, 0) AS duree, cl.parcours_id,
           row_number() OVER (PARTITION BY cl.parcours_id ORDER BY cl.ordre, ec.ordre) AS rang
    FROM echelon ec JOIN classe cl ON cl.id = ec.classe_id
)
SELECT e.id AS employe_id, p.categorie_id, x.echelon_id, x.rang, p.depart,
       (p.depuis - make_interval(years => COALESCE(SUM(x.duree) OVER (
            PARTITION BY e.id ORDER BY x.rang ROWS BETWEEN CURRENT ROW AND UNBOUNDED FOLLOWING), 0)::int
            - COALESCE(actuel.duree, 0)))::date AS debut,
       x.rang = actuel.rang AS est_actuel
FROM profil p
JOIN employe e ON e.matricule = p.matricule
JOIN echelons actuel ON actuel.code = p.echelon_code
JOIN echelons x ON x.parcours_id = actuel.parcours_id AND x.rang <= actuel.rang;

CREATE TEMP TABLE periode AS
SELECT employe_id, categorie_id, echelon_id, debut,
       CASE WHEN est_actuel THEN depart - 1
            ELSE (LEAD(debut) OVER (PARTITION BY employe_id ORDER BY rang) - 1) END AS fin
FROM chemin;

-- Embauche au début du premier échelon ; naissance 22 à 27 ans plus tôt
-- (Haja ANDRIAMASINORO : la date de son diplôme scanné).
UPDATE employe e
SET date_embauche = (SELECT min(debut) FROM periode pe WHERE pe.employe_id = e.id),
    categorie_id = p.categorie_id
FROM profil p
WHERE p.matricule = e.matricule;
UPDATE employe e
SET date_naissance = CASE WHEN e.matricule = 'DEMO-046' THEN DATE '1985-01-28'
        ELSE (e.date_embauche - make_interval(years => 22 + (e.id % 6), days => (e.id * 37) % 300))::date END
WHERE e.matricule LIKE 'DEMO-%';

INSERT INTO historique_carriere (employe_id, date_debut, date_fin, echelon_id, categorie_id)
SELECT employe_id, debut, fin, echelon_id, categorie_id FROM periode ORDER BY employe_id, debut;

-- Affectations : un ancien poste pour certains responsables, puis le poste actuel.
INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, date_fin, reference_acte)
SELECT e.id, p.ancien_poste_id, po.service_id, e.date_embauche,
       (CURRENT_DATE - make_interval(years => p.ancien_depuis_ans))::date - 1, 'Données de démonstration'
FROM profil p JOIN employe e ON e.matricule = p.matricule JOIN poste po ON po.id = p.ancien_poste_id
WHERE p.ancien_poste_id IS NOT NULL;
INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, date_fin, reference_acte)
SELECT e.id, p.poste_id, po.service_id,
       CASE WHEN p.ancien_poste_id IS NULL THEN e.date_embauche
            ELSE (CURRENT_DATE - make_interval(years => p.ancien_depuis_ans))::date END,
       p.depart - 1, 'Données de démonstration'
FROM profil p JOIN employe e ON e.matricule = p.matricule JOIN poste po ON po.id = p.poste_id;

-- Les départs des anciens agents.
INSERT INTO depart_agent (employe_id, date_depart, motif, reference_acte, observation, saisi_par)
SELECT e.id, p.depart, p.motif_depart, 'Données de démonstration', 'Ancien agent (démonstration)', 5
FROM profil p JOIN employe e ON e.matricule = p.matricule
WHERE p.depart IS NOT NULL;

-- Adresse : un quartier d'Antananarivo, au format du formulaire (Ando RAVELOSON garde la sienne vide).
WITH quartiers AS (
    SELECT f.id, r.nom || ' / ' || d.nom || ' / ' || co.nom || ' / ' || f.nom AS adresse,
           row_number() OVER (ORDER BY f.id) - 1 AS rang, count(*) OVER () AS total
    FROM localite f
    JOIN localite co ON co.id = f.parent_id AND co.niveau = 'COMMUNE'
    JOIN localite d ON d.id = co.parent_id AND d.nom LIKE '%Arrondissement'
    JOIN localite r ON r.id = d.parent_id
    WHERE f.niveau = 'FOKONTANY'
)
UPDATE employe e SET localite_residence_id = q.id, adresse = q.adresse
FROM quartiers q
WHERE e.matricule LIKE 'DEMO-%' AND e.matricule <> 'DEMO-061'
  AND q.rang = (substring(e.matricule FROM 6)::int * 7) % q.total;

-- ---------------------------------------------------------------------
-- 2. Diplômes : le Baccalauréat, puis le diplôme principal (qui fixe la
--    catégorie ; plus élevé que la catégorie pour les reclassements).
-- ---------------------------------------------------------------------
CREATE TEMP TABLE etablissement_offert AS
SELECT niveau_id, domaine_id, array_agg(etablissement_id ORDER BY etablissement_id) AS ids
FROM offre_formation WHERE actif GROUP BY niveau_id, domaine_id;

INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, niveau_id, domaine_id,
                             etablissement_id, mention_id)
SELECT e.id, make_date(extract(year FROM e.date_naissance)::int + 19, 7, 20),
       'BAC-' || (extract(year FROM e.date_naissance)::int + 19) || '-' || substring(e.matricule FROM 6),
       p.niveau_id = 5, 5, CASE WHEN p.niveau_id = 5 THEN p.domaine_id ELSE 3 END,
       (SELECT o.ids[1 + e.id % array_length(o.ids, 1)] FROM etablissement_offert o
        WHERE o.niveau_id = 5 AND o.domaine_id = CASE WHEN p.niveau_id = 5 THEN p.domaine_id ELSE 3 END),
       1 + e.id % 3
FROM profil p JOIN employe e ON e.matricule = p.matricule;

INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, niveau_id, domaine_id,
                             etablissement_id, mention_id)
SELECT e.id,
       CASE WHEN e.matricule IN ('DEMO-012', 'DEMO-029') THEN (CURRENT_DATE - interval '1 year')::date
            WHEN e.matricule = 'DEMO-060' THEN (CURRENT_DATE - interval '8 months')::date
            ELSE make_date(extract(year FROM e.date_naissance)::int
                           + CASE p.niveau_id WHEN 4 THEN 21 WHEN 3 THEN 22 ELSE 24 END, 12, 15) END,
       n.code || '-' || substring(e.matricule FROM 6), true, p.niveau_id, p.domaine_id,
       (SELECT o.ids[1 + e.id % array_length(o.ids, 1)] FROM etablissement_offert o
        WHERE o.niveau_id = p.niveau_id AND o.domaine_id = p.domaine_id),
       1 + e.id % 3
FROM profil p JOIN employe e ON e.matricule = p.matricule JOIN niveau_diplome n ON n.id = p.niveau_id
WHERE p.niveau_id <> 5;
-- Un diplôme obtenu en poste est aussi un diplôme plus récent que l'embauche : rien d'autre à faire.

-- ---------------------------------------------------------------------
-- 3. Langues, compétences, formations (recherches multicritères, exigences).
-- ---------------------------------------------------------------------
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Malagasy', 'MATERNELLE' FROM employe e WHERE e.matricule LIKE 'DEMO-%';
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Français', CASE WHEN e.id % 4 = 0 THEN 'INTERMEDIAIRE' ELSE 'COURANT' END
FROM employe e WHERE e.matricule LIKE 'DEMO-%';
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Anglais', (ARRAY['NOTIONS', 'INTERMEDIAIRE', 'COURANT'])[1 + e.id % 3]
FROM employe e WHERE e.matricule LIKE 'DEMO-%' AND (e.id % 2 = 0 OR e.matricule IN ('DEMO-002', 'DEMO-001'));
UPDATE employe_langue SET niveau = 'COURANT'
WHERE langue = 'Anglais' AND employe_id IN (SELECT id FROM employe WHERE matricule IN ('DEMO-001', 'DEMO-002'));
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Chinois', 'NOTIONS' FROM employe e WHERE e.matricule IN ('DEMO-016', 'DEMO-033');

CREATE TEMP TABLE competences_service (service_id INTEGER, competences TEXT[]);
INSERT INTO competences_service VALUES
    (1, ARRAY['Gestion administrative', 'Gestion du courrier', 'Logistique']),
    (2, ARRAY['Gestion des dossiers du personnel', 'Gestion des carrières']),
    (3, ARRAY['Ingénierie de formation', 'Suivi des stagiaires']),
    (4, ARRAY['Développement Java', 'Développement web (React)', 'Tests logiciels']),
    (5, ARRAY['Administration Linux', 'Réseaux informatiques', 'Support utilisateurs']),
    (6, ARRAY['Préparation budgétaire', 'Analyse financière']),
    (7, ARRAY['Comptabilité publique', 'Gestion de la paie']),
    (8, ARRAY['Rédaction juridique', 'Droit de la fonction publique', 'Contentieux administratif']),
    (11, ARRAY['Rédaction de communiqués', 'Gestion des réseaux sociaux', 'Infographie']),
    (12, ARRAY['Audit financier', 'Contrôle interne']);
INSERT INTO employe_competence (employe_id, libelle)
SELECT DISTINCT e.id, c.competences[1 + (e.id + k) % array_length(c.competences, 1)]
FROM profil p
JOIN employe e ON e.matricule = p.matricule
JOIN poste po ON po.id = p.poste_id
JOIN competences_service c ON c.service_id = po.service_id
CROSS JOIN generate_series(0, 1) AS k;
INSERT INTO employe_competence (employe_id, libelle)
SELECT e.id, 'Management d''équipe' FROM profil p JOIN employe e ON e.matricule = p.matricule
WHERE p.poste_id IN (1, 2, 6, 11, 15, 19, 23, 27, 31, 52, 54, 55, 56, 58, 59, 60, 62, 63, 64, 65, 66, 67, 69, 70);

INSERT INTO employe_formation (employe_id, intitule, organisme, annee, duree_jours)
SELECT e.id, f.intitule, f.organisme, extract(year FROM CURRENT_DATE)::int - 1 - e.id % 5, f.jours
FROM employe e
JOIN (VALUES (0, 'Droit de la fonction publique', 'ENAM', 5), (1, 'Excel avancé', 'CNTEMAD', 3),
             (2, 'Gestion axée sur les résultats', 'ENAM', 4)) AS f(rang, intitule, organisme, jours)
  ON f.rang = (e.id / 3) % 3
WHERE e.matricule LIKE 'DEMO-%' AND e.id % 3 = 0;

-- ---------------------------------------------------------------------
-- 4. Congés : un agent en congé aujourd'hui, et des congés déjà pris.
-- ---------------------------------------------------------------------
INSERT INTO conge (employe_id, date_debut, date_fin, jours)
SELECT e.id, CURRENT_DATE - 4, CURRENT_DATE + 6, 11 FROM employe e WHERE e.matricule = 'DEMO-013';
INSERT INTO conge (employe_id, date_debut, date_fin, jours)
SELECT e.id, CURRENT_DATE - (60 + e.id % 90), CURRENT_DATE - (60 + e.id % 90) + 4, 5
FROM employe e
WHERE e.matricule LIKE 'DEMO-%' AND e.matricule <> 'DEMO-013' AND e.id % 4 = 1
  AND agent_en_activite(e.id);

-- ---------------------------------------------------------------------
-- 5. Exigences de deux postes de plus (Directeur, Développeur logiciel).
-- ---------------------------------------------------------------------
DELETE FROM poste_exigence WHERE poste_id IN (64, 16);
INSERT INTO poste_exigence (poste_id, type, valeur, niveau, indispensable, ordre) VALUES
    (64, 'DIPLOME', NULL, 'MASTER', true, 0),
    (64, 'COMPETENCE', 'Management d''équipe', NULL, true, 1),
    (64, 'LANGUE', 'Anglais', 'COURANT', false, 2),
    (16, 'DIPLOME', 'Informatique', 'LICENCE', true, 0),
    (16, 'COMPETENCE', 'Développement Java', NULL, false, 1),
    (16, 'LANGUE', 'Anglais', 'INTERMEDIAIRE', false, 2);

-- ---------------------------------------------------------------------
-- 6. Le relevé des scénarios, pour le guide de test.
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS demo_scenario;
CREATE TABLE demo_scenario (scenario TEXT NOT NULL, employe_id INTEGER, poste_id INTEGER, detail TEXT);
INSERT INTO demo_scenario (scenario, employe_id, poste_id, detail)
SELECT 'AGENT', e.id, p.poste_id, p.scenario
FROM profil p JOIN employe e ON e.matricule = p.matricule
WHERE p.scenario IS NOT NULL;
INSERT INTO demo_scenario (scenario, employe_id, poste_id, detail)
SELECT 'ANCIEN', e.id, p.poste_id, p.motif_depart
FROM profil p JOIN employe e ON e.matricule = p.matricule
WHERE p.depart IS NOT NULL;

COMMIT;

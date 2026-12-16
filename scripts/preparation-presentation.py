"""PRÉPARATION PRÉSENTATION — seconde étape, après preparation-presentation.sql.

Crée par l'API (comme l'interface, avec leurs PDF) les demandes à montrer,
chacune à une étape différente du cycle :
  - une demande de congé sans réponse          (saisir la réponse signée)
  - une demande de retraite sans réponse        (accepter : appliquée aujourd'hui, ou programmée)
  - une demande d'avancement acceptée, effet dans cinq jours (rappel « moins d'une semaine »)
  - une demande de titularisation acceptée, effet dans cinq jours
  - une demande de mutation acceptée, effet dans deux semaines
  - une demande devenue impossible (agent parti depuis) : à annuler
et une décision directe programmée : l'avancement d'un agent dont l'ancienneté
sera atteinte dans le mois, programmé à ce jour-là (rappel « moins d'un mois »).

Une date d'effet est aujourd'hui ou à venir ; une décision acceptée ou programmée
s'applique automatiquement à sa date. Les rappels sont créés au démarrage de l'API
et à chacun de ses passages horaires (5e minute de chaque heure).

Usage : python scripts/preparation-presentation.py [URL de l'API]   (défaut http://localhost:8080)
Le secret JWT est lu dans le .env de l'API, jamais affiché.
"""
import base64
import datetime
import hashlib
import hmac
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

API = sys.argv[1] if len(sys.argv) > 1 else 'http://localhost:8080'
RACINE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CHEF = 5  # Lova ANDRIANINAY, chef du Service du Personnel
AUJOURDHUI = datetime.date.today()


def jeton(utilisateur):
    secret = ''
    for ligne in open(os.path.join(RACINE, '.env'), encoding='utf-8'):
        if ligne.strip().startswith('JWT_SECRET='):
            secret = ligne.strip().split('=', 1)[1].strip().strip('"')
    b64 = lambda data: base64.urlsafe_b64encode(data).rstrip(b'=').decode()
    entete = b64(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
    maintenant = int(time.time())
    charge = b64(json.dumps({'sub': str(utilisateur), 'iat': maintenant, 'exp': maintenant + 3600}, separators=(',', ':')).encode())
    contenu = entete + '.' + charge
    return contenu + '.' + b64(hmac.new(secret.encode(), contenu.encode(), hashlib.sha256).digest())


JETON = jeton(CHEF)


def appel(methode, chemin, corps=None):
    requete = urllib.request.Request(
        API + chemin, method=methode,
        data=json.dumps(corps).encode() if corps is not None else None,
        headers={'Authorization': 'Bearer ' + JETON, 'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(requete, timeout=90) as reponse:
            texte = reponse.read().decode()
            return json.loads(texte) if texte else None
    except urllib.error.HTTPError as erreur:
        raise SystemExit(f'{methode} {chemin} : {erreur.code} {erreur.read().decode("utf-8", "replace")[:300]}')


def sql(requete):
    environnement = dict(os.environ, PGCLIENTENCODING='UTF8')
    return subprocess.run(['psql', '-h', 'localhost', '-p', '5433', '-U', 'postgres', '-d', 'assistant_rh', '-At', '-c', requete],
                          capture_output=True, text=True, encoding='utf-8', env=environnement, check=True).stdout.strip()


def agent(scenario, rang=1):
    """Un agent d'un scénario du script SQL (le rang-ième, par matricule)."""
    return int(sql(f"SELECT d.employe_id FROM demo_scenario d JOIN employe e ON e.id = d.employe_id "
                   f"WHERE d.scenario = '{scenario}' ORDER BY e.matricule OFFSET {rang - 1} LIMIT 1"))


def libre(scenario_exclus):
    """Un fonctionnaire en activité, sans compte ni poste de chef, qui n'a aucun rôle dans la démo."""
    return int(sql("SELECT e.id FROM employe e JOIN type_emploi t ON t.id = e.type_emploi_id "
                   "WHERE agent_en_activite(e.id) AND e.user_id IS NULL AND t.nom = 'Fonctionnaire' "
                   "AND e.id NOT IN (SELECT employe_id FROM demo_scenario WHERE employe_id IS NOT NULL) "
                   "AND NOT EXISTS (SELECT 1 FROM affectation a JOIN responsabilite r ON r.poste_id = a.poste_id "
                   "WHERE a.employe_id = e.id AND a.date_fin IS NULL) "
                   f"ORDER BY e.id OFFSET {scenario_exclus} LIMIT 1"))


def jour(decalage=0):
    return (AUJOURDHUI + datetime.timedelta(days=decalage)).isoformat()


types = {t['code']: t for t in (appel('GET', '/api/documents/types') or [])}
signataire = 'Lova ANDRIANINAY, Chef du Service du Personnel'


def demande(code, employe_id, donnees, cle):
    corps = {'typeDocumentId': types[code]['id'], 'employeId': employe_id,
             'destinataire': types[code].get('destinataire') or 'Monsieur le Directeur Général de l’Administration',
             'donnees': donnees}
    document = appel('POST', '/api/documents/demandes', corps)
    identifiant = document.get('id') or document.get('document', {}).get('id')
    sql(f"INSERT INTO demo_scenario (scenario, employe_id, detail) VALUES ('{cle}', {employe_id}, "
        f"'{document.get('referenceDocument') or document.get('reference_document') or identifiant}')")
    return identifiant


def accepter(identifiant, date_effet):
    appel('POST', f'/api/documents/{identifiant}/decision',
          {'decision': 'ACCEPTE', 'signataire': signataire, 'dateDecision': jour(), 'dateEffet': date_effet})


# Sans réponse : congé (dans dix jours) et retraite (fin du mois prochain).
demande('CONGE', libre(0), {'dateDebut': jour(10), 'dateFin': jour(19), 'motif': 'Congé annuel en famille'},
        'DEMANDE_SANS_REPONSE')
demande('RETRAITE', agent('RETRAITE_POSSIBLE'), {'dateDepartSouhaitee': jour(35), 'motif': 'Droit à la retraite atteint'},
        'DEMANDE_SANS_REPONSE')

# Acceptées, effet dans cinq jours : avancement et titularisation, appliqués automatiquement ce jour-là.
# (Une date d'effet d'aujourd'hui serait appliquée dès l'acceptation, ou au passage horaire suivant.)
accepter(demande('AVANCEMENT', agent('AVANCEMENT_PRET', 2), {'motif': 'Ancienneté atteinte', 'dateEffetSouhaitee': jour(5)},
                 'DEMANDE_ACCEPTEE_A_VENIR'), jour(5))
accepter(demande('TITULARISATION', agent('TITULARISATION_PRETE', 2), {'motif': 'Stage accompli', 'dateEffetSouhaitee': jour(5)},
                 'DEMANDE_ACCEPTEE_A_VENIR'), jour(5))

# Acceptée, effet dans deux semaines : une mutation vers le poste libre de Gestionnaire RH.
poste = sql("SELECT p.id || '|' || p.service_id FROM poste p JOIN division dv ON dv.id = p.division_id "
            "WHERE p.intitule = 'Gestionnaire RH' AND dv.nom LIKE '%Gestion des Carri%' LIMIT 1").split('|')
accepter(demande('MUTATION', libre(1), {'serviceSouhaiteId': int(poste[1]), 'posteSouhaiteId': int(poste[0]),
                                        'dateEffetSouhaitee': jour(14), 'motif': 'Renforcer la gestion des carrières'},
                 'DEMANDE_ACCEPTEE_A_VENIR'), jour(14))

# Devenue impossible : un congé demandé, puis l'agent est parti (démission constatée hier :
# un fait constaté peut porter une date passée, contrairement à une décision).
partant = libre(2)
demande('CONGE', partant, {'dateDebut': jour(20), 'dateFin': jour(24), 'motif': 'Congé'}, 'DEMANDE_IMPOSSIBLE')
appel('POST', f'/api/employes/{partant}/depart',
      {'dateDepart': jour(-1), 'motif': 'DEMISSION', 'signataire': signataire, 'observation': 'Démission (démonstration)'})

# Décision directe programmée avant l'ancienneté : le second agent « ancienneté dans le mois »
# avance le jour où il l'atteint (le premier reste libre pour le montrer en direct).
programme = agent('ANCIENNETE_DANS_LE_MOIS', 2)
analyse = appel('GET', f'/api/carrieres/employes/{programme}/avancement')
decision = appel('POST', f'/api/carrieres/employes/{programme}/avancement',
                 {'dateEffet': analyse['possibleLe'], 'signataire': signataire})
sql(f"INSERT INTO demo_scenario (scenario, employe_id, detail) VALUES ('DECISION_PROGRAMMEE', {programme}, "
    f"'avancement au {analyse['possibleLe']}')")
print(decision.get('message'))

print(sql("SELECT d.scenario || ' | ' || e.matricule || ' | ' || concat_ws(' ', e.prenom, e.nom) || ' | ' || coalesce(d.detail, '') "
          "FROM demo_scenario d JOIN employe e ON e.id = d.employe_id "
          "WHERE d.scenario LIKE 'DEMANDE%' OR d.scenario = 'DECISION_PROGRAMMEE' ORDER BY d.scenario"))
print("Rappels et notifications : redémarrez l'API, ou attendez son passage horaire (5e minute de chaque heure).")

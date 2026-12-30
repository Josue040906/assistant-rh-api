"""PRÉPARATION PRÉSENTATION — seconde étape, après preparation-presentation.sql.

Fait par l'API, comme l'interface (contrôles, PDF, gel, pièces), ce qui se
passe « aujourd'hui » pour les agents DEMO-* :
  - des demandes à chaque étape du cycle : sans réponse (congé, retraite,
    reclassement), acceptées à venir (avancement, titularisation, mutation,
    congé), refusée, appliquée puis archivée, devenue impossible ;
  - des décisions directes : un avancement et un reclassement enregistrés
    aujourd'hui (pièces justificatives à fournir, une seule reçue pour le
    reclassement), et un avancement programmé à la date de l'ancienneté ;
  - un départ (démission hier), deux plans de relève, deux établissements
    proposés au référentiel.
Chaque étape est indépendante : un refus de l'API est affiché, la suite continue.

Usage : python scripts/preparation-presentation.py [URL de l'API]   (défaut http://localhost:8080)
Le secret JWT est lu dans le .env de l'API, jamais affiché. Les notifications
(rappels) se recalculent au démarrage de l'API et à la 5e minute de chaque heure.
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
import uuid

API = sys.argv[1] if len(sys.argv) > 1 else 'http://localhost:8080'
RACINE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CHEF = 5  # compte de Lova ANDRIANINAY, chef du Service du Personnel
SIGNATAIRE = 'Lova ANDRIANINAY, Chef du Service du Personnel'
AUJOURDHUI = datetime.date.today()
ECHECS = []


def jeton(utilisateur):
    secret = ''
    for ligne in open(os.path.join(RACINE, '.env'), encoding='utf-8'):
        if ligne.strip().startswith('JWT_SECRET='):
            secret = ligne.strip().split('=', 1)[1].strip().strip('"')
    b64 = lambda data: base64.urlsafe_b64encode(data).rstrip(b'=').decode()
    entete = b64(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
    maintenant = int(time.time())
    charge = b64(json.dumps({'sub': str(utilisateur), 'iat': maintenant, 'exp': maintenant + 3600},
                            separators=(',', ':')).encode())
    contenu = entete + '.' + charge
    return contenu + '.' + b64(hmac.new(secret.encode(), contenu.encode(), hashlib.sha256).digest())


JETON = jeton(CHEF)


class Refus(Exception):
    pass


def appel(methode, chemin, corps=None, multipart=None):
    entetes = {'Authorization': 'Bearer ' + JETON}
    donnees = None
    if multipart is not None:
        limite = uuid.uuid4().hex
        morceaux = [f'--{limite}\r\nContent-Disposition: form-data; name="{nom}"\r\n\r\n{valeur}\r\n'
                    for nom, valeur in multipart.items()]
        donnees = (''.join(morceaux) + f'--{limite}--\r\n').encode()
        entetes['Content-Type'] = f'multipart/form-data; boundary={limite}'
    elif corps is not None:
        donnees = json.dumps(corps).encode()
        entetes['Content-Type'] = 'application/json'
    requete = urllib.request.Request(API + chemin, method=methode, data=donnees, headers=entetes)
    try:
        with urllib.request.urlopen(requete, timeout=90) as reponse:
            texte = reponse.read().decode()
            return json.loads(texte) if texte else None
    except urllib.error.HTTPError as erreur:
        raise Refus(f'{methode} {chemin} : {erreur.code} {erreur.read().decode("utf-8", "replace")[:300]}')


def etape(titre, action):
    """Une étape : son refus est noté et la préparation continue."""
    try:
        resultat = action()
        print('ok   ', titre)
        return resultat
    except Refus as refus:
        ECHECS.append(f'{titre} : {refus}')
        print('ÉCHEC', titre, '->', refus)
        return None


def sql(requete):
    environnement = dict(os.environ, PGCLIENTENCODING='UTF8')
    # La requête passe par l'entrée standard : en argument, Windows abîmerait les accents.
    return subprocess.run(['psql', '-w', '-h', 'localhost', '-p', '5433', '-U', 'postgres', '-d', 'assistant_rh',
                           '-At', '-v', 'ON_ERROR_STOP=1'], input=requete,
                          capture_output=True, text=True, encoding='utf-8', env=environnement, check=True).stdout.strip()


def agent(numero):
    return int(sql(f"SELECT id FROM employe WHERE matricule = 'DEMO-{numero:03d}'"))


def jour(decalage=0):
    return (AUJOURDHUI + datetime.timedelta(days=decalage)).isoformat()


def noter(scenario, numero, detail):
    texte = detail.replace("'", "''")
    sql(f"INSERT INTO demo_scenario (scenario, employe_id, detail) VALUES ('{scenario}', {agent(numero)}, '{texte}')")


types = {t['code']: t for t in (appel('GET', '/api/documents/types') or [])}


def demande(code, numero, donnees):
    corps = {'typeDocumentId': types[code]['id'], 'employeId': agent(numero),
             'destinataire': types[code].get('destinataire') or 'Monsieur le Chef du Service du Personnel',
             'donnees': donnees}
    document = appel('POST', '/api/documents/demandes', corps)
    return document.get('id') or (document.get('document') or {}).get('id')


def decider(identifiant, accepte, date_effet=None, motif=None):
    corps = {'decision': 'ACCEPTE' if accepte else 'REFUSE', 'signataire': SIGNATAIRE, 'dateDecision': jour()}
    if date_effet:
        corps['dateEffet'] = date_effet
    if motif:
        corps['motif'] = motif
    return appel('POST', f'/api/documents/{identifiant}/decision', corps)


def debut_conge(numero, jours, au_plus_tot):
    """Le premier jour, à partir de au_plus_tot, où le solde couvre un congé de cette durée."""
    possible = appel('GET', f'/api/carrieres/employes/{agent(numero)}/conges/premier-jour?jours={jours}').get('jour')
    debut = max(datetime.date.fromisoformat(possible), AUJOURDHUI + datetime.timedelta(days=au_plus_tot)) \
        if possible else AUJOURDHUI + datetime.timedelta(days=au_plus_tot)
    return debut.isoformat(), (debut + datetime.timedelta(days=jours - 1)).isoformat()


def conge(numero, jours, au_plus_tot, motif):
    debut, fin = debut_conge(numero, jours, au_plus_tot)
    return demande('CONGE', numero, {'dateDebut': debut, 'dateFin': fin, 'motif': motif}), debut, fin


def noter_operation(numero, operation, date_effet, document_id=None):
    corps = {'employeId': agent(numero), 'operation': operation, 'dateEffet': date_effet}
    if document_id:
        corps['documentId'] = document_id
    return appel('POST', '/api/pieces-justificatives/operation', corps)


# ---------------------------------------------------------------- demandes sans réponse
def conge_sans_reponse():
    identifiant, debut, fin = conge(22, 5, 12, 'Congé annuel en famille')
    noter('DEMANDE_SANS_REPONSE', 22, f'congé du {debut} au {fin}')


etape('Congé sans réponse (Kanto RAZAFIARISOA)', conge_sans_reponse)


def retraite_sans_reponse():
    demande('RETRAITE', 45, {'dateDepartSouhaitee': jour(45), 'motif': 'Droit à la retraite atteint'})
    noter('DEMANDE_SANS_REPONSE', 45, f'retraite au {jour(45)}')


etape('Retraite sans réponse (Bako RASAMIMANANA)', retraite_sans_reponse)


def reclassement_sans_reponse():
    demande('RECLASSEMENT', 60, {'dateEffetSouhaitee': jour(10), 'motif': 'Master obtenu'})
    noter('DEMANDE_SANS_REPONSE', 60, 'reclassement (Master)')


etape('Reclassement sans réponse (Mendrika RAZAFINDRAIBE)', reclassement_sans_reponse)


# ---------------------------------------------------------------- demandes acceptées, effet à venir
def avancement_a_venir():
    decider(demande('AVANCEMENT', 47, {'motif': 'Ancienneté atteinte', 'dateEffetSouhaitee': jour(5)}), True, jour(5))
    noter('DEMANDE_ACCEPTEE_A_VENIR', 47, f'avancement au {jour(5)}')


etape('Avancement accepté, effet dans 5 jours (Soa RAZAFIMANDIMBY)', avancement_a_venir)


def titularisation_a_venir():
    decider(demande('TITULARISATION', 40, {'motif': 'Stage accompli', 'dateEffetSouhaitee': jour(5)}), True, jour(5))
    noter('DEMANDE_ACCEPTEE_A_VENIR', 40, f'titularisation au {jour(5)}')


etape('Titularisation acceptée, effet dans 5 jours (Fy RANDRIANTSOA)', titularisation_a_venir)


def mutation_a_venir():
    poste = sql("SELECT id || '|' || service_id FROM poste WHERE id = 7").split('|')
    decider(demande('MUTATION', 36, {'serviceSouhaiteId': int(poste[1]), 'posteSouhaiteId': int(poste[0]),
                                     'dateEffetSouhaitee': jour(14), 'motif': 'Renforcer la gestion des carrières'}),
            True, jour(14))
    noter('DEMANDE_ACCEPTEE_A_VENIR', 36, f'mutation vers Gestionnaire RH au {jour(14)}')


etape('Mutation acceptée, effet dans 14 jours (Hasina RAZAFINDRAMANANA)', mutation_a_venir)


def conge_a_venir():
    identifiant, debut, fin = conge(20, 5, 30, 'Congé annuel')
    decider(identifiant, True)  # un congé garde les dates de sa demande
    noter('DEMANDE_ACCEPTEE_A_VENIR', 20, f'congé du {debut} au {fin}')


etape('Congé accepté, à venir (Onja RAMIANDRISOA)', conge_a_venir)


# ---------------------------------------------------------------- refusée, appliquée, impossible
def conge_refuse():
    identifiant, debut, fin = conge(28, 5, 20, 'Congé pour convenance personnelle')
    decider(identifiant, False, motif='Période de clôture budgétaire : présence indispensable')
    noter('DEMANDE_REFUSEE', 28, f'congé du {debut} au {fin}')


etape('Congé refusé (Joël RANDRIAMIHAJA)', conge_refuse)


def avancement_applique():
    identifiant = demande('AVANCEMENT', 35, {'motif': 'Ancienneté atteinte', 'dateEffetSouhaitee': jour()})
    decider(identifiant, True, jour())
    noter_operation(35, 'AVANCEMENT', jour(), identifiant)
    appel('PUT', f'/api/documents/{identifiant}/archiver')
    noter('DEMANDE_APPLIQUEE_ARCHIVEE', 35, f'avancement au {jour()}')


etape('Avancement accepté, appliqué aujourd\'hui puis archivé (Zo RAKOTOMAVO)', avancement_applique)


def demande_impossible():
    conge(65, 5, 25, 'Congé')
    appel('POST', f'/api/employes/{agent(65)}/depart',
          {'dateDepart': jour(-1), 'motif': 'DEMISSION', 'signataire': SIGNATAIRE,
           'observation': 'Démission (démonstration)'})
    noter('DEMANDE_IMPOSSIBLE', 65, 'congé demandé, puis démission hier')


etape('Congé devenu impossible après une démission (Nambinina RAOELINA)', demande_impossible)


# ---------------------------------------------------------------- décisions directes
def avancement_direct():
    appel('POST', f'/api/carrieres/employes/{agent(19)}/avancement', {'dateEffet': jour(), 'signataire': SIGNATAIRE})
    noter_operation(19, 'AVANCEMENT', jour())
    noter('DECISION_DIRECTE', 19, 'avancement aujourd\'hui, pièces à fournir')


etape('Avancement direct aujourd\'hui (Herizo RANDRIANARISON)', avancement_direct)


def reclassement_direct():
    appel('POST', f'/api/carrieres/employes/{agent(29)}/reclassement', {'dateEffet': jour(), 'signataire': SIGNATAIRE})
    noter_operation(29, 'RECLASSEMENT', jour())
    piece = sql("SELECT id FROM piece_requise WHERE operation_code = 'RECLASSEMENT' AND libelle LIKE 'Copie%'")
    appel('POST', '/api/pieces-justificatives/dossier',
          multipart={'employeId': agent(29), 'operation': 'RECLASSEMENT', 'dateEffet': jour(),
                     'pieceRequiseId': piece, 'papier': 'true'})
    noter('DECISION_DIRECTE', 29, 'reclassement aujourd\'hui, copie du diplôme reçue (papier), le reste manque')


etape('Reclassement direct aujourd\'hui (Tolotra RAZANAKOTO)', reclassement_direct)


def avancement_programme():
    analyse = appel('GET', f'/api/carrieres/employes/{agent(52)}/avancement')
    appel('POST', f'/api/carrieres/employes/{agent(52)}/avancement',
          {'dateEffet': analyse['possibleLe'], 'signataire': SIGNATAIRE})
    noter('DECISION_PROGRAMMEE', 52, f"avancement au {analyse['possibleLe']}")


etape('Avancement programmé à la date de l\'ancienneté (Fenitra RAMAMONJISOA)', avancement_programme)


# ---------------------------------------------------------------- relève, référentiel
def releves():
    appel('PUT', '/api/releve/postes/64', {'successeurId': agent(2), 'statut': 'EN_PREPARATION',
                                            'note': 'Retraite possible du Directeur : passation à organiser'})
    appel('PUT', '/api/releve/postes/32', {'successeurId': agent(56), 'statut': 'PRET',
                                            'note': 'Reprend les dossiers de Vola RAJAONARIVELO à son départ'})


etape('Relève : Directeur (en préparation) et Juriste (prête)', releves)


def etablissements():
    for nom, ville in (('Institut National des Sciences Comptables', 'Antananarivo'),
                       ('École Supérieure Polytechnique de Mahajanga', 'Mahajanga')):
        appel('POST', '/api/referentiels/etablissements/demandes', {'nom': nom, 'ville': ville})


etape('Deux établissements proposés au référentiel', etablissements)

print()
print(sql("SELECT d.scenario || ' | ' || e.matricule || ' | ' || concat_ws(' ', e.prenom, e.nom) || ' | ' "
          "|| coalesce(d.detail, '') FROM demo_scenario d JOIN employe e ON e.id = d.employe_id "
          "WHERE d.scenario NOT IN ('AGENT', 'ANCIEN') ORDER BY d.scenario, e.matricule"))
print()
if ECHECS:
    print(f'{len(ECHECS)} étape(s) refusée(s) :')
    for echec in ECHECS:
        print(' -', echec)
    sys.exit(1)
print("Tout est en place. Rappels et notifications : redémarrez l'API, ou attendez son passage horaire.")

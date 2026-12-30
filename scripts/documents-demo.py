"""PRÉPARATION PRÉSENTATION — documents « scannés » à donner à Band'IAkam.

Crée dans D:\\Projets\\demo-presentation (ou le dossier passé en argument), aux dates du jour :
  1-diplome-master-anglais.png       diplôme de Master en anglais (Haja ANDRIAMASINORO)
  2-demande-conge-manuscrite.png     lettre manuscrite de demande de congé (Miora ANDRIANJAFY)
  2-demande-conge-manuscrite.pdf     la même, en PDF
  3-fiche-recrutement-anglais.png    fiche de recrutement en anglais (nouvel agent)
  4-certificat-allemand.png          certificat de langue en allemand (Tiana ANDRIAMIHARISOA)
Les agents cités existent dans les données de démonstration.
"""
import datetime
import os
import random
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

DOSSIER = sys.argv[1] if len(sys.argv) > 1 else r'D:\Projets\demo-presentation'
POLICES = r'C:\Windows\Fonts'
AUJOURDHUI = datetime.date.today()
MOIS_FR = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre']
MOIS_EN = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']
MOIS_DE = ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember']


def police(nom, taille):
    return ImageFont.truetype(os.path.join(POLICES, nom), taille)


def fr(date):
    return f'{date.day} {MOIS_FR[date.month - 1]} {date.year}'


def page(largeur=1240, hauteur=1754):
    return Image.new('RGB', (largeur, hauteur), (250, 247, 238))


def scanner(image, angle=0.6, graine=7):
    """Un rendu de scan : grain, léger flou, page un peu de travers."""
    hasard = random.Random(graine)
    grain = Image.effect_noise(image.size, 14).convert('RGB')
    image = Image.blend(image, grain, 0.05).filter(ImageFilter.GaussianBlur(0.5))
    return image.rotate(angle, resample=Image.BICUBIC, expand=True, fillcolor=(235, 233, 226)) if hasard else image


def centre(dessin, y, texte, fonte, couleur=(30, 30, 30), largeur=1240):
    l = dessin.textlength(texte, font=fonte)
    dessin.text(((largeur - l) / 2, y), texte, font=fonte, fill=couleur)


def tampon(dessin, x, y, lignes, couleur=(40, 70, 150)):
    dessin.ellipse((x, y, x + 260, y + 260), outline=couleur, width=6)
    dessin.ellipse((x + 18, y + 18, x + 242, y + 242), outline=couleur, width=2)
    for i, ligne in enumerate(lignes):
        f = police('arialbd.ttf', 22)
        l = dessin.textlength(ligne, font=f)
        dessin.text((x + 130 - l / 2, y + 95 + i * 30), ligne, font=f, fill=couleur)


def diplome():
    image = page(1754, 1240)
    d = ImageDraw.Draw(image)
    d.rectangle((40, 40, 1714, 1200), outline=(120, 90, 40), width=8)
    d.rectangle((62, 62, 1692, 1178), outline=(170, 140, 80), width=2)
    centre(d, 110, 'REPUBLIC OF MADAGASCAR', police('georgiab.ttf', 34), largeur=1754)
    centre(d, 160, 'Ministry of Higher Education and Scientific Research', police('georgiai.ttf', 28), largeur=1754)
    centre(d, 250, 'UNIVERSITY OF ANTANANARIVO', police('georgiab.ttf', 54), (90, 60, 20), 1754)
    centre(d, 330, 'Faculty of Economics, Management and Finance', police('georgia.ttf', 30), largeur=1754)
    centre(d, 430, 'This is to certify that', police('georgiai.ttf', 34), largeur=1754)
    centre(d, 495, 'Mr Haja ANDRIAMASINORO', police('georgiab.ttf', 52), largeur=1754)
    centre(d, 575, 'born on 28 January 1985 in Antananarivo', police('georgia.ttf', 30), largeur=1754)
    centre(d, 650, 'has been awarded the degree of', police('georgiai.ttf', 34), largeur=1754)
    centre(d, 715, 'MASTER IN FINANCE', police('georgiab.ttf', 58), (90, 60, 20), 1754)
    centre(d, 800, 'with the grade « Very Good » (Mention Très Bien)', police('georgia.ttf', 32), largeur=1754)
    obtention = AUJOURDHUI.replace(month=7, day=15) if AUJOURDHUI.month > 7 else AUJOURDHUI.replace(year=AUJOURDHUI.year - 1, month=7, day=15)
    d.text((140, 960), f'Antananarivo, {obtention.day} {MOIS_EN[obtention.month - 1]} {obtention.year}', font=police('georgia.ttf', 30), fill=(30, 30, 30))
    d.text((140, 1010), 'Diploma No. UA-FIN-' + str(obtention.year) + '-08812', font=police('georgia.ttf', 26), fill=(60, 60, 60))
    d.text((1180, 960), 'The President of the University', font=police('georgiai.ttf', 28), fill=(30, 30, 30))
    d.text((1230, 1020), 'Prof. R. Rakotondrazaka', font=police('segoepr.ttf', 34), fill=(20, 30, 90))
    tampon(d, 760, 900, ['UNIVERSITY OF', 'ANTANANARIVO'])
    return scanner(image, -0.5, 1)


def lettre_conge():
    image = page()
    d = ImageDraw.Draw(image)
    main = police('Inkfree.ttf', 40)
    debut = AUJOURDHUI + datetime.timedelta(days=18)
    # Les droits s'acquièrent à 2,5 jours par mois depuis janvier : 10 jours demandent avril au plus tôt.
    if debut.month < 4:
        debut = debut.replace(month=4, day=6)
    fin = debut + datetime.timedelta(days=9)
    lignes = [
        (560, 110, f'Antananarivo, le {fr(AUJOURDHUI)}'),
        (110, 240, 'Miora ANDRIANJAFY'),
        (110, 290, 'Matricule DEMO-017'),
        (110, 340, 'Gestionnaire budgétaire'),
        (110, 390, 'Division de la Préparation Budgétaire'),
        (110, 440, 'Service du Budget'),
        (620, 520, 'à Monsieur le Chef du Service'),
        (620, 570, 'du Personnel'),
        (110, 720, 'Objet : demande de congé annuel'),
        (110, 850, 'Monsieur le Chef de Service,'),
        (110, 950, f"J'ai l'honneur de solliciter un congé annuel"),
        (110, 1000, f'du {fr(debut)} au {fr(fin)} inclus,'),
        (110, 1050, 'pour raisons familiales (mariage de ma soeur'),
        (110, 1100, 'à Fianarantsoa).'),
        (110, 1200, "Dans l'attente d'une suite favorable, veuillez agréer,"),
        (110, 1250, "Monsieur le Chef de Service, l'expression de ma"),
        (110, 1300, 'haute considération.'),
        (760, 1450, 'Miora ANDRIANJAFY'),
    ]
    for x, y, texte in lignes:
        d.text((x, y), texte, font=main, fill=(25, 35, 90))
    d.line((760, 1520, 1090, 1505), fill=(25, 35, 90), width=3)
    return scanner(image, 0.9, 2)


def fiche_recrutement():
    image = page()
    d = ImageDraw.Draw(image)
    centre(d, 90, 'MINISTRY OF ECONOMY AND FINANCE', police('arialbd.ttf', 40))
    centre(d, 145, 'Human Resources Department — Personnel Record Form', police('arial.ttf', 30))
    d.line((90, 210, 1150, 210), fill=(40, 40, 40), width=3)
    champs = [
        ('Surname', 'RAKOTOVAO'),
        ('First name', 'Nomena'),
        ('Sex', 'Male'),
        ('Date of birth', '14 April 1998'),
        ('Place of birth', 'Antsirabe'),
        ('National ID (CIN)', '101 251 234 567'),
        ('Phone', '+261 34 12 345 67'),
        ('Address', 'Lot IVG 23 Ankadifotsy, Antananarivo'),
        ('Position', 'Software Developer (Développeur logiciel)'),
        ('Unit', 'Applications Division — Development Department'),
        ('Contract type', 'Contract staff (agent contractuel)'),
        ('Start date', f'{AUJOURDHUI.day} {MOIS_EN[AUJOURDHUI.month - 1]} {AUJOURDHUI.year}'),
        ('Workplace', 'Antananarivo'),
    ]
    etiquette = police('arialbd.ttf', 30)
    valeur = police('Inkfree.ttf', 36)
    for i, (nom, texte) in enumerate(champs):
        y = 270 + i * 92
        d.text((110, y), nom + ' :', font=etiquette, fill=(40, 40, 40))
        d.text((470, y - 6), texte, font=valeur, fill=(25, 35, 120))
        d.line((470, y + 44, 1150, y + 44), fill=(170, 170, 170), width=1)
    d.text((110, 1560), 'Checked by HR officer', font=police('ariali.ttf', 26), fill=(60, 60, 60))
    tampon(d, 860, 1440, ['M.E.F.', 'RESSOURCES', 'HUMAINES'])
    return scanner(image, -0.7, 3)


def certificat_allemand():
    image = page(1754, 1240)
    d = ImageDraw.Draw(image)
    d.rectangle((40, 40, 1714, 1200), outline=(30, 100, 60), width=6)
    centre(d, 120, 'GOETHE-ZERTIFIKAT B2', police('arialbd.ttf', 64), (30, 100, 60), 1754)
    centre(d, 220, 'Deutschprüfung für Jugendliche und Erwachsene', police('arial.ttf', 32), largeur=1754)
    centre(d, 360, 'Hiermit wird bescheinigt, dass', police('georgiai.ttf', 34), largeur=1754)
    centre(d, 430, 'Tiana ANDRIAMIHARISOA', police('georgiab.ttf', 54), largeur=1754)
    centre(d, 520, 'die Prüfung auf der Niveaustufe B2 des Gemeinsamen', police('georgia.ttf', 32), largeur=1754)
    centre(d, 570, 'Europäischen Referenzrahmens erfolgreich abgelegt hat.', police('georgia.ttf', 32), largeur=1754)
    centre(d, 680, 'Gesamtergebnis : 84 / 100 — gut', police('georgiab.ttf', 36), largeur=1754)
    pruefung = AUJOURDHUI - datetime.timedelta(days=60)
    d.text((140, 960), f'Antananarivo, {pruefung.day}. {MOIS_DE[pruefung.month - 1]} {pruefung.year}', font=police('georgia.ttf', 30), fill=(30, 30, 30))
    d.text((140, 1010), 'Goethe-Zentrum Antananarivo', font=police('georgia.ttf', 28), fill=(60, 60, 60))
    d.text((1230, 1010), 'Dr. K. Weber', font=police('segoepr.ttf', 36), fill=(20, 30, 90))
    tampon(d, 760, 880, ['GOETHE', 'ZENTRUM'], (30, 100, 60))
    return scanner(image, 0.4, 4)


os.makedirs(DOSSIER, exist_ok=True)
diplome().save(os.path.join(DOSSIER, '1-diplome-master-anglais.png'))
conge = lettre_conge()
conge.save(os.path.join(DOSSIER, '2-demande-conge-manuscrite.png'))
conge.convert('RGB').save(os.path.join(DOSSIER, '2-demande-conge-manuscrite.pdf'), resolution=150)
fiche_recrutement().save(os.path.join(DOSSIER, '3-fiche-recrutement-anglais.png'))
certificat_allemand().save(os.path.join(DOSSIER, '4-certificat-allemand.png'))
print('Documents créés dans', DOSSIER)

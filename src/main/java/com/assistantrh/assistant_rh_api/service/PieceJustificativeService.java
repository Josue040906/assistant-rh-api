package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.PieceJustificativeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Les pièces justificatives des opérations de carrière.
 *
 * La liste de chaque opération se règle dans le Paramétrage. Le dossier d'une
 * opération dit, pour chaque pièce, si elle est reçue (fichier ou « au dossier
 * papier ») ou manquante. Une pièce obligatoire manquante n'empêche aucune
 * opération : elle signale seulement un dossier incomplet.
 */
@Service
public class PieceJustificativeService {

    /** Les opérations qui ont une liste de pièces, et leur nom en clair. */
    public static final Map<String, String> OPERATIONS = ordonne(
            "AVANCEMENT", "Avancement d'échelon",
            "RECLASSEMENT", "Reclassement",
            "TITULARISATION", "Titularisation",
            "MUTATION", "Mutation",
            "RETRAITE", "Départ à la retraite",
            "CONGE", "Congé",
            "DEPART", "Départ");

    static final int PIECES_MAX = 10;
    static final int LIBELLE_MAX = 150;

    private final PieceJustificativeRepository repository;
    private final PieceScanneeService pieceScanneeService;

    public PieceJustificativeService(PieceJustificativeRepository repository, PieceScanneeService pieceScanneeService) {
        this.repository = repository;
        this.pieceScanneeService = pieceScanneeService;
    }

    /** Les pièces actives d'une opération, dans leur ordre. */
    public List<Map<String, Object>> piecesRequises(String operation) {
        return repository.piecesRequises(code(operation), true);
    }

    /** Pour le Paramétrage : chaque opération, son nom et toutes ses pièces, retirées comprises. */
    public List<Map<String, Object>> listesParOperation() {
        List<Map<String, Object>> toutes = repository.piecesRequises(null, false);
        List<Map<String, Object>> listes = new ArrayList<>();
        OPERATIONS.forEach((code, nom) -> {
            Map<String, Object> liste = new LinkedHashMap<>();
            liste.put("operation", code);
            liste.put("nom", nom);
            liste.put("pieces", toutes.stream().filter(p -> code.equals(p.get("operation_code"))).toList());
            listes.add(liste);
        });
        return listes;
    }

    /**
     * Remplace la liste d'une opération : chaque pièce garde son identifiant si
     * elle en a un, une nouvelle est créée sinon ; une pièce absente de la liste
     * est retirée (désactivée), jamais effacée, pour les dossiers qui l'ont reçue.
     */
    @Transactional
    public List<Map<String, Object>> enregistrerListe(String operation, List<Map<String, Object>> pieces) {
        String code = code(operation);
        List<Map<String, Object>> liste = pieces == null ? List.of() : pieces;
        if (liste.size() > PIECES_MAX) {
            throw new IllegalArgumentException("Une opération a au plus " + PIECES_MAX + " pièces : gardez l'essentiel.");
        }
        List<Map<String, Object>> existantes = repository.piecesRequises(code, false);
        Set<Integer> idsExistants = new HashSet<>();
        existantes.forEach(p -> idsExistants.add(((Number) p.get("id")).intValue()));

        Set<String> libelles = new HashSet<>();
        Set<Integer> gardees = new HashSet<>();
        List<Object[]> propres = new ArrayList<>();
        for (Map<String, Object> piece : liste) {
            String libelle = texte(piece.get("libelle"));
            if (libelle.isEmpty()) {
                throw new IllegalArgumentException("Donnez un nom à chaque pièce.");
            }
            if (libelle.length() > LIBELLE_MAX) {
                throw new IllegalArgumentException("Le nom d'une pièce tient en " + LIBELLE_MAX + " caractères au plus.");
            }
            if (!libelles.add(libelle.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("La pièce « " + libelle + " » figure deux fois.");
            }
            Integer id = entier(piece.get("id"));
            if (id != null && !idsExistants.contains(id)) {
                throw new IllegalArgumentException("Cette pièce n'appartient pas à cette opération.");
            }
            if (id != null) {
                gardees.add(id);
            }
            propres.add(new Object[]{id, libelle, Boolean.TRUE.equals(piece.get("obligatoire"))});
        }

        // D'abord retirer, pour qu'un nom repris par une nouvelle pièce reste libre.
        for (Map<String, Object> ancienne : existantes) {
            Integer id = ((Number) ancienne.get("id")).intValue();
            if (!gardees.contains(id) && Boolean.TRUE.equals(ancienne.get("active"))) {
                repository.modifierPieceRequise(id, String.valueOf(ancienne.get("libelle")),
                        Boolean.TRUE.equals(ancienne.get("obligatoire")), ((Number) ancienne.get("ordre")).intValue(), false);
            }
        }
        int ordre = 1;
        for (Object[] propre : propres) {
            Integer id = (Integer) propre[0];
            String libelle = (String) propre[1];
            boolean obligatoire = (Boolean) propre[2];
            if (id != null) {
                repository.modifierPieceRequise(id, libelle, obligatoire, ordre++, true);
            } else {
                // Une pièce retirée puis reprise sous le même nom revient au lieu d'être doublée.
                Optional<Map<String, Object>> retiree = existantes.stream()
                        .filter(p -> !gardees.contains(((Number) p.get("id")).intValue())
                                && libelle.equalsIgnoreCase(String.valueOf(p.get("libelle"))))
                        .findFirst();
                if (retiree.isPresent()) {
                    repository.modifierPieceRequise(((Number) retiree.get().get("id")).intValue(),
                            libelle, obligatoire, ordre++, true);
                } else {
                    repository.ajouterPieceRequise(code, libelle, obligatoire, ordre++);
                }
            }
        }
        return repository.piecesRequises(code, false);
    }

    /**
     * Le dossier d'une opération : chaque pièce (active, ou déjà reçue), son état
     * RECUE_FICHIER, RECUE_PAPIER ou MANQUANTE, et si le dossier est complet.
     */
    public Map<String, Object> dossier(Integer employeId, String operation, LocalDate dateEffet) {
        String code = code(operation);
        verifierAgentEtDate(employeId, dateEffet);
        Optional<Map<String, Object>> operationRh = repository.operation(employeId, code, dateEffet);
        List<Map<String, Object>> recues = operationRh
                .map(o -> repository.piecesRecues(((Number) o.get("id")).intValue()))
                .orElse(List.of());

        List<Map<String, Object>> pieces = new ArrayList<>();
        int manquantes = 0;
        for (Map<String, Object> requise : repository.piecesRequises(code, false)) {
            Integer id = ((Number) requise.get("id")).intValue();
            Optional<Map<String, Object>> recue = recues.stream()
                    .filter(r -> id.equals(((Number) r.get("piece_requise_id")).intValue())).findFirst();
            boolean active = Boolean.TRUE.equals(requise.get("active"));
            if (!active && recue.isEmpty()) {
                continue;
            }
            Map<String, Object> piece = new LinkedHashMap<>();
            piece.put("pieceRequiseId", id);
            piece.put("libelle", requise.get("libelle"));
            piece.put("obligatoire", active && Boolean.TRUE.equals(requise.get("obligatoire")));
            if (recue.isPresent()) {
                Map<String, Object> r = recue.get();
                piece.put("etat", r.get("piece_scannee_id") != null ? "RECUE_FICHIER" : "RECUE_PAPIER");
                piece.put("operationPieceId", r.get("id"));
                piece.put("pieceScanneeId", r.get("piece_scannee_id"));
                piece.put("nomFichier", r.get("nom_fichier"));
                piece.put("indiquePar", r.get("indique_par"));
                piece.put("indiqueLe", r.get("indique_le"));
            } else {
                piece.put("etat", "MANQUANTE");
                if (Boolean.TRUE.equals(piece.get("obligatoire"))) {
                    manquantes++;
                }
            }
            pieces.add(piece);
        }
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("operation", code);
        resultat.put("nom", OPERATIONS.get(code));
        resultat.put("employeId", employeId);
        resultat.put("dateEffet", dateEffet);
        resultat.put("operationId", operationRh.map(o -> o.get("id")).orElse(null));
        resultat.put("pieces", pieces);
        resultat.put("obligatoiresManquantes", manquantes);
        resultat.put("complet", manquantes == 0);
        return resultat;
    }

    /**
     * Indique une pièce reçue pour une opération : un fichier, ou « au dossier
     * papier » (sans fichier). L'opération est créée à la première pièce ; sa
     * demande ou sa décision d'origine est notée si elle est donnée.
     */
    @Transactional
    public Map<String, Object> indiquer(Integer acteurId, Integer employeId, String operation, LocalDate dateEffet,
                                        Integer pieceRequiseId, Integer documentId, Long decisionId,
                                        String nomFichier, byte[] contenu, boolean papier) {
        String code = code(operation);
        verifierAgentEtDate(employeId, dateEffet);
        Map<String, Object> requise = repository.pieceRequise(pieceRequiseId)
                .filter(p -> code.equals(p.get("operation_code")))
                .orElseThrow(() -> new IllegalArgumentException("Cette pièce ne fait pas partie de cette opération."));
        if (!Boolean.TRUE.equals(requise.get("active"))) {
            throw new IllegalArgumentException("Cette pièce a été retirée de la liste de l'opération.");
        }
        boolean avecFichier = contenu != null && contenu.length > 0;
        if (avecFichier == papier) {
            throw new IllegalArgumentException(avecFichier
                    ? "Une pièce est soit un fichier, soit au dossier papier, pas les deux."
                    : "Joignez le fichier de la pièce, ou indiquez qu'elle est au dossier papier.");
        }
        verifierOrigine(employeId, documentId, decisionId);
        Integer operationId = repository.assurerOperation(employeId, code, dateEffet, documentId, decisionId, acteurId);
        Integer pieceScanneeId = null;
        if (avecFichier) {
            Object id = pieceScanneeService.deposerPourOperation(acteurId, operationId, nomFichier, contenu).get("id");
            pieceScanneeId = ((Number) id).intValue();
        }
        repository.indiquerPiece(operationId, pieceRequiseId, pieceScanneeId, papier, acteurId);
        return dossier(employeId, code, dateEffet);
    }

    /**
     * Note une opération qui vient d'être enregistrée, même sans pièce : ses
     * pièces obligatoires manquantes la signalent alors comme incomplète.
     */
    @Transactional
    public Map<String, Object> noterOperation(Integer acteurId, Integer employeId, String operation,
                                              LocalDate dateEffet, Integer documentId, Long decisionId) {
        String code = code(operation);
        verifierAgentEtDate(employeId, dateEffet);
        verifierOrigine(employeId, documentId, decisionId);
        repository.assurerOperation(employeId, code, dateEffet, documentId, decisionId, acteurId);
        return dossier(employeId, code, dateEffet);
    }

    /** Retire une pièce indiquée par erreur : elle redevient manquante. Le fichier reste dans les pièces scannées. */
    @Transactional
    public void retirer(Integer operationPieceId) {
        repository.pieceRecue(operationPieceId)
                .orElseThrow(() -> new IllegalArgumentException("Cette pièce n'est pas indiquée pour cette opération."));
        repository.retirerPiece(operationPieceId);
    }

    /** Les opérations auxquelles il manque une pièce obligatoire (toutes, ou celles d'un agent). */
    public Map<String, Object> incompletes(Integer employeId) {
        List<Map<String, Object>> operations = repository.operationsIncompletes(employeId, 200).stream().map(ligne -> {
            Map<String, Object> operation = new LinkedHashMap<>(ligne);
            operation.put("nom_operation", OPERATIONS.get(String.valueOf(ligne.get("operation_code"))));
            return operation;
        }).toList();
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("total", employeId == null ? repository.nombreOperationsIncompletes() : operations.size());
        resultat.put("operations", operations);
        return resultat;
    }

    private void verifierOrigine(Integer employeId, Integer documentId, Long decisionId) {
        if (documentId != null && !repository.employeDuDocument(documentId).map(employeId::equals).orElse(false)) {
            throw new IllegalArgumentException("Cette demande ne concerne pas cet agent.");
        }
        if (decisionId != null && !repository.employeDeLaDecision(decisionId).map(employeId::equals).orElse(false)) {
            throw new IllegalArgumentException("Cette décision ne concerne pas cet agent.");
        }
    }

    private void verifierAgentEtDate(Integer employeId, LocalDate dateEffet) {
        if (employeId == null || employeId <= 0 || !repository.employeExiste(employeId)) {
            throw new IllegalArgumentException("L'agent n'existe pas.");
        }
        if (dateEffet == null) {
            throw new IllegalArgumentException("Indiquez la date d'effet de l'opération.");
        }
    }

    static String code(String operation) {
        String code = operation == null ? "" : operation.trim().toUpperCase(Locale.ROOT);
        if (!OPERATIONS.containsKey(code)) {
            throw new IllegalArgumentException("Opération inconnue : avancement, reclassement, titularisation, "
                    + "mutation, retraite, congé ou départ.");
        }
        return code;
    }

    private static String texte(Object valeur) {
        return valeur == null ? "" : String.valueOf(valeur).trim().replaceAll("\\s+", " ");
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        if (valeur instanceof String chaine && chaine.matches("\\d{1,9}")) {
            return Integer.valueOf(chaine);
        }
        return null;
    }

    private static Map<String, String> ordonne(String... paires) {
        Map<String, String> carte = new LinkedHashMap<>();
        for (int i = 0; i < paires.length; i += 2) {
            carte.put(paires[i], paires[i + 1]);
        }
        return java.util.Collections.unmodifiableMap(carte);
    }
}

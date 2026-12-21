package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.PieceJustificativeRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PieceJustificativeServiceTests {
    private static final LocalDate EFFET = LocalDate.of(2027, 1, 12);

    private final PieceJustificativeRepository repository = mock(PieceJustificativeRepository.class);
    private final PieceScanneeService piecesScannees = mock(PieceScanneeService.class);
    private final PieceJustificativeService service = new PieceJustificativeService(repository, piecesScannees);

    private static Map<String, Object> requise(int id, String code, String libelle, boolean obligatoire, int ordre,
                                               boolean active) {
        Map<String, Object> piece = new HashMap<>();
        piece.put("id", id);
        piece.put("operation_code", code);
        piece.put("libelle", libelle);
        piece.put("obligatoire", obligatoire);
        piece.put("ordre", ordre);
        piece.put("active", active);
        return piece;
    }

    private static Map<String, Object> recue(int id, int pieceRequiseId, Integer pieceScanneeId) {
        Map<String, Object> piece = new HashMap<>();
        piece.put("id", id);
        piece.put("piece_requise_id", pieceRequiseId);
        piece.put("piece_scannee_id", pieceScanneeId);
        piece.put("nom_fichier", pieceScanneeId == null ? null : "decision.pdf");
        piece.put("papier", pieceScanneeId == null);
        piece.put("indique_par", "Lova ANDRIANINAY");
        return piece;
    }

    @Test
    void uneOperationInconnueEstRefusee() {
        assertEquals("Opération inconnue : avancement, reclassement, titularisation, mutation, retraite, congé ou départ.",
                assertThrows(IllegalArgumentException.class, () -> service.piecesRequises("PROMOTION")).getMessage());
        service.piecesRequises(" reclassement ");
        verify(repository).piecesRequises("RECLASSEMENT", true);
    }

    @Test
    void laListeEstVerifieeAvantDEtreEnregistree() {
        when(repository.piecesRequises("AVANCEMENT", false)).thenReturn(List.of(
                requise(1, "AVANCEMENT", "Décision d'avancement signée", true, 1, true)));

        assertEquals("Donnez un nom à chaque pièce.", assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerListe("AVANCEMENT", List.of(Map.of("libelle", "  ")))).getMessage());
        assertEquals("La pièce « fiche » figure deux fois.", assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerListe("AVANCEMENT", List.of(Map.of("libelle", "Fiche"),
                        Map.of("libelle", "fiche")))).getMessage());
        assertEquals("Cette pièce n'appartient pas à cette opération.", assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerListe("AVANCEMENT", List.of(Map.of("id", 99, "libelle", "Autre")))).getMessage());
        List<Map<String, Object>> onze = java.util.stream.IntStream.range(0, 11)
                .mapToObj(i -> Map.<String, Object>of("libelle", "Pièce " + i)).toList();
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service.enregistrerListe("AVANCEMENT", onze)).getMessage().startsWith("Une opération a au plus 10 pièces"));
        verify(repository, never()).ajouterPieceRequise(anyString(), anyString(), anyBoolean(), anyInt());
    }

    @Test
    void unePieceAbsenteDeLaListeEstRetireeSansEtreEffacee() {
        when(repository.piecesRequises("RECLASSEMENT", false)).thenReturn(List.of(
                requise(1, "RECLASSEMENT", "Décision de reclassement signée", true, 1, true),
                requise(2, "RECLASSEMENT", "Copie certifiée du diplôme", true, 2, true),
                requise(3, "RECLASSEMENT", "Ancienne pièce", false, 3, false)));

        service.enregistrerListe("RECLASSEMENT", List.of(
                Map.of("id", 1, "libelle", " Décision  de reclassement signée ", "obligatoire", true),
                Map.of("libelle", "Ancienne pièce", "obligatoire", true),
                Map.of("libelle", "Avis du supérieur")));

        // La copie du diplôme n'est plus dans la liste : retirée, gardée pour les dossiers qui l'ont reçue.
        verify(repository).modifierPieceRequise(2, "Copie certifiée du diplôme", true, 2, false);
        verify(repository).modifierPieceRequise(1, "Décision de reclassement signée", true, 1, true);
        // Une pièce retirée puis reprise sous le même nom revient, sans doublon.
        verify(repository).modifierPieceRequise(3, "Ancienne pièce", true, 2, true);
        verify(repository).ajouterPieceRequise("RECLASSEMENT", "Avis du supérieur", false, 3);
    }

    @Test
    void leDossierDitCeQuiEstRecuEtCeQuiManque() {
        when(repository.employeExiste(7)).thenReturn(true);
        when(repository.operation(7, "MUTATION", EFFET)).thenReturn(Optional.of(Map.of("id", 40)));
        when(repository.piecesRequises("MUTATION", false)).thenReturn(List.of(
                requise(1, "MUTATION", "Décision de mutation signée", true, 1, true),
                requise(2, "MUTATION", "Lettre de demande de l'agent", false, 2, true),
                requise(3, "MUTATION", "Avis du chef de service", false, 3, true),
                requise(4, "MUTATION", "Pièce retirée, jamais reçue", true, 4, false),
                requise(5, "MUTATION", "Pièce retirée mais reçue", true, 5, false)));
        when(repository.piecesRecues(40)).thenReturn(List.of(recue(10, 2, 55), recue(11, 3, null), recue(12, 5, null)));

        Map<String, Object> dossier = service.dossier(7, "mutation", EFFET);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) dossier.get("pieces");
        assertEquals(List.of("MANQUANTE", "RECUE_FICHIER", "RECUE_PAPIER", "RECUE_PAPIER"),
                pieces.stream().map(p -> p.get("etat")).toList());
        assertEquals("decision.pdf", pieces.get(1).get("nomFichier"));
        // Une pièce retirée reçue reste visible, mais n'est plus exigée.
        assertFalse((Boolean) pieces.get(3).get("obligatoire"));
        assertEquals(1, dossier.get("obligatoiresManquantes"));
        assertFalse((Boolean) dossier.get("complet"));
        assertEquals("Mutation", dossier.get("nom"));
    }

    @Test
    void unePieceRecueEstUnFichierOuAuDossierPapier() {
        when(repository.employeExiste(7)).thenReturn(true);
        when(repository.pieceRequise(1)).thenReturn(Optional.of(requise(1, "AVANCEMENT", "Décision", true, 1, true)));
        when(repository.pieceRequise(9)).thenReturn(Optional.of(requise(9, "CONGE", "Décision de congé", true, 1, true)));
        when(repository.employeDuDocument(30)).thenReturn(Optional.of(8));

        assertEquals("Cette pièce ne fait pas partie de cette opération.", assertThrows(IllegalArgumentException.class,
                () -> service.indiquer(1, 7, "AVANCEMENT", EFFET, 9, null, null, null, null, true)).getMessage());
        assertEquals("Joignez le fichier de la pièce, ou indiquez qu'elle est au dossier papier.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.indiquer(1, 7, "AVANCEMENT", EFFET, 1, null, null, null, null, false)).getMessage());
        assertEquals("Une pièce est soit un fichier, soit au dossier papier, pas les deux.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.indiquer(1, 7, "AVANCEMENT", EFFET, 1, null, null, "a.pdf", new byte[]{1}, true)).getMessage());
        assertEquals("Cette demande ne concerne pas cet agent.", assertThrows(IllegalArgumentException.class,
                () -> service.indiquer(1, 7, "AVANCEMENT", EFFET, 1, 30, null, null, null, true)).getMessage());
        verify(repository, never()).assurerOperation(any(), any(), any(), any(), any(), any());
    }

    @Test
    void leFichierEstRangeAvecLOperationPuisLaPieceEstIndiquee() {
        when(repository.employeExiste(7)).thenReturn(true);
        when(repository.pieceRequise(1)).thenReturn(Optional.of(requise(1, "AVANCEMENT", "Décision", true, 1, true)));
        when(repository.assurerOperation(7, "AVANCEMENT", EFFET, null, null, 3)).thenReturn(40);
        when(piecesScannees.deposerPourOperation(eq(3), eq(40), eq("decision.pdf"), any()))
                .thenReturn(Map.of("id", 55));
        when(repository.operation(7, "AVANCEMENT", EFFET)).thenReturn(Optional.of(Map.of("id", 40)));
        when(repository.piecesRequises("AVANCEMENT", false)).thenReturn(List.of(
                requise(1, "AVANCEMENT", "Décision", true, 1, true)));
        when(repository.piecesRecues(40)).thenReturn(List.of(recue(10, 1, 55)));

        Map<String, Object> dossier = service.indiquer(3, 7, "avancement", EFFET, 1, null, null, "decision.pdf",
                new byte[]{1, 2}, false);

        verify(repository).indiquerPiece(40, 1, 55, false, 3);
        assertTrue((Boolean) dossier.get("complet"));

        service.indiquer(3, 7, "AVANCEMENT", EFFET, 1, null, null, null, null, true);
        verify(repository).indiquerPiece(eq(40), eq(1), isNull(), eq(true), eq(3));
    }

    @Test
    void uneOperationSansPieceEstNoteePourEtreSignaleeIncomplete() {
        when(repository.employeExiste(7)).thenReturn(true);
        when(repository.employeDeLaDecision(12L)).thenReturn(Optional.of(7));
        when(repository.operation(7, "RETRAITE", EFFET)).thenReturn(Optional.of(Map.of("id", 41)));
        when(repository.piecesRequises("RETRAITE", false)).thenReturn(List.of(
                requise(1, "RETRAITE", "Décision d'admission à la retraite signée", true, 1, true)));
        when(repository.piecesRecues(41)).thenReturn(List.of());

        Map<String, Object> dossier = service.noterOperation(3, 7, "retraite", EFFET, null, 12L);

        verify(repository).assurerOperation(7, "RETRAITE", EFFET, null, 12L, 3);
        assertEquals(1, dossier.get("obligatoiresManquantes"));
        when(repository.employeDeLaDecision(13L)).thenReturn(Optional.of(8));
        assertEquals("Cette décision ne concerne pas cet agent.", assertThrows(IllegalArgumentException.class,
                () -> service.noterOperation(3, 7, "RETRAITE", EFFET, null, 13L)).getMessage());
    }

    @Test
    void lesOperationsIncompletesPortentLeNomDeLOperation() {
        when(repository.operationsIncompletes(null, 200)).thenReturn(List.of(
                Map.of("id", 40, "operation_code", "RETRAITE", "pieces_manquantes", "Copie d'acte de naissance")));
        when(repository.nombreOperationsIncompletes()).thenReturn(1);

        Map<String, Object> incompletes = service.incompletes(null);

        assertEquals(1, incompletes.get("total"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> operations = (List<Map<String, Object>>) incompletes.get("operations");
        assertEquals("Départ à la retraite", operations.get(0).get("nom_operation"));
    }
}

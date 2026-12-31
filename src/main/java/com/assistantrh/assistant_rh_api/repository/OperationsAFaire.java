package com.assistantrh.assistant_rh_api.repository;

/**
 * Les opérations de carrière qui attendent le Service du Personnel, en SQL,
 * avec les alias de la recherche d'agents (e : l'agent, hc : sa période de
 * carrière en cours, ec : son échelon, c : sa catégorie). Une seule
 * définition : la recherche d'agents (champs avancement et reclassement) et
 * le point du jour s'en servent.
 *
 * Valeurs : A_FAIRE (rien n'est encore engagé), EN_COURS (une demande ouverte
 * ou une décision programmée existe déjà pour cette opération), NON pour
 * l'avancement (ancienneté pas atteinte, ou plus d'échelon au-dessus) et
 * A_JOUR pour le reclassement (aucun diplôme d'une catégorie plus haute).
 */
public final class OperationsAFaire {

    private OperationsAFaire() {
    }

    /** Une demande ouverte (sans réponse ou acceptée) ou une décision programmée de cette opération. */
    private static String engagee(String operation) {
        return "(EXISTS (SELECT 1 FROM document dx JOIN type_document tdx ON tdx.id = dx.type_document_id"
                + " WHERE dx.employe_id = e.id AND dx.statut IN ('CREE', 'ACCEPTE') AND tdx.code = '" + operation + "')"
                + " OR EXISTS (SELECT 1 FROM decision_programmee dpx WHERE dpx.employe_id = e.id"
                + " AND dpx.statut = 'PROGRAMMEE' AND dpx.type_code = '" + operation + "'))";
    }

    /** Un échelon au-dessus de l'actuel dans le même parcours (le stage et le dernier échelon n'en ont pas). */
    private static final String ECHELON_SUIVANT = "EXISTS (SELECT 1 FROM echelon ecx"
            + " JOIN classe clx ON clx.id = ecx.classe_id"
            + " JOIN classe cla ON cla.id = ec.classe_id"
            + " WHERE clx.parcours_id = cla.parcours_id"
            + " AND (clx.ordre > cla.ordre OR (clx.ordre = cla.ordre AND ecx.ordre > ec.ordre)))";

    /** L'ancienneté d'échelon est atteinte et un échelon suivant existe : un avancement est à faire. */
    public static final String AVANCEMENT = "CASE WHEN " + engagee("AVANCEMENT") + " THEN 'EN_COURS'"
            + " WHEN " + SituationCarriereRepository.DATE_ANCIENNETE_ECHELON + " <= CURRENT_DATE"
            + " AND " + ECHELON_SUIVANT + " THEN 'A_FAIRE' ELSE 'NON' END";

    /**
     * Un diplôme de l'agent relève d'une catégorie de rang plus haut que la sienne :
     * un reclassement est à faire (un reclassement ne fait que monter).
     */
    public static final String RECLASSEMENT = "CASE WHEN NOT EXISTS (SELECT 1 FROM employe_diplome edx"
            + " JOIN niveau_diplome nx ON nx.id = edx.niveau_id"
            + " JOIN categorie cx ON cx.id = nx.categorie_id"
            + " WHERE edx.employe_id = e.id AND cx.rang > c.rang) THEN 'A_JOUR'"
            + " WHEN " + engagee("RECLASSEMENT") + " THEN 'EN_COURS' ELSE 'A_FAIRE' END";
}

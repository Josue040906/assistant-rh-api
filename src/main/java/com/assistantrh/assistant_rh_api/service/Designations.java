package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.ProfilAgentAmbiguException;
import com.assistantrh.assistant_rh_api.exception.PosteAmbiguException;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Retrouve un agent ou un poste à partir de la façon dont on le nomme : un
 * matricule ou un nom complet pour un agent, un intitulé (et au besoin son
 * service) pour un poste. Aucun choix arbitraire : sans correspondance, le
 * refus le dit ; avec plusieurs, les candidats sont renvoyés pour préciser.
 */
@Service
public class Designations {

    /** Comparaison sans casse ni accents courants. */
    private static final String SANS_ACCENTS =
            "translate(lower(trim(%s)), 'àâäéèêëîïôöùûüç', 'aaaeeeeiioouuuc')";

    private final EmployeRepository employeRepository;
    private final JdbcTemplate jdbcTemplate;

    public Designations(EmployeRepository employeRepository, JdbcTemplate jdbcTemplate) {
        this.employeRepository = employeRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** L'identifiant donné, sinon l'agent désigné par son matricule ou son nom complet. */
    public Integer agent(Integer agentId, String designation) {
        if (agentId != null) {
            return agentId;
        }
        return (Integer) ligneAgent(designation).get("id");
    }

    /** L'identifiant donné, sinon le poste désigné par son intitulé, éventuellement dans un service. */
    public Long poste(Long posteId, String intitule, String service) {
        if (posteId != null) {
            return posteId;
        }
        return ((Number) lignePoste(intitule, service).get("posteId")).longValue();
    }

    /** Le poste qu'occupe aujourd'hui l'agent désigné. */
    public Long posteDuTitulaire(String designation) {
        Map<String, Object> agent = ligneAgent(designation);
        if (!(agent.get("poste_id") instanceof Number posteId)) {
            throw new IllegalArgumentException("« " + designation.trim() + " » n'occupe aucun poste actuellement.");
        }
        return posteId.longValue();
    }

    /** Ce qui identifie un poste dans une réponse : son identifiant, son intitulé et son service. */
    public Map<String, Object> descriptionPoste(Long posteId) {
        List<Map<String, Object>> lignes = jdbcTemplate.queryForList("""
                SELECT p.id AS "posteId", p.intitule AS poste, s.nom AS service
                FROM poste p LEFT JOIN service s ON s.id = p.service_id
                WHERE p.id = ?
                """, posteId);
        if (lignes.isEmpty()) {
            throw new IllegalArgumentException("Poste introuvable.");
        }
        return lignes.get(0);
    }

    private Map<String, Object> ligneAgent(String designation) {
        if (designation == null || designation.isBlank()) {
            throw new IllegalArgumentException("Indiquez l'identifiant de l'agent, son matricule ou son nom complet.");
        }
        List<Map<String, Object>> agents = employeRepository.findExactProfileMatches(designation);
        if (agents.isEmpty()) {
            throw new IllegalArgumentException("Aucun agent ne correspond exactement à « " + designation.trim()
                    + " » : vérifiez le nom complet ou donnez le matricule.");
        }
        if (agents.size() > 1) {
            throw new ProfilAgentAmbiguException(designation.trim(), agents.stream().map(agent -> {
                Map<String, Object> candidat = new LinkedHashMap<>();
                candidat.put("matricule", agent.get("matricule"));
                candidat.put("nom", agent.get("nom"));
                candidat.put("prenom", agent.get("prenom"));
                candidat.put("poste", agent.get("poste"));
                candidat.put("service", agent.get("service"));
                return candidat;
            }).toList());
        }
        return agents.get(0);
    }

    private Map<String, Object> lignePoste(String intitule, String service) {
        if (intitule == null || intitule.isBlank()) {
            throw new IllegalArgumentException("Indiquez l'identifiant du poste ou son intitulé.");
        }
        String filtreService = service == null || service.isBlank() ? "" : " AND ("
                + SANS_ACCENTS.formatted("s.nom") + " LIKE '%' || " + SANS_ACCENTS.formatted("?") + " || '%'"
                + " OR lower(s.code) = lower(trim(?)))";
        String base = """
                SELECT p.id AS "posteId", p.intitule AS poste, s.nom AS service, s.code AS code_service
                FROM poste p LEFT JOIN service s ON s.id = p.service_id
                WHERE %s
                """;
        Object[] parametresService = filtreService.isEmpty() ? new Object[0] : new Object[] {service, service};
        // D'abord l'intitulé exact, puis l'intitulé qui le contient.
        List<Map<String, Object>> postes = jdbcTemplate.queryForList(
                base.formatted(SANS_ACCENTS.formatted("p.intitule") + " = " + SANS_ACCENTS.formatted("?") + filtreService)
                        + " ORDER BY p.id",
                concat(intitule, parametresService));
        if (postes.isEmpty()) {
            postes = jdbcTemplate.queryForList(
                    base.formatted(SANS_ACCENTS.formatted("p.intitule") + " LIKE '%' || "
                            + SANS_ACCENTS.formatted("?") + " || '%'" + filtreService) + " ORDER BY p.id",
                    concat(intitule, parametresService));
        }
        String libelle = intitule.trim() + (filtreService.isEmpty() ? "" : " (" + service.trim() + ")");
        if (postes.isEmpty()) {
            throw new IllegalArgumentException("Aucun poste ne correspond à « " + libelle
                    + " » : vérifiez l'intitulé, ou listez les postes avec l'organigramme.");
        }
        if (postes.size() > 1) {
            throw new PosteAmbiguException(libelle, postes);
        }
        return postes.get(0);
    }

    private static Object[] concat(String premier, Object[] suite) {
        Object[] tous = new Object[suite.length + 1];
        tous[0] = premier;
        System.arraycopy(suite, 0, tous, 1, suite.length);
        return tous;
    }
}

package ci.volta.backend.contract;

import ci.volta.backend.model.PublicRequest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Le besoin d'un client, tel qu'il l'a saisi, pour chaque service de VOLTA.
 *
 * L'expression du besoin existe dès le dépôt, pour tous les services : location,
 * flotte, pièces, technicien, maintenance, formation, construction, achat,
 * accompagnement. Les dossiers où l'on propose quelque chose à VOLTA (un engin,
 * un catalogue, une candidature) n'expriment pas un besoin : ils n'en ont pas.
 */
public final class BesoinClient {

    private static final Set<String> SANS_BESOIN =
            Set.of("JOIN_TECHNICAL_TEAM", "OFFER_EQUIPMENT", "LIST_CATALOG", "BECOME_GOLD");
    private static final Set<String> PAS_ENCORE_DEPOSEE = Set.of("PENDING_VERIFICATION", "EXPIRED");

    /** Services rendus par des personnes : leurs conditions ne parlent pas de louer un engin. */
    private static final Set<String> PRESTATIONS =
            Set.of("MAINTAIN_EQUIPMENT", "FIND_TECHNICIAN", "TRAIN_TEAM", "BUILD_BASE_LIFE", "GROW_SALES");

    /** Libellés des réponses, dans l'ordre d'impression. « SERVICE.champ » l'emporte sur « champ ». */
    private static final Map<String, String> LIBELLES = new LinkedHashMap<>();

    static {
        String[][] l = {
                {"projectType", "Type de projet"}, {"projectTypeAutre", "Précision sur le projet"},
                {"engins", "Engins nécessaires"}, {"autresEngins", "Autres équipements"},
                {"quantites", "Quantités souhaitées"},
                {"domaine", "Domaine"}, {"domaineAutre", "Précision sur le domaine"},
                {"objectif", "Objectif de la formation"},
                {"trade", "Métier"}, {"specialty", "Spécialité"},
                {"equipmentLibre", "Machine"}, {"machineModel", "Machine"}, {"machineYear", "Année"},
                {"serialNumber", "N° de série ou de châssis"},
                {"partName", "Pièce"}, {"partReference", "Référence constructeur"},
                {"category", "Catégorie"}, {"brandModel", "Marque / modèle"},
                {"quantity", "Quantité"}, {"FIND_TECHNICIAN.quantity", "Nombre de personnes"},
                {"headcount", "Effectif"}, {"TRAIN_TEAM.headcount", "Collaborateurs à former"},
                {"niveau", "Niveau actuel"}, {"format", "Format souhaité"},
                {"duration", "Durée"}, {"duree", "Durée"},
                {"condition", "État souhaité"}, {"budget", "Budget indicatif"},
                {"deadline", "Délai souhaité"}, {"urgency", "Urgence"},
                {"maintenanceType", "Type d'intervention"}, {"hours", "Compteur horaire"},
                {"symptomes", "Constat du client"}, {"immobilise", "Machine à l'arrêt"},
                {"acces", "Accès et sécurité"},
                {"terrain", "État du terrain"}, {"besoins", "Installations attendues"},
                {"certification", "Attestation demandée"}, {"contraintes", "Contraintes"},
                {"legalName", "Raison sociale"}, {"sector", "Secteur"}, {"goals", "Objectifs"}, {"context", "Contexte"},
                {"siteLocation", "Lieu d'exécution"}, {"city", "Ville"},
                {"siteType", "Type de chantier"}, {"intendedUse", "Utilisation prévue"},
                {"needsTransport", "Transport ou livraison"}, {"constraints", "Contraintes"},
                {"description", "Description du besoin"}, {"details", "Informations complémentaires"},
        };
        for (String[] e : l) LIBELLES.put(e[0], e[1]);
    }

    private BesoinClient() {
    }

    /** Cette demande a-t-elle une expression du besoin ? Oui dès le dépôt, sans attendre la commande. */
    public static boolean existe(PublicRequest r) {
        return !SANS_BESOIN.contains(r.intent == null ? "" : r.intent) && !PAS_ENCORE_DEPOSEE.contains(r.status);
    }

    static boolean prestation(PublicRequest r) {
        return r.intent != null && PRESTATIONS.contains(r.intent);
    }

    /** La durée demandée : les anciens formulaires de formation l'écrivaient « duree ». */
    public static String duree(PublicRequest r) {
        String v = valeur(r, "duration");
        return v == null ? valeur(r, "duree") : v;
    }

    private static String valeur(PublicRequest r, String cle) {
        String v = r.payload == null ? null : r.payload.get(cle);
        return v == null || v.isBlank() ? null : v.trim();
    }

    /**
     * Les réponses du formulaire, libellées. Ni les coordonnées, ni les dates,
     * ni l'engin du catalogue : le document les porte déjà ailleurs.
     */
    public static List<ContractData.Line> lignes(PublicRequest r) {
        List<ContractData.Line> out = new ArrayList<>();
        for (Map.Entry<String, String> e : LIBELLES.entrySet()) {
            String cle = e.getKey();
            if (cle.contains(".")) continue;
            String v = valeur(r, cle);
            if (v == null) continue;
            if (cle.equals("duree") && valeur(r, "duration") != null) continue;
            if ((cle.equals("siteLocation") || cle.equals("city")) && v.equalsIgnoreCase(r.location == null ? "" : r.location.trim())) continue;
            v = switch (v.toLowerCase()) {
                case "oui", "true" -> "Oui";
                case "non", "false" -> "Non";
                default -> v.replaceAll("\\s*;\\s*", ", ");
            };
            if (cle.equals("hours") && v.matches("\\d+")) v += " h";
            out.add(new ContractData.Line(LIBELLES.getOrDefault(r.intent + "." + cle, e.getValue()), v));
        }
        return out;
    }
}

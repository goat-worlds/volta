package ci.volta.backend.service;

import ci.volta.backend.domain.AnomalyWorkflow;
import ci.volta.backend.domain.EquipmentWorkflow;
import ci.volta.backend.domain.QualificationRules;
import ci.volta.backend.domain.QuoteValidation;
import ci.volta.backend.domain.QuoteWorkflow;
import ci.volta.backend.domain.RentalWorkflow;
import ci.volta.backend.model.Anomaly;
import ci.volta.backend.model.ChecklistItem;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Inspection;
import ci.volta.backend.model.Notification;
import ci.volta.backend.model.Quote;
import ci.volta.backend.model.QuoteRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.Report;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.AnomalyRepository;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.InspectionRepository;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.QuoteRepository;
import ci.volta.backend.repository.QuoteRequestRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.ReportRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
public class VoltaService {

    public static final List<ChecklistItem> CHECKLIST_TEMPLATE = List.of(
            new ChecklistItem("MÉCANIQUE", "Moteur", null, ""),
            new ChecklistItem("MÉCANIQUE", "Transmission", null, ""),
            new ChecklistItem("MÉCANIQUE", "Hydraulique", null, ""),
            new ChecklistItem("MÉCANIQUE", "Freinage", null, ""),
            new ChecklistItem("MÉCANIQUE", "Direction", null, ""),
            new ChecklistItem("MÉCANIQUE", "Pneus / chenilles", null, ""),
            new ChecklistItem("ÉQUIPEMENT", "Godet", null, ""),
            new ChecklistItem("ÉQUIPEMENT", "Bras", null, ""),
            new ChecklistItem("ÉQUIPEMENT", "Accessoires", null, ""),
            new ChecklistItem("ÉQUIPEMENT", "Équipements spécifiques", null, ""),
            new ChecklistItem("SÉCURITÉ", "Dispositifs de sécurité", null, ""),
            new ChecklistItem("SÉCURITÉ", "Éclairage", null, ""),
            new ChecklistItem("SÉCURITÉ", "Signalisation", null, ""),
            new ChecklistItem("SÉCURITÉ", "Équipements obligatoires", null, ""),
            new ChecklistItem("ÉTAT GÉNÉRAL", "Carrosserie", null, ""),
            new ChecklistItem("ÉTAT GÉNÉRAL", "Corrosion", null, ""),
            new ChecklistItem("ÉTAT GÉNÉRAL", "Usure", null, ""),
            new ChecklistItem("ÉTAT GÉNÉRAL", "Fonctionnement général", null, ""),
            /*
             * Ce qui décide si la machine peut servir ailleurs, et vite.
             *
             * La grille ne regardait que l'engin à l'arrêt : son moteur, ses
             * organes, sa carrosserie. Or un chantier ne demande pas seulement
             * « cette pelle est-elle saine » mais « peut-elle venir chez moi, et
             * quand ». Une machine impeccable bloquée à la frontière faute de
             * certificat, ou dont le détenteur n'a personne à envoyer, ne répond
             * pas au besoin — et rien dans le rapport ne le disait.
             *
             * Le délai se note en observation : c'est une durée, pas un verdict,
             * et le forcer dans « conforme / non conforme » perdrait le chiffre
             * que l'administration doit confronter au délai annoncé.
             */
            new ChecklistItem("MOBILITÉ & INTERVENTION", "Certificat de déplacement entre pays", null, ""),
            new ChecklistItem("MOBILITÉ & INTERVENTION", "Équipe mobile du détenteur", null, ""),
            new ChecklistItem("MOBILITÉ & INTERVENTION", "Délai d'intervention constaté", null, ""));

    private final EquipmentRepository equipmentRepository;
    private final CompanyContractService contracts;
    private final InspectionRepository inspectionRepository;
    private final ReportRepository reportRepository;
    private final RentalRequestRepository rentalRequestRepository;
    private final NotificationRepository notificationRepository;
    private final QuoteRequestRepository quoteRequestRepository;
    private final QuoteRepository quoteRepository;
    private final WebhookService webhookService;
    private final AnomalyRepository anomalyRepository;
    private final ReferenceService references;
    private final AuditService audit;

    /** Seul statut visible au catalogue public. */
    public static final String STATUS_PUBLISHED = "PUBLISHED";

    private final UserRepository userRepository;
    private final CurrentUser currentUser;

    public VoltaService(
            EquipmentRepository equipmentRepository,
            InspectionRepository inspectionRepository,
            ReportRepository reportRepository,
            RentalRequestRepository rentalRequestRepository,
            NotificationRepository notificationRepository,
            QuoteRequestRepository quoteRequestRepository,
            QuoteRepository quoteRepository,
            WebhookService webhookService,
            AnomalyRepository anomalyRepository,
            ReferenceService references,
            AuditService audit,
            UserRepository userRepository,
            CompanyContractService contracts,
            CurrentUser currentUser) {
        this.anomalyRepository = anomalyRepository;
        this.references = references;
        this.audit = audit;
        this.equipmentRepository = equipmentRepository;
        this.inspectionRepository = inspectionRepository;
        this.reportRepository = reportRepository;
        this.rentalRequestRepository = rentalRequestRepository;
        this.notificationRepository = notificationRepository;
        this.quoteRequestRepository = quoteRequestRepository;
        this.quoteRepository = quoteRepository;
        this.webhookService = webhookService;
        this.userRepository = userRepository;
        this.contracts = contracts;
        this.currentUser = currentUser;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ci.volta.backend.messaging.TransactionEmails emails;

    /** Le technicien apprend que son compte existe. Le mot de passe ne voyage jamais par e-mail. */
    static void bienvenueTechnicien(ci.volta.backend.messaging.TransactionEmails emails, UserAccount u) {
        emails.toUser("account.technical", u, "Votre compte technicien est ouvert", "Votre compte technicien est ouvert",
                "VOLTA vous a ouvert un compte pour vérifier des engins. Connectez-vous avec cette adresse et le mot de passe "
                        + "remis par VOLTA. Si vous ne l'avez pas, choisissez « Mot de passe oublié ».",
                Map.of("Identifiant", u.email), "Me connecter", "/connexion");
    }

    private void missionParEmail(Inspection i, Equipment eq, UserAccount tech) {
        if (emails == null) return;
        Map<String, String> lignes = new java.util.LinkedHashMap<>();
        lignes.put("Mission", i.reference);
        lignes.put("Engin", eq.name);
        lignes.put("Lieu", eq.location);
        emails.toUser("inspection.assigned", tech, "Vérification " + i.reference + " à réaliser", "Nouvelle vérification",
                "VOLTA vous confie la vérification d'un engin.", lignes, "Ouvrir la mission", "/technical/missions");
    }

    private static String today() {
        return LocalDate.now().toString();
    }

    private static String newId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private void notify(String role, String message) {
        notificationRepository.save(new Notification(newId("n"), role, message, today(), false));
    }

    /**
     * Une notification adressée à UNE personne.
     *
     * Diffusées au rôle, les notifications de fournisseur et de client se
     * lisaient chez tous les comptes du même rôle : chaque loueur voyait les
     * réservations, devis et refus des autres, et chaque client les
     * confirmations d'autrui. Sans destinataire connu (dépôt anonyme), rien
     * n'est écrit plutôt que d'informer tout le monde.
     */
    private void notifyUser(String userId, String role, String message) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        notificationRepository.save(Notification.forUser(newId("n"), userId, role, message, today()));
    }

    /** La même nouvelle par e-mail, quand aucun e-mail dédié ne la porte déjà. */
    private void ecrire(String userId, String message, String path) {
        if (emails == null || userId == null || userId.isBlank()) return;
        emails.notice(userRepository.findById(userId).orElse(null), message, path);
    }

    private void ecrireEquipe(String message, String path) {
        if (emails != null) emails.team(message, path);
    }

    private void emit(String event, Equipment eq) {
        webhookService.dispatch(event, Map.of(
                "equipmentId", eq.id,
                "name", eq.name,
                "status", eq.status,
                "level", eq.level == null ? "" : eq.level,
                "supplierId", eq.supplierId == null ? "" : eq.supplierId));
    }

    private Equipment getEquipment(String id) {
        return equipmentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment not found: " + id));
    }

    private Inspection getInspection(String id) {
        return inspectionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inspection not found: " + id));
    }

    /**
     * Équipements visibles par l'appelant.
     *
     * Le catalogue public ne montre que les équipements publiés : un matériel en
     * DRAFT ou SUBMITTED n'a été ni inspecté ni classé, et l'exposer
     * contredirait la promesse d'équipements vérifiés.
     *
     * Un fournisseur voit en plus les siens, quel que soit leur statut — il doit
     * pouvoir suivre ce qui est en cours de vérification. L'administrateur et
     * l'équipe technique voient tout, c'est leur métier.
     */
    @Transactional(readOnly = true)
    public List<Equipment> listVisibleEquipment() {
        String role;
        String userId;
        try {
            role = currentUser.role();
            userId = currentUser.requireId();
        } catch (RuntimeException notAuthenticated) {
            // Visiteur non identifié : catalogue public seulement.
            return equipmentRepository.findByStatus(STATUS_PUBLISHED);
        }

        if (CurrentUser.ROLE_ADMIN.equals(role) || CurrentUser.ROLE_TECHNICAL.equals(role)) {
            return equipmentRepository.findAll();
        }

        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            List<Equipment> visible = new java.util.ArrayList<>(
                    equipmentRepository.findByStatus(STATUS_PUBLISHED));
            equipmentRepository.findBySupplierId(userId).stream()
                    .filter(eq -> !STATUS_PUBLISHED.equals(eq.status))
                    .forEach(visible::add);
            return visible;
        }

        return equipmentRepository.findByStatus(STATUS_PUBLISHED);
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Listes cadrées sur l'appelant
    //
    //  Ces endpoints renvoyaient tous un findAll(). L'écran paraissait juste
    //  parce que le frontend filtrait à l'affichage, mais la réponse HTTP
    //  contenait les données de tout le monde : un fournisseur recevait les
    //  coordonnées de chaque client, un technicien les missions des autres
    //  équipes. Le filtre appartient au serveur — lui seul sait qui appelle.
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Utilisateur tel qu'il peut être montré à l'appelant.
     *
     * L'annuaire est nécessaire à l'application : le client a besoin du nom du
     * loueur, l'administrateur du nom de l'équipe à qui il assigne. Les
     * coordonnées, elles, ne regardent que l'administration — elles arrivent
     * vides pour les autres plutôt que d'être omises, afin que le contrat de
     * l'API reste le même pour tous.
     */
    public record UserView(String id, String name, String role, String company,
                           String city, String email, String phone,
                           /* Suspension : rendue à la seule administration, nulle sinon. */
                           String suspendedAt) {
    }

    /**
     * Ce que l'annuaire laisse voir d'un compte.
     *
     * <h2>Deux rideaux, pas un</h2>
     *
     * Les coordonnées — adresse, téléphone — étaient déjà retirées. Le nom et
     * la raison sociale, eux, étaient servis à tout le monde : un client lisait
     * le nom du loueur sur son devis, un fournisseur celui du client sur sa
     * demande. Les deux pouvaient se rappeler en dehors de la plateforme, et
     * c'est exactement ce que VOLTA ne peut pas garantir.
     *
     * VOLTA est l'intermédiaire et se porte garante de la satisfaction, de
     * l'avancement du chantier et de la disponibilité des machines. Elle ne le
     * peut que sur ce qui passe par elle : les deux parties ne se voient donc
     * pas, et chacune a VOLTA en face.
     *
     * <h2>Ce qui reste ouvert</h2>
     *
     * Son propre compte, toujours. L'administration, qui arbitre et doit voir
     * les deux côtés. L'équipe technique voit les clients, chez qui elle
     * intervient — mais plus les fournisseurs : elle inspecte la machine, pas
     * son propriétaire, et c'est l'administration qui organise la visite. Un
     * technicien qui connaît le loueur peut lui proposer ses services en
     * direct ; le nom ne sort donc pas du serveur, plutôt que d'être caché à
     * l'écran et lisible dans la réponse.
     *
     * <h2>Pourquoi le masque est un libellé et non un vide</h2>
     *
     * Une chaîne vide donnerait des écrans troués, et chaque page devrait
     * inventer son propre repli. « Partenaire VOLTA » dit ce qu'il y a à
     * savoir : il y a quelqu'un en face, et c'est VOLTA qui en répond.
     */
    private static final String MASQUE_FOURNISSEUR = "Partenaire VOLTA";
    private static final String MASQUE_CLIENT = "Client VOLTA";

    private static UserView view(UserAccount u, boolean withContact, boolean withIdentity) {
        if (withIdentity) {
            return new UserView(u.id, u.name, u.role, u.company, u.city,
                    withContact ? u.email : "", withContact ? u.phone : "",
                    withContact ? u.suspendedAt : null);
        }
        String masque = CurrentUser.ROLE_SUPPLIER.equalsIgnoreCase(u.role)
                ? MASQUE_FOURNISSEUR : MASQUE_CLIENT;
        return new UserView(u.id, masque, u.role, masque, "", "", "", null);
    }

    /**
     * Vrai si l'appelant a le droit de savoir qui est ce compte.
     *
     * Écrit en liste d'exceptions plutôt qu'en liste d'autorisations : on
     * nomme les cas où l'identité se montre, et tout le reste est
     * masqué. Dans l'autre sens, un rôle ajouté demain verrait tout sans que
     * personne n'ait rien décidé.
     */
    private boolean peutVoirIdentite(UserAccount u) {
        if (isAdmin()) {
            return true;
        }
        String moi = currentUser.optional().map(x -> x.id).orElse(null);
        if (moi != null && moi.equals(u.id)) {
            return true;
        }
        return CurrentUser.ROLE_TECHNICAL.equalsIgnoreCase(currentUser.role())
                && !CurrentUser.ROLE_SUPPLIER.equalsIgnoreCase(u.role);
    }

    @Transactional(readOnly = true)
    public List<UserView> listVisibleUsers() {
        boolean admin = isAdmin();
        return userRepository.findAll().stream()
                .map(u -> view(u, admin, peutVoirIdentite(u)))
                .toList();
    }

    @Transactional(readOnly = true)
    public UserView getVisibleUser(String id) {
        UserAccount u = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilisateur introuvable : " + id));
        // On voit ses propres coordonnées, et l'administration voit celles de
        // tous : un utilisateur doit pouvoir relire sa propre fiche.
        boolean withContact = isAdmin() || id.equals(currentUser.requireId());
        return view(u, withContact, peutVoirIdentite(u));
    }

    /** Champs modifiables d'un compte. Le mot de passe suit un autre chemin. */
    public record UserInput(String name, String email, String phone, String role,
                            String company, String city, String password) {
    }

    /**
     * Crée un compte depuis l'administration.
     *
     * C'est le seul endroit d'où sort un ADMIN : l'inscription publique ne
     * permet que CLIENT, SUPPLIER et TECHNICAL.
     */
    public UserView createUser(UserInput input, AuthService authService) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);

        if (input.name() == null || input.name().isBlank()
                || input.email() == null || input.email().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom et email sont requis");
        }
        String role = input.role() == null || input.role().isBlank()
                ? CurrentUser.ROLE_CLIENT : input.role().trim().toUpperCase();
        if (!ASSIGNABLE_ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle inconnu : " + role);
        }
        if (userRepository.findByEmailIgnoreCase(input.email()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un compte existe déjà avec cet email");
        }
        // La même règle que l'inscription : un compte créé par VOLTA n'a pas à
        // être plus fragile qu'un compte ouvert en ligne.
        ci.volta.backend.account.PasswordPolicy.require(input.password(), input.name(), input.email());

        UserAccount u = new UserAccount();
        u.id = newId("u");
        u.name = input.name().trim();
        u.email = input.email().trim();
        setPhone(u, input.phone());
        u.role = role;
        u.company = input.company() == null ? "" : input.company().trim();
        u.city = input.city() == null ? "" : input.city().trim();
        u.passwordHash = authService.encodePassword(input.password());
        // Créé par un administrateur : l'adresse est tenue pour vérifiée.
        u.emailVerifiedAt = java.time.Instant.now();
        u = userRepository.save(u);
        audit.record("USER_CREATED", "USER", u.id, u.email, "Rôle : " + u.role);
        if (CurrentUser.ROLE_TECHNICAL.equals(role) && emails != null) bienvenueTechnicien(emails, u);
        else if (emails != null) emails.toUser("account.opened", u, "Votre compte est ouvert", "Votre compte est ouvert",
                "VOLTA vous a ouvert un compte. Connectez-vous avec cette adresse et le mot de passe remis par VOLTA. "
                        + "Si vous ne l'avez pas, choisissez « Mot de passe oublié ».",
                Map.of("Identifiant", u.email), "Me connecter", "/connexion");
        return view(u, true, true);
    }

    /** Rôles qu'un administrateur peut attribuer, celui d'administrateur inclus. */
    private static final Set<String> ASSIGNABLE_ROLES = Set.of(
            CurrentUser.ROLE_CLIENT, CurrentUser.ROLE_SUPPLIER,
            CurrentUser.ROLE_TECHNICAL, CurrentUser.ROLE_ADMIN);

    /**
     * Met à jour un compte.
     *
     * Chacun corrige sa propre fiche ; seul l'administrateur touche au rôle,
     * qui décide de ce qu'on a le droit de faire.
     */
    public UserView updateUser(String id, UserInput input) {
        UserAccount me = currentUser.require();
        boolean admin = CurrentUser.ROLE_ADMIN.equalsIgnoreCase(me.role);
        if (!admin && !me.id.equals(id)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Vous ne pouvez modifier que votre propre compte");
        }

        UserAccount u = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilisateur introuvable : " + id));

        if (input.name() != null && !input.name().isBlank()) u.name = input.name().trim();
        if (input.phone() != null) setPhone(u, input.phone());
        if (input.company() != null) u.company = input.company().trim();
        if (input.city() != null) u.city = input.city().trim();

        if (input.email() != null && !input.email().isBlank()
                && !input.email().equalsIgnoreCase(u.email)) {
            userRepository.findByEmailIgnoreCase(input.email()).ifPresent(other -> {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cet email est déjà utilisé");
            });
            u.email = input.email().trim();
        }

        if (input.role() != null && !input.role().isBlank()) {
            String role = input.role().trim().toUpperCase();
            if (!admin) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Seule l'administration peut changer un rôle");
            }
            if (!ASSIGNABLE_ROLES.contains(role)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle inconnu : " + role);
            }
            if (!role.equalsIgnoreCase(u.role) && me.id.equals(id)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Vous ne pouvez pas changer votre propre rôle");
            }
            if (!role.equalsIgnoreCase(u.role) && CurrentUser.ROLE_TECHNICAL.equalsIgnoreCase(u.role)
                    && inspectionRepository.countByTechnicalTeamIdAndStatusIn(u.id, OUVERTES) > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Ce technicien a des vérifications en cours : confiez-les d'abord à un autre");
            }
            if (!role.equalsIgnoreCase(u.role)) {
                audit.record("USER_ROLE_CHANGED", "USER", u.id, u.email, u.role + " vers " + role);
            }
            u.role = role;
        }

        return view(userRepository.save(u), true, true);
    }

    /**
     * Pose le numéro et sa clé de connexion.
     *
     * La clé n'était tenue qu'à l'inscription : un compte créé ou corrigé par
     * l'administration ne pouvait pas se connecter avec son numéro.
     */
    private void setPhone(UserAccount u, String phone) {
        String saisi = phone == null ? "" : phone.trim();
        String cle = ci.volta.backend.domain.PhoneKey.of(saisi);
        if (cle != null) {
            userRepository.findByPhoneKey(cle).filter(autre -> !autre.id.equals(u.id)).ifPresent(autre -> {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce numéro est déjà utilisé");
            });
        }
        u.phone = saisi;
        u.phoneKey = cle;
    }

    /** Identifiants des engins du fournisseur connecté. */
    private Set<String> ownEquipmentIds(String supplierId) {
        return equipmentRepository.findBySupplierId(supplierId).stream()
                .map(eq -> eq.id)
                .collect(java.util.stream.Collectors.toSet());
    }

    private boolean isAdmin() {
        try {
            return CurrentUser.ROLE_ADMIN.equals(currentUser.role());
        } catch (RuntimeException notAuthenticated) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public List<Inspection> listVisibleInspections() {
        String role = currentUser.role();
        String userId = currentUser.requireId();

        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return inspectionRepository.findAll();
        }
        if (CurrentUser.ROLE_TECHNICAL.equals(role)) {
            return inspectionRepository.findAll().stream()
                    .filter(i -> userId.equals(i.technicalTeamId))
                    .toList();
        }
        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            // Le fournisseur suit la vérification de son propre matériel : il
            // voit l'inspection, sans avoir à connaître les autres dossiers.
            Set<String> mine = ownEquipmentIds(userId);
            return inspectionRepository.findAll().stream()
                    .filter(i -> mine.contains(i.equipmentId))
                    .toList();
        }
        // Le client loue un engin déjà vérifié ; le détail de l'inspection ne
        // fait pas partie de ce qu'il consulte.
        return List.of();
    }

    @Transactional(readOnly = true)
    public List<Report> listVisibleReports() {
        String role = currentUser.role();
        String userId = currentUser.requireId();

        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return reportRepository.findAll();
        }
        if (CurrentUser.ROLE_TECHNICAL.equals(role)) {
            Set<String> myInspections = inspectionRepository.findAll().stream()
                    .filter(i -> userId.equals(i.technicalTeamId))
                    .map(i -> i.id)
                    .collect(java.util.stream.Collectors.toSet());
            return reportRepository.findAll().stream()
                    .filter(r -> myInspections.contains(r.inspectionId))
                    .toList();
        }
        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            Set<String> mine = ownEquipmentIds(userId);
            return reportRepository.findAll().stream()
                    .filter(r -> mine.contains(r.equipmentId))
                    .toList();
        }
        return List.of();
    }

    @Transactional(readOnly = true)
    public List<RentalRequest> listVisibleRentalRequests() {
        String role = currentUser.role();
        UserAccount me = currentUser.require();

        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return rentalRequestRepository.findAll();
        }
        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            return rentalRequestRepository.findAll().stream()
                    .filter(r -> me.id.equals(r.supplierId))
                    .map(VoltaService::hideClientContactUntilAccepted)
                    .toList();
        }
        if (CurrentUser.ROLE_CLIENT.equals(role)) {
            // Rattachement par identifiant quand il est connu ; les demandes
            // antérieures n'en portent pas et restent rattachées par l'email.
            String email = me.email == null ? "" : me.email;
            return rentalRequestRepository.findAll().stream()
                    .filter(r -> me.id.equals(r.clientId)
                            || ((r.clientId == null || r.clientId.isBlank())
                                    && email.equalsIgnoreCase(r.clientEmail)))
                    .toList();
        }
        return List.of();
    }

    /**
     * Copie d'une réservation sans les coordonnées du client, tant que le
     * fournisseur ne s'est pas engagé.
     *
     * Le fournisseur recevait le téléphone et l'email dès la première demande :
     * il pouvait appeler et traiter hors plateforme sans jamais accepter, et
     * VOLTA n'apparaissait plus que comme un annuaire.
     *
     * Le masque tombait ensuite, à l'acceptation. Il ne tombe plus : VOLTA est
     * l'intermédiaire et se porte garante de la prestation, ce qu'elle ne peut
     * faire que sur ce qui passe par elle. Deux parties qui ont le numéro l'une
     * de l'autre traitent dehors au premier désaccord — et la garantie tombe
     * avec le dossier qu'elle ne voit plus.
     *
     * Ce dont le fournisseur a besoin pour travailler reste : l'engin, les
     * dates, le lieu, l'opérateur, le transport. La coordination passe par
     * VOLTA, dont le numéro est sur chaque écran.
     *
     * Une copie, jamais l'entité : effacer les champs sur un objet géré par JPA
     * les effacerait en base au prochain flush.
     */
    private static RentalRequest hideClientContactUntilAccepted(RentalRequest source) {
        RentalRequest masked = new RentalRequest();
        masked.id = source.id;
        masked.reference = source.reference;
        masked.equipmentId = source.equipmentId;
        masked.supplierId = source.supplierId;
        masked.startDate = source.startDate;
        masked.endDate = source.endDate;
        masked.location = source.location;
        masked.withOperator = source.withOperator;
        masked.transport = source.transport;
        masked.comment = source.comment;
        // L'identité ne sort pas de la plateforme : le fournisseur sait qu'il y
        // a un client, pas lequel.
        masked.clientName = MASQUE_CLIENT;
        masked.clientPhone = null;
        masked.clientEmail = null;
        masked.status = source.status;
        masked.createdAt = source.createdAt;
        masked.clientId = source.clientId;
        masked.adminNote = source.adminNote;
        masked.updatedAt = source.updatedAt;
        return masked;
    }

    @Transactional(readOnly = true)
    public List<Notification> listVisibleNotifications() {
        String role = currentUser.role();
        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return notificationRepository.findAll();
        }
        // Ce qui est adressé nommément à la personne, plus ce qui est diffusé
        // à son métier. Une notification destinée à un autre compte du même
        // rôle n'est jamais servie : avant, tout fournisseur lisait les
        // réservations et les devis de ses confrères.
        return notificationRepository.findVisibleFor(currentUser.requireId(), role);
    }

    @Transactional(readOnly = true)
    public List<QuoteRequest> listVisibleQuoteRequests() {
        String role = currentUser.role();
        String userId = currentUser.requireId();

        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return quoteRequestRepository.findAll();
        }
        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            return onlyValidatedForSupplier(quoteRequestRepository.findBySupplierId(userId));
        }
        if (CurrentUser.ROLE_CLIENT.equals(role)) {
            return quoteRequestRepository.findByClientId(userId);
        }
        return List.of();
    }

    /**
     * Ce qu'un fournisseur a le droit de voir : les demandes que VOLTA lui a
     * transmises. Une demande en attente de validation, ou refusée avant
     * transmission, n'existe pas pour lui — ni dans sa liste, ni au détail.
     */
    private static List<QuoteRequest> onlyValidatedForSupplier(List<QuoteRequest> requests) {
        return requests.stream()
                .filter(r -> QuoteWorkflow.visibleToSupplier(r.status))
                .map(VoltaService::hideQuoteClientContact)
                .toList();
    }

    /**
     * Copie d'une demande de devis sans le téléphone ni l'email du client.
     *
     * Le fournisseur chiffre une prestation : il lui faut l'engin, la période,
     * la quantité et le besoin exprimé, pas de quoi appeler directement. VOLTA
     * garde la main sur la mise en relation jusqu'à ce que le client accepte
     * le devis — la réservation qui en naît lui ouvre alors les coordonnées.
     *
     * Une copie, jamais l'entité : effacer les champs sur un objet géré par JPA
     * les effacerait en base au prochain flush.
     */
    private static QuoteRequest hideQuoteClientContact(QuoteRequest source) {
        QuoteRequest masked = new QuoteRequest();
        masked.id = source.id;
        masked.equipmentId = source.equipmentId;
        masked.clientId = source.clientId;
        masked.supplierId = source.supplierId;
        masked.status = source.status;
        masked.message = source.message;
        masked.quantity = source.quantity;
        masked.startDate = source.startDate;
        masked.endDate = source.endDate;
        masked.clientName = MASQUE_CLIENT;
        masked.clientPhone = null;
        masked.clientEmail = null;
        masked.createdAt = source.createdAt;
        return masked;
    }

    @Transactional(readOnly = true)
    public List<Quote> listVisibleQuotes() {
        String role = currentUser.role();
        String userId = currentUser.requireId();

        if (CurrentUser.ROLE_ADMIN.equals(role)) {
            return quoteRepository.findAll();
        }
        if (CurrentUser.ROLE_SUPPLIER.equals(role)) {
            return quoteRepository.findBySupplierId(userId);
        }
        if (CurrentUser.ROLE_CLIENT.equals(role)) {
            // Les offres reçues par le client : celles qui répondent à ses
            // propres demandes, quel que soit le fournisseur qui les émet.
            Set<String> myRequests = quoteRequestRepository.findByClientId(userId).stream()
                    .map(r -> r.id)
                    .collect(java.util.stream.Collectors.toSet());
            return quoteRepository.findAll().stream()
                    .filter(q -> myRequests.contains(q.quoteRequestId))
                    .toList();
        }
        return List.of();
    }

    /**
     * Enregistre un équipement au nom du fournisseur authentifié.
     *
     * Le supplierId présent dans le corps de la requête est écrasé : le laisser
     * passer permettait d'inscrire un équipement au catalogue d'un concurrent.
     * Seul l'administrateur peut désigner un autre fournisseur.
     */
    /**
     * Le plancher de prix d'un engin.
     *
     * <h2>Deux bornes, une seule publique</h2>
     *
     * {@code pricePerDay} est la première proposition : ce que le client voit
     * sur la fiche et ce sur quoi il demande un devis. Le plancher est l'autre
     * borne — le prix sous lequel le fournisseur ne descend pas, qu'il fixe en
     * confiant sa machine à l'inspection.
     *
     * <h2>Pourquoi une route à part</h2>
     *
     * Le champ est marqué {@code @JsonIgnore} : il ne part avec aucune fiche,
     * aucune liste, aucun catalogue. C'est le seul réglage qui résiste à un
     * écran ajouté demain sans y penser — masquer au cas par cas finit
     * toujours par oublier un cas, et celui-là donnerait au client la marge de
     * négociation de VOLTA.
     *
     * Le lire demande donc de le demander, et de prouver qu'on en a le droit :
     * le fournisseur sur sa propre machine, l'administration partout.
     */
    public Long getPriceFloor(String equipmentId) {
        Equipment e = requireEquipment(equipmentId);
        currentUser.requireOwnership(e.supplierId, "cet engin");
        return e.priceFloor;
    }

    public Equipment setPriceFloor(String equipmentId, Long amount) {
        Equipment e = requireEquipment(equipmentId);
        currentUser.requireOwnership(e.supplierId, "cet engin");
        if (amount != null && amount <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix plancher doit être supérieur à zéro, ou vide s'il n'y en a pas.");
        }
        if (amount != null && e.pricePerDay > 0 && amount > e.pricePerDay) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix plancher ne peut pas dépasser le prix affiché.");
        }
        e.priceFloor = amount;
        e = equipmentRepository.save(e);
        audit.record("EQUIPMENT_PRICE_FLOOR", "EQUIPMENT", e.id, e.reference,
                amount == null ? "retiré" : String.valueOf(amount));
        return e;
    }

    /**
     * Le fournisseur met son engin à louer, ou l'en retire.
     *
     * Une offre commerciale et non une étape du circuit : elle se bascule à
     * tout moment, sans repasser par la vérification.
     */
    public Equipment setForRent(String equipmentId, boolean forRent) {
        Equipment e = requireEquipment(equipmentId);
        currentUser.requireOwnership(e.supplierId, "cet engin");
        e.forRent = forRent;
        e = equipmentRepository.save(e);
        audit.record(forRent ? "EQUIPMENT_FOR_RENT" : "EQUIPMENT_NOT_FOR_RENT", "EQUIPMENT", e.id, e.reference,
                forRent ? "mis à louer" : "retiré de la location");
        return e;
    }

    private Equipment requireEquipment(String id) {
        return equipmentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Engin introuvable : " + id));
    }

    /**
     * Au bout de combien de manquements l'engin quitte le catalogue.
     *
     * Trois, parce qu'un oubli se comprend, qu'une relance se tolère, et qu'au
     * troisième ce n'est plus un accident. Le chiffre est dit au fournisseur
     * dans le contrat qu'il signe : une sanction qu'on découvre en la
     * recevant n'en est pas une, c'est une surprise.
     */
    public static final int MANQUEMENTS_AVANT_RETRAIT = 3;

    /**
     * VOLTA constate qu'un engin annoncé disponible ne l'était pas.
     *
     * <h2>Pourquoi cela compte</h2>
     *
     * Une disponibilité affichée est une promesse : c'est sur elle que VOLTA
     * engage un marché auprès d'un client, et c'est elle qui s'effondre quand
     * la machine n'est pas là. Le fournisseur perd une location ; VOLTA perd
     * la confiance du client, qu'elle ne récupère pas en expliquant que ce
     * n'était pas sa machine.
     *
     * <h2>Ce qui se passe au troisième</h2>
     *
     * L'engin quitte le catalogue. Le fournisseur garde son compte et sa
     * fiche — il peut corriger et resoumettre — mais sa machine ne s'affiche
     * plus tant qu'elle n'a pas repassé le circuit. On retire l'engin, pas le
     * fournisseur : une machine mal suivie ne condamne pas un parc entier.
     *
     * Le compteur ne se remet pas à zéro tout seul. Le remettre à chaque
     * publication permettrait d'absorber un manquement en dépubliant une
     * journée.
     */
    public Equipment reportUnavailability(String equipmentId, String motif) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Equipment eq = requireEquipment(equipmentId);

        eq.unavailabilityStrikes = eq.unavailabilityStrikes + 1;
        eq.available = false;

        boolean retire = eq.unavailabilityStrikes >= MANQUEMENTS_AVANT_RETRAIT
                && EquipmentWorkflow.PUBLISHED.equals(eq.status);
        if (retire) {
            eq.status = EquipmentWorkflow.UNPUBLISHED;
        }
        eq = equipmentRepository.save(eq);

        String raison = motif == null ? "" : motif.trim();
        String detail = eq.unavailabilityStrikes + "/" + MANQUEMENTS_AVANT_RETRAIT
                + (raison.isEmpty() ? "" : " — " + raison);
        notifyUser(eq.supplierId, CurrentUser.ROLE_SUPPLIER, retire
                ? eq.name + " est retiré du catalogue après " + MANQUEMENTS_AVANT_RETRAIT
                        + " manquements de disponibilité."
                : eq.name + " : disponibilité non tenue (" + detail + ").");
        ecrire(eq.supplierId, retire
                ? eq.name + " est retiré du catalogue après " + MANQUEMENTS_AVANT_RETRAIT
                        + " manquements de disponibilité."
                : eq.name + " : disponibilité non tenue (" + detail + ").", "/supplier/equipment");
        audit.record(retire ? "EQUIPMENT_WITHDRAWN_UNAVAILABILITY" : "EQUIPMENT_UNAVAILABILITY",
                "EQUIPMENT", eq.id, eq.reference, detail);
        return eq;
    }

    public Equipment addEquipment(Equipment equipment) {
        if (!currentUser.isAdmin() || equipment.supplierId == null || equipment.supplierId.isBlank()) {
            equipment.supplierId = currentUser.requireId();
        }
        checkRequiredFields(equipment);
        equipment.id = newId("eq");
        equipment.reference = references.next(ReferenceService.EQUIPMENT);
        equipment.status = "DRAFT";
        equipment.level = null;
        equipment.adminQualified = null;
        equipment.createdAt = today();
        equipment = equipmentRepository.save(equipment);
        audit.record("EQUIPMENT_CREATED", "EQUIPMENT", equipment.id, equipment.reference, equipment.name);
        return equipment;
    }

    /**
     * Les champs sans lesquels une fiche n'entre pas.
     *
     * Le formulaire les exige déjà, mais une règle posée dans le navigateur ne
     * protège de rien : un appel direct à l'API la contourne. Chaque message dit
     * quel champ manque, pour que l'écran puisse le montrer tel quel.
     */
    static void checkRequiredFields(Equipment equipment) {
        if (equipment.name == null || equipment.name.isBlank()
                || equipment.categoryId == null || equipment.categoryId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le nom et la catégorie de l'équipement sont requis");
        }
        if (equipment.hours == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le compteur (heures) est obligatoire");
        }
        if (equipment.hours < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le compteur (heures) ne peut pas être négatif");
        }
        if (equipment.pricePerDay <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix affiché est obligatoire et doit être supérieur à zéro");
        }
        if (equipment.location == null || equipment.location.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La localisation de l'engin est obligatoire");
        }
    }

    /** Statuts où la fiche est entre les mains de son fournisseur. */
    private static final Set<String> MODIFIABLE_PAR_FOURNISSEUR = Set.of(
            EquipmentWorkflow.DRAFT, EquipmentWorkflow.CORRECTIONS_REQUESTED, EquipmentWorkflow.REJECTED);

    /**
     * Corrige la fiche d'un engin.
     *
     * VOLTA pouvait demander des corrections que personne ne pouvait faire : il
     * n'existait aucun moyen de modifier une fiche, seulement de la resoumettre
     * à l'identique. Le fournisseur corrige tant que le dossier est chez lui ;
     * l'administration corrige à tout moment. Statut, niveau, référence et
     * propriétaire ne passent jamais par ici.
     */
    public Equipment updateEquipment(String id, Equipment in) {
        Equipment eq = getEquipment(id);
        currentUser.requireOwnership(eq.supplierId, "cet équipement");
        if (!currentUser.isAdmin() && !MODIFIABLE_PAR_FOURNISSEUR.contains(eq.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet engin est en cours de traitement chez VOLTA : il ne se modifie plus à cette étape");
        }
        checkRequiredFields(in);
        if (eq.priceFloor != null && eq.priceFloor > in.pricePerDay) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix affiché ne peut pas être inférieur au prix minimum enregistré");
        }
        eq.name = in.name.trim();
        eq.categoryId = in.categoryId;
        eq.brand = in.brand;
        eq.model = in.model;
        eq.year = in.year;
        eq.hours = in.hours;
        eq.location = in.location.trim();
        eq.pricePerDay = in.pricePerDay;
        eq.available = in.available;
        eq.withOperator = in.withOperator;
        eq.description = in.description;
        eq.declaredCondition = in.declaredCondition;
        eq.power = in.power;
        eq.operatingWeight = in.operatingWeight;
        eq.bucketCapacity = in.bucketCapacity;
        eq.dimensions = in.dimensions;
        eq.otherSpecs = in.otherSpecs;
        if (in.photos != null) eq.photos = in.photos;
        if (in.documents != null) eq.documents = in.documents;
        // Un engin refusé repart en brouillon : c'est la seule suite permise.
        if (EquipmentWorkflow.REJECTED.equals(eq.status) && !currentUser.isAdmin()) {
            EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.DRAFT);
            eq.status = EquipmentWorkflow.DRAFT;
        }
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_UPDATED", "EQUIPMENT", eq.id, eq.reference, eq.name);
        return eq;
    }

    /** Soumet un équipement à validation. Réservé à son propriétaire. */
    public Equipment submitEquipment(String equipmentId) {
        Equipment eq = getEquipment(equipmentId);
        currentUser.requireOwnership(eq.supplierId, "cet équipement");
        // Le plafond se vérifie ici et non à la création : écrire une fiche ne
        // coûte rien, c'est la soumettre qui engage une inspection.
        contracts.requireParcCapacity();
        EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.SUBMITTED);
        checkRequiredFields(eq);
        /*
         * Le prix minimum voyage par sa propre route (il n'est jamais
         * sérialisé) : il ne peut donc être exigé qu'ici, au moment où la fiche
         * part à VOLTA. Sans lui, VOLTA négocierait sans borne.
         */
        if (eq.priceFloor == null || eq.priceFloor <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix minimum est obligatoire avant de soumettre l'engin à VOLTA");
        }
        eq.status = "SUBMITTED";
        notify("ADMIN", eq.name + " soumis pour vérification");
        ecrireEquipe(eq.name + " soumis pour vérification", "/admin/equipment");
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_SUBMITTED", "EQUIPMENT", eq.id, eq.reference, eq.name);
        emit("EQUIPMENT_SUBMITTED", eq);
        return eq;
    }

    /**
     * Assigne une inspection à un membre de l'équipe technique.
     *
     * Trois vérifications absentes jusqu'ici : seule l'administration assigne,
     * l'équipement doit avoir été soumis, et le destinataire doit réellement
     * appartenir à l'équipe technique — assigner à un fournisseur lui aurait
     * donné la main sur la vérification de son propre matériel.
     */
    public Inspection assignInspection(String equipmentId, String technicalTeamId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);

        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.PENDING_INSPECTION);

        UserAccount inspector = technicienPour(eq, technicalTeamId);

        Inspection inspection = new Inspection();
        inspection.id = newId("insp");
        inspection.reference = references.next(ReferenceService.VERIFICATION);
        inspection.equipmentId = equipmentId;
        inspection.technicalTeamId = technicalTeamId;
        inspection.assignedAt = today();
        inspection.status = "ASSIGNED";
        inspection.checklist = CHECKLIST_TEMPLATE.stream()
                .map(c -> new ChecklistItem(c.section, c.label, c.result, c.observation))
                .toList();
        inspection = inspectionRepository.save(inspection);
        eq.status = "PENDING_INSPECTION";
        equipmentRepository.save(eq);
        notifyUser(technicalTeamId, "TECHNICAL", "Nouvelle mission assignée : " + eq.name);
        notifyUser(eq.supplierId, "SUPPLIER", eq.name + " est en attente d'inspection");
        ecrire(eq.supplierId, eq.name + " est en attente d'inspection", "/supplier/equipment");
        audit.record("INSPECTION_ASSIGNED", "INSPECTION", inspection.id, inspection.reference,
                eq.name + " confié à " + inspector.name);
        emit("INSPECTION_ASSIGNED", eq);
        missionParEmail(inspection, eq, inspector);
        return inspection;
    }

    /** Une inspection qui attend encore son rapport. */
    private static final List<String> OUVERTES = List.of("ASSIGNED", "IN_PROGRESS");

    /** Le technicien à qui l'on confie cet engin : de l'équipe, actif, et pas son propriétaire. */
    private UserAccount technicienPour(Equipment eq, String userId) {
        UserAccount t = userId == null ? null : userRepository.findById(userId).orElse(null);
        if (t == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Membre de l'équipe technique introuvable");
        }
        if (!CurrentUser.ROLE_TECHNICAL.equalsIgnoreCase(t.role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Une inspection ne peut être assignée qu'à un membre de l'équipe technique");
        }
        if (t.suspendedAt != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce technicien est suspendu");
        }
        if (t.id.equals(eq.supplierId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un technicien ne vérifie pas son propre engin");
        }
        return t;
    }

    /**
     * Confie une mission ouverte à un autre technicien (absence, suspension).
     *
     * La saisie déjà faite est gardée, mais la mission repart à « assignée » :
     * celui qui signera le rapport l'ouvre lui-même et relit chaque point.
     */
    public Inspection reassignInspection(String inspectionId, String technicalTeamId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Inspection inspection = getInspection(inspectionId);
        if (!OUVERTES.contains(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette vérification n'est plus en cours");
        }
        Equipment eq = getEquipment(inspection.equipmentId);
        UserAccount nouveau = technicienPour(eq, technicalTeamId);
        String ancien = inspection.technicalTeamId;
        if (nouveau.id.equals(ancien)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce technicien a déjà cette mission");
        }
        inspection.technicalTeamId = nouveau.id;
        inspection.assignedAt = today();
        inspection.status = "ASSIGNED";
        inspection = inspectionRepository.save(inspection);
        // Hors de la table des transitions : elle ouvrirait une seconde mission sur le même engin.
        eq.status = EquipmentWorkflow.PENDING_INSPECTION;
        equipmentRepository.save(eq);
        notifyUser(ancien, "TECHNICAL", "La mission " + inspection.reference + " (" + eq.name + ") est confiée à un autre technicien");
        ecrire(ancien, "La mission " + inspection.reference + " (" + eq.name + ") est confiée à un autre technicien", "/technical/missions");
        notifyUser(nouveau.id, "TECHNICAL", "Nouvelle mission assignée : " + eq.name);
        audit.record("INSPECTION_REASSIGNED", "INSPECTION", inspection.id, inspection.reference,
                eq.name + " : " + ancien + " vers " + nouveau.name);
        missionParEmail(inspection, eq, nouveau);
        return inspection;
    }

    /** La décision de l'administration, dite à celui qui a vérifié l'engin. */
    private void prevenirVerificateur(Equipment eq, String decision) {
        derniereInspection(eq.id).ifPresent(i -> {
            notifyUser(i.technicalTeamId, "TECHNICAL", eq.name + " (" + i.reference + ") : " + decision);
            ecrire(i.technicalTeamId, eq.name + " (" + i.reference + ") : " + decision, "/technical/missions");
        });
    }

    /** La plus récente, par numéro : les dates s'arrêtent au jour, deux inspections peuvent partager la leur. */
    private java.util.Optional<Inspection> derniereInspection(String equipmentId) {
        return inspectionRepository.findByEquipmentId(equipmentId).stream()
                .filter(i -> !"CANCELLED".equals(i.status))
                .max(java.util.Comparator.comparing((Inspection i) -> i.reference == null ? 0 : i.reference.length())
                        .thenComparing(i -> i.reference == null ? "" : i.reference));
    }

    /**
     * Démarre une inspection. Réservée à l'inspecteur qui en est chargé.
     *
     * Sans ce contrôle, n'importe quel technicien pouvait ouvrir la mission d'un
     * autre, et la traçabilité de qui a examiné quoi devenait inexploitable.
     */
    public Inspection startInspection(String inspectionId) {
        Inspection inspection = getInspection(inspectionId);
        currentUser.requireOwnership(inspection.technicalTeamId, "cette inspection");

        if (!"ASSIGNED".equals(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette mission n'attend pas d'être démarrée");
        }
        Equipment target = getEquipment(inspection.equipmentId);
        EquipmentWorkflow.checkTransition(target.status, EquipmentWorkflow.INSPECTION_IN_PROGRESS);

        inspection.status = "IN_PROGRESS";
        inspection = inspectionRepository.save(inspection);
        target.status = "INSPECTION_IN_PROGRESS";
        equipmentRepository.save(target);
        audit.record("INSPECTION_STARTED", "INSPECTION", inspection.id, inspection.reference, target.name);
        return inspection;
    }

    /**
     * Enregistre l'avancement de la checklist.
     *
     * Une inspection close n'est plus modifiable : le rapport transmis à
     * l'administration doit correspondre à ce qui a été constaté.
     */
    public Inspection updateChecklist(String inspectionId, List<ChecklistItem> checklist) {
        Inspection inspection = getInspection(inspectionId);
        currentUser.requireOwnership(inspection.technicalTeamId, "cette inspection");

        requireStillEditable(inspection);

        inspection.checklist = checklist;
        return inspectionRepository.save(inspection);
    }

    /**
     * Constats de terrain qui ne tiennent pas dans la checklist.
     *
     * L'écran du technicien fabriquait ces valeurs — une photo tirée de la
     * photothèque, une pression hydraulique inventée, une anomalie numérotée :
     * un rapport d'inspection qui invente ses preuves ne vaut rien, et VOLTA
     * publie sur la foi de ces rapports. Tout est désormais saisi ou téléversé
     * par la personne qui se tient devant la machine.
     */
    public Inspection updateFindings(String inspectionId, List<String> photos,
                                     List<String> customsDocuments, List<String> anomalies,
                                     String teamMobility, String availabilityLeadTime) {
        Inspection inspection = getInspection(inspectionId);
        currentUser.requireOwnership(inspection.technicalTeamId, "cette inspection");

        requireStillEditable(inspection);

        // Une liste absente laisse la valeur en place : l'écran enregistre au
        // fil de la saisie et n'envoie que ce qui vient de changer.
        if (photos != null) inspection.photos = photos;
        if (customsDocuments != null) inspection.customsDocuments = customsDocuments;
        if (anomalies != null) inspection.anomalies = anomalies;
        if (teamMobility != null) inspection.teamMobility = teamMobility;
        if (availabilityLeadTime != null) inspection.availabilityLeadTime = availabilityLeadTime;
        return inspectionRepository.save(inspection);
    }

    /**
     * Une inspection se modifie tant qu'elle est ouverte, puis — rapport
     * transmis — tant que l'administration n'a pas décidé. Le verrou est ici,
     * dans le service : un écran qui cacherait le bouton n'empêcherait pas un
     * appel direct à l'API.
     */
    private void requireStillEditable(Inspection inspection) {
        if ("CANCELLED".equals(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette mission est annulée");
        }
        if ("DONE".equals(inspection.status)) {
            EquipmentWorkflow.checkReportEditable(getEquipment(inspection.equipmentId).status);
        }
    }

    /**
     * Complète un rapport déjà transmis, tant que la décision n'est pas prise.
     *
     * Le rapport est repris en place plutôt que doublé : l'administration n'a
     * qu'une pièce à lire, et la trace de chaque reprise reste au journal
     * d'audit.
     */
    public Report updateReport(String inspectionId, String summary, List<ChecklistItem> checklist) {
        Inspection inspection = getInspection(inspectionId);
        currentUser.requireOwnership(inspection.technicalTeamId, "cette inspection");
        if (!"DONE".equals(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce rapport n'a pas encore été transmis : enregistrez l'inspection en cours");
        }
        Equipment eq = getEquipment(inspection.equipmentId);
        EquipmentWorkflow.checkReportEditable(eq.status);
        if (checklist == null || checklist.isEmpty()
                || checklist.stream().anyMatch(c -> c.result == null || c.result.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chaque contrôle de la checklist doit avoir un résultat");
        }
        Report report = reportRepository.findByInspectionId(inspectionId).stream()
                .max(java.util.Comparator.comparing(r -> r.submittedAt == null ? "" : r.submittedAt))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Rapport introuvable pour cette inspection"));
        report.summary = summary;
        report.checklist = checklist;
        report.updatedAt = java.time.Instant.now().toString();
        report = reportRepository.save(report);
        inspection.checklist = checklist;
        inspectionRepository.save(inspection);
        notify("ADMIN", "Rapport d'inspection complété pour " + eq.name);
        audit.record("REPORT_UPDATED", "INSPECTION", inspection.id, inspection.reference, eq.name);
        return report;
    }

    /**
     * Transmet le rapport d'inspection à l'administration.
     *
     * L'équipe technique constate ; elle n'attribue pas le niveau commercial et
     * ne publie pas. Le rapport passe l'équipement en revue administrative,
     * l'admin décidant ensuite du classement et de la publication.
     */
    public Report submitReport(String inspectionId, String summary, List<ChecklistItem> checklist) {
        Inspection inspection = getInspection(inspectionId);
        currentUser.requireOwnership(inspection.technicalTeamId, "cette inspection");

        if ("DONE".equals(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le rapport de cette inspection a déjà été transmis");
        }
        if (!"IN_PROGRESS".equals(inspection.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Démarrez l'inspection avant de transmettre son rapport");
        }
        if (checklist == null || checklist.isEmpty()
                || checklist.stream().anyMatch(c -> c.result == null || c.result.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chaque contrôle de la checklist doit avoir un résultat avant transmission");
        }

        Report report = new Report();
        report.id = newId("rep");
        report.inspectionId = inspectionId;
        report.equipmentId = inspection.equipmentId;
        report.submittedAt = today();
        report.summary = summary;
        report.checklist = checklist;
        report = reportRepository.save(report);
        inspection.status = "DONE";
        inspection.checklist = checklist;
        inspectionRepository.save(inspection);
        Equipment eq = getEquipment(inspection.equipmentId);
        eq.status = "PENDING_ADMIN_REVIEW";
        // La fiche annonce « inspecté le … » : la date est posée au moment où
        // le rapport est transmis, et non retrouvée par une jointure à chaque
        // vignette du catalogue. Elle ne change que deux fois par an.
        eq.lastInspectionAt = report.submittedAt;
        equipmentRepository.save(eq);
        notify("ADMIN", "Rapport d'inspection transmis pour " + eq.name);
        ecrireEquipe("Rapport d'inspection transmis pour " + eq.name, "/admin/inspections");
        long openAnomalies = anomalyRepository
                .findByEquipmentIdAndStatusIn(eq.id, List.copyOf(AnomalyWorkflow.BLOCKING)).size();
        audit.record("REPORT_SUBMITTED", "INSPECTION", inspection.id, inspection.reference,
                eq.name + " — " + openAnomalies + " anomalie(s) ouverte(s)");
        emit("REPORT_SUBMITTED", eq);
        return report;
    }

    /**
     * Refuse un équipement. Décision administrative.
     *
     * Le fournisseur reprend la main : le refus le renvoie en brouillon plutôt
     * que de figer le dossier — refuser un engin ne bannit pas son propriétaire.
     */
    public Equipment rejectEquipment(String equipmentId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.REJECTED);
        eq.status = "REJECTED";
        eq.level = null;
        prevenirVerificateur(eq, "engin refusé par VOLTA");
        // Refusé avant la visite : la mission n'a plus d'objet et quitte la file du technicien.
        inspectionRepository.findByEquipmentId(eq.id).stream()
                .filter(i -> OUVERTES.contains(i.status))
                .forEach(i -> {
                    i.status = "CANCELLED";
                    inspectionRepository.save(i);
                });
        notifyUser(eq.supplierId, "SUPPLIER", eq.name + " a été refusé après vérification");
        ecrire(eq.supplierId, eq.name + " a été refusé après vérification", "/supplier/equipment");
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_REJECTED", "EQUIPMENT", eq.id, eq.reference, eq.name);
        emit("EQUIPMENT_REJECTED", eq);
        return eq;
    }

    /** Demande de correction au fournisseur. Décision administrative. */
    public Equipment requestCorrection(String equipmentId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.CORRECTIONS_REQUESTED);
        eq.status = "CORRECTIONS_REQUESTED";
        prevenirVerificateur(eq, "corrections demandées au fournisseur");
        notifyUser(eq.supplierId, "SUPPLIER", "Des corrections sont demandées pour " + eq.name);
        ecrire(eq.supplierId, "Des corrections sont demandées pour " + eq.name, "/supplier/equipment");
        eq = equipmentRepository.save(eq);
        audit.record("CORRECTIONS_REQUESTED", "EQUIPMENT", eq.id, eq.reference, eq.name);
        emit("CORRECTIONS_REQUESTED", eq);
        return eq;
    }

    /**
     * Attribue le niveau commercial BASIC, SILVER ou GOLD.
     *
     * C'est une décision d'administration, pas un résultat d'inspection :
     * l'équipe technique constate l'état, l'administration en tire un
     * positionnement. Le classement suppose toutefois qu'une inspection ait eu
     * lieu — sans quoi le niveau affiché au catalogue ne garantirait rien.
     */
    public Equipment referenceEquipment(String equipmentId, String level) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        EquipmentWorkflow.checkLevel(level);
        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkCanBeReferenced(eq.status);
        Report latest = latestReport(eq.id);
        QualificationRules.checkLevelAllowed(level,
                latest == null ? null : latest.checklist, openAnomalies(eq.id));
        String normalized = level.trim().toUpperCase();
        eq.status = "REFERENCED";
        eq.level = normalized;
        notifyUser(eq.supplierId, "SUPPLIER", eq.name + " a été référencé " + normalized);
        ecrire(eq.supplierId, eq.name + " a été référencé " + normalized, "/supplier/equipment");
        prevenirVerificateur(eq, "référencé " + normalized + " sur la base de votre rapport");
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_QUALIFIED", "EQUIPMENT", eq.id, eq.reference,
                eq.name + " — niveau " + normalized);
        emit("EQUIPMENT_REFERENCED", eq);
        return eq;
    }

    /**
     * L'administration crée un engin à louer, classé et publié d'un coup.
     *
     * Réservé à la création : l'engin déposé par un fournisseur garde son
     * circuit (inspection, rapport, classement). Le journal dit que le niveau
     * a été décidé sans inspection, et aucune date d'inspection n'est posée.
     */
    public Equipment createPublishedByAdmin(Equipment in, Long priceFloor, String level) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        EquipmentWorkflow.checkLevel(level);
        if (priceFloor != null && (priceFloor <= 0 || priceFloor > in.pricePerDay)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le prix minimum doit être supérieur à zéro et ne pas dépasser le prix affiché");
        }
        // Ces champs se gagnent dans le circuit : jamais lus dans la requête.
        in.lastInspectionAt = null;
        in.unavailabilityStrikes = 0;
        in.managementMode = null;
        in.forRent = true;
        Equipment eq = addEquipment(in);
        eq.priceFloor = priceFloor;
        eq.level = level.trim().toUpperCase();
        eq.adminQualified = true;
        eq.status = EquipmentWorkflow.PUBLISHED;
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_QUALIFIED", "EQUIPMENT", eq.id, eq.reference,
                eq.name + " — niveau " + eq.level + " décidé par l'administration, sans inspection");
        audit.record("EQUIPMENT_PUBLISHED", "EQUIPMENT", eq.id, eq.reference, eq.name + " — " + eq.level);
        if (!eq.supplierId.equals(currentUser.requireId())) {
            String message = "VOLTA a publié " + eq.name + " (" + eq.level + ") dans votre parc";
            notifyUser(eq.supplierId, "SUPPLIER", message);
            ecrire(eq.supplierId, message, "/supplier/equipment");
        }
        emit("EQUIPMENT_PUBLISHED", eq);
        return eq;
    }

    /** Corrige le niveau d'un engin que l'administration a classé elle-même. */
    public Equipment changeAdminLevel(String equipmentId, String level) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        EquipmentWorkflow.checkLevel(level);
        Equipment eq = getEquipment(equipmentId);
        if (!Boolean.TRUE.equals(eq.adminQualified)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le niveau de cet engin vient de son inspection : il ne se change pas directement");
        }
        eq.level = level.trim().toUpperCase();
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_QUALIFIED", "EQUIPMENT", eq.id, eq.reference,
                eq.name + " — niveau " + eq.level + " décidé par l'administration, sans inspection");
        return eq;
    }

    /** Dernier rapport d'inspection d'un équipement, ou null. */
    private Report latestReport(String equipmentId) {
        java.util.Comparator<Report> parDate = java.util.Comparator
                .comparing((Report r) -> r.submittedAt == null ? "" : r.submittedAt)
                .thenComparing(r -> r.id == null ? "" : r.id);
        // Le rapport de la dernière inspection fait foi, pas celui d'avant les corrections.
        return derniereInspection(equipmentId)
                .flatMap(i -> reportRepository.findByInspectionId(i.id).stream().max(parDate))
                .or(() -> reportRepository.findAll().stream()
                        .filter(r -> equipmentId.equals(r.equipmentId)).max(parDate))
                .orElse(null);
    }

    private List<Anomaly> openAnomalies(String equipmentId) {
        return anomalyRepository.findByEquipmentIdAndStatusIn(equipmentId, List.copyOf(AnomalyWorkflow.BLOCKING));
    }

    /**
     * Niveau maximal que le dossier d'un équipement autorise, à titre indicatif
     * pour l'administration. Ne modifie rien.
     */
    public record QualificationView(String equipmentId, String maxLevel, int openAnomalies,
                                    int nonConforme, int aSurveiller, int conforme, boolean hasReport) {
    }

    @Transactional(readOnly = true)
    public QualificationView qualificationOf(String equipmentId) {
        Equipment eq = getEquipment(equipmentId);
        if (!currentUser.isAdmin()) {
            currentUser.requireOwnership(eq.supplierId, "cet équipement");
        }
        Report latest = latestReport(eq.id);
        List<Anomaly> open = openAnomalies(eq.id);
        List<ChecklistItem> checklist = latest == null ? null : latest.checklist;
        int nonConforme = 0;
        int aSurveiller = 0;
        int conforme = 0;
        if (checklist != null) {
            for (ChecklistItem c : checklist) {
                if (QualificationRules.CONFORME.equalsIgnoreCase(c.result)) conforme++;
                else if (QualificationRules.NON_CONFORME.equalsIgnoreCase(c.result)) nonConforme++;
                else if (c.result != null && !c.result.isBlank()) aSurveiller++;
            }
        }
        return new QualificationView(eq.id, QualificationRules.maxAllowedLevel(checklist, open),
                open.size(), nonConforme, aSurveiller, conforme, latest != null);
    }

    /**
     * Publie l'équipement au catalogue public.
     *
     * Dernière étape du parcours de vérification : elle exige un niveau
     * attribué, faute de quoi l'engin apparaîtrait sans la mention qui justifie
     * sa présence au catalogue.
     */
    public Equipment publishEquipment(String equipmentId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkCanBePublished(eq.status, eq.level);
        eq.status = "PUBLISHED";
        notifyUser(eq.supplierId, "SUPPLIER", eq.name + " est publié sur le catalogue");
        ecrire(eq.supplierId, eq.name + " est publié sur le catalogue", "/supplier/equipment");
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_PUBLISHED", "EQUIPMENT", eq.id, eq.reference, eq.name + " — " + eq.level);
        emit("EQUIPMENT_PUBLISHED", eq);
        return eq;
    }

    /** Retire l'équipement du catalogue. Décision administrative. */
    public Equipment unpublishEquipment(String equipmentId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Equipment eq = getEquipment(equipmentId);
        EquipmentWorkflow.checkTransition(eq.status, EquipmentWorkflow.UNPUBLISHED);
        eq.status = "UNPUBLISHED";
        notifyUser(eq.supplierId, "SUPPLIER", eq.name + " a été dépublié du catalogue");
        ecrire(eq.supplierId, eq.name + " a été dépublié du catalogue", "/supplier/equipment");
        eq = equipmentRepository.save(eq);
        audit.record("EQUIPMENT_UNPUBLISHED", "EQUIPMENT", eq.id, eq.reference, eq.name);
        emit("EQUIPMENT_UNPUBLISHED", eq);
        return eq;
    }

    /**
     * Demande de location directe, au nom de l'utilisateur authentifié.
     *
     * Le clientId éventuel du corps est ignoré : il vient du jeton. Seul un
     * équipement publié peut être demandé — le catalogue ne montre que ceux-là,
     * et une demande sur un engin non vérifié contournerait la promesse VOLTA.
     */
    /** E-mails de suivi au client et à l'équipe, contrat PDF des réservations confirmées. */
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.messaging.TransactionEmails transactionEmails;
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.contract.ContractService bookingContracts;

    public RentalRequest createRentalRequest(RentalRequest request) {
        UserAccount me = currentUser.require();
        if (request.equipmentId == null || request.equipmentId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'équipement est requis");
        }
        Equipment eq = getEquipment(request.equipmentId);
        if (!STATUS_PUBLISHED.equals(eq.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet équipement n'est pas publié : aucune réservation possible");
        }
        if (request.startDate == null || request.endDate == null
                || request.startDate.isBlank() || request.endDate.isBlank()
                || request.endDate.compareTo(request.startDate) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Les dates de début et de fin sont requises et la fin ne peut précéder le début");
        }
        request.id = newId("req");
        request.reference = references.next(ReferenceService.RESERVATION);
        request.supplierId = eq.supplierId;
        if (!currentUser.isAdmin() || request.clientId == null || request.clientId.isBlank()) {
            request.clientId = me.id;
            if (request.clientName == null || request.clientName.isBlank()) request.clientName = me.name;
            if (request.clientEmail == null || request.clientEmail.isBlank()) request.clientEmail = me.email;
            if (request.clientPhone == null || request.clientPhone.isBlank()) request.clientPhone = me.phone;
        }
        request.adminNote = null;
        request.status = RentalWorkflow.PENDING;
        request.createdAt = today();
        request.updatedAt = today();
        request = rentalRequestRepository.save(request);
        // Un événement, une notification, adressée à qui doit agir. La
        // réservation passe d'abord par VOLTA, qui la qualifie avant la mise en
        // relation ; le fournisseur en est averti dès maintenant.
        notify("ADMIN", "Nouvelle réservation à qualifier " + request.reference + " — " + eq.name);
        notifyUser(request.supplierId, "SUPPLIER", "Nouvelle demande de location " + request.reference + " — " + eq.name);
        ecrire(request.supplierId, "Nouvelle demande de location " + request.reference + " — " + eq.name, "/supplier/demandes");
        audit.record("RENTAL_REQUESTED", "RENTAL_REQUEST", request.id, request.reference, eq.name);
        webhookService.dispatch("RENTAL_REQUEST_CREATED", Map.of(
                "requestId", request.id,
                "reference", request.reference,
                "equipmentId", eq.id,
                "equipmentName", eq.name,
                "clientName", request.clientName == null ? "" : request.clientName));
        if (transactionEmails != null) transactionEmails.rentalReceived(request, eq, me);
        return request;
    }

    /**
     * Crée une demande de devis pour le compte de l'utilisateur authentifié.
     *
     * Le clientId reçu en paramètre est ignoré : un identifiant transmis par le
     * client se falsifie, et rien n'empêchait jusqu'ici de déposer une demande
     * au nom d'un autre. Seul l'administrateur peut désigner un autre client,
     * pour les saisies faites au téléphone.
     */
    public QuoteRequest createQuoteRequest(String equipmentId, String clientId, String message, int quantity, String startDate, String endDate, String clientName, String clientPhone, String clientEmail) {
        QuoteValidation.checkRequired(equipmentId, "L'équipement");
        QuoteValidation.checkQuantity(quantity);
        QuoteValidation.checkPeriod(startDate, endDate);

        String effectiveClientId = currentUser.isAdmin() && clientId != null && !clientId.isBlank()
                ? clientId
                : currentUser.requireId();

        Equipment eq = getEquipment(equipmentId);
        QuoteRequest req = new QuoteRequest();
        req.id = newId("qreq");
        req.equipmentId = equipmentId;
        req.clientId = effectiveClientId;
        req.supplierId = eq.supplierId;
        // La demande naît chez VOLTA, pas chez le fournisseur : elle attend
        // qu'un administrateur la lise et la transmette (approveQuoteRequest).
        req.status = QuoteWorkflow.REQUEST_AWAITING_VALIDATION;
        req.message = message;
        req.quantity = quantity;
        req.startDate = startDate;
        req.endDate = endDate;
        req.clientName = clientName;
        req.clientPhone = clientPhone;
        req.clientEmail = clientEmail;
        // Horodatage complet, et non la seule date : la file de validation est
        // traitée dans l'ordre d'arrivée, et deux demandes du même jour doivent
        // se départager. La colonne est un texte, aucun changement de schéma.
        req.createdAt = Instant.now().toString();
        req = quoteRequestRepository.save(req);
        notify("ADMIN", "Demande de devis à valider : " + eq.name + " — " + (clientName == null ? "" : clientName));
        ecrire(req.clientId, "Votre demande de devis pour " + eq.name + " est reçue : VOLTA l'étudie", "/client/demandes");
        ecrireEquipe("Demande de devis à valider : " + eq.name + " — " + (clientName == null ? "" : clientName), "/admin/demandes");
        webhookService.dispatch("QUOTE_REQUEST_CREATED", Map.of(
                "requestId", req.id,
                "equipmentId", eq.id,
                "equipmentName", eq.name,
                "clientName", clientName == null ? "" : clientName));
        return req;
    }

    /**
     * Détail d'une demande de devis.
     *
     * Accessible au client qui l'a émise et au fournisseur à qui elle s'adresse :
     * ce sont les deux parties de la relation. Toute autre personne reçoit un
     * 403, sans indication sur l'existence de la demande.
     */
    @Transactional(readOnly = true)
    public QuoteRequest getQuoteRequest(String quoteRequestId) {
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));

        if (!currentUser.owns(qreq.clientId) && !currentUser.owns(qreq.supplierId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Accès refusé : cette demande ne vous concerne pas");
        }
        // Le fournisseur (et lui seul : ni l'admin, ni le client) ne voit pas
        // une demande que VOLTA ne lui a pas encore transmise. 404 plutôt que
        // 403 : dire « elle existe mais pas pour vous » révélerait déjà qu'un
        // client s'intéresse à son engin.
        if (!currentUser.isAdmin() && !currentUser.owns(qreq.clientId)
                && !QuoteWorkflow.visibleToSupplier(qreq.status)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId);
        }
        // Le détail passe par le même filtre que la liste : sans cela, le
        // fournisseur récupérait le téléphone en ouvrant la demande une par une.
        if (!currentUser.isAdmin() && !currentUser.owns(qreq.clientId)) {
            return hideQuoteClientContact(qreq);
        }
        return qreq;
    }

    /**
     * Le client range une demande terminée, ou la ressort.
     *
     * Seules les demandes tranchées se rangent : une demande en cours mise de
     * côté disparaîtrait de l'espace de son auteur pendant qu'elle avance, et
     * il ne saurait plus où la retrouver quand un prix arrive.
     */
    public QuoteRequest setQuoteRequestHidden(String quoteRequestId, boolean hidden) {
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));
        currentUser.requireOwnership(qreq.clientId, "cette demande de devis");

        if (hidden && !QuoteWorkflow.isRequestSettled(qreq.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette demande est encore en cours : elle ne peut pas être rangée");
        }

        qreq.hiddenByClient = hidden;
        return quoteRequestRepository.save(qreq);
    }

    /**
     * VOLTA prend la demande à son compte.
     *
     * Le circuit n'offrait qu'une sortie : transmettre au fournisseur. Pour
     * répondre elle-même, l'administration devait d'abord transmettre, puis
     * chiffrer à la place du fournisseur — un détour qui faisait apparaître
     * l'affaire dans un espace à qui elle ne reviendrait pas.
     *
     * La demande accepte désormais un devis sans jamais passer par un tiers, et
     * reste invisible aux fournisseurs. Le client, lui, voit une proposition
     * comme une autre : c'est la plateforme qui répond.
     */
    public QuoteRequest handleQuoteRequest(String quoteRequestId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));
        QuoteWorkflow.checkRequestTransition(qreq.status, QuoteWorkflow.REQUEST_HANDLED_BY_ADMIN);
        qreq.status = QuoteWorkflow.REQUEST_HANDLED_BY_ADMIN;
        qreq = quoteRequestRepository.save(qreq);

        Equipment eq = getEquipment(qreq.equipmentId);
        notifyUser(qreq.clientId, "CLIENT", "VOLTA prend en charge votre demande de devis pour " + eq.name);
        ecrire(qreq.clientId, "VOLTA prend en charge votre demande de devis pour " + eq.name, "/client/demandes");
        webhookService.dispatch("QUOTE_REQUEST_HANDLED", Map.of(
                "requestId", qreq.id,
                "equipmentId", eq.id,
                "equipmentName", eq.name));
        return qreq;
    }

    /**
     * Clôture sans suite.
     *
     * Distincte du refus d'entrée : une demande a pu être travaillée longtemps
     * avant qu'on y renonce. Elle n'est pas effacée — le client la retrouve dans
     * son espace, avec son motif, parce qu'une demande appartient à qui l'a
     * déposée et doit rester consultable tout son cycle de vie.
     */
    public QuoteRequest closeQuoteRequest(String quoteRequestId, String motif) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));
        QuoteWorkflow.checkRequestTransition(qreq.status, QuoteWorkflow.REQUEST_CLOSED);
        qreq.status = QuoteWorkflow.REQUEST_CLOSED;
        if (motif != null && !motif.isBlank()) {
            qreq.adminNote = motif.trim();
        }
        qreq = quoteRequestRepository.save(qreq);

        Equipment eq = getEquipment(qreq.equipmentId);
        notifyUser(qreq.clientId, "CLIENT", "Votre demande de devis pour " + eq.name + " a été clôturée par VOLTA");
        ecrire(qreq.clientId, "Votre demande de devis pour " + eq.name + " a été clôturée par VOLTA", "/client/demandes");
        return qreq;
    }

    /**
     * VOLTA transmet la demande au fournisseur.
     *
     * C'est le geste central du circuit : l'administrateur a lu le client, son
     * numéro et l'engin demandé, et décide que le fournisseur peut répondre.
     * Avant, la demande n'existait pas pour lui.
     */
    public QuoteRequest approveQuoteRequest(String quoteRequestId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));
        QuoteWorkflow.checkRequestTransition(qreq.status, QuoteWorkflow.REQUEST_PENDING);
        qreq.status = QuoteWorkflow.REQUEST_PENDING;
        qreq = quoteRequestRepository.save(qreq);

        Equipment eq = getEquipment(qreq.equipmentId);
        notifyUser(qreq.supplierId, "SUPPLIER", "Nouvelle demande de devis pour " + eq.name + ", transmise par VOLTA");
        ecrire(qreq.supplierId, "Nouvelle demande de devis pour " + eq.name + ", transmise par VOLTA", "/supplier/demandes");
        notifyUser(qreq.clientId, "CLIENT", "Votre demande de devis pour " + eq.name + " a été validée par VOLTA et transmise au fournisseur");
        ecrire(qreq.clientId, "Votre demande de devis pour " + eq.name + " a été validée par VOLTA et transmise au fournisseur", "/client/demandes");
        webhookService.dispatch("QUOTE_REQUEST_APPROVED", Map.of(
                "requestId", qreq.id,
                "equipmentId", eq.id,
                "equipmentName", eq.name));
        return qreq;
    }

    /**
     * VOLTA écarte la demande avant transmission : doublon, coordonnées
     * invalides, besoin hors périmètre. Le fournisseur ne l'aura jamais vue ;
     * le client, lui, est prévenu avec le motif.
     */
    public QuoteRequest rejectQuoteRequest(String quoteRequestId, String reason) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));
        QuoteWorkflow.checkRequestTransition(qreq.status, QuoteWorkflow.REQUEST_REJECTED);
        qreq.status = QuoteWorkflow.REQUEST_REJECTED;
        qreq = quoteRequestRepository.save(qreq);

        Equipment eq = getEquipment(qreq.equipmentId);
        String motif = reason == null || reason.isBlank() ? "" : " Motif : " + reason.trim();
        notifyUser(qreq.clientId, "CLIENT", "Votre demande de devis pour " + eq.name + " n'a pas pu être retenue par VOLTA." + motif);
        ecrire(qreq.clientId, "Votre demande de devis pour " + eq.name + " n'a pas pu être retenue par VOLTA." + motif, "/client/demandes");
        return qreq;
    }

    /**
     * Devis reçus pour une demande donnée.
     *
     * Le client compare ici les offres qui répondent à SA demande. Renvoyer tous
     * les devis, ou ceux d'une autre demande, exposerait les prix pratiqués entre
     * concurrents.
     *
     * Un fournisseur consultant cette demande ne voit que ses propres devis : il
     * n'a pas à connaître les offres de ses concurrents avant décision.
     */
    @Transactional(readOnly = true)
    public List<Quote> listQuotesByRequest(String quoteRequestId) {
        QuoteRequest qreq = getQuoteRequest(quoteRequestId);
        List<Quote> quotes = quoteRepository.findByQuoteRequestId(quoteRequestId);

        if (currentUser.owns(qreq.clientId)) {
            return quotes;
        }
        String me = currentUser.requireId();
        return quotes.stream().filter(q -> me.equals(q.supplierId)).toList();
    }

    /** Demandes d'un client. Nul ne consulte celles d'un autre, hors administration. */
    public List<QuoteRequest> listQuoteRequestsByClient(String clientId) {
        currentUser.requireOwnership(clientId, "cette liste de demandes");
        return quoteRequestRepository.findByClientId(clientId);
    }

    /** Demandes adressées à un fournisseur, réservées à ce fournisseur. */
    public List<QuoteRequest> listQuoteRequestsBySupplier(String supplierId) {
        currentUser.requireOwnership(supplierId, "cette liste de demandes");
        List<QuoteRequest> all = quoteRequestRepository.findBySupplierId(supplierId);
        // L'administrateur consulte la liste d'un fournisseur en entier ; le
        // fournisseur, lui, n'y voit que ce que VOLTA lui a transmis.
        return currentUser.isAdmin() ? all : onlyValidatedForSupplier(all);
    }

    /**
     * Enregistre un devis en réponse à une demande.
     *
     * Le supplierId reçu est ignoré au profit de l'utilisateur authentifié :
     * il permettait de déposer un devis au nom d'un autre fournisseur. Seul
     * l'administrateur peut désigner un tiers.
     *
     * Le fournisseur doit par ailleurs être celui à qui la demande est adressée :
     * répondre à la demande d'un confrère reviendrait à s'inviter dans une
     * relation commerciale qui ne le concerne pas.
     */
    public Quote createQuote(String quoteRequestId, String supplierId, long price, int deliveryTime, String conditions, String validUntil) {
        QuoteValidation.checkRequired(quoteRequestId, "La demande de devis");
        QuoteValidation.checkPrice(price);
        QuoteValidation.checkDeliveryTime(deliveryTime);
        QuoteValidation.checkValidUntil(validUntil);

        QuoteRequest qreq = quoteRequestRepository.findById(quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found: " + quoteRequestId));

        String effectiveSupplierId = currentUser.isAdmin() && supplierId != null && !supplierId.isBlank()
                ? supplierId
                : currentUser.requireId();

        currentUser.requireOwnership(qreq.supplierId, "cette demande de devis");

        // Une demande déjà tranchée n'accueille plus de devis : le client a
        // choisi, en rouvrir un créerait deux locations pour un seul besoin.
        QuoteWorkflow.checkRequestAcceptsQuotes(qreq.status);

        Quote quote = new Quote();
        quote.id = newId("q");
        quote.quoteRequestId = quoteRequestId;
        quote.supplierId = effectiveSupplierId;
        quote.price = price;
        quote.deliveryTime = deliveryTime;
        quote.conditions = conditions;
        quote.status = QuoteWorkflow.QUOTE_SENT;
        quote.validUntil = validUntil;
        quote.createdAt = today();
        quote = quoteRepository.save(quote);

        Equipment eq = getEquipment(qreq.equipmentId);
        notifyUser(qreq.clientId, "CLIENT", "Nouveau devis pour " + eq.name);
        ecrire(qreq.clientId, "Nouveau devis pour " + eq.name, "/client/demandes");
        webhookService.dispatch("QUOTE_CREATED", Map.of(
                "quoteId", quote.id,
                "quoteRequestId", quoteRequestId,
                "equipmentId", eq.id,
                "price", price));
        return quote;
    }

    /**
     * Devis émis par un fournisseur.
     *
     * Sans ce contrôle, un concurrent pouvait lire les prix pratiqués par un
     * autre en changeant simplement l'identifiant dans l'URL.
     */
    public List<Quote> listQuotesBySupplier(String supplierId) {
        currentUser.requireOwnership(supplierId, "cette liste de devis");
        return quoteRepository.findBySupplierId(supplierId);
    }

    /** Détail d'un devis, réservé au fournisseur émetteur et au client destinataire. */
    @Transactional(readOnly = true)
    public Quote getQuote(String quoteId) {
        Quote quote = quoteRepository.findById(quoteId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote not found: " + quoteId));
        if (currentUser.owns(quote.supplierId)) {
            return quote;
        }
        String clientId = quoteRequestRepository.findById(quote.quoteRequestId)
                .map(q -> q.clientId).orElse(null);
        currentUser.requireOwnership(clientId, "ce devis");
        return quote;
    }

    /**
     * Accepte un devis et crée la demande de location correspondante.
     *
     * Trois protections que l'implémentation précédente n'avait pas :
     *
     *   - la ligne du devis est verrouillée avant lecture. Sans cela, deux
     *     acceptations simultanées liraient toutes deux le statut SENT et
     *     créeraient chacune une location : vérifier un statut ne sert à rien si
     *     la transaction voisine peut encore l'invalider ;
     *   - la décision revient au client destinataire, pas au fournisseur ni à
     *     un tiers ;
     *   - un devis déjà accepté ou refusé ne peut plus l'être, et un devis
     *     concurrent déjà accepté pour la même demande bloque les autres.
     *
     * La méthode hérite du @Transactional porté par la classe : le verrou tient
     * jusqu'au commit, et l'échec de la création de location annule aussi
     * l'acceptation.
     */
    public Quote acceptQuote(String quoteId) {
        Quote quote = quoteRepository.findByIdForUpdate(quoteId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote not found: " + quoteId));

        QuoteRequest qreq = quoteRequestRepository.findById(quote.quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found"));

        // Le devis s'adresse au client qui a émis la demande : c'est lui, et lui
        // seul, qui tranche.
        currentUser.requireOwnership(qreq.clientId, "ce devis");

        QuoteWorkflow.checkQuoteTransition(quote.status, QuoteWorkflow.QUOTE_ACCEPTED);
        QuoteWorkflow.checkStillValid(quote.validUntil);

        // Seconde barrière : deux devis distincts de la même demande
        // verrouilleraient chacun leur propre ligne sans jamais se croiser.
        // L'identifiant est copié car `quote` est réassigné plus bas et ne peut
        // donc pas être capturé par la lambda.
        final String currentQuoteId = quote.id;
        quoteRepository.findFirstByQuoteRequestIdAndStatus(
                        quote.quoteRequestId, QuoteWorkflow.QUOTE_ACCEPTED)
                .filter(accepted -> !accepted.id.equals(currentQuoteId))
                .ifPresent(accepted -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Un devis a déjà été accepté pour cette demande");
                });

        quote.status = QuoteWorkflow.QUOTE_ACCEPTED;
        quote = quoteRepository.save(quote);

        // La demande passe à ACCEPTED : elle n'accueille plus de nouveau devis.
        qreq.status = QuoteWorkflow.REQUEST_ACCEPTED;
        quoteRequestRepository.save(qreq);

        Equipment eq = getEquipment(qreq.equipmentId);

        /*
         * Le devis accepté devient une réservation, prête à démarrer.
         *
         * Elle naissait « en attente », et il fallait encore la qualifier,
         * l'accepter, la confirmer — trois validations pour un dossier déjà
         * qualifié par l'administration, chiffré, et accepté par le client. On
         * revalidait ce qui venait d'être décidé, et la prestation attendait.
         *
         * Elle naît donc confirmée : il ne reste qu'à dire quand elle commence
         * et quand elle finit.
         */
        RentalRequest rental = new RentalRequest();
        rental.id = newId("rental");
        rental.reference = references.next(ReferenceService.RESERVATION);
        rental.clientId = qreq.clientId;
        rental.equipmentId = qreq.equipmentId;
        rental.supplierId = qreq.supplierId;
        rental.startDate = qreq.startDate;
        rental.endDate = qreq.endDate;
        rental.comment = qreq.message;
        rental.clientName = qreq.clientName;
        rental.clientPhone = qreq.clientPhone;
        rental.clientEmail = qreq.clientEmail;
        rental.status = RentalWorkflow.CONFIRMED;
        rental.createdAt = today();
        rental.updatedAt = today();
        rentalRequestRepository.save(rental);

        notifyUser(quote.supplierId, "SUPPLIER", "Devis accepté pour " + eq.name + " — réservation " + rental.reference + " à exécuter");
        ecrire(quote.supplierId, "Devis accepté pour " + eq.name + " — réservation " + rental.reference + " à exécuter", "/supplier/demandes");
        notify("ADMIN", "Réservation confirmée " + rental.reference + " — " + eq.name);
        audit.record("QUOTE_ACCEPTED", "QUOTE", quote.id, rental.reference,
                eq.name + " — réservation " + rental.reference + " créée");
        webhookService.dispatch("QUOTE_ACCEPTED", Map.of(
                "quoteId", quoteId,
                "equipmentId", eq.id,
                "rentalRequestId", rental.id));
        // Réservation née confirmée : contrat au prix du devis accepté.
        if (bookingContracts != null) {
            bookingContracts.rentalConfirmed(rental.id, quote.price,
                    "Devis " + (quote.reference == null ? "" : quote.reference + " ") + "accepté");
        }
        return quote;
    }

    /**
     * Refuse un devis.
     *
     * Même verrou et même contrôle de propriété que l'acceptation : refuser est
     * une décision aussi définitive qu'accepter, et elle appartient au client
     * destinataire.
     *
     * La demande reste PENDING : le client refuse une offre, pas son besoin, et
     * d'autres fournisseurs peuvent encore répondre.
     */
    public Quote rejectQuote(String quoteId) {
        Quote quote = quoteRepository.findByIdForUpdate(quoteId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote not found: " + quoteId));

        QuoteRequest qreq = quoteRequestRepository.findById(quote.quoteRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quote request not found"));

        currentUser.requireOwnership(qreq.clientId, "ce devis");
        QuoteWorkflow.checkQuoteTransition(quote.status, QuoteWorkflow.QUOTE_REJECTED);

        quote.status = QuoteWorkflow.QUOTE_REJECTED;
        quote = quoteRepository.save(quote);

        Equipment eq = getEquipment(qreq.equipmentId);

        notifyUser(quote.supplierId, "SUPPLIER", "Devis refusé pour " + eq.name);
        ecrire(quote.supplierId, "Devis refusé pour " + eq.name, "/supplier/demandes");
        audit.record("QUOTE_REJECTED", "QUOTE", quote.id, "", eq.name);
        webhookService.dispatch("QUOTE_REJECTED", Map.of(
                "quoteId", quoteId,
                "equipmentId", eq.id));
        return quote;
    }
}

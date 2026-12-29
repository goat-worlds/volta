package ci.volta.backend.service;

import ci.volta.backend.model.SessionToken;
import ci.volta.backend.domain.PhoneKey;
import ci.volta.backend.model.CompanyDocument;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.SessionRepository;
import ci.volta.backend.repository.CompanyDocumentRepository;
import ci.volta.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class AuthService {

    public record AuthResult(String token, UserAccount user, boolean justVerified) {
        public AuthResult(String token, UserAccount user) {
            this(token, user, false);
        }
    }

    private final UserRepository userRepository;
    private final SessionRepository sessionRepository;
    private final CompanyDocumentRepository companyDocuments;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private final ci.volta.backend.security.LoginThrottle throttle = new ci.volta.backend.security.LoginThrottle();
    private final long sessionDurationDays;
    private final ci.volta.backend.account.AccountCodeService accountCodes;
    private final ci.volta.backend.messaging.BrevoService brevo;
    private final AuditService audit;

    public AuthService(
            UserRepository userRepository,
            SessionRepository sessionRepository,
            CompanyDocumentRepository companyDocuments,
            @Value("${volta.session.duration-days:7}") long sessionDurationDays,
            ci.volta.backend.account.AccountCodeService accountCodes,
            ci.volta.backend.messaging.BrevoService brevo,
            AuditService audit) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.companyDocuments = companyDocuments;
        this.sessionDurationDays = sessionDurationDays;
        this.accountCodes = accountCodes;
        this.brevo = brevo;
        this.audit = audit;
    }

    /**
     * Inscription enregistrée, en attente du code envoyé par e-mail : pas de
     * session tant que l'adresse n'est pas confirmée.
     */
    public record SignupPending(String status, String flowId, String maskedEmail, long resendInSeconds,
                                Instant expiresAt) {
        static SignupPending of(ci.volta.backend.account.AccountCodeService.FlowView v) {
            return new SignupPending("VERIFICATION_REQUIRED", v.flowId(), v.maskedEmail(), v.resendInSeconds(),
                    v.expiresAt());
        }
    }

    public String encodePassword(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    /**
     * Rôles qu'un visiteur peut se donner en créant son compte.
     *
     * ADMIN en est volontairement absent : la plateforme arbitre entre le
     * fournisseur et le client, et ce pouvoir ne peut pas s'obtenir en cochant
     * une case dans un formulaire public. Un administrateur est créé par
     * amorçage ou promu par un administrateur existant.
     *
     * TECHNICAL n'y figure plus non plus (décision du 14/12/2026) : les comptes
     * de l'équipe technique sont créés par VOLTA elle-même, jamais en ligne.
     */
    private static final java.util.Set<String> SELF_ASSIGNABLE_ROLES =
            java.util.Set.of("CLIENT", "SUPPLIER");

    /**
     * Les deux profils de client.
     *
     * Un particulier loue pour lui : son nom et son numéro suffisent, et c'est
     * tout ce qu'on lui demande. Une entreprise reçoit les marchés que VOLTA
     * lui apporte, signe un contrat qui l'engage, et facture — la plateforme
     * doit donc savoir à qui elle a affaire avant de lui ouvrir quoi que ce
     * soit. D'où le registre du commerce, la déclaration fiscale, la pièce du
     * gérant et l'adresse du responsable.
     *
     * Les comptes clients créés avant cette distinction restent sans type :
     * ils valent particuliers, ce qu'ils étaient de fait.
     */
    public static final String CLIENT_PARTICULIER = "PARTICULIER";
    public static final String CLIENT_ENTREPRISE = "ENTREPRISE";

    /** Pièce jointe à l'inscription : la pièce d'identité du gérant. */
    public record DocumentInput(String name, String type, String contentBase64) {
    }

    /**
     * Ce qu'une inscription apporte.
     *
     * La méthode prenait sept paramètres de type String à la file. En ajouter
     * quatre de plus aurait donné un appel dont aucun lecteur ne peut vérifier
     * l'ordre — et une inversion entre deux chaînes voisines ne se voit ni à la
     * compilation ni à l'exécution, seulement dans la base, plus tard.
     */
    public record RegisterInput(String name, String email, String phone, String password,
                                String role, String company, String city,
                                String clientType, String rccm, String dfe, String managerEmail,
                                DocumentInput managerIdDocument) {
    }

    /** Taille maximale d'une pièce déposée à l'inscription. */
    private static final int MAX_DOCUMENT_BYTES = 5 * 1024 * 1024;

    public SignupPending register(RegisterInput in) {
        return register(in, null);
    }

    /**
     * Crée le compte, NON vérifié et sans session, puis envoie le code de
     * confirmation à l'adresse saisie (après le commit).
     */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public SignupPending register(RegisterInput in, String ip) {
        String name = in == null ? null : in.name();
        String password = in == null ? null : in.password();
        if (name == null || name.isBlank() || password == null || password.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Nom et mot de passe sont requis");
        }
        // L'adresse est obligatoire pour tous : c'est par elle qu'on confirme
        // le compte, qu'on retrouve un mot de passe et qu'on envoie les contrats.
        if (in.email() == null || in.email().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'adresse e-mail est requise");
        }
        ci.volta.backend.account.PasswordPolicy.require(password, name, in.email());

        // Un rôle absent vaut CLIENT : c'est le cas courant, et c'était le seul
        // comportement possible avant l'ouverture de l'inscription aux autres
        // rôles — les clients existants continuent de fonctionner à l'identique.
        String requestedRole = in.role() == null || in.role().isBlank()
                ? "CLIENT" : in.role().trim().toUpperCase();
        if (!SELF_ASSIGNABLE_ROLES.contains(requestedRole)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Rôle invalide. Choisissez client ou fournisseur.");
        }

        boolean estClient = "CLIENT".equals(requestedRole);
        String typeClient = null;
        if (estClient) {
            typeClient = in.clientType() == null || in.clientType().isBlank()
                    ? CLIENT_PARTICULIER : in.clientType().trim().toUpperCase();
            if (!CLIENT_PARTICULIER.equals(typeClient) && !CLIENT_ENTREPRISE.equals(typeClient)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Type de client invalide : particulier ou entreprise.");
            }
        }
        boolean estEntreprise = CLIENT_ENTREPRISE.equals(typeClient);

        /*
         * L'identifiant de connexion dépend du profil.
         *
         * Un particulier vient déposer un besoin, pas ouvrir un dossier : on
         * lui demande son nom et son numéro, rien de plus. C'est le numéro qui
         * l'identifie — il l'a toujours sur lui, et c'est par là qu'on le
         * rappellera de toute façon.
         *
         * Une entreprise, un fournisseur ou une équipe technique tiennent un
         * parc, reçoivent des demandes et signent des documents : l'adresse
         * reste exigée, parce que c'est par elle que passent les notifications
         * écrites et les pièces contractuelles.
         */
        String cleTelephone = PhoneKey.of(in.phone());

        if (estClient && cleTelephone == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Un numéro de téléphone valide est requis");
        }
        if ((!estClient || estEntreprise) && (in.email() == null || in.email().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    estEntreprise
                            ? "L'email est requis pour un compte entreprise"
                            : "L'email est requis pour un compte fournisseur ou technique");
        }

        // Un fournisseur, une équipe technique et une entreprise agissent au nom
        // d'une structure : c'est cette raison sociale que voient l'administrateur
        // au moment d'assigner un dossier et le contrat au moment d'être signé.
        String structure = in.company() == null ? "" : in.company().trim();
        if (structure.isEmpty() && (!estClient || estEntreprise)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La raison sociale est requise pour ce type de compte");
        }

        String rccm = in.rccm() == null ? "" : in.rccm().trim();
        String dfe = in.dfe() == null ? "" : in.dfe().trim();
        String emailResponsable = in.managerEmail() == null ? "" : in.managerEmail().trim();
        if (estEntreprise) {
            if (rccm.isEmpty() || dfe.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Le RCCM et la DFE sont requis pour un compte entreprise");
            }
            if (emailResponsable.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "L'email du responsable est requis pour un compte entreprise");
            }
            if (in.managerIdDocument() == null || blank(in.managerIdDocument().contentBase64())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "La pièce d'identité du gérant est requise pour un compte entreprise");
            }
        }

        if (in.email() != null && !in.email().isBlank()
                && !in.email().trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'adresse email ne semble pas valide");
        }
        if (in.email() != null && !in.email().isBlank()
                && userRepository.findByEmailIgnoreCase(in.email()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un compte existe déjà avec cet email");
        }
        if (cleTelephone != null && userRepository.findByPhoneKey(cleTelephone).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un compte existe déjà avec ce numéro");
        }

        UserAccount user = new UserAccount();
        user.id = "u-" + UUID.randomUUID().toString().substring(0, 8);
        user.name = name;
        user.role = requestedRole;
        user.company = structure;
        user.email = in.email() == null ? "" : in.email().trim();
        user.phone = in.phone() == null ? "" : in.phone().trim();
        user.phoneKey = cleTelephone;
        user.city = in.city() == null ? "" : in.city().trim();
        user.clientType = typeClient;
        user.rccm = rccm;
        user.dfe = dfe;
        user.managerEmail = emailResponsable;
        user.passwordHash = encoder.encode(password);
        user = userRepository.save(user);

        if (estEntreprise) {
            storeManagerId(user.id, in.managerIdDocument());
        }
        audit.record("ACCOUNT_REGISTERED", "USER", user.id, user.role,
                ci.volta.backend.account.EmailMask.mask(user.email));
        java.util.List<ci.volta.backend.model.AccountCode> flow = accountCodes.lockFlow(
                accountCodes.signupFlowFor(user, ip), ci.volta.backend.model.AccountCode.SIGNUP);
        return SignupPending.of(accountCodes.send(flow, user, user.email, ip));
    }

    /** Compte non vérifié qui revient : le parcours de code, sans envoi automatique. */
    private ci.volta.backend.account.AuthRefusal notVerified(UserAccount user, String ip) {
        java.util.List<ci.volta.backend.model.AccountCode> flow = accountCodes.lockFlow(
                accountCodes.signupFlowFor(user, ip), ci.volta.backend.model.AccountCode.SIGNUP);
        ci.volta.backend.account.AccountCodeService.FlowView v = accountCodes.view(flow);
        return new ci.volta.backend.account.AuthRefusal(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
                "Confirmez votre adresse e-mail pour vous connecter.")
                .with("flowId", v.flowId())
                .with("maskedEmail", v.maskedEmail())
                .with("resendInSeconds", v.resendInSeconds());
    }

    /** Renvoie un code d'inscription (60 s minimum entre deux envois). */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public SignupPending resendSignup(String flowId, String ip) {
        java.util.List<ci.volta.backend.model.AccountCode> flow =
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.SIGNUP);
        UserAccount user = userRepository.findById(flow.get(0).userId).orElse(null);
        if (user == null || user.emailVerifiedAt != null) {
            throw new ci.volta.backend.account.AuthRefusal(HttpStatus.CONFLICT, "ALREADY_VERIFIED",
                    "Cette adresse est déjà confirmée. Connectez-vous.");
        }
        return SignupPending.of(accountCodes.send(flow, user, user.email, ip));
    }

    /** L'état d'un parcours d'inscription (écran rechargé). */
    @Transactional
    public SignupPending signupStatus(String flowId) {
        return SignupPending.of(accountCodes.view(
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.SIGNUP)));
    }

    /** Le bon code : l'adresse est vérifiée et la session s'ouvre. */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public AuthResult verifySignup(String flowId, String code) {
        java.util.List<ci.volta.backend.model.AccountCode> flow =
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.SIGNUP);
        UserAccount user = userRepository.findById(flow.get(0).userId).orElseThrow(() ->
                new ci.volta.backend.account.AuthRefusal(HttpStatus.NOT_FOUND, "FLOW_NOT_FOUND",
                        "Cette demande n'est plus valable. Recommencez depuis le début."));
        accountCodes.verify(flow, code);
        boolean first = user.emailVerifiedAt == null;
        if (first) {
            user.emailVerifiedAt = accountCodes.now();
            user = userRepository.save(user);
            audit.record("ACCOUNT_VERIFIED", "USER", user.id, user.role,
                    ci.volta.backend.account.EmailMask.mask(user.email));
            ci.volta.backend.messaging.EmailLayout.Content c = ci.volta.backend.account.AccountEmails.welcome(user);
            brevo.send(new ci.volta.backend.messaging.BrevoService.Email("account.welcome",
                    java.util.List.of(new ci.volta.backend.messaging.BrevoService.Recipient(user.email, user.name)),
                    "VOLTA | Bienvenue", c.html(), c.text(), java.util.List.of()));
        }
        return new AuthResult(createSession(user.id).token, user, first);
    }

    // ------------------------------------------------------------------ mot de passe oublié

    /** Étape 1 : l'identifiant ; la réponse est la même que le compte existe ou non. */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public ci.volta.backend.account.AccountCodeService.FlowView startPasswordReset(String identifiant, String ip) {
        String saisie = identifiant == null ? "" : identifiant.trim();
        if (saisie.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Saisissez votre e-mail ou votre téléphone.");
        }
        accountCodes.requireResetStartAllowed(ip);
        boolean numero = PhoneKey.ressembleAUnNumero(saisie);
        String cle = numero ? PhoneKey.of(saisie) : saisie.toLowerCase(java.util.Locale.ROOT);
        if (cle == null) cle = saisie;
        UserAccount user = (numero ? userRepository.findByPhoneKey(cle) : userRepository.findByEmailIgnoreCase(saisie))
                .orElse(null);
        boolean joignable = user != null && user.email != null && user.email.contains("@") && user.passwordHash != null;
        String masque;
        if (joignable) {
            masque = ci.volta.backend.account.EmailMask.mask(user.email);
        } else if (!numero && saisie.contains("@")) {
            // Saisie d'une adresse inconnue : son propre masque, comme pour un vrai compte.
            masque = ci.volta.backend.account.EmailMask.mask(saisie);
        } else {
            masque = accountCodes.decoyMask(cle);
        }
        ci.volta.backend.model.AccountCode row = accountCodes.open(ci.volta.backend.model.AccountCode.PASSWORD_RESET,
                joignable ? user : null, accountCodes.identifierHash(cle), masque, ip);
        audit.record("PASSWORD_RESET_STARTED", "USER", joignable ? user.id : "", "", masque);
        return accountCodes.view(java.util.List.of(row));
    }

    /**
     * Étape 2 : l'adresse complétée. Si elle est la bonne, le code part ;
     * sinon rien ne part. La réponse est identique dans les deux cas.
     */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public ci.volta.backend.account.AccountCodeService.FlowView confirmResetEmail(String flowId, String email, String ip) {
        java.util.List<ci.volta.backend.model.AccountCode> flow =
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.PASSWORD_RESET);
        accountCodes.requireEmailAttemptsLeft(flow);
        String saisie = email == null ? "" : email.trim();
        UserAccount user = flow.get(0).userId == null ? null : userRepository.findById(flow.get(0).userId).orElse(null);
        boolean match = user != null && user.email != null && !saisie.isEmpty()
                && java.security.MessageDigest.isEqual(
                        user.email.trim().toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        saisie.toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (match) {
            accountCodes.markEmailConfirmed(flow);
            return accountCodes.send(flow, user, user.email, ip);
        }
        accountCodes.countEmailMiss(flow);
        return accountCodes.send(flow, null, null, ip);
    }

    /** Renvoi du code : seulement vers une adresse déjà confirmée, sinon simulé. */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public ci.volta.backend.account.AccountCodeService.FlowView resendReset(String flowId, String ip) {
        java.util.List<ci.volta.backend.model.AccountCode> flow =
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.PASSWORD_RESET);
        UserAccount user = flow.get(0).userId == null ? null : userRepository.findById(flow.get(0).userId).orElse(null);
        if (user != null && accountCodes.emailConfirmed(flow)) {
            return accountCodes.send(flow, user, user.email, ip);
        }
        return accountCodes.send(flow, null, null, ip);
    }

    /** Étape 3 : le code ; rend un jeton à usage unique pour choisir le mot de passe. */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public String verifyResetCode(String flowId, String code) {
        java.util.List<ci.volta.backend.model.AccountCode> flow =
                accountCodes.lockFlow(flowId, ci.volta.backend.model.AccountCode.PASSWORD_RESET);
        ci.volta.backend.model.AccountCode ok = accountCodes.verify(flow, code);
        return accountCodes.issueResetToken(ok);
    }

    /**
     * Étape 4 : le nouveau mot de passe. Les autres sessions sont coupées (leur
     * expiration est ramenée à maintenant), une nouvelle s'ouvre, et le
     * titulaire reçoit « Votre mot de passe a été modifié ».
     */
    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public AuthResult resetPassword(String resetToken, String newPassword, String userAgent) {
        String userId = accountCodes.peekResetToken(resetToken);
        UserAccount user = userRepository.findById(userId).orElseThrow(() ->
                new ci.volta.backend.account.AuthRefusal(HttpStatus.GONE, "RESET_EXPIRED",
                        "Cette demande a expiré. Recommencez depuis « Mot de passe oublié »."));
        refuseSuspendedStaff(user);
        ci.volta.backend.account.PasswordPolicy.require(newPassword, user.name, user.email);
        accountCodes.consumeResetToken(resetToken);
        user.passwordHash = encoder.encode(newPassword);
        // Le code reçu prouve aussi que l'adresse fonctionne.
        if (user.emailVerifiedAt == null) user.emailVerifiedAt = accountCodes.now();
        user = userRepository.save(user);
        String now = accountCodes.now().toString();
        int coupees = 0;
        for (SessionToken s : sessionRepository.findByUserId(user.id)) {
            s.expiresAt = now;
            sessionRepository.save(s);
            coupees++;
        }
        audit.record("PASSWORD_RESET_DONE", "USER", user.id, user.role, "sessions fermées : " + coupees);
        ci.volta.backend.messaging.EmailLayout.Content c = ci.volta.backend.account.AccountEmails.passwordChanged(
                user, accountCodes.now(), ci.volta.backend.account.AccountEmails.device(userAgent));
        brevo.send(new ci.volta.backend.messaging.BrevoService.Email("account.password.changed",
                java.util.List.of(new ci.volta.backend.messaging.BrevoService.Recipient(user.email, user.name)),
                "VOLTA | Votre mot de passe a été modifié", c.html(), c.text(), java.util.List.of()));
        throttle.succes(user.email == null ? "" : user.email.trim());
        if (user.phoneKey != null) throttle.succes(user.phoneKey);
        return new AuthResult(createSession(user.id).token, user);
    }

    /**
     * Le titulaire connecté change son propre mot de passe.
     *
     * Le mot de passe actuel est redemandé : un onglet resté ouvert ne suffit
     * pas à prendre le compte. Les autres appareils sont déconnectés et une
     * session neuve est rendue à celui-ci. Un refus répond 400 et non 401 :
     * l'application lit 401 comme « session expirée ».
     */
    @Transactional(noRollbackFor = {ci.volta.backend.account.AuthRefusal.class, ResponseStatusException.class})
    public AuthResult changePassword(String userId, String current, String next, String userAgent) {
        UserAccount user = userRepository.findById(userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session invalide"));
        String cle = "changement:" + user.id;
        if (throttle.bloque(cle)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Trop d'essais. Réessayez dans quelques minutes.");
        }
        if (user.passwordHash == null || !encoder.matches(current == null ? "" : current, user.passwordHash)) {
            throttle.echec(cle);
            throw new ci.volta.backend.account.AuthRefusal(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD",
                    "Le mot de passe actuel est incorrect.");
        }
        ci.volta.backend.account.PasswordPolicy.require(next, user.name, user.email);
        if (encoder.matches(next, user.passwordHash)) {
            throw new ci.volta.backend.account.AuthRefusal(HttpStatus.BAD_REQUEST, "SAME_PASSWORD",
                    "Choisissez un mot de passe différent de l'actuel.");
        }
        throttle.succes(cle);
        user.passwordHash = encoder.encode(next);
        user = userRepository.save(user);
        int coupees = closeSessions(user.id);
        audit.record("PASSWORD_CHANGED", "USER", user.id, user.role, "sessions fermées : " + coupees);
        if (user.email != null && user.email.contains("@")) {
            ci.volta.backend.messaging.EmailLayout.Content c = ci.volta.backend.account.AccountEmails.passwordChanged(
                    user, accountCodes.now(), ci.volta.backend.account.AccountEmails.device(userAgent));
            brevo.send(new ci.volta.backend.messaging.BrevoService.Email("account.password.changed",
                    java.util.List.of(new ci.volta.backend.messaging.BrevoService.Recipient(user.email, user.name)),
                    "VOLTA | Votre mot de passe a été modifié", c.html(), c.text(), java.util.List.of()));
        }
        return new AuthResult(createSession(user.id).token, user);
    }

    /** Ferme toutes les sessions d'un compte ; rend leur nombre. */
    public int closeSessions(String userId) {
        java.util.List<SessionToken> ouvertes = sessionRepository.findByUserId(userId);
        sessionRepository.deleteAll(ouvertes);
        return ouvertes.size();
    }

    /**
     * Un compte interne suspendu n'entre plus.
     *
     * Client et fournisseur suspendus gardent la lecture de leurs dossiers (le
     * service refuse leurs engagements) ; un technicien ou un administrateur
     * n'a rien à lire une fois écarté.
     */
    private static void refuseSuspendedStaff(UserAccount user) {
        boolean interne = "TECHNICAL".equalsIgnoreCase(user.role) || "ADMIN".equalsIgnoreCase(user.role);
        if (interne && user.suspendedAt != null) {
            throw new ci.volta.backend.account.AuthRefusal(HttpStatus.FORBIDDEN, "ACCOUNT_SUSPENDED",
                    "Votre compte est suspendu. Contactez VOLTA.");
        }
    }

    /**
     * Range la pièce du gérant.
     *
     * Elle est décodée avant d'être rangée : une chaîne qui n'est pas du base64
     * se stocke sans broncher et ne se découvre qu'au téléchargement, le jour
     * où l'administration en a besoin pour valider le dossier.
     */
    private void storeManagerId(String userId, DocumentInput doc) {
        byte[] decoded;
        try {
            decoded = java.util.Base64.getDecoder().decode(doc.contentBase64());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La pièce d'identité du gérant est illisible");
        }
        if (decoded.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La pièce d'identité du gérant est vide");
        }
        if (decoded.length > MAX_DOCUMENT_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La pièce d'identité du gérant dépasse 5 Mo");
        }

        CompanyDocument d = new CompanyDocument();
        d.id = "doc-" + UUID.randomUUID().toString().substring(0, 8);
        d.userId = userId;
        d.kind = CompanyDocument.KIND_MANAGER_ID;
        d.originalName = blank(doc.name()) ? "piece-gerant" : doc.name().trim();
        d.contentType = blank(doc.type()) ? "application/octet-stream" : doc.type().trim();
        d.size = decoded.length;
        d.uploadedAt = java.time.Instant.now().toString();
        d.contentBase64 = doc.contentBase64();
        companyDocuments.save(d);
    }

    private static boolean blank(String v) {
        return v == null || v.isBlank();
    }

    /**
     * Connexion par adresse ou par numéro.
     *
     * Le client s'inscrit avec son seul numéro : exiger une adresse ici lui
     * fermerait la porte du compte qu'on vient de lui ouvrir. La saisie est donc
     * lue pour ce qu'elle est — dix chiffres valent un numéro, le reste vaut une
     * adresse — plutôt que de demander à l'utilisateur de déclarer laquelle il
     * emploie.
     *
     * Le message d'échec ne distingue pas le compte inconnu du mot de passe
     * faux : le faire dirait à qui essaie si un numéro est inscrit chez nous.
     */
    public AuthResult login(String identifiant, String password) {
        return login(identifiant, password, null);
    }

    @Transactional(noRollbackFor = ci.volta.backend.account.AuthRefusal.class)
    public AuthResult login(String identifiant, String password, String ip) {
        String saisie = identifiant == null ? "" : identifiant.trim();
        // Un numéro saisi « 07 00 00 00 00 » ou « +2250700000000 » est le même
        // compte : le compteur porte sur la clé normalisée.
        String cleNumero = PhoneKey.ressembleAUnNumero(saisie) ? PhoneKey.of(saisie) : null;
        String cleThrottle = cleNumero != null ? cleNumero : saisie;
        if (throttle.bloque(cleThrottle)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Trop de tentatives de connexion. Réessayez dans quelques minutes.");
        }

        UserAccount user = (PhoneKey.ressembleAUnNumero(saisie)
                ? userRepository.findByPhoneKey(PhoneKey.of(saisie))
                : userRepository.findByEmailIgnoreCase(saisie))
                .orElse(null);

        if (user == null || user.passwordHash == null
                || !encoder.matches(password == null ? "" : password, user.passwordHash)) {
            throttle.echec(cleThrottle);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Identifiant ou mot de passe incorrect");
        }
        throttle.succes(cleThrottle);
        refuseSuspendedStaff(user);
        // Le mot de passe est bon : on peut dire, à son seul titulaire, que
        // l'adresse reste à confirmer — et lui proposer le code.
        if (user.emailVerifiedAt == null) {
            throw notVerified(user, ip);
        }
        return new AuthResult(createSession(user.id).token, user);
    }

    /** Validates the token, extends the session (sliding expiry) and returns the user. */
    public UserAccount me(String token) {
        SessionToken session = getValidSession(token);
        session.expiresAt = Instant.now().plus(sessionDurationDays, ChronoUnit.DAYS).toString();
        sessionRepository.save(session);
        return userRepository.findById(session.userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session invalide"));
    }

    /**
     * Résout l'utilisateur d'un jeton sans prolonger la session ni lever
     * d'exception.
     *
     * Destiné au filtre d'authentification, appelé à chaque requête : y
     * réutiliser {@link #me(String)} écrirait en base à chaque appel et
     * transformerait un simple GET en écriture. Un jeton absent ou expiré rend
     * un Optional vide, la chaîne de sécurité décidant seule du code de retour.
     */
    @Transactional(readOnly = true)
    public Optional<UserAccount> resolveUser(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return sessionRepository.findById(token)
                .filter(s -> {
                    try {
                        return Instant.parse(s.expiresAt).isAfter(Instant.now());
                    } catch (RuntimeException e) {
                        // Date illisible : la session est traitée comme invalide
                        // plutôt que de faire échouer la requête.
                        return false;
                    }
                })
                .flatMap(s -> userRepository.findById(s.userId));
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessionRepository.deleteById(token);
        }
    }

    private SessionToken getValidSession(String token) {
        sessionRepository.deleteByExpiresAtLessThan(Instant.now().toString());
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session requise");
        }
        return sessionRepository.findById(token)
                .filter(s -> Instant.parse(s.expiresAt).isAfter(Instant.now()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expirée"));
    }

    private SessionToken createSession(String userId) {
        SessionToken session = new SessionToken();
        session.token = UUID.randomUUID().toString() + UUID.randomUUID();
        session.userId = userId;
        session.createdAt = Instant.now().toString();
        session.expiresAt = Instant.now().plus(sessionDurationDays, ChronoUnit.DAYS).toString();
        return sessionRepository.save(session);
    }
}

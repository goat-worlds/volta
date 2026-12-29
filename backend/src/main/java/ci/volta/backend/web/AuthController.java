package ci.volta.backend.web;

import ci.volta.backend.model.UserAccount;
import ci.volta.backend.account.AccountCodeService;
import ci.volta.backend.security.CurrentUser;
import ci.volta.backend.security.PublicRateLimitFilter;
import jakarta.servlet.http.HttpServletRequest;
import ci.volta.backend.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /**
     * Le rôle, la raison sociale et la ville sont facultatifs dans le contrat :
     * un client s'inscrit sans les renseigner. AuthService refuse les
     * combinaisons incohérentes — un rôle non attribuable, ou un fournisseur
     * sans structure.
     */
    public record RegisterRequest(String name, String email, String phone, String password,
                                  String role, String company, String city,
                                  /* Particulier ou entreprise — seul un client en porte un. */
                                  String clientType, String rccm, String dfe, String managerEmail,
                                  AuthService.DocumentInput managerIdDocument) {
    }

    public record LoginRequest(String email, String password) {
    }

    public record AuthResponse(String token, UserAccount user) {
    }

    private final AuthService authService;
    private final CurrentUser currentUser;
    private final ci.volta.backend.repository.NotificationRepository notifications;
    private final ci.volta.backend.service.MailService mail;

    public AuthController(AuthService authService, CurrentUser currentUser,
                          ci.volta.backend.repository.NotificationRepository notifications,
                          ci.volta.backend.service.MailService mail) {
        this.authService = authService;
        this.currentUser = currentUser;
        this.notifications = notifications;
        this.mail = mail;
    }

    /**
     * Une inscription professionnelle attend l'administration : un fournisseur,
     * une équipe technique ou une entreprise doivent être vus, leur contrat
     * validé, avant de pouvoir travailler. Rien ne le signalait — le compte
     * attendait jusqu'à ce que quelqu'un ouvre la liste des utilisateurs.
     *
     * Le particulier n'est pas signalé : il n'a rien à faire valider.
     */
    private void signalerInscription(UserAccount u) {
        String libelle = switch (u.role == null ? "" : u.role) {
            case "SUPPLIER" -> "fournisseur";
            case "TECHNICAL" -> "équipe technique";
            case "CLIENT" -> "ENTREPRISE".equals(u.clientType) ? "entreprise cliente" : null;
            default -> null;
        };
        if (libelle == null) {
            return;
        }
        String structure = u.company == null || u.company.isBlank() ? "(sans raison sociale)" : u.company;
        notifications.save(ci.volta.backend.model.Notification.forRole(
                "n-" + java.util.UUID.randomUUID().toString().substring(0, 8), CurrentUser.ROLE_ADMIN,
                "Nouvelle inscription " + libelle + " : " + structure, java.time.LocalDate.now().toString()));
        mail.alertTeam("Nouvelle inscription " + libelle,
                "Un compte " + libelle + " vient d'être créé sur VOLTA : " + structure + ".\n\n"
                + "Dossier à examiner dans la console d'administration.");
    }

    /**
     * Inscription : le compte est créé NON vérifié, sans session, et un code
     * part à l'adresse saisie. La session s'ouvre à {@code /signup/verify}.
     */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthService.SignupPending register(@RequestBody RegisterRequest body, HttpServletRequest http) {
        return authService.register(new AuthService.RegisterInput(
                body.name(), body.email(), body.phone(), body.password(),
                body.role(), body.company(), body.city(),
                body.clientType(), body.rccm(), body.dfe(), body.managerEmail(),
                body.managerIdDocument()), PublicRateLimitFilter.clientIp(http));
    }

    public record FlowRequest(String flowId) {
    }

    public record CodeRequest(String flowId, String code) {
    }

    @PostMapping("/signup/status")
    public AuthService.SignupPending signupStatus(@RequestBody FlowRequest body) {
        return authService.signupStatus(body.flowId());
    }

    @PostMapping("/signup/resend")
    public AuthService.SignupPending resendSignup(@RequestBody FlowRequest body, HttpServletRequest http) {
        return authService.resendSignup(body.flowId(), PublicRateLimitFilter.clientIp(http));
    }

    /**
     * Le bon code : adresse vérifiée, session ouverte. À la première
     * vérification, l'administration est prévenue des profils professionnels,
     * comme le faisait l'inscription jusqu'ici.
     */
    @PostMapping("/signup/verify")
    public AuthResponse verifySignup(@RequestBody CodeRequest body) {
        AuthService.AuthResult result = authService.verifySignup(body.flowId(), body.code());
        if (result.justVerified()) {
            signalerInscription(result.user());
        }
        return new AuthResponse(result.token(), result.user());
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest body, HttpServletRequest http) {
        // Le corps nomme encore le champ « email » : c'est le contrat déjà publié,
        // et les clients installés l'envoient sous ce nom. Il transporte
        // maintenant une adresse ou un numéro, et c'est le service qui tranche.
        AuthService.AuthResult result = authService.login(body.email(), body.password(),
                PublicRateLimitFilter.clientIp(http));
        return new AuthResponse(result.token(), result.user());
    }

    // ------------------------------------------------------------------ mot de passe oublié

    public record ResetStartRequest(String identifier) {
    }

    public record ResetEmailRequest(String flowId, String email) {
    }

    public record ResetTokenResponse(String resetToken) {
    }

    public record ResetPasswordRequest(String resetToken, String password) {
    }

    @PostMapping("/password/start")
    public AccountCodeService.FlowView startReset(@RequestBody ResetStartRequest body, HttpServletRequest http) {
        return authService.startPasswordReset(body.identifier(), PublicRateLimitFilter.clientIp(http));
    }

    @PostMapping("/password/email")
    public AccountCodeService.FlowView confirmResetEmail(@RequestBody ResetEmailRequest body, HttpServletRequest http) {
        return authService.confirmResetEmail(body.flowId(), body.email(), PublicRateLimitFilter.clientIp(http));
    }

    @PostMapping("/password/resend")
    public AccountCodeService.FlowView resendReset(@RequestBody FlowRequest body, HttpServletRequest http) {
        return authService.resendReset(body.flowId(), PublicRateLimitFilter.clientIp(http));
    }

    @PostMapping("/password/verify")
    public ResetTokenResponse verifyReset(@RequestBody CodeRequest body) {
        return new ResetTokenResponse(authService.verifyResetCode(body.flowId(), body.code()));
    }

    @PostMapping("/password/reset")
    public AuthResponse resetPassword(@RequestBody ResetPasswordRequest body, HttpServletRequest http) {
        AuthService.AuthResult result = authService.resetPassword(body.resetToken(), body.password(),
                http.getHeader("User-Agent"));
        return new AuthResponse(result.token(), result.user());
    }

    public record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    /** Changer son propre mot de passe, quel que soit le rôle. */
    @PostMapping("/password/change")
    public AuthResponse changePassword(@RequestBody ChangePasswordRequest body, HttpServletRequest http) {
        AuthService.AuthResult result = authService.changePassword(currentUser.requireId(),
                body.currentPassword(), body.newPassword(), http.getHeader("User-Agent"));
        return new AuthResponse(result.token(), result.user());
    }

    /**
     * Utilisateur de la session en cours.
     *
     * Lisait le jeton dans X-Session-Token uniquement : un appel portant le
     * jeton dans l'en-tête Authorization — que le filtre accepte pourtant —
     * repartait en 401. On s'appuie sur le contexte de sécurité, déjà peuplé
     * par le filtre, quelle que soit la forme de l'en-tête.
     */
    @GetMapping("/me")
    public UserAccount me() {
        return currentUser.require();
    }

    @PostMapping("/logout")
    public void logout(@RequestHeader(value = "X-Session-Token", required = false) String token) {
        authService.logout(token);
    }
}

package ma.aquaops.assets.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import ma.aquaops.assets.audit.AuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dedicated, realm-scoped identity administration; no administrator password is used. */
@RestController
@RequestMapping("/api/assets/users")
public class UserManagementController {
    private static final Set<String> ROLES = Set.of("administrateur", "superviseur", "operateur", "technicien");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final AuditService audit;
    private final String base;
    private final String secret;
    private final String client;

    public UserManagementController(JsonMapper json, AuditService audit,
            @Value("${KEYCLOAK_BASE_URL:http://localhost:8180}") String base,
            @Value("${KEYCLOAK_USER_ADMIN_CLIENT_ID:aquaops-user-admin}") String client,
            @Value("${KEYCLOAK_USER_ADMIN_CLIENT_SECRET:}") String secret) {
        this.json = json; this.audit = audit; this.base = base.replaceAll("/+$", "");
        this.client = client; this.secret = secret;
    }

    public record UserView(String id, String username, String firstName, String lastName, String email,
                           boolean enabled, List<String> roles, boolean protectedAccount, boolean otpRequired) {}
    public record UserPage(List<UserView> content, boolean hasMore) {}
    public record CreateUser(@NotBlank @Pattern(regexp="[A-Za-z0-9._-]{3,64}") String username,
                             @NotBlank @Size(max=100) String firstName, @NotBlank @Size(max=100) String lastName,
                             @NotBlank @Email @Size(max=254) String email, @NotBlank String role,
                             @NotBlank @Size(min=12,max=128) String password) {}
    public record Profile(@NotBlank @Size(max=100) String firstName, @NotBlank @Size(max=100) String lastName,
                          @NotBlank @Email @Size(max=254) String email) {}
    public record RoleChange(@NotBlank String role) {}
    public record EnabledChange(@NotNull Boolean enabled) {}
    public record PasswordChange(@NotBlank @Size(min=12,max=128) String password) {}

    @GetMapping
    public UserPage list(@RequestParam(defaultValue="0") int page, JwtAuthenticationToken actor) {
        String token = authorized(actor);
        if (page < 0 || page > 10000) throw error(HttpStatus.BAD_REQUEST, "Page invalide");
        JsonNode raw = get(token, "/users?first=" + page*25 + "&max=26&briefRepresentation=false");
        List<UserView> result = new ArrayList<>();
        int index = 0;
        for (JsonNode user : raw) {
            if (index++ == 25) break;
            if (!serviceAccount(user)) result.add(view(token, user));
        }
        return new UserPage(result, raw.size() > 25);
    }

    public record Technician(String username, String firstName, String lastName) {}

    @GetMapping("/technicians")
    public List<Technician> technicians(JwtAuthenticationToken actor) {
        String token = authorized(actor, Set.of("administrateur", "superviseur"));
        List<Technician> result = new ArrayList<>();
        // Pagination exhaustive, sans divulguer email, identifiant interne ou rôles des autres comptes.
        for (int first = 0; first < 10000; first += 100) {
            JsonNode page = get(token, "/users?first=" + first + "&max=100&briefRepresentation=false");
            for (JsonNode user : page) {
                if (activeTechnician(token, user)) result.add(new Technician(user.path("username").asString(""),
                    user.path("firstName").asString(""), user.path("lastName").asString("")));
            }
            if (page.size() < 100) {
                result.sort(Comparator.comparing(Technician::username));
                return result;
            }
        }
        throw error(HttpStatus.SERVICE_UNAVAILABLE, "Annuaire trop volumineux : contacter le support");
    }

    public record Contact(String id, String username, String firstName, String lastName, List<String> roles) {}

    /** Annuaire de communication minimal : aucun email, secret, ni action d'administration. */
    @GetMapping("/contacts")
    public List<Contact> contacts(JwtAuthenticationToken actor) {
        String token = authorized(actor, ROLES);
        List<Contact> result = new ArrayList<>();
        String senderId = actor.getToken().getSubject();
        // Limite explicite et echec ferme : ne jamais retourner un annuaire tronque.
        for (int first = 0; first < 1000; first += 100) {
            JsonNode page = get(token, "/users?first=" + first + "&max=100&briefRepresentation=false");
            for (JsonNode user : page) {
                if (!user.path("enabled").asBoolean(false) || serviceAccount(user)) continue;
                String id = user.path("id").asString(""); validateId(id);
                if (id.equals(senderId) || id.length() > 100) continue;
                String username = user.path("username").asString("");
                if (username.isBlank() || username.length() > 100) continue;
                List<String> allowed = roles(token, id, true).stream().filter(ROLES::contains).toList();
                if (!allowed.isEmpty()) result.add(new Contact(id, username, user.path("firstName").asString(""),
                    user.path("lastName").asString(""), allowed));
            }
            if (page.size() < 100) {
                result.sort(Comparator.comparing(Contact::username));
                return result;
            }
        }
        throw error(HttpStatus.SERVICE_UNAVAILABLE, "Annuaire trop volumineux : contacter le support");
    }

    public String requireTechnician(JwtAuthenticationToken actor, String username) {
        String token = authorized(actor, Set.of("administrateur", "superviseur"));
        if (username == null || username.isBlank() || username.length() > 128)
            throw error(HttpStatus.BAD_REQUEST, "Technicien invalide");
        for (JsonNode user : get(token, "/users?username=" + encode(username) + "&exact=true&max=2")) {
            if (username.equals(user.path("username").asString("")) && activeTechnician(token, user)) return user.path("id").asString("");
        }
        throw error(HttpStatus.CONFLICT, "Technicien absent, désactivé ou rôle révoqué");
    }

    private boolean activeTechnician(String token, JsonNode user) {
        if (!user.path("enabled").asBoolean(false) || serviceAccount(user)) return false;
        String id = user.path("id").asString(""); validateId(id);
        return roles(token, id, true).contains("technicien");
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public synchronized UserView create(@Valid @RequestBody CreateUser request, JwtAuthenticationToken actor) {
        String token = authorized(actor); checkRole(request.role());
        if (request.username().toLowerCase(Locale.ROOT).startsWith("service-account-")) throw error(HttpStatus.BAD_REQUEST,"Identifiant réservé");
        // Create disabled first, so a partial provisioning cannot grant access.
        audit.record("USER_CREATE_REQUEST", "USER", request.username(), "Création demandée");
        Map<String,Object> body = new LinkedHashMap<>();
        body.put("username", request.username()); body.put("firstName", request.firstName());
        body.put("lastName", request.lastName()); body.put("email", request.email()); body.put("enabled", false);
        body.put("requiredActions", List.of("UPDATE_PASSWORD", "CONFIGURE_TOTP"));
        body.put("credentials", List.of(Map.of("type","password","value",request.password(),"temporary",true)));
        HttpResponse<String> response = admin(token, "POST", "/users", body);
        String location = response.headers().firstValue("Location").orElse("");
        String id = location.substring(location.lastIndexOf('/')+1);
        validateId(id);
        setRole(token, id, request.role());
        admin(token, "PUT", "/users/"+id, Map.of("enabled",true));
        audit.record("USER_CREATE", "USER", id, "Compte créé : " + request.username() + ", rôle " + request.role());
        return view(token, get(token,"/users/"+id));
    }

    @PutMapping("/{id}/profile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void profile(@PathVariable String id, @Valid @RequestBody Profile request, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor);
        audit.record("USER_UPDATE_REQUEST","USER",id,"Modification du profil demandée");
        admin(token,"PUT","/users/"+id,Map.of("firstName",request.firstName(),"lastName",request.lastName(),"email",request.email(),"emailVerified",false));
        audit.record("USER_UPDATE","USER",id,"Profil modifié");
    }

    @PutMapping("/{id}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void role(@PathVariable String id, @Valid @RequestBody RoleChange request, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor); checkRole(request.role());
        audit.record("USER_ROLE_REQUEST","USER",id,"Changement demandé : "+request.role());
        // Remove existing business roles before adding the new role (fail closed).
        if (request.role().equals("administrateur") || request.role().equals("superviseur")) requireOtp(token,id);
        revoke(token,id); setRole(token,id,request.role()); revoke(token,id);
        audit.record("USER_ROLE","USER",id,"Rôle attribué : "+request.role());
    }

    @PutMapping("/{id}/enabled")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void enabled(@PathVariable String id, @Valid @RequestBody EnabledChange request, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor);
        audit.record("USER_ENABLED_REQUEST","USER",id,"Activation demandée : "+request.enabled());
        admin(token,"PUT","/users/"+id,Map.of("enabled",request.enabled()));
        if (!request.enabled()) revoke(token,id);
        audit.record("USER_ENABLED","USER",id,"Compte actif : "+request.enabled());
    }

    @PutMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void password(@PathVariable String id, @Valid @RequestBody PasswordChange request, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor);
        audit.record("USER_PASSWORD_REQUEST","USER",id,"Réinitialisation demandée");
        admin(token,"PUT","/users/"+id+"/reset-password",Map.of("type","password","value",request.password(),"temporary",true));
        revoke(token,id);
        audit.record("USER_PASSWORD","USER",id,"Mot de passe temporaire défini");
    }

    @PostMapping("/{id}/mfa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void mfa(@PathVariable String id, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor);
        audit.record("USER_MFA_REQUEST","USER",id,"Configuration OTP demandée");
        requireOtp(token,id); revoke(token,id);
        audit.record("USER_MFA","USER",id,"Configuration OTP requise");
    }

    @PostMapping("/{id}/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void logout(@PathVariable String id, JwtAuthenticationToken actor) {
        String token = authorized(actor); mutable(token,id,actor);
        audit.record("USER_LOGOUT_REQUEST","USER",id,"Révocation demandée");
        revoke(token,id); audit.record("USER_LOGOUT","USER",id,"Sessions révoquées");
    }

    private String authorized(JwtAuthenticationToken actor) {
        return authorized(actor, Set.of("administrateur"));
    }

    private String authorized(JwtAuthenticationToken actor, Set<String> allowed) {
        if (actor == null || actor.getAuthorities().stream().noneMatch(a -> allowed.stream().anyMatch(r -> a.getAuthority().equals("ROLE_" + r))))
            throw error(HttpStatus.FORBIDDEN,"Rôle insuffisant");
        if (secret.isBlank()) throw error(HttpStatus.SERVICE_UNAVAILABLE,"Compte de service non configuré");
        String form = "grant_type=client_credentials&client_id="+encode(client)+"&client_secret="+encode(secret);
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base+"/realms/aquaops/protocol/openid-connect/token"))
                .timeout(Duration.ofSeconds(15)).header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build());
        if (r.statusCode()!=200) throw error(HttpStatus.BAD_GATEWAY,"Compte de service Keycloak indisponible");
        String token = json.readTree(r.body()).path("access_token").asString("");
        if (token.isBlank()) throw error(HttpStatus.BAD_GATEWAY,"Réponse Keycloak invalide");
        String id = actor.getToken().getSubject(); validateId(id);
        // Recheck live identity to reject stale administrative role claims.
        JsonNode user = get(token,"/users/"+id);
        if (!user.path("enabled").asBoolean(false) || serviceAccount(user) || roles(token,id,true).stream().noneMatch(allowed::contains))
            throw error(HttpStatus.FORBIDDEN,"Compte inactif ou rôle révoqué");
        return token;
    }

    private UserView view(String token, JsonNode user) {
        String id = user.path("id").asString(""); validateId(id);
        List<String> roles = roles(token,id,true);
        boolean protectedAccount = protectedAccount(token,user,roles);
        return new UserView(id,user.path("username").asString(""),user.path("firstName").asString(""),
                user.path("lastName").asString(""),user.path("email").asString(""),user.path("enabled").asBoolean(false),
                roles.stream().filter(ROLES::contains).toList(),protectedAccount,actions(user).contains("CONFIGURE_TOTP"));
    }
    private void mutable(String token,String id,JwtAuthenticationToken actor) {
        validateId(id);
        JsonNode user = get(token,"/users/"+id);
        if (id.equals(actor.getToken().getSubject()) || protectedAccount(token,user,roles(token,id,true)))
            throw error(HttpStatus.FORBIDDEN,"Compte protégé : utiliser la console de sécurité");
    }
    private boolean protectedAccount(String token,JsonNode user,List<String> roles) {
        if (serviceAccount(user) || roles.contains("administrateur")) return true;
        String id=user.path("id").asString("");
        // Do not mutate accounts with extra privileges or inherited group roles.
        if (get(token,"/users/"+id+"/groups?max=1").size()>0) return true;
        if (get(token,"/users/"+id+"/role-mappings").path("clientMappings").size()>0) return true;
        return roles(token,id,false).stream().anyMatch(r -> !ROLES.contains(r) && !r.equals("default-roles-aquaops"));
    }
    private static boolean serviceAccount(JsonNode u) {
        return !u.path("serviceAccountClientId").asString("").isBlank() || u.path("username").asString("").startsWith("service-account-");
    }
    private List<String> roles(String token,String id,boolean effective) {
        List<String> result=new ArrayList<>();
        for(JsonNode role:get(token,"/users/"+id+"/role-mappings/realm"+(effective?"/composite":""))) result.add(role.path("name").asString(""));
        return result;
    }
    private void setRole(String token,String id,String role) {
        JsonNode target=get(token,"/roles/"+role);
        if (target.path("composite").asBoolean(false)) throw error(HttpStatus.CONFLICT,"Rôle composite : configuration de sécurité à vérifier");
        List<JsonNode> remove=new ArrayList<>();
        for(JsonNode r:get(token,"/users/"+id+"/role-mappings/realm")) if(ROLES.contains(r.path("name").asString(""))) remove.add(r);
        if(!remove.isEmpty()) admin(token,"DELETE","/users/"+id+"/role-mappings/realm",remove);
        admin(token,"POST","/users/"+id+"/role-mappings/realm",List.of(target));
    }
    private static List<String> actions(JsonNode u) {
        List<String> result=new ArrayList<>(); for(JsonNode a:u.path("requiredActions")) result.add(a.asString("")); return result;
    }
    private void requireOtp(String token,String id) {
        Set<String> actions=new LinkedHashSet<>(actions(get(token,"/users/"+id))); actions.add("CONFIGURE_TOTP");
        admin(token,"PUT","/users/"+id,Map.of("requiredActions",actions));
    }
    private void revoke(String token,String id) { admin(token,"POST","/users/"+id+"/logout",null); }
    private JsonNode get(String token,String path) { return json.readTree(admin(token,"GET",path,null).body()); }
    private HttpResponse<String> admin(String token,String method,String path,Object body) {
        HttpRequest request=HttpRequest.newBuilder(URI.create(base+"/admin/realms/aquaops"+path)).timeout(Duration.ofSeconds(15))
                .header("Authorization","Bearer "+token).header("Content-Type","application/json")
                .method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        HttpResponse<String> r=send(request);
        if(r.statusCode()>=200 && r.statusCode()<300) return r;
        if(r.statusCode()==409) throw error(HttpStatus.CONFLICT,"Compte ou adresse déjà existants");
        if(r.statusCode()==404) throw error(HttpStatus.NOT_FOUND,"Objet Keycloak introuvable");
        if(r.statusCode()==400) throw error(HttpStatus.BAD_REQUEST,"Demande refusée par la politique Keycloak");
        throw error(HttpStatus.BAD_GATEWAY,"Opération Keycloak refusée ou indisponible");
    }
    private HttpResponse<String> send(HttpRequest req) {
        try { return http.send(req,HttpResponse.BodyHandlers.ofString()); }
        catch(InterruptedException e){Thread.currentThread().interrupt();throw error(HttpStatus.BAD_GATEWAY,"Communication interrompue");}
        catch(java.io.IOException e){throw error(HttpStatus.BAD_GATEWAY,"Keycloak injoignable");}
    }
    private static void checkRole(String role) { if(!ROLES.contains(role)) throw error(HttpStatus.BAD_REQUEST,"Rôle métier invalide"); }
    private static void validateId(String id) { if(id==null || !id.matches("[A-Za-z0-9_-]{1,128}")) throw error(HttpStatus.BAD_REQUEST,"Identifiant invalide"); }
    private static String encode(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    private static ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}

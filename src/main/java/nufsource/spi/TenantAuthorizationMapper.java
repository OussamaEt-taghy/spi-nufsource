package nufsource.spi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;
import org.keycloak.models.ClientSessionContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.OrganizationModel;
import org.keycloak.models.ProtocolMapperModel;
import org.keycloak.models.RoleModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.models.utils.RoleUtils;
import org.keycloak.organization.OrganizationProvider;
import org.keycloak.protocol.oidc.mappers.AbstractOIDCProtocolMapper;
import org.keycloak.protocol.oidc.mappers.OIDCAccessTokenMapper;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.representations.AccessToken;

/**
 * Mapper de protocole Keycloak qui enrichit le token d'acces avec le tenant
 * (organisation) de l'utilisateur et les permissions accordees a ses roles.
 */
public class TenantAuthorizationMapper extends AbstractOIDCProtocolMapper implements OIDCAccessTokenMapper {

    public static final String PROVIDER_ID = "nufsource-tenant-authorization-mapper";

    private static final Logger LOG = Logger.getLogger(TenantAuthorizationMapper.class);

    private final IamRepository iamRepository = new IamRepository();

     // Retourne l'identifiant technique unique de ce mapper dans Keycloak.
    @Override
    public String getId() {
        return PROVIDER_ID;
    }
     // Retourne la categorie sous laquelle ce mapper apparait dans la console admin.
    @Override
    public String getDisplayCategory() {
        return TOKEN_MAPPER_CATEGORY;
    }
     // Retourne le nom affiche pour ce mapper dans la console admin.
    @Override
    public String getDisplayType() {
        return "Nufsource Tenant Authorization Mapper";
    }
     // Retourne le texte d'aide affiche a cote de ce mapper dans la console admin.
    @Override
    public String getHelpText() {
        return "Adds the tenant (organization) and the user permissions to the access token.";
    }
    /**
     * Retourne les reglages de ce mapper dans la console admin.
     * Aucun n'est necessaire : la configuration vient des variables d'environnement.
     */
    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return List.of();
    }
    // Appele par Keycloak a chaque creation ou rafraichissement d'un token.
    // Ajoute les claims tenant au token ; rien n'est ajoute si l'utilisateur n'a pas d'organisation valide.
    @Override
    public AccessToken transformAccessToken(AccessToken token,
                                            ProtocolMapperModel mappingModel,
                                            KeycloakSession session,
                                            UserSessionModel userSession,
                                            ClientSessionContext clientSessionCtx) {
        UserModel user = userSession.getUser();
        Optional<OrganizationModel> organization = resolveOrganization(session, user);
        if (organization.isEmpty()) {
            LOG.warnf("User %s has no valid organization: no tenant claim added", user.getUsername());
            return token;
        }
        String schema = organization.get().getName();
        if (!IamRepository.isValidSchema(schema)) {
            LOG.errorf("Organization alias '%s' cannot be used as a schema name: no tenant claim added", schema);
            return token;
        }
        token.getOtherClaims().put("organization", schema);
        String tenantId = firstAttribute(organization.get(), "tenantId");
        if (tenantId != null) {
            token.getOtherClaims().put("tenantId", tenantId);
        }
        Set<String> roleIds = businessRoleIds(user);
        AuthorizationData authorization = loadAuthorization(schema, roleIds);
        token.getOtherClaims().put("authorization", new ArrayList<>(authorization.permissions()));
        token.getOtherClaims().put("group_permissions", toClaim(authorization.groupPermissions()));
        return token;
    }
    // Convertit les groupes en structure JSON simple :
    // { "groupe": { "permissions": [...], "operator": "AND" } }
    private Map<String, Map<String, Object>> toClaim(Map<String, AuthorizationData.GroupPermissions> groups) {
        Map<String, Map<String, Object>> claim = new HashMap<>();
        groups.forEach((name, group) -> claim.put(name, Map.of(
                "permissions", new ArrayList<>(group.permissions()),
                "operator", group.operator())));
        return claim;
    }
    // Charge les permissions des roles donnes depuis la base IAM.
    // Si la lecture echoue, l'erreur est loguee et aucune permission n'est accordee.
    private AuthorizationData loadAuthorization(String schema, Set<String> roleIds) {
        try {
            return iamRepository.load(schema, roleIds);
        } catch (Exception e) {
            LOG.errorf(e, "Could not read the permissions of tenant %s: no permission granted", schema);
            return AuthorizationData.empty();
        }
    }
    // Retourne les ids de tous les roles de l'utilisateur (herites des groupes et roles
    // composites inclus), sans les roles techniques crees par Keycloak.
    private Set<String> businessRoleIds(UserModel user) {
        return RoleUtils.getDeepUserRoleMappings(user).stream()
                .filter(role -> !isSystemRole(role))
                .map(RoleModel::getId)
                .collect(Collectors.toSet());
    }
    // Indique si un role est technique (cree par Keycloak, pas assigne par un administrateur).
    private boolean isSystemRole(RoleModel role) {
        String name = role.getName();
        return name.startsWith("default-roles-")
                || name.equals("offline_access")
                || name.equals("uma_authorization");
    }
    // Retourne l'organisation (tenant) de l'utilisateur.
    // Regle NUFSOURCE : un compte appartient a un seul tenant. Plusieurs appartenances
    // = erreur de configuration : aucun tenant n'est choisi (refus par securite).
    private Optional<OrganizationModel> resolveOrganization(KeycloakSession session, UserModel user) {
        OrganizationProvider provider = session.getProvider(OrganizationProvider.class);
        if (provider == null) {
            return Optional.empty();
        }
        
        List<OrganizationModel> memberships = provider.getByMember(user).collect(Collectors.toList());
        if (memberships.size() > 1) {
            LOG.errorf("User %s belongs to %d organizations, expected exactly one",
                    user.getUsername(), memberships.size());
            return Optional.empty();
        }
        return memberships.stream().findFirst();
    }
    // Retourne la premiere valeur d'un attribut d'organisation, ou null si l'attribut est absent.
    private String firstAttribute(OrganizationModel organization, String name) {
        Map<String, List<String>> attributes = organization.getAttributes();
        if (attributes == null) {
            return null;
        }
        List<String> values = attributes.get(name);
        return (values == null || values.isEmpty()) ? null : values.get(0);
    }
}

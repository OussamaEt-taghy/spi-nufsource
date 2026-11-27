package nufsource.spi;

import java.util.Map;
import java.util.Set;

/**
 * Permissions d'un utilisateur au sein d'un tenant.
 *
 * @param permissions      toutes les permissions accordees aux roles de l'utilisateur
 * @param groupPermissions chaque groupe de permissions avec ses permissions et son operateur
 */
public record AuthorizationData(Set<String> permissions, Map<String, GroupPermissions> groupPermissions) {

    /**
     * Un groupe de permissions.
     *
     * @param permissions les permissions du groupe accordees a l'utilisateur
     * @param operator    "AND" (toutes requises) ou "OR" (une seule suffit)
     */
    public record GroupPermissions(Set<String> permissions, String operator) {
    }

    // Retourne une instance sans aucune permission, utilisee quand rien n'est accorde ou en cas d'echec.
    public static AuthorizationData empty() {
        return new AuthorizationData(Set.of(), Map.of());
    }
}

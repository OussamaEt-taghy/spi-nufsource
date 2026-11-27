package nufsource.spi;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Lit les permissions d'un tenant directement depuis la base IAM.
 * Les parametres de connexion viennent des variables d'environnement.
 */
public class IamRepository {
    private static final Pattern SCHEMA_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,62}$");
    private final String url = System.getenv("IAM_DB_URL");
    private final String user = System.getenv("IAM_DB_USERNAME");
    private final String password = System.getenv("IAM_DB_PASSWORD");
    private final String sslMode = System.getenv().getOrDefault("IAM_DB_SSLMODE", "prefer");
    private volatile HikariDataSource dataSource;
    // Verifie qu'un nom peut etre utilise sans risque comme nom de schema tenant.
    public static boolean isValidSchema(String schema) {
        return schema != null
                && SCHEMA_PATTERN.matcher(schema).matches()
                && !schema.equals("public")
                && !schema.equals("information_schema")
                && !schema.startsWith("pg_");
    }
    // Charge les permissions accordees aux roles Keycloak donnes, dans le schema du tenant.
    public AuthorizationData load(String schema, Set<String> keycloakRoleIds) throws SQLException {
        if (!isValidSchema(schema)) {
            throw new IllegalArgumentException("Invalid tenant schema name");
        }
        if (keycloakRoleIds.isEmpty()) {
            return AuthorizationData.empty();
        }
        if (url == null || user == null || password == null) {
            throw new IllegalStateException("IAM_DB_URL, IAM_DB_USERNAME and IAM_DB_PASSWORD are required");
        }
        String placeholders = String.join(",", Collections.nCopies(keycloakRoleIds.size(), "?"));
        String sql = """
                SELECT DISTINCT p.name AS permission_name, pg.name AS group_name,
                       pg.logical_operator AS group_operator
                FROM "%1$s".role_permission a
                JOIN "%1$s".permission p ON p.id = a.permission_id
                LEFT JOIN "%1$s".permission_group_permissions pgp ON pgp.permission_id = p.id
                LEFT JOIN "%1$s".permission_group pg ON pg.id = pgp.group_id
                WHERE a.role_id IN (%2$s)
                """.formatted(schema, placeholders);
        Set<String> permissions = new HashSet<>();
        Map<String, Set<String>> groupMembers = new HashMap<>();
        Map<String, String> groupOperators = new HashMap<>();
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String roleId : keycloakRoleIds) {
                statement.setString(index++, roleId);
            }
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String permission = normalize(rs.getString("permission_name"));
                    String group = normalize(rs.getString("group_name"));
                    if (permission == null) {
                        continue;
                    }
                    permissions.add(permission);
                    if (group != null) {
                        groupMembers.computeIfAbsent(group, k -> new HashSet<>()).add(permission);
                        groupOperators.putIfAbsent(group, normalizeOperator(rs.getString("group_operator")));
                    }
                }
            }
        }
        Map<String, AuthorizationData.GroupPermissions> groupPermissions = new HashMap<>();
        groupMembers.forEach((group, members) -> groupPermissions.put(group,
                new AuthorizationData.GroupPermissions(members, groupOperators.get(group))));
        return new AuthorizationData(permissions, groupPermissions);
    }

    // Retourne "OR" si la base l'indique, sinon "AND" (valeur par defaut, la plus restrictive).
    private static String normalizeOperator(String value) {
        return value != null && value.trim().equalsIgnoreCase("OR") ? "OR" : "AND";
    }
    // Emprunte une connexion au pool (cree au premier appel, puis partage).
    private Connection openConnection() throws SQLException {
        return dataSource().getConnection();
    }

    // Cree le pool une seule fois ; les appels suivants reutilisent la meme instance.
    private HikariDataSource dataSource() {
        HikariDataSource ds = dataSource;
        if (ds == null) {
            synchronized (this) {
                ds = dataSource;
                if (ds == null) {
                    ds = createDataSource();
                    dataSource = ds;
                }
            }
        }
        return ds;
    }

    private HikariDataSource createDataSource() {
        HikariConfig config = new HikariConfig();
        config.setPoolName("nufsource-iam");
        config.setDriverClassName("org.postgresql.Driver");
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.addDataSourceProperty("sslmode", sslMode);
        config.addDataSourceProperty("socketTimeout", "30");
        config.setMaximumPoolSize(intEnv("IAM_DB_POOL_SIZE", 5));
        config.setMinimumIdle(1);
        config.setConnectionTimeout(5_000);
        config.setReadOnly(true);
        return new HikariDataSource(config);
    }

    private static int intEnv(String name, int defaultValue) {
        try {
            return Integer.parseInt(System.getenv().getOrDefault(name, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
    // Nettoie et met en minuscules un nom ; retourne null si la valeur est absente ou vide.
    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }
}

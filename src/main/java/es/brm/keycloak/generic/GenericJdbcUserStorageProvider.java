package es.brm.keycloak.generic;

import org.jboss.logging.Logger;
import org.keycloak.component.ComponentModel;
import org.keycloak.credential.CredentialInput;
import org.keycloak.credential.CredentialInputValidator;
import org.keycloak.models.GroupModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.credential.PasswordCredentialModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.provider.ProviderConfigurationBuilder;
import org.keycloak.storage.StorageId;
import org.keycloak.storage.UserStorageProvider;
import org.keycloak.storage.UserStorageProviderFactory;
import org.keycloak.storage.user.UserLookupProvider;
import org.keycloak.storage.user.UserQueryProvider;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public class GenericJdbcUserStorageProvider implements UserStorageProvider, UserLookupProvider, UserQueryProvider, CredentialInputValidator {

    private static final Logger logger = Logger.getLogger(GenericJdbcUserStorageProvider.class);
    
    public static final String PROVIDER_ID = "generic-jdbc-user-provider";

    protected KeycloakSession session;
    protected ComponentModel model;
    protected Connection conn;

    public GenericJdbcUserStorageProvider(KeycloakSession session, ComponentModel model, Connection conn) {
        this.session = session;
        this.model = model;
        this.conn = conn;
    }

    private String getConfig(String key) {
        return model.getConfig().getFirst(key);
    }

    // --- UserLookupProvider ---

    @Override
    public UserModel getUserById(RealmModel realm, String id) {
        String externalId = StorageId.externalId(id);
        String sql = getConfig("sqlUserById");
        return findUserBySql(realm, sql, externalId, "Error al obtener usuario por ID");
    }

    @Override
    public UserModel getUserByUsername(RealmModel realm, String username) {
        String sql = getConfig("sqlUserByUsername");
        return findUserBySql(realm, sql, username.trim(), "Error consultando usuario por Username");
    }

    @Override
    public UserModel getUserByEmail(RealmModel realm, String email) {
        String sql = getConfig("sqlUserByEmail");
        if (sql == null || sql.trim().isEmpty()) {
            return null; // Si no hay SQL para email configurado, ignorar
        }
        return findUserBySql(realm, sql, email.trim(), "Error consultando usuario por Email");
    }

    private UserModel findUserBySql(RealmModel realm, String sql, String param, String errorMsg) {
        if (sql == null || sql.trim().isEmpty()) {
            return null;
        }

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    UserModel user = mapUser(realm, rs);
                    return user;
                } else {
                }
            }
        } catch (SQLException e) {
            logger.error(errorMsg, e);
        }
        return null;
    }

    // --- UserQueryProvider ---
    @Override
    public Stream<UserModel> searchForUserStream(RealmModel realm, Map<String, String> params, Integer firstResult, Integer maxResults) {
        String search = params.get(UserModel.SEARCH);
        String sql = getConfig("sqlUserSearch");
        
        if (sql == null || sql.trim().isEmpty() || search == null || search.isEmpty()) {
            return Stream.empty(); // O podríamos lanzar un query que deba listar todo si el SQL lo permite
        }

        List<UserModel> users = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + search + "%";

            // Asumimos que el SQL de búsqueda tiene variables bind (ej. para el WHERE username LIKE ? OR firstName LIKE ?) e incluye OFFSET LIMIT (al final del todo)
            int numParams = sql.length() - sql.replace("?", "").length();
            int limitOffsetParams = (sql.toLowerCase().contains("limit") ? 2 : 0);
            
            // Los parámteros LIKE van primero
            int i = 1;
            for (; i <= (numParams - limitOffsetParams); i++) {
                ps.setString(i, pattern);
            }
            
            // Si el query está listo para LIMIT y OFFSET
            if (limitOffsetParams == 2) {
                ps.setInt(i++, maxResults != null ? maxResults : 10);
                ps.setInt(i, firstResult != null ? firstResult : 0);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    users.add(mapUser(realm, rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error buscando usuarios", e);
        }
        return users.stream();
    }

    @Override
    public int getUsersCount(RealmModel realm) {
        String sql = getConfig("sqlCountUsers");
        if (sql != null && !sql.trim().isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            } catch (SQLException e) {
                logger.error("Error contando usuarios", e);
            }
        }
        return 0;
    }

    @Override public Stream<UserModel> getGroupMembersStream(RealmModel realm, GroupModel group, Integer first, Integer max) { return Stream.empty(); }
    @Override public Stream<UserModel> searchForUserByUserAttributeStream(RealmModel realm, String attr, String val) { return Stream.empty(); }

    // --- Mapeo Genérico ---

    private UserModel mapUser(RealmModel realm, ResultSet rs) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        int count = meta.getColumnCount();

        String id = null;
        String username = null;
        String email = null;
        String firstName = null;
        String lastName = null;
        boolean enabled = true;
        Map<String, String> extraAtts = new HashMap<>();

        String enabledValueExpected = getConfig("enabledValue");
        if (enabledValueExpected == null) enabledValueExpected = "true";

        for (int i = 1; i <= count; i++) {
            String colName = meta.getColumnLabel(i).toLowerCase();
            String val = rs.getString(i);

            switch (colName) {
                case "id": id = val; break;
                case "username": username = val; break;
                case "email": email = val; break;
                case "firstname": firstName = val; break;
                case "lastname": lastName = val; break;
                case "enabled": 
                     enabled = enabledValueExpected.equalsIgnoreCase(val); 
                     break;
                default: extraAtts.put(colName, val); break;
            }
        }

        if (id == null) throw new SQLException("La columna 'id' no fue devuelta por la consulta SQL");
        if (username == null) username = id; // Fallback

        return new GenericJdbcUserAdapter(session, realm, model, id, username, email, firstName, lastName, enabled, extraAtts);
    }

    // --- CredentialInputValidator ---

    @Override
    public boolean supportsCredentialType(String credentialType) {
        return PasswordCredentialModel.TYPE.equals(credentialType) || "pin".equals(credentialType);
    }

    @Override
    public boolean isConfiguredFor(RealmModel realm, UserModel user, String credentialType) {
        return supportsCredentialType(credentialType);
    }

    @Override
    public boolean isValid(RealmModel realm, UserModel user, CredentialInput input) {
        if (!supportsCredentialType(input.getType())) return false;
        
        String givenCred = input.getChallengeResponse();
        if (givenCred == null) return false;

        String extId = StorageId.externalId(user.getId());
        String sql = getConfig("sqlCredential");
        
        if (sql == null || sql.trim().isEmpty()) {
            logger.warn("sqlCredential no configurado");
            return false;
        }

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, extId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String hashDb = rs.getString(1); // Espera el hash en la primera columna
                    if (hashDb != null) {
                        String algo = getConfig("hashAlgorithm");
                        if ("bcrypt".equalsIgnoreCase(algo)) {
                            return BCrypt.checkpw(givenCred, hashDb);
                        } else if ("plaintext".equalsIgnoreCase(algo)) {
                            return givenCred.equals(hashDb);
                        } else {
                            logger.error("Algoritmo de hash no soportado o no implementado: " + algo);
                        }
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error validando credencial", e);
        }
        return false;
    }

    @Override
    public void close() {
        try {
            if (conn != null && !conn.isClosed()) conn.close();
        } catch (SQLException e) {
            logger.error("Error cerrando conexión JDBC Múltiple", e);
        }
    }

    // --- Provider Factory ---

    public static class Factory implements UserStorageProviderFactory<GenericJdbcUserStorageProvider> {
        @Override
        public String getId() {
            return PROVIDER_ID;
        }

        @Override
        public GenericJdbcUserStorageProvider create(KeycloakSession session, ComponentModel model) {
            try {
                String url = model.getConfig().getFirst("jdbcUrl");
                String user = model.getConfig().getFirst("dbUser");
                String pass = model.getConfig().getFirst("dbPassword");
                String schema = model.getConfig().getFirst("dbSchema");

                Connection conn = DriverManager.getConnection(url, user, pass);

                if (schema != null && !schema.trim().isEmpty()) {
                    try (Statement stmt = conn.createStatement()) {
                        stmt.execute("SET search_path TO " + schema.trim());
                    }
                }
                return new GenericJdbcUserStorageProvider(session, model, conn);
            } catch (SQLException e) {
                throw new RuntimeException("Fallo al conectar con la base de datos genérica", e);
            }
        }

        @Override
        public List<ProviderConfigProperty> getConfigProperties() {
            return ProviderConfigurationBuilder.create()
                    // Conexión
                    .property().name("jdbcUrl").label("JDBC URL").type(ProviderConfigProperty.STRING_TYPE).helpText("Mapeo JDBC (ej. jdbc:postgresql://host:port/bd)").add()
                    .property().name("dbUser").label("Username").type(ProviderConfigProperty.STRING_TYPE).add()
                    .property().name("dbPassword").label("Password").type(ProviderConfigProperty.STRING_TYPE).secret(true).add()
                    .property().name("dbSchema").label("Schema / Search Path").type(ProviderConfigProperty.STRING_TYPE).helpText("Opcional: esquema de DB para set search_path").add()

                    // Consultas
                    .property().name("sqlUserById").label("SQL: User by ID").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT id, username, email, firstname, lastname, enabled FROM tabla WHERE id = ?").add()
                    
                    .property().name("sqlUserByUsername").label("SQL: User by Username").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT id, username, email, firstname, lastname, enabled FROM tabla WHERE username = ?").add()
                    
                    .property().name("sqlUserByEmail").label("SQL: User by Email").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT id, username, email, firstname, lastname, enabled FROM tabla WHERE email = ?").add()

                    .property().name("sqlUserSearch").label("SQL: Search Users").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT id, username... FROM tabla WHERE username LIKE ? OR firstname LIKE ? LIMIT ? OFFSET ?").add()

                    .property().name("sqlCountUsers").label("SQL: Count Users").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT count(*) FROM tabla").add()

                    // Credenciales
                    .property().name("sqlCredential").label("SQL: Get Password/Credential").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("SELECT password_hash FROM users WHERE id = ?").add()

                    .property().name("hashAlgorithm").label("Hash Algorithm").type(ProviderConfigProperty.LIST_TYPE)
                    .options(List.of("bcrypt", "plaintext")).defaultValue("bcrypt").helpText("Algoritmo para validar la credencial devuelta").add()

                    .property().name("enabledValue").label("Enabled Value Expected").type(ProviderConfigProperty.STRING_TYPE)
                    .helpText("Qué string de base de datos significa activo (ej. '1' o 'true')").defaultValue("1").add()

                    .build();
        }
    }
}

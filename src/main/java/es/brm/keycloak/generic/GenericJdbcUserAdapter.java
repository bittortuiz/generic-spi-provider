package es.brm.keycloak.generic;

import org.keycloak.component.ComponentModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.storage.StorageId;
import org.keycloak.storage.adapter.AbstractUserAdapter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public class GenericJdbcUserAdapter extends AbstractUserAdapter {

    private final String id;
    private final String keycloakId;
    private final String username;
    private final String email;
    private final String firstName;
    private final String lastName;
    private final boolean enabled;
    private final Map<String, List<String>> extraAttributes = new HashMap<>();

    public GenericJdbcUserAdapter(KeycloakSession session, RealmModel realm, ComponentModel model,
                                  String id, String username, String email, String firstName, String lastName,
                                  boolean enabled, Map<String, String> extraAtts) {
        super(session, realm, model);
        this.id = id;
        this.keycloakId = StorageId.keycloakId(model, id);
        this.username = username;
        this.email = email;
        this.firstName = firstName;
        this.lastName = lastName;
        this.enabled = enabled;

        if (extraAtts != null) {
            extraAtts.forEach((k, v) -> {
                if (v != null) {
                    this.extraAttributes.put(k, List.of(v));
                }
            });
        }
    }

    public String getExternalId() { return id; }
    
    @Override
    public String getId() { return keycloakId; }

    @Override
    public String getUsername() { return username; }

    @Override
    public String getEmail() { return email; }

    @Override
    public String getFirstName() { return firstName; }

    @Override
    public String getLastName() { return lastName; }

    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public boolean isEmailVerified() { return true; } // Por defecto para evitar bloqueos

    @Override
    public Long getCreatedTimestamp() { return System.currentTimeMillis(); }

    @Override
    public Map<String, List<String>> getAttributes() {
        Map<String, List<String>> attributes = new HashMap<>();
        attributes.put("username", List.of(getUsername()));
        if (getEmail() != null) attributes.put("email", List.of(getEmail()));
        if (getFirstName() != null) attributes.put("firstName", List.of(getFirstName()));
        if (getLastName() != null) attributes.put("lastName", List.of(getLastName()));
        attributes.putAll(extraAttributes);
        return attributes;
    }

    @Override
    public Stream<String> getAttributeStream(String name) {
        if ("username".equals(name)) return Stream.of(getUsername());
        if ("email".equals(name) && getEmail() != null) return Stream.of(getEmail());
        if ("firstName".equals(name) && getFirstName() != null) return Stream.of(getFirstName());
        if ("lastName".equals(name) && getLastName() != null) return Stream.of(getLastName());
        
        List<String> values = extraAttributes.get(name);
        if (values != null) return values.stream();
        return super.getAttributeStream(name);
    }

    @Override
    public org.keycloak.models.SubjectCredentialManager credentialManager() {
        return new org.keycloak.credential.UserCredentialManager(session, realm, this);
    }
    
    @Override
    public String getFirstAttribute(String name) {
        if ("username".equals(name)) return getUsername();
        if ("email".equals(name)) return getEmail();
        if ("firstName".equals(name)) return getFirstName();
        if ("lastName".equals(name)) return getLastName();
        
        List<String> values = extraAttributes.get(name);
        if (values != null && !values.isEmpty()) return values.get(0);
        
        return super.getFirstAttribute(name);
    }
    
    // --- Safe ReadOnly implementations ---
    @Override public void setCreatedTimestamp(Long timestamp) { }
    @Override public void setFirstName(String firstName) { }
    @Override public void setLastName(String lastName) { }
    @Override public void setEmail(String email) { }
    @Override public void setEmailVerified(boolean verified) { }
    @Override public void setEnabled(boolean enabled) { }
    @Override public void setSingleAttribute(String name, String value) { }
    @Override public void removeAttribute(String name) { }
    @Override public void setAttribute(String name, List<String> values) { }
    @Override public void addRequiredAction(String action) { }
    @Override public void removeRequiredAction(String action) { }
    @Override public Stream<String> getRequiredActionsStream() { return Stream.empty(); }
}

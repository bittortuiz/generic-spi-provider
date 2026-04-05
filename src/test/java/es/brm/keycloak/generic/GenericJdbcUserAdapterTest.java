package es.brm.keycloak.generic;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.component.ComponentModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GenericJdbcUserAdapterTest {

    private KeycloakSession sessionMock;
    private RealmModel realmMock;
    private ComponentModel modelMock;

    @BeforeEach
    void setUp() {
        sessionMock = mock(KeycloakSession.class);
        realmMock = mock(RealmModel.class);
        modelMock = mock(ComponentModel.class);

        when(modelMock.getId()).thenReturn("provider-id-123");
    }

    @Test
    void testAdapterInitializationAndGetters() {
        // Arrange
        String id = "user123";
        String username = "testuser";
        String email = "test@user.com";
        String firstName = "Jhon";
        String lastName = "Doe";
        boolean enabled = true;

        Map<String, String> extraAtts = new HashMap<>();
        extraAtts.put("numero_socio", "8888");
        extraAtts.put("saldo", "150.5");

        // Act
        GenericJdbcUserAdapter adapter = new GenericJdbcUserAdapter(
                sessionMock, realmMock, modelMock, id, username, email, firstName, lastName, enabled, extraAtts
        );

        // Assert
        assertEquals(id, adapter.getExternalId(), "External ID should match");
        assertEquals("f:provider-id-123:user123", adapter.getId(), "Keycloak storage ID format should match f:provider_id:external_id");
        assertEquals(username, adapter.getUsername(), "Username should match");
        assertEquals(email, adapter.getEmail(), "Email should match");
        assertEquals(firstName, adapter.getFirstName(), "First name should match");
        assertEquals(lastName, adapter.getLastName(), "Last name should match");
        assertTrue(adapter.isEnabled(), "User should be enabled");

        // Extra attributes
        Map<String, List<String>> attributes = adapter.getAttributes();
        assertNotNull(attributes, "Attributes should not be null");
        assertEquals("8888", adapter.getFirstAttribute("numero_socio"), "Extra attribute numero_socio should match");
        assertEquals("150.5", adapter.getFirstAttribute("saldo"), "Extra attribute saldo should match");
    }

    @Test
    void testAdapterWithNullExtraAttributes() {
        // Arrange
        GenericJdbcUserAdapter adapter = new GenericJdbcUserAdapter(
                sessionMock, realmMock, modelMock, "u1", "u1", null, null, null, false, null
        );

        // Act & Assert
        assertNotNull(adapter.getAttributes(), "Attributes map should never be null, even if input is null");
        // Only "username" should be present as email, firstName, lastName are null
        assertEquals(1, adapter.getAttributes().size(), "Attributes map should only contain username");
        assertTrue(adapter.getAttributes().containsKey("username"));
    }

    @Test
    void testAdapterWithNullAttributeValue() {
        // Arrange
        Map<String, String> extraAtts = new HashMap<>();
        extraAtts.put("valid_key", "value");
        extraAtts.put("null_value_key", null);

        // Act
        GenericJdbcUserAdapter adapter = new GenericJdbcUserAdapter(
                sessionMock, realmMock, modelMock, "u1", "u1", null, null, null, false, extraAtts
        );

        // Assert
        assertEquals("value", adapter.getFirstAttribute("valid_key"));
        assertNull(adapter.getFirstAttribute("null_value_key"), "Keys with null values should be ignored or handled properly");
    }
}
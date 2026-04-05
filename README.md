# Generic JDBC User Storage Provider (Keycloak SPI)

Este documento explica cómo configurar y utilizar el **Generic JDBC User Storage Provider**, un plugin para Keycloak (SPI) que permite la autenticación y federación de usuarios contra cualquier base de datos relacional (PostgreSQL, MySQL, Oracle, etc.) **sin necesidad de programar ni recompilar código Java**.

Tu proyecto contiene esta versión genérica dentro del paquete `es.brm.keycloak.generic`. Mapea la lógica de búsqueda de base de datos a sentencias SQL puras configurables desde la consola de administración visual de Keycloak.

---

## Instalación

1.  Asegúrate de haber compilado el proyecto (`mvn clean install`).
2.  Copia el archivo `target/egakin-provider-1.0.0-shaded.jar` (o el nombre equivalente que genere Maven) a la carpeta `/opt/keycloak/providers/` de tu servidor Keycloak.
3.  Reinicia Keycloak (`kc.sh build` y `kc.sh start`, o simplemente reinicia el contenedor Docker).

---

## Configuración en Keycloak

1.  Accede a la consola de administración de Keycloak.
2.  Ve al menú izquierdo: **User Federation**.
3.  Haz clic en **Add new provider** y selecciona `generic-jdbc-user-provider`.
4.  Define un **Console Display Name** para tu identificar tu federación.
5.  Configura los siguientes parámetros en el formulario:

### Parámetros de Conexión

*   **JDBC URL**: Cadena de conexión hacia tu base de datos externa.  
    *Ejemplo: `jdbc:postgresql://host:port/database`*
*   **Usuario DB**: Usuario de la base de datos externa.  
    *Ejemplo: `admin`*
*   **Password DB**: Contraseña.
*   **Schema / Search Path**: Si usas PostgreSQL y tus tablas están en un esquema concreto, ponlo aquí. Esto ejecuta internamente `SET search_path TO tu_esquema`.  
    *Ejemplo: `sapp`*

### Normas Esenciales para escribir el SQL

Todas las queries de búsqueda de usuarios deben devolver las columnas con los siguientes alcances (aliases/nombres):
*   `id` (Obligatorio)
*   `username` (Recomendado)
*   `email` (Opcional, pero si no se da, Keycloak mostrará perfiles incompletos)
*   `firstname` (Opcional)
*   `lastname` (Opcional)
*   `enabled` (Opcional)

> **Cualquier otra columna** (por ejemplo `numero_socio` o `saldo`) que se devuelva en el `SELECT` se tratará como un Atributo Extra y aparecerá nativamente en la pestaña *Attributes* del usuario en Keycloak.

### Parámetros de Consultas de Usuario (Ejemplos para Egakin)

Estos son ejemplos asumiendo que tu tabla es `socio` y buscas usar el `numero_socio` como el nombre de usuario (username) del login:

*   **SQL: User by Username** (Un parámetro `?` que recibe el username tecleado):
    ```sql
    SELECT socio_id AS id, numero_socio::varchar AS username, 
           (numero_socio::text || '@nomail.com') AS email, 
           nombre AS firstname, (apellidouno || ' ' || apellidodos) AS lastname, 
           estado AS enabled, numero_socio 
    FROM socio 
    WHERE UPPER(TRIM(numero_socio::text)) = UPPER(TRIM(?)) AND estado = '1'
    ```

*   **SQL: User by ID** (Un parámetro `?` que recibe el ID interno del socio):
    ```sql
    SELECT socio_id AS id, numero_socio::varchar AS username, 
           (numero_socio::text || '@nomail.com') AS email, 
           nombre AS firstname, (apellidouno || ' ' || apellidodos) AS lastname, 
           estado AS enabled, numero_socio 
    FROM socio 
    WHERE socio_id = ?::integer
    ```

*   **SQL: User by Email (Si usas el mismo patrón de email inventado)**:
    ```sql
    SELECT socio_id AS id, numero_socio::varchar AS username, (numero_socio::text || '@nomail.com') AS email, nombre AS firstname, (apellidouno || ' ' || apellidodos) AS lastname, estado AS enabled, numero_socio FROM socio WHERE (numero_socio::text || '@nomail.com') = ?
    ```

*   **SQL: Search Users** (Varios parámetros `?`: los primeros reciben `"%texto%"` de búsqueda y los dos últimos asumen el `LIMIT` y `OFFSET`):
    ```sql
    SELECT socio_id AS id, numero_socio::varchar AS username, (numero_socio::text || '@nomail.com') AS email, nombre AS firstname, (apellidouno || ' ' || apellidodos) AS lastname, estado AS enabled FROM socio WHERE numero_socio::text ILIKE ? OR nombre ILIKE ? OR apellidouno ILIKE ? LIMIT ? OFFSET ?
    ```

*   **SQL: Count Users** (Ningún parámetro, cuenta cuántos registros hay):
    ```sql
    SELECT count(*) FROM socio WHERE estado = '1'
    ```

### Parámetros de Credenciales

*   **SQL: Get Password/Credential** (El parámetro `?` recibe el `socio_id` que es el `id` devuelto en las consultas de arriba):  
    Esta consulta debe devolver en su *primera columna* el hash almacenado en base de datos.
    ```sql
    SELECT pin FROM credenciales WHERE estado = '1' AND socio_id = ?::smallint
    ```

*   **Hash Algorithm**: Escoge cómo está almacenada esta contraseña en base de datos.
    *   Acepta `bcrypt` (por defecto del sistema antiguo) o `plaintext`.

*   **Enabled Value Expected**: Indica a la clase qué texto exacto devuelto en la columna `enabled` indica que el usuario está libre/activo.  
    *Ejemplo: `1`*. Si el `SELECT` devuelve '1', el adaptador lo transformará a un `true` válido para Keycloak.

---

## Solución de Problemas (Troubleshooting)

1.  **Keycloak falla diciendo que el usuario no tiene los requerimientos ("Account is not fully set up")**: Asegúrate de que el SQL devuelve la columna `email`. Keycloak de forma nativa requiere siempre un correo. Puedes forzarlo en el query con algo como `(numero_socio::text || '@nomail.com') as email`.
2.  **ReadOnlyException al iniciar sesión**: Asegúrate de estar usando el nuevo `GenericJdbcUserAdapter` (revisar que compilaste y desplegaste este JAR). El adaptador rechaza modificaciones desde Keycloak limpiamente para evitar errores, al tratarse de una BBDD federada read-only.
3.  **No encuentra el PIN o falla el Cast de Tipos SQL**: Ten cuidado con los parámetros genéricos (`?`) que en PostgreSQL a veces necesitan el tipo de casteo (`?::integer` o `CAST(? AS integer)`) si el campo de tu tabla (ej: `socio_id`) es estrictamente numérico.
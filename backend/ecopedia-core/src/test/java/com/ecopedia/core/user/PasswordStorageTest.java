package com.ecopedia.core.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecopedia.core.user.data.JpaUserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * SEC-10 · Contraseñas (A04 Fallas criptográficas, ASVS 5.0 Autenticación).
 *
 * <p>En la Clase 11 se verificó con una consulta a la base de la demo. Desde QA-09 es un test: un
 * registro por la API, la fila leída con SQL (no con la entidad, para ver lo que de verdad quedó
 * guardado) y las respuestas del registro, el login y el perfil.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class PasswordStorageTest {

    private static final String EMAIL = "sec10@ecopedia.test";
    private static final String PASSWORD = "unaClaveDePrueba123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JpaUserRepository userRepository;

    @AfterEach
    void cleanUp() {
        userRepository.deleteAll();
    }

    private String postJson(String path, String body) throws Exception {
        return mockMvc.perform(
                        post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    @Test
    @DisplayName(
            "SEC-10 · La base guarda un hash BCrypt de costo 10, nunca la contraseña, y ninguna respuesta lo devuelve")
    void storesOnlyABcryptHash() throws Exception {
        String registered = postJson(
                "/api/auth/register",
                """
                {"email":"%s","password":"%s","fullName":"Sec Diez"}""".formatted(EMAIL, PASSWORD));

        String hash = jdbc.queryForObject("select password_hash from core.users where email = ?", String.class, EMAIL);
        assertThat(hash)
                .startsWith("$2a$10$") // BCrypt, costo 10
                .hasSize(60)
                .doesNotContain(PASSWORD);

        String login = postJson(
                "/api/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(EMAIL, PASSWORD));
        String token = JsonPath.read(login, "$.token");

        String profile = mockMvc.perform(get("/api/users/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        // Ni la contraseña, ni el hash, ni un campo que se llame así, en ninguna de las tres respuestas.
        for (String body : new String[] {registered, login, profile}) {
            assertThat(body).doesNotContain(PASSWORD).doesNotContain(hash).doesNotContainIgnoringCase("password");
        }
    }
}

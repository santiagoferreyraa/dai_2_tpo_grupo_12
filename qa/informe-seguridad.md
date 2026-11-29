# Informe de seguridad

Eje D y entregable 6 de los *Criterios de Testing y Aseguramiento de Calidad* (Clase 15).

- **Sección 0 (QA-09):** la matriz de los 10 criterios SEC de la Clase 11, con su veredicto y su evidencia.
- **Secciones 1 a 5 (QA-08):** resultados de ZAP, de las dependencias y de la búsqueda de secretos, y la revisión de logs y errores, con el tratamiento de cada hallazgo.

Los escaneos corren en el QA nocturno (`.github/workflows/qa-nightly.yml`): a mano, todas las
noches y en cada push a `main`. Los números de las secciones 1 a 5 son de la corrida del
28/11/2026, [run 46176936269](https://github.com/santiagoferreyraa/dai_2_tpo_grupo_12/actions/runs/46176936269).

## 0. Matriz de criterios SEC

Son los diez criterios del ejercicio de la Clase 11 (`Ecopedia_Seguridad.pdf`):

- seis de web y API, SEC-01 a SEC-06;
- dos de integración por mensajería, SEC-07 y SEC-08;
- dos de datos sensibles, SEC-09 y SEC-10, que reemplazan a los de mobile porque Ecopedia no
  tiene app nativa.

En la Clase 11 se dictaminaron sobre el commit `75ba86d`. Acá se vuelven a dictaminar el 28/11
sobre `b62673d` (`main` más QA-08). Valores posibles:

- **CUMPLE:** con un test que se ejecutó en verde.
- **NO CUMPLE:** el test o la revisión muestran que no se cumple.
- **NO VERIFICABLE:** no hay forma de ejecutarlo. Un CUMPLE que dictaminó la IA sin un test
  ejecutado cuenta como NO VERIFICABLE.

| ID | Criterio | Referencia | Clase 11 (`75ba86d`) | Hoy (`b62673d`) |
| --- | --- | --- | --- | --- |
| SEC-01 | Registro sin elección de rol | API3:2023 · A01 | CUMPLE | **CUMPLE** |
| SEC-02 | Login con error genérico | API2:2023 · A07 | CUMPLE | **CUMPLE** |
| SEC-03 | Límite de intentos de login | API2:2023 · A07 | NO CUMPLE | **CUMPLE** |
| SEC-04 | Token alterado | API2:2023 · A07 · ASVS Tokens | CUMPLE (con 403) | **CUMPLE** (ahora 401) |
| SEC-05 | Operaciones de otro rol, ocultas | API5:2023 · A01 · A09 | NO CUMPLE | **CUMPLE** |
| SEC-06 | Recurso ajeno | API1:2023 · A01 · A09 | NO CUMPLE | **CUMPLE** |
| SEC-07 | Broker cerrado y sin credenciales | A02 · ASVS Configuración | CUMPLE | **CUMPLE** |
| SEC-08 | Aviso reentregado | A08 | CUMPLE | **CUMPLE** |
| SEC-09 | Número de tarjeta | A04 · Ley 25.326 | CUMPLE | **CUMPLE** |
| SEC-10 | Contraseñas | A04 · ASVS Autenticación | CUMPLE | **CUMPLE** |

**10 de 10 CUMPLE, todos con test ejecutado.** No hay NO CUMPLE ni NO VERIFICABLE.

Para respaldar la matriz se corrieron juntas, el 28/11, las 14 clases de test que se citan abajo:
**176 tests en los 4 módulos, sin fallas.**

| Módulo | Clases | Tests |
| --- | --- | ---: |
| core | `UserAuthorizationTest`, `AuthErrorResponseTest`, `SessionHardeningTest`, `LoginAttemptsTest`, `TerminalAuthorizationTest`, `ApiAttackTest`, `ApiErrorResponseTest`, `PasswordStorageTest` | 62 |
| charging | `BookingApiTest`, `BookingAuthorizationTest`, `ApiAttackTest`, `ApiErrorResponseTest` | 46 |
| integration | `PaymentMethodApiTest`, `ApiAttackTest`, `ApiErrorResponseTest` | 33 |
| async | `NotificationApiTest`, `NotificationServiceImplTest`, `BookingNotificationFlowTest`, `ApiAttackTest`, `ApiErrorResponseTest` | 35 |

Además, todos corren en CI en cada PR, dentro del check "Backend (Maven)".

### 0.1 Evidencia por criterio

**SEC-01 · Registro sin elección de rol.** Un `POST /api/auth/register` con `"role": "ADMIN"` crea
un conductor y el token dice CONDUCTOR.

- `UserAuthorizationTest.neverGrantsTheRequestedRoleOnPublicRegistration`.
- `ApiAttackTest` de core: el perfil y el alta de estación ignoran `role`, `active`, `email`,
  `ownerId` y `passwordHash` del cuerpo (asignación masiva).

**SEC-02 · Login con error genérico.** Un email inexistente y una contraseña equivocada reciben la
misma respuesta, 400 "Credenciales inválidas". Una cuenta bloqueada o dada de baja recibe el mismo
mensaje, también con la contraseña correcta.

- `AuthErrorResponseTest.loginWithUnknownEmailAnswersBadRequest` y
  `loginWithWrongPasswordAnswersTheSameMessage`.
- `SessionHardeningTest.doesNotRevealDeactivatedAccounts`.
- Que sea 400 y no 401 es a propósito (DEF-06): un 401 en el login lo trataría el front como una
  sesión vencida.

**SEC-03 · Límite de intentos de login.** *En la Clase 11: NO CUMPLE, porque el bloqueo estaba en
una rama sin integrar.* Hoy, con 5 fallos en 15 minutos la cuenta se bloquea 15 minutos: ni la
contraseña correcta entra y la respuesta dice cuándo reintentar. Un email inexistente se bloquea
igual, así el bloqueo no delata qué cuentas existen.

- `SessionHardeningTest.locksTheAccountAfterFiveFailures`, `locksUnknownEmailsToo` y
  `successBeforeTheLimitResetsTheCount`.
- `LoginAttemptsTest` (6 tests, incluido el borde de 4 fallos, que no bloquea).

**SEC-04 · Token alterado.** Un JWT vencido, con la firma alterada, con `alg: none` y sin firma, o
de otro emisor firmado con su propia clave, se descarta y el pedido se rechaza sin devolver datos.
*En la Clase 11 la respuesta era 403 y la cátedra pide 401;* desde el 02/11 es **401** con
`WWW-Authenticate: Bearer` (QA-33, DEF-02).

- `ApiAttackTest` en los 4 backends: `rejectsExpiredToken`, `rejectsTampered*`, `rejectsAlgNone`
  y `rejectsTokenFromAnotherIssuer`, cada uno con un token válido de control.
- El `TamperedTokenTest` que se había propuesto en la verificación con IA de la Clase 11 no quedó
  en el repo; lo reemplazan estos.

**SEC-05 · Operaciones de otro rol, ocultas.** *En la Clase 11: NO CUMPLE, porque respondía 403 y
no se registraba nada.* Hoy un conductor que llama a cualquiera de las 7 operaciones del alta, baja
y modificación de estaciones y conectores recibe **404, con el mismo estado, tipo de contenido y
cuerpo que una ruta inexistente**, y no se toca nada. El log registra
`Acceso denegado (403, respondido como 404): usuario N con [ROLE_CONDUCTOR] en POST /api/stations`,
con el id y no con el email (DEF-03). Es lo mismo en los 4 backends (`NotFoundAccessDeniedHandler`).
Un pedido sin sesión sigue recibiendo 401, para que el front detecte que la sesión venció.

- `TerminalAuthorizationTest.rejectsTheWholeAbmForDrivers` y `hidesOperatorOperationsFromDrivers`,
  que compara contra una ruta inexistente y verifica la línea de log.
- `ApiErrorResponseTest` de charging (SEC-05 y DEF-03).
- `BookingAuthorizationTest`: checkout y cancelación con el rol equivocado.

**SEC-06 · Recurso ajeno.** *En la Clase 11: NO CUMPLE, porque reservas y avisos respondían 403
"no es tuya" y ningún caso iba al log.* Hoy, con su propio token y el id de un recurso del conductor
A, el conductor B recibe **el mismo 404 que con un id inexistente** en los 4 casos, el recurso de A
no cambia y el log registra el intento con el conductor y el recurso:

| Caso | Test |
| --- | --- |
| `DELETE /api/payment-methods/{id}` | `PaymentMethodApiTest.deniesRemovingSomeoneElsesCard` |
| `DELETE /api/bookings/{id}` | `BookingApiTest.rejectsCancellingSomeoneElsesBooking` |
| `POST /api/checkout/booking` con la retención de otro | `BookingApiTest.rejectsConfirmingSomeoneElsesHold` |
| `POST /api/notifications/{id}/read` y `DELETE /api/notifications/{id}` | `NotificationApiTest.cannotMarkSomeoneElses` y `cannotDeleteSomeoneElses` |

En tarjetas, la respuesta pasó de 400 a 404 con el mismo cambio, para que sea igual en todo el
sistema (DEF-07).

**SEC-07 · Broker cerrado y sin credenciales en el repositorio.** El puerto del broker (61616) y su
consola (8161) se publican solo en `127.0.0.1`, igual que PostgreSQL (5432). La contraseña sale de
`ECOPEDIA_BROKER_PASSWORD` en el `.env`, que no está versionado, y sin ella el ambiente no arranca.
Evidencia del 28/11:

```text
$ docker compose config   (puertos publicados)
activemq  127.0.0.1:61616 -> 61616
activemq  127.0.0.1:8161  -> 8161
postgres  127.0.0.1:5432  -> 5432
web       0.0.0.0:80, 0.0.0.0:443   (Caddy: lo único público, a propósito)

$ docker compose --env-file <archivo vacío> config
required variable ECOPEDIA_BROKER_PASSWORD is missing a value: Falta ECOPEDIA_BROKER_PASSWORD en el .env.

$ git check-ignore -v .env
.gitignore:24:.env
```

La búsqueda de secretos sobre todo el historial no encuentra contraseñas (sección 3).

**SEC-08 · Aviso reentregado.** Si el broker vuelve a entregar un mensaje con el mismo `eventId`, no
se guarda un segundo aviso ni se manda un segundo mail. El aviso se guarda antes de mandar el
mail, así una reentrega nunca lo repite.

- `NotificationServiceImplTest.duplicateIsDiscarded`.
- `BookingNotificationFlowTest`: el mismo mensaje por JMS dos veces deja un solo aviso.
- La restricción `UNIQUE` sobre `event_id` (migración `V202609281000`), que cubre dos entregas
  simultáneas.

**SEC-09 · Número de tarjeta.** Ni la respuesta del alta ni la base contienen el número completo:
solo marca, últimos cuatro y el token de la pasarela.

- `PaymentMethodApiTest.neverEchoesTheNumber`: sobre el JSON entero de la respuesta.
- `PaymentMethodApiTest.neverStoresTheNumber`, **nuevo en QA-09**: lee la fila con SQL, columna por
  columna, y no encuentra el número ni ninguna secuencia de 13 a 19 dígitos. Reemplaza la consulta
  manual a la base de la demo que se hizo en la Clase 11.

**SEC-10 · Contraseñas.** La base guarda un hash BCrypt, nunca la contraseña, y ninguna respuesta
devuelve la contraseña ni el hash.

- `PasswordStorageTest.storesOnlyABcryptHash`, **nuevo en QA-09**. Registra por la API y lee la fila
  con SQL: el hash empieza con `$2a$10$` (BCrypt, costo 10), mide 60 caracteres y no contiene la
  contraseña. Las respuestas del registro, del login y del perfil no traen la contraseña, el hash
  ni un campo `password`. Reemplaza la consulta manual a la base de la demo de la Clase 11.

### 0.2 Verificación con IA

En la Clase 11, SEC-03, SEC-04 y SEC-06 se verificaron además con Claude Opus 5.5: el modelo daba
un veredicto con su evidencia (`archivo:línea`) y un test propuesto, que el equipo ejecutaba. Esos
tests propuestos (`LoginAttemptLimitTest`, `TamperedTokenTest` y
`SomeoneElsesCardResponseTest`) no quedaron en el repositorio. Por eso, en esta matriz **ningún
veredicto se apoya en ellos**: cada CUMPLE cita un test del repositorio que corrió en verde el
28/11. Los dos que se habían verificado con una consulta manual a la base, SEC-09 y SEC-10, ahora
tienen su test.

## Resumen del eje D

| Criterio (eje D) | Herramienta | Resultado |
| --- | --- | --- |
| OWASP ZAP, baseline más escaneo activo autenticado: 0 alertas High; cada Medium justificada | ZAP 2.17.0 | **Cumple.** 0 High, 0 Medium y 0 Low. Hubo 1 High, revisada y descartada como falso positivo (1.2) |
| 0 CVE críticas o altas sin mitigación documentada | Trivy 0.57.0 | **Cumple.** 0 en los 7 JAR, el front y el asistente. Hay 2 que no se cierran subiendo una versión, y no aplican; están documentadas (2) |
| Secretos en todo el historial del repo (G6) | gitleaks 8.28.0 | **Cumple.** 0 hallazgos sobre `git log --all`, con 8 falsos positivos revisados (3) |
| Sin stack traces al cliente | Tests y ZAP | **Cumple** (4) |
| Sin datos personales ni tokens en los logs | `qa/ci/check-logs.sh` | **Cumple.** Hubo 1 hallazgo, corregido (5) |

## 1. OWASP ZAP

### 1.1 Qué se escanea

| Qué | Cómo |
| --- | --- |
| Destino | Los 4 backends (8081 a 8084), con los 3 simuladores y un Artemis real atrás, igual que en CI |
| Endpoints | El contrato OpenAPI de cada módulo (`/v3/api-docs`): las 56 operaciones de `/api`. Además, una lista de pedidos con cuerpos válidos de verdad (una reserva, un alta de tarjeta) |
| Autenticación | Token de un conductor recién registrado en cada pedido (`Authorization: Bearer`). Es el rol que más endpoints alcanza; los del backoffice responden 404 (SEC-05) |
| Escaneo | Pasivo (*baseline*) y activo sobre cada parámetro de todo lo anterior. El activo tardó 6 min |
| Criterio automático | El job falla con una alerta High (`exitStatus`) |
| Plan | [`qa/zap/zap-plan.yaml`](zap/zap-plan.yaml) |

Hasta el 28/11, ZAP veía solo la lista de pedidos escrita a mano (26 pedidos), porque la API
todavía no publicaba su contrato. Al importar el OpenAPI apareció la única alerta High de 1.2.

### 1.2 Alertas

| Riesgo | Alerta (regla) | Dónde | Tratamiento |
| --- | --- | --- | --- |
| High, confianza media | Inyección SQL (40018) | `POST /api/payment-methods`, campos `holderName` y `label` | **Falso positivo**, revisado el 28/11. Ver abajo |
| Informativa | User Agent Fuzzer (10104) | core, charging e integration | No es un hallazgo: ZAP avisa que probó otros `User-Agent` y las respuestas no cambiaron |
| Informativa | Authentication Request Identified (10111) | `POST /api/auth/login` | No es un hallazgo: ZAP reconoce el pedido de login |

**Por qué la inyección SQL es un falso positivo.** Es la prueba "booleana" de ZAP: manda
`John Doe' AND '1'='1` y `John Doe' AND '1'='2`, y si las respuestas difieren supone que la
condición llegó a una consulta. En este endpoint difieren por el estado: con la misma tarjeta, la
primera alta da 201 y las siguientes dan 400, por duplicada o por llegar al tope. Por eso la
confianza es media y la alerta no trae evidencia. Además:

- `holderName` no se guarda en ninguna base: integration solo lo manda a la pasarela, que tampoco
  lo guarda.
- `label` se guarda con JPA, que manda los valores como parámetros. En todo el backend no hay SQL
  armado con texto: no hay consultas nativas, `JdbcTemplate` ni concatenaciones.
- `ApiAttackTest#holderNameBooleanSqlIsJustText` (integration) manda las dos variantes de ZAP:
  las dos dan 201 y el texto le llega igual a la pasarela. `#labelIsStoredAsData` prueba lo mismo
  para `label`.

En el plan quedó un `alertFilter` para esa regla, esa URL y esos dos campos. Cualquier otra
inyección SQL sigue haciendo fallar el job.

## 2. Dependencias (Trivy)

Trivy revisa las bibliotecas que quedan **dentro** de los 7 JAR (4 backends y 3 simuladores),
transitivas incluidas, y los `pnpm-lock.yaml` del front y del asistente. Busca CVE de severidad
HIGH o CRITICAL. Resultado: **0 sin mitigar.**

| Qué | Cómo se llegó |
| --- | --- |
| 58 CVE altas o críticas encontradas el 10/11 | Se cerraron subiendo Spring Boot 3.5.6 → 3.5.16 y parcheando Jackson, Netty, Tomcat, PostgreSQL, httpcore5, Bouncy Castle, Guava y commons-beanutils (#62) |
| CVE-2026-47884 (spring-webmvc, SSRF/RCE por `XsltView`) | No aplica: ningún módulo usa `XsltView` ni renderiza vistas. El arreglo existe solo en Spring 7 (Boot 4). En `.trivyignore`, con el porqué |
| CVE-2026-47890 (spring-webmvc, Server-Sent Events) | No aplica: ningún módulo usa SSE; los avisos se consultan por polling. Mismo caso. En `.trivyignore` |
| Asistente (`agent/`) | Lo que no se cierra con una versión del paquete propio se fuerza en `agent/pnpm-workspace.yaml` (`overrides`) |

SonarCloud, que corre en cada PR, también da 0 vulnerabilidades sobre el código propio (ver el
informe de ejecución, QA-11).

## 3. Secretos en el historial (gitleaks)

El QA nocturno corre gitleaks sobre **todo el historial de todas las ramas**
(`--log-opts="--all"`), que es lo que el docente corre en vivo (G6). Resultado: **0 hallazgos.**

`.gitleaksignore` descarta 8 hallazgos revisados uno por uno. Cada entrada es la huella
`commit:archivo:regla:línea`, así que apaga solo ese hallazgo en ese commit: un secreto nuevo en el
mismo archivo vuelve a aparecer.

| Hallazgo | Por qué no es un secreto |
| --- | --- |
| La clave del cargador simulado en un ejemplo viejo del README (2 huellas) | Es la clave por defecto de los perfiles `dev` y `local` del simulador, que solo escucha en `127.0.0.1`. Sin perfil, el simulador no arranca sin la clave del `.env` |
| `sonar.projectKey` en `ci.yml` (4 huellas: la rama del #46, la del #105, su squash en `main` y una copia en la rama del #111) | Es el nombre público del proyecto en SonarCloud. El token real, `SONAR_TOKEN`, está en los secretos de GitHub |
| Contraseña de prueba en `PasswordStorageTest` (2 huellas: el squash en `main` y el commit de la rama del #114, ignoradas en #115) | Es la contraseña de un conductor ficticio que el test registra en H2 en memoria para verificar el hash BCrypt (SEC-10); no sirve en ningún ambiente |

Las credenciales de verdad (firma del JWT, contraseñas de la base y del broker, claves entre
servicios) van en el `.env`, que no se versiona, y en los secretos de GitHub. `.env.example` trae
solo los nombres.

## 4. Errores: sin stack traces al cliente

| Control | Dónde |
| --- | --- |
| Cualquier excepción no prevista responde 500 con un texto genérico en Problem Details; la excepción va solo al log | `ApiExceptionHandler#handleUnexpected`, en los 4 backends |
| Los errores de Spring MVC (parámetro mal formado, cuerpo ilegible, método o tipo no admitidos) salen con texto propio, sin nombres de clases ni conversiones | `ApiExceptionHandler#handleExceptionInternal` (DEF-12) |
| Una URL que rechaza el firewall de Spring Security sale como los demás errores, no con el JSON de `/error` | `requestRejectedHandler` en cada `SecurityConfig` (QA-25) |
| Pruebas | `ApiErrorResponseTest` en los 4 backends: el 500 con texto genérico, sin el mensaje interno, el nombre de la excepción ni la traza (en charging, integration y async se agregó con QA-08), y los 400 sin el mensaje de Java (`For input string`, `Failed to convert`) |
| Escaneo | ZAP no levantó *Application Error Disclosure* (90022) ni *Information Disclosure - Debug Error Messages* (10023) en las 56 operaciones |

En los logs de la corrida aparecen stack traces de Tomcat (`Invalid character found in method
name`). Son los intentos de ZAP de hablar HTTPS a un puerto HTTP: Tomcat los corta antes de llegar a
la aplicación, el cliente recibe un 400 sin detalle y la traza queda solo en el log del servidor.

**Revisado y sin cambios.** Los 4 backends devuelven al cliente el mensaje de una
`IllegalArgumentException`, porque los servicios escriben esos mensajes para quien llama. Si la
lanzara una biblioteca, por ejemplo `UUID.fromString` o el `valueOf` de un enum, el mensaje podría
traer nombres internos. No hay ninguna de esas llamadas en el código de producción, y ZAP y
Schemathesis no encontraron una entrada que lo provoque.

## 5. Logs: sin datos personales ni tokens

**Chequeo automático.** Después del escaneo de ZAP, que es cuando los backends recibieron más pedidos
hostiles, [`qa/ci/check-logs.sh`](ci/check-logs.sh) revisa los logs de los 4 backends y los 3
simuladores. El job falla si encuentra cualquiera de estas cosas:

- un JWT o una cabecera `Bearer`;
- la contraseña que genera Spring;
- un email;
- un número de tarjeta: dígitos que pasan Luhn, buscado en los logs de integration y de la pasarela.

Lo que encuentra se tapa en la salida del job. Resultado del 28/11: **limpios**, en 7 archivos y
2.540 líneas.

**Hallazgo corregido.** core, integration y async imprimían al arrancar la contraseña que Spring
Boot genera para su usuario por defecto (`Using generated security password: ...`). Nadie podía
usarla, porque esos módulos no aceptan usuario y contraseña por Spring Security, pero era una
credencial en el log. Ahora cada uno declara un `UserDetailsService` vacío, como ya hacía charging.

**Revisión del código.** Ningún `log.*` de producción escribe emails, tokens, contraseñas ni datos de
tarjeta:

- los accesos denegados se registran con el id del usuario, no con su email (DEF-03);
- el mail simulado registra el id del destinatario, no su dirección;
- la tarjeta se guarda y se muestra solo con marca y últimos 4 (SEC-09);
- desde el 28/11, el `sessionId` que llega en la URL ya no va tal cual al log (SonarCloud S5145, #106).

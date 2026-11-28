# Informe de seguridad

Eje D y entregable 6 de los *Criterios de Testing y Aseguramiento de Calidad* (Clase 15).

- **Secciones 1 a 5 (QA-08):** resultados de ZAP, de las dependencias y de la búsqueda de secretos, y la revisión de logs y errores.
- **Matriz de criterios SEC (QA-09):** se agrega después.

Todo corre en el QA nocturno (`.github/workflows/qa-nightly.yml`): a mano, todas las noches y en
cada push a `main`. Los números de este informe son de la corrida del 28/11/2026,
[run 46176936269](https://github.com/santiagoferreyraa/dai_2_tpo_grupo_12/actions/runs/46176936269).

| Criterio (eje D) | Herramienta | Resultado |
| --- | --- | --- |
| OWASP ZAP, baseline más escaneo activo autenticado: 0 alertas High; cada Medium justificada | ZAP 2.17.0 | **Cumple.** 0 High, 0 Medium y 0 Low. Hubo 1 High, revisada y descartada como falso positivo (1.2) |
| 0 CVE críticas o altas sin mitigación documentada | Trivy 0.57.0 | **Cumple.** 0 en los 7 JAR, el front y el asistente. Hay 2 que no se cierran subiendo una versión, y no aplican; están documentadas (2) |
| Secretos en todo el historial del repo (G6) | gitleaks 8.28.0 | **Cumple.** 0 hallazgos sobre `git log --all`, con 6 falsos positivos revisados (3) |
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

`.gitleaksignore` descarta 6 hallazgos revisados uno por uno. Cada entrada es la huella
`commit:archivo:regla:línea`, así que apaga solo ese hallazgo en ese commit: un secreto nuevo en el
mismo archivo vuelve a aparecer.

| Hallazgo | Por qué no es un secreto |
| --- | --- |
| La clave del cargador simulado en un ejemplo viejo del README (2 huellas) | Es la clave por defecto de los perfiles `dev` y `local` del simulador, que solo escucha en `127.0.0.1`. Sin perfil, el simulador no arranca sin la clave del `.env` |
| `sonar.projectKey` en `ci.yml` (4 huellas: la rama del #46, la del #105, su squash en `main` y una copia en la rama del #111) | Es el nombre público del proyecto en SonarCloud. El token real, `SONAR_TOKEN`, está en los secretos de GitHub |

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

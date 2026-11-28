# QA · Entrega 4 (prueba del 16/11)

Todo lo que el QA necesita para correr las pruebas de los criterios de la Clase 15. El informe
(plan, matriz, casos, ejecución, defectos, seguridad, IA y lecciones) vive en el doc
`Clase15_Grupo12_Ecopedia_Testing`, que se exporta al PDF de Teams.

| Carpeta / archivo | Ticket | Qué es |
| --- | --- | --- |
| `qa/informe-seguridad.md` | QA-08 (ECO-158), QA-09 | Informe de seguridad: ZAP, dependencias, secretos, errores y logs; después, la matriz SEC |
| `qa/ci/check-logs.sh` | QA-08 | Revisa los logs de los backends: sin tokens, credenciales ni datos personales. Lo corre el job de ZAP |
| `qa/informe-ejecucion.md` | QA-11 (ECO-161) | Informe de ejecución: totales por nivel, 3 corridas idénticas, cobertura, mutation score, tiempos y carga |
| `qa/historias-de-usuario.md` | QA-19 (ECO-169) | Catálogo maestro `HU-01` a `HU-16` con prioridad MoSCoW, criterios Gherkin y trazabilidad |
| `docs/MANUAL_DE_USUARIO_ECOPEDIA.md` | QA-10 (ECO-160) | Manual de usuario (Conductor, CPO, Administrador) contrastado contra la app (`MAN-01`..`MAN-20`) |
| `qa/declaracion-y-plan-ia.md` | QA-12 (ECO-162, G8) | Declaración consolidada de IA por integrante, autoría Git, hoja de ruta §8.2 y evaluación §8.3 de `agent/` |
| `qa/registro-de-defectos.md` | QA-04 (ECO-154, G9) | Registro consolidado de defectos (`DEF-01`..`DEF-30` y `DEF-DOC-01`..`05`) y dictamen G9 |
| `backend/*/src/test/.../security/ApiAttackTest.java` | QA-07 | JWT hostil, mass assignment e inyección, en los 4 módulos |
| `backend/*/src/test/.../security/HostileTokens.java` | QA-07 | Tokens vencidos, alterados, `alg=none` y de otro emisor |
| `backend/ecopedia-core/.../admin/AdminErrorResponseTest.java` | QA-04 | Regresión de DEF-05 (corregido el 02/11) |
| `qa/postman/` | QA-05 | Colección (113 casos) y su generador |
| `qa/k6/load-critical.js` | QA-06 | 50 usuarios, 5 minutos, 3 endpoints críticos |
| `qa/zap/zap-plan.yaml` | QA-08 | Escaneo pasivo + activo autenticado |
| `qa/ci/start-stack.sh`, `stop-stack.sh` | QA-05/06/08 | Levanta los 4 backends y los 3 simuladores, con usuarios ADMIN y CPO de prueba |
| `qa/jira/*.csv` | QA-03/04 | Defectos y casos para importar en Jira |
| `.github/workflows/ci.yml` (job `api`) | QA-05, QA-25 | Newman y Schemathesis en cada PR |
| `frontend/e2e/` y `ci.yml` (job `e2e`) | QA-20 (ECO-170) | Los 5 escenarios de punta a punta con Playwright, en cada PR |
| `backend/*/src/test/.../*IT.java` | QA-24 (ECO-174) | Repositorios contra PostgreSQL y consumidores contra Artemis, con Testcontainers, dentro de `mvn verify` |
| `qa/ci/schemathesis.sh` | QA-25 | Pruebas de contrato: las respuestas de los 4 módulos contra su OpenAPI (`/v3/api-docs`) |
| `backend/*/src/test/.../web/OpenApiContractTest.java` | QA-25 | Que el contrato se publique y declare token, errores y 201/204 |
| `backend/ecopedia-integration/.../powergrid/ws/PowerGridWsClientTest.java` | QA-25 | Respuestas SOAP fuera del contrato (XSD) rechazadas |
| `.github/workflows/qa-nightly.yml` | QA-06/08/23 | gitleaks, Trivy, ZAP, k6 y PITest (`mutation`): a mano, cada noche y en cada push a `main` |
| `pom.xml` (`pitest-maven`) | QA-23 (ECO-173) | Mutation testing con PIT sobre `com.ecopedia.*.domain.*` (umbral ≥ 60 %) |
| `.gitleaksignore` | QA-08 (G6) | Los falsos positivos de gitleaks en el historial, cada uno justificado |
| `.trivyignore` | QA-08 | Las vulnerabilidades que no se cierran subiendo una versión, con su mitigación |
| `config/spotbugs-exclude.xml`, `config/pmd-ruleset.xml` | QA-17 (G3) | Análisis estático dentro de `mvn verify`, o sea en el check "Backend (Maven)" |

## Correr todo en tu máquina

```bash
mvn -B -Dmaven.test.skip=true package          # los JAR
pip install bcrypt
export QA_ADMIN_PASSWORD=... QA_CPO_PASSWORD=...  # las que quieras, para usarlas después
docker compose up -d activemq                  # el broker (necesita el .env)
set -a; source .env; set +a                    # la contraseña del broker para los backends
bash qa/ci/start-stack.sh

# Colección de API
npx newman run qa/postman/ecopedia.postman_collection.json \
  --env-var coreUrl=http://localhost:8081 --env-var chargingUrl=http://localhost:8082 \
  --env-var integrationUrl=http://localhost:8083 --env-var asyncUrl=http://localhost:8084 \
  --env-var adminEmail=admin.qa@ecopedia.test --env-var adminPassword="$QA_ADMIN_PASSWORD" \
  --env-var cpoEmail=cpo.qa@ecopedia.test --env-var cpoPassword="$QA_CPO_PASSWORD"

# Contrato (después de Newman; necesita `pip install schemathesis==4.34.2`)
QA_ADMIN_EMAIL=admin.qa@ecopedia.test bash qa/ci/schemathesis.sh

# Punta a punta (necesita `pnpm --dir frontend exec playwright install chromium` una vez).
# Con CI=1 no arma el front: sirve el `dist/` con `vite preview`, como en CI. Antes, `pnpm --dir frontend build`.
CI=1 pnpm --dir frontend e2e

# Carga (el número que va al informe se mide en la máquina de la demo)
k6 run qa/k6/load-critical.js

bash qa/ci/stop-stack.sh
```

Para cambiar la colección se edita `qa/postman/build_collection.py` y se regenera con
`python3 qa/postman/build_collection.py`. El JSON no se toca a mano.

## Sin sesión válida, 401

Resuelto el 02/11 (QA-33, DEF-02): los `ApiAttackTest` afirman 401 en la constante
`REJECTED_AS_ANONYMOUS` de cada módulo, y la colección, en los casos "sin token". Con el mismo
cambio se corrigieron DEF-03, DEF-05, DEF-07, DEF-08, DEF-10 y DEF-12; la colección ya no los marca como
defectos. DEF-06 (login fallido en 400) queda así a propósito: ver `ApiExceptionHandler` y
`AuthExceptionHandler`.

## Antes de commitear

`mvn spotless:apply`: los tests nuevos se escribieron sin poder correr el formateador.

## Mutation testing local (QA-23 / ECO-173)

```bash
mvn -B -pl backend/ecopedia-core,backend/ecopedia-charging,backend/ecopedia-integration,backend/ecopedia-async test-compile org.pitest:pitest-maven:mutationCoverage
```

Los reportes HTML/XML quedan en `backend/*/target/pit-reports/index.html`.

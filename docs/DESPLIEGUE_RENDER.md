# Desplegar Arena en Render con PostgreSQL

Este cambio prepara el backend para Render y mantiene MySQL para el entorno local anterior. No migra automaticamente los datos de MySQL. Una base nueva parte vacia. El frontend permanece en Vercel.

## Arquitectura

```text
Navegador -> Vercel (React)
              | HTTPS + Authorization: Bearer JWT
              v
        Render: gateway-service
              | HTTPS / descubrimiento por hostname
              v
        11 microservicios Spring Boot
              | JDBC PostgreSQL
              v
        1 PostgreSQL / 11 esquemas arena_*
```

Eureka se conserva para el desarrollo anterior. El perfil `prod` lo desactiva y usa SimpleDiscoveryClient, tanto para Gateway como para Feign. Los microservicios conservan sus endpoints y sus controles de permisos.

## 1. Preparar los archivos

Aplica los archivos del backend preparado sobre tu copia de `P4bloo0/esports-arena-manager`. Revisa `git diff` antes de crear cualquier commit. Para que Render lea los cambios, posteriormente deberan estar en una rama de GitHub; esta preparacion no los publica.

Los archivos principales son `render.yaml`, `Dockerfile`, `compose.postgres.yml` y los doce `application-prod.properties`. Cada servicio de datos incorpora el driver PostgreSQL en su `pom.xml`.

## 2. Crear los recursos mediante Blueprint

1. En Render, conecta el repositorio del backend.
2. Selecciona **New > Blueprint** y la rama que contenga estos archivos.
3. Usa `render.yaml` como archivo Blueprint.
4. Introduce `CORS_ORIGINS` con el origen exacto de tu frontend: por ejemplo, `https://TU-FRONTEND.vercel.app`, sin barra final ni rutas. Para varios origenes, separalos por comas. No uses `*`.
5. Revisa los recursos y planes que muestra Render y crea el Blueprint.
6. Espera a que los 12 servicios terminen su despliegue. El primer build descarga Maven y puede tardar. No se crea Eureka en Render.

El Blueprint crea 12 Web Services Free (Gateway y 11 servicios de negocio), un PostgreSQL Free y el grupo `arena-secretos`. Render genera `JWT_SECRET` y `ARENA_INTERNAL_SECRET` una sola vez en ese grupo; todos los servicios usan los mismos valores. No copies estas claves al frontend.

Cada servicio recibe `SERVICE_NAME`, usado como argumento del build Docker, y `SPRING_PROFILES_ACTIVE=prod`. El servidor escucha en `0.0.0.0` y en el `PORT` que asigna Render. Las variables `*_SERVICE_HOST` toman automaticamente el hostname publico real de los otros servicios, aunque Render agregue sufijos. No llevan `https://`; el perfil agrega el protocolo.

Los servicios Free no reciben trafico por la red privada. Por eso las llamadas entre microservicios usan HTTPS publico. La conexion a PostgreSQL usa su host interno, en la misma region. El Blueprint bloquea las conexiones externas a la base con `ipAllowList: []`.

Referencia: [Blueprints](https://render.com/docs/blueprint-spec), [red privada](https://render.com/docs/private-network), [PostgreSQL](https://render.com/docs/postgresql-creating-connecting).

### Si ya tienes una base o servicios

No crees otra base por accidente: adapta las referencias `fromDatabase.name` y los nombres de servicios de `render.yaml` antes de usarlo. Alternativamente crea los servicios manualmente con estas variables:

| Variable | Donde | Valor |
|---|---|---|
| `SERVICE_NAME` | Todos | Modulo exacto, como `auth-service` o `gateway-service` |
| `SPRING_PROFILES_ACTIVE` | Todos | `prod` |
| `JWT_SECRET` | Servicios de negocio | Mismo secreto aleatorio de al menos 32 caracteres |
| `ARENA_INTERNAL_SECRET` | Servicios de negocio | Otro secreto aleatorio compartido de al menos 32 caracteres |
| `DB_HOST` | Servicios de datos | Host interno de PostgreSQL |
| `DB_PORT` | Servicios de datos | `5432` |
| `DB_NAME` | Servicios de datos | Nombre real de la base |
| `DB_USERNAME`, `DB_PASSWORD` | Servicios de datos | Credenciales de PostgreSQL |
| `DB_SSLMODE` | Servicios de datos | `require` por defecto; `disable` solo en Compose local |
| `CORS_ORIGINS` | Gateway | Origen exacto del frontend |
| `*_SERVICE_HOST` | Gateway y consumidores Feign | Host publico del servicio de destino, sin protocolo |
| `JWT_EXPIRATION_MINUTES` | Auth, opcional | `60` por defecto |

Spring construye `jdbc:postgresql://HOST:PUERTO/BASE?sslmode=require`. La URL `postgresql://usuario:clave@...` del panel de Render no es una URL JDBC y no se pega directamente como `spring.datasource.url`.

El Gateway necesita los once hosts. Cada microservicio solo necesita los hosts que aparecen al final de su `application-prod.properties`. No pongas `spring.cloud.discovery.enabled=false`: se necesita el descubrimiento simple aunque Eureka este desactivado.

Swagger declara un servidor relativo `/`, de modo que **Try it out** utiliza el Gateway desde el cual abriste la documentacion. Asi el navegador no intenta conectarse a hostnames internos como `game-service:8002`.

## 3. Conectar Vercel

1. Copia la URL HTTPS publica de **arena-gateway**, no la de auth ni la de un servicio individual.
2. En el proyecto frontend de Vercel, abre **Settings > Environment Variables**.
3. Define `VITE_API_URL=https://HOST-REAL-DEL-GATEWAY.onrender.com`, sin `/api/v1`.
4. Asigna la variable a los entornos que usaras y vuelve a desplegar el frontend con los archivos preparados. Vite incorpora la URL durante el build; cambiar la variable no modifica una compilacion existente.
5. Si usas un dominio personalizado, ese mismo origen debe estar en `CORS_ORIGINS` del Gateway. Los previews de Vercel tienen otros origenes: autorizalos explicitamente si los vas a probar.

Las variables `VITE_*` son publicas. Nunca pongas ahi `DB_PASSWORD`, `JWT_SECRET`, `ARENA_INTERNAL_SECRET` ni contrasenas de usuarios. El frontend ya conserva la regla de Vercel para recargar rutas de React Router.

Referencias: [Vite en Vercel](https://vercel.com/docs/frameworks/frontend/vite), [variables de Vite](https://vite.dev/guide/env-and-mode).

## 4. Crear el primer administrador

El registro publico solo crea jugadores. La base nueva no incluye un administrador ni las cuentas de demostracion. Usa `tools/crear-admin.ps1` contra la URL de **auth-service**, ya que el Gateway no publica `/internal/**`.

En una sesion local de PowerShell, carga de forma oculta el valor de `ARENA_INTERNAL_SECRET` que muestra Render en el grupo de entorno:

```powershell
$arenaSecreto = Read-Host 'ARENA_INTERNAL_SECRET de Render' -AsSecureString
$env:ARENA_INTERNAL_SECRET = [Net.NetworkCredential]::new('', $arenaSecreto).Password
./tools/crear-admin.ps1 -Nickname 'tuadmin' -Nombre 'Tu nombre' -Email 'tu-correo@example.com' -AuthUrl 'https://HOST-REAL-DE-AUTH.onrender.com'
Remove-Item Env:ARENA_INTERNAL_SECRET
```

El script solicita la contrasena sin mostrarla y no imprime el JWT. Rechaza una segunda inicializacion cuando ya existe un administrador. Con esa cuenta puedes crear organizadores mediante `POST /api/v1/auth/admin/cuentas?rol=ORGANIZADOR` en Swagger. No uses el registro publico para asignar privilegios.

## 5. Comprobar el despliegue

Primero abre `/v3/api-docs` de cada servicio y espera una respuesta JSON. Esto tambien permite despertar los servicios Free antes de la demostracion. Luego prueba:

| Comprobacion | Resultado esperado |
|---|---|
| `GET GATEWAY/api/v1/juegos` sin token | `200`, incluso si retorna `[]` |
| `GET GATEWAY/api/v1/torneos` sin token | `200` |
| `GATEWAY/docs/swagger-ui.html` | Swagger con los once servicios |
| `GET GATEWAY/api-docs/auth` | OpenAPI de autenticacion |
| Registro publico con `roles: ["ADMINISTRADOR"]` | `400` |
| Crear juego sin token | `401` |
| Crear juego con token de jugador | `403` |
| Crear juego valido con token de administrador | `201` |
| Token alterado o vencido | `401` |
| Login, recargar, navegar a perfil | Sesion conservada |
| Cerrar sesion y volver a perfil | Redireccion a acceso |
| Un `401` protegido durante la sesion | Se borra token y estado |
| Reiniciar un servicio y consultar sus datos | Datos conservados en PostgreSQL |

Prueba las acciones con y sin permisos desde Swagger: ocultar un boton en React no sustituye la autorizacion del backend. Para probar CORS debes enviar el `Origin` del frontend; que Postman funcione no demuestra que el navegador pueda acceder.

## 6. Probar PostgreSQL localmente

Con Docker Desktop iniciado, desde la raiz del backend:

```powershell
./tools/configurar.ps1
docker compose -f compose.postgres.yml up --build -d
```

Este Compose usa el mismo perfil `prod`, PostgreSQL real, esquemas separados y URLs fijas. Expone Gateway en `http://localhost:8080` y los servicios 8001-8011 solo sobre la interfaz local. No lo ejecutes al mismo tiempo que el Compose MySQL, porque comparten puertos. Espera a que todos respondan; despues puedes ejecutar `python tools/smoke.py` en una base de prueba nueva. El smoke crea datos y necesita que aun no exista un administrador.

La entrega de actualizaciones de ranking mantiene una tarea persistente. Las llamadas HTTP se realizan sin retener una transaccion de resultados y despues de confirmar el resultado, para permitir que ranking vuelva a consultar ese servicio con un pool pequeno. Si falla la entrega, el scheduler conserva y reintenta la tarea.

Para detenerlo conservando los datos:

```powershell
docker compose -f compose.postgres.yml down
```

No uses `down -v` si deseas conservar la base. MySQL y PostgreSQL son bases distintas: desplegar no traslada los datos de Laragon.

## 7. Limites relevantes para el examen

Segun [Render Free](https://render.com/docs/free), consultado el 28 de noviembre de 2026:

- Los servicios se suspenden tras 15 minutos sin trafico y tardan aproximadamente un minuto en despertar.
- El workspace comparte 750 horas gratuitas mensuales: doce servicios siempre activos las consumen en unas 62,5 horas.
- PostgreSQL Free vence a los 30 dias. Revisa su fecha antes del examen.
- Consulta tambien los cupos de builds y trafico en el panel.

Este Blueprint es una configuracion de demostracion academica. Para disponibilidad continua conviene elegir recursos que no se suspendan, revisar costos y usar migraciones versionadas. `ddl-auto=update` facilita esta primera instalacion, pero no reemplaza una estrategia de migraciones y backups.

## 8. JWT y sesion: lo que debes poder explicar

Auth firma con HS256; todos los servicios verifican la firma, el emisor `auth-service`, la audiencia `esports-arena`, el vencimiento, la identidad `userId` y los roles conocidos. La comprobacion de expiracion no da una tolerancia extra despues del vencimiento. Las claves solo viven en el backend. Al activar esta version, los JWT antiguos sin audiencia se rechazan: hay que iniciar sesion de nuevo.

React guarda el token en `localStorage`, lo recupera al montar, lee su vencimiento y roles, programa renovacion y expiracion, sincroniza pestanas y borra estado ante un `401` de la sesion actual. Un `403` de permisos no cierra la sesion. Una respuesta atrasada de un token anterior no elimina la sesion nueva. Al volver a una pestana se revisa el vencimiento aunque el navegador haya pausado temporizadores.

Decodificar el JWT en React no valida su firma. La autorizacion real siempre ocurre en el backend. `localStorage` conserva la sesion entre recargas, pero es accesible a JavaScript: un XSS podria leerlo. No presentes esta persistencia como inmune a robo de tokens. La renovacion actual usa un JWT aun vigente, no un refresh token independiente. Cerrar sesion borra la copia del navegador; un JWT copiado sigue vigente hasta su expiracion. Revocacion inmediata, refresh tokens rotatorios y cookies HttpOnly requieren un diseno adicional.

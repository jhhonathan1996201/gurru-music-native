# Gurru Music — Backend de Feedback (Cloudflare Workers + D1)

Este Worker recibe los reportes de feedback desde la app Android sin exponer ningún correo electrónico en el APK, los guarda en una base de datos **Cloudflare D1** con folio `#GM-XXXXXX`, aplica límite de peticiones (*rate limiting*) e idempotencia, y envía notificación por correo (incluyendo capturas adjuntas y `reply_to` opcional) mediante **Resend**.

## 1. Requisitos previos
- Cuenta de Cloudflare (inicia sesión con `npx wrangler login` si aún no has autenticado Wrangler en esta PC).
- Cuenta gratuita en [Resend](https://resend.com/) para obtener una API Key (`RESEND_API_KEY`).

## 2. Instalar dependencias y crear la base D1
Desde `cloudflare-feedback-worker/`:

```powershell
npm.cmd install
npx.cmd wrangler login
npx.cmd wrangler d1 create gurru-feedback-db
```

Copia el `database_id` que te devuelva Wrangler y reemplaza `"REPLACE_WITH_D1_DATABASE_ID"` en `wrangler.jsonc`.

Luego crea las tablas en D1 (local y remoto):

```powershell
npm.cmd run db:migrate:local
npm.cmd run db:migrate:remote
```

## 3. Configurar secretos en Cloudflare (fuera del APK)
Estos valores viven únicamente cifrados en Cloudflare:

```powershell
npx.cmd wrangler secret put FEEDBACK_RECIPIENT_EMAIL
npx.cmd wrangler secret put RESEND_API_KEY
npx.cmd wrangler secret put ADMIN_API_TOKEN
```

*(Opcional)* Si quieres restringir el endpoint a una clave compartida con la app:

```powershell
npx.cmd wrangler secret put APP_CLIENT_KEY
```

*(Opcional)* Si también quieres avisos en Discord/Slack, configura `WEBHOOK_URL`:

```powershell
npx.cmd wrangler secret put WEBHOOK_URL
```

## 4. Desplegar el Worker
```powershell
npm.cmd run deploy
```

Wrangler te mostrará la URL final, por ejemplo:
`https://gurru-music-feedback.<tu-subdominio>.workers.dev`

## 5. Conectar la URL con la app Android
En `gradle.properties` (raíz del proyecto Android) actualiza:

```properties
gurru.feedback.endpoint=https://gurru-music-feedback.<tu-subdominio>.workers.dev/api/feedback
gurru.feedback.appKey=
```

Si configuraste `APP_CLIENT_KEY` en el Worker, coloca el mismo valor en `gurru.feedback.appKey` (o como variable de entorno `FEEDBACK_APP_KEY` al compilar).

## 6. Consultar reportes por API (opcional)
```powershell
curl.exe -H "Authorization: Bearer TU_ADMIN_API_TOKEN" "https://gurru-music-feedback.<tu-subdominio>.workers.dev/api/admin/feedback"
```

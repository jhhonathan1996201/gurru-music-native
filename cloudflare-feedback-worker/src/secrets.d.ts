// Secretos opcionales gestionados vía `wrangler secret put` (no duplica bindings de wrangler.jsonc).
interface Env {
  FEEDBACK_RECIPIENT_EMAIL?: string;
  RESEND_API_KEY?: string;
  ADMIN_API_TOKEN?: string;
  APP_CLIENT_KEY?: string;
  WEBHOOK_URL?: string;
}

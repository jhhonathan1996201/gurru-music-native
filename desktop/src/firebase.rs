use crate::models::FirebaseSession;
use crate::storage::now_millis;
use reqwest::blocking::Client;
use serde_json::{json, Value};
use std::time::Duration;

fn firebase_api_key() -> Option<String> {
    std::env::var("GURRU_FIREBASE_API_KEY")
        .ok()
        .filter(|s| !s.trim().is_empty())
        .or_else(|| {
            option_env!("GURRU_FIREBASE_API_KEY")
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
        })
}

fn firebase_project_id() -> Option<String> {
    std::env::var("GURRU_FIREBASE_PROJECT_ID")
        .ok()
        .filter(|s| !s.trim().is_empty())
        .or_else(|| {
            option_env!("GURRU_FIREBASE_PROJECT_ID")
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
        })
}

pub fn is_firebase_configured() -> bool {
    firebase_api_key().is_some() && firebase_project_id().is_some()
}

fn client() -> Result<Client, String> {
    Client::builder()
        .timeout(Duration::from_secs(20))
        .build()
        .map_err(|e| format!("Error cliente HTTP: {e}"))
}

fn require_config() -> Result<(String, String), String> {
    let key = firebase_api_key().ok_or_else(|| {
        "Firebase no está configurado en esta compilación (falta GURRU_FIREBASE_API_KEY)."
            .to_string()
    })?;
    let project = firebase_project_id().ok_or_else(|| {
        "Firebase no está configurado en esta compilación (falta GURRU_FIREBASE_PROJECT_ID)."
            .to_string()
    })?;
    Ok((key, project))
}

fn friendly_firebase_error(val: &Value) -> String {
    let code = val
        .pointer("/error/message")
        .and_then(|v| v.as_str())
        .unwrap_or("ERROR_DESCONOCIDO");
    match code {
        "EMAIL_NOT_FOUND" | "INVALID_LOGIN_CREDENTIALS" => {
            "Correo o contraseña incorrectos.".to_string()
        }
        "INVALID_PASSWORD" => "Contraseña incorrecta.".to_string(),
        "EMAIL_EXISTS" => "Ya existe una cuenta registrada con ese correo.".to_string(),
        "WEAK_PASSWORD : Password should be at least 6 characters" | "WEAK_PASSWORD" => {
            "La contraseña debe tener al menos 6 caracteres.".to_string()
        }
        "INVALID_EMAIL" => "Ingresa un correo electrónico válido.".to_string(),
        "USER_DISABLED" => "Esta cuenta está deshabilitada.".to_string(),
        "TOO_MANY_ATTEMPTS_TRY_LATER" => {
            "Demasiados intentos. Espera unos minutos e inténtalo de nuevo.".to_string()
        }
        other => format!("Error Firebase: {other}"),
    }
}

pub fn sign_in_email(email: &str, password: &str) -> Result<FirebaseSession, String> {
    let (api_key, _) = require_config()?;
    let url = format!(
        "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key={api_key}"
    );
    let body = json!({
        "email": email.trim(),
        "password": password,
        "returnSecureToken": true
    });
    let resp = client()?
        .post(&url)
        .json(&body)
        .send()
        .map_err(|e| format!("Error de red iniciando sesión: {e}"))?;
    let status = resp.status();
    let val: Value = resp
        .json()
        .map_err(|e| format!("Respuesta inválida de Firebase: {e}"))?;
    if !status.is_success() {
        return Err(friendly_firebase_error(&val));
    }
    session_from_auth_value(&val, email)
}

pub fn sign_up_email(email: &str, password: &str) -> Result<FirebaseSession, String> {
    let (api_key, _) = require_config()?;
    let url = format!("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={api_key}");
    let body = json!({
        "email": email.trim(),
        "password": password,
        "returnSecureToken": true
    });
    let resp = client()?
        .post(&url)
        .json(&body)
        .send()
        .map_err(|e| format!("Error de red creando cuenta: {e}"))?;
    let status = resp.status();
    let val: Value = resp
        .json()
        .map_err(|e| format!("Respuesta inválida de Firebase: {e}"))?;
    if !status.is_success() {
        return Err(friendly_firebase_error(&val));
    }
    session_from_auth_value(&val, email)
}

pub fn send_password_reset(email: &str) -> Result<(), String> {
    let (api_key, _) = require_config()?;
    let url =
        format!("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key={api_key}");
    let body = json!({
        "requestType": "PASSWORD_RESET",
        "email": email.trim()
    });
    let resp = client()?
        .post(&url)
        .json(&body)
        .send()
        .map_err(|e| format!("Error de red enviando recuperación: {e}"))?;
    let status = resp.status();
    let val: Value = resp
        .json()
        .map_err(|e| format!("Respuesta inválida de Firebase: {e}"))?;
    if !status.is_success() {
        return Err(friendly_firebase_error(&val));
    }
    Ok(())
}

fn session_from_auth_value(val: &Value, fallback_email: &str) -> Result<FirebaseSession, String> {
    let uid = val
        .get("localId")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let id_token = val
        .get("idToken")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let refresh_token = val
        .get("refreshToken")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let email = val
        .get("email")
        .and_then(|v| v.as_str())
        .unwrap_or(fallback_email.trim())
        .to_string();
    let display_name = val
        .get("displayName")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    if uid.is_empty() || id_token.is_empty() {
        return Err("Firebase no devolvió token de sesión válido.".to_string());
    }
    Ok(FirebaseSession {
        email,
        uid,
        id_token,
        refresh_token,
        display_name,
    })
}

pub fn refresh_session(session: &FirebaseSession) -> Result<FirebaseSession, String> {
    if session.refresh_token.trim().is_empty() {
        return Err("Tu sesión expiró. Vuelve a iniciar sesión.".to_string());
    }
    let (api_key, _) = require_config()?;
    let url = format!("https://securetoken.googleapis.com/v1/token?key={api_key}");
    let params = [
        ("grant_type", "refresh_token"),
        ("refresh_token", session.refresh_token.as_str()),
    ];
    let resp = client()?
        .post(&url)
        .form(&params)
        .send()
        .map_err(|e| format!("Error renovando sesión: {e}"))?;
    let status = resp.status();
    let val: Value = resp
        .json()
        .map_err(|e| format!("Error leyendo token renovado: {e}"))?;
    if !status.is_success() {
        return Err("No se pudo renovar tu sesión. Inicia sesión nuevamente.".to_string());
    }
    let id_token = val
        .get("id_token")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let refresh_token = val
        .get("refresh_token")
        .and_then(|v| v.as_str())
        .unwrap_or(&session.refresh_token)
        .to_string();
    if id_token.is_empty() {
        return Err("Token vacío tras renovar sesión.".to_string());
    }
    let mut updated = session.clone();
    updated.id_token = id_token;
    updated.refresh_token = refresh_token;
    Ok(updated)
}

pub fn upload_cloud_backup(
    session: &FirebaseSession,
    payload_json: &str,
    app_version: &str,
) -> Result<(Option<FirebaseSession>, i64), String> {
    let (_, project_id) = require_config()?;
    let mut active = session.clone();
    let mut refreshed = None;
    let doc_url = format!(
        "https://firestore.googleapis.com/v1/projects/{project_id}/databases/(default)/documents/users/{}/backups/latest",
        active.uid
    );
    let now = now_millis();
    let body = json!({
        "fields": {
            "payloadJson": { "stringValue": payload_json },
            "appVersion": { "stringValue": app_version },
            "schemaVersion": { "integerValue": "1" },
            "exportedAtMs": { "integerValue": now.to_string() }
        }
    });

    let c = client()?;
    let mut resp = c
        .patch(&doc_url)
        .bearer_auth(&active.id_token)
        .json(&body)
        .send()
        .map_err(|e| format!("Error subiendo respaldo a la nube: {e}"))?;

    if resp.status().as_u16() == 401 {
        active = refresh_session(&active)?;
        refreshed = Some(active.clone());
        resp = c
            .patch(&doc_url)
            .bearer_auth(&active.id_token)
            .json(&body)
            .send()
            .map_err(|e| format!("Error reintentando respaldo: {e}"))?;
    }

    if !resp.status().is_success() {
        let err_txt = resp.text().unwrap_or_default();
        return Err(format!("Firestore rechazó el respaldo: {err_txt}"));
    }
    Ok((refreshed, now))
}

pub fn download_cloud_backup(
    session: &FirebaseSession,
) -> Result<(Option<FirebaseSession>, String), String> {
    let (_, project_id) = require_config()?;
    let mut active = session.clone();
    let mut refreshed = None;
    let doc_url = format!(
        "https://firestore.googleapis.com/v1/projects/{project_id}/databases/(default)/documents/users/{}/backups/latest",
        active.uid
    );

    let c = client()?;
    let mut resp = c
        .get(&doc_url)
        .bearer_auth(&active.id_token)
        .send()
        .map_err(|e| format!("Error consultando respaldo en la nube: {e}"))?;

    if resp.status().as_u16() == 401 {
        active = refresh_session(&active)?;
        refreshed = Some(active.clone());
        resp = c
            .get(&doc_url)
            .bearer_auth(&active.id_token)
            .send()
            .map_err(|e| format!("Error reintentando descarga de respaldo: {e}"))?;
    }

    if resp.status().as_u16() == 404 {
        return Err("Todavía no tienes un respaldo guardado en tu cuenta.".to_string());
    }
    if !resp.status().is_success() {
        let err_txt = resp.text().unwrap_or_default();
        return Err(format!("Error descargando respaldo: {err_txt}"));
    }

    let doc: Value = resp
        .json()
        .map_err(|e| format!("Error leyendo documento Firestore: {e}"))?;
    let payload_json = doc
        .pointer("/fields/payloadJson/stringValue")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
        .ok_or_else(|| "El respaldo en la nube está vacío.".to_string())?
        .to_string();

    Ok((refreshed, payload_json))
}

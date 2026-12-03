# Configuración de Firebase Authentication y Cloud Firestore

La app ya incluye el login opcional (Correo + contraseña y Google) y la sincronización en la nube. Para activarlos en Firebase:

## 1. Crear el proyecto y registrar la app Android
1. Entra a [Firebase Console](https://console.firebase.google.com/) y crea un proyecto (o abre uno existente).
2. Agrega una app **Android** con el **Nombre del paquete**:
   `com.gurru.music.native`
3. Registra la huella **SHA-1** (obligatoria para **"Continuar con Google"**):
   - Para tu llave de GitHub Actions / release: obtén el SHA-1 con `keytool -list -v -keystore release.keystore`.
   - Para debug local: obtén el SHA-1 con `keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -alias androiddebugkey -storepass android`.
4. Descarga `google-services.json`:
   - Localmente colócalo en `app/google-services.json`.
   - Para GitHub Actions (sin subir el archivo al repo), codifícalo en Base64 y guárdalo como secreto **`GOOGLE_SERVICES_JSON_BASE64`** en tu repositorio.

## 2. Activar métodos de inicio de sesión
1. En Firebase Console ve a **Authentication -> Sign-in method**.
2. Activa **Correo electrónico/contraseña** (*Email/Password*).
3. Activa **Google**, selecciona tu correo de soporte y guarda.

## 3. Activar Firestore y sus reglas de seguridad
1. Ve a **Firestore Database -> Crear base de datos** (modo producción).
2. En **Reglas**, pega lo siguiente para que cada usuario solo pueda leer y escribir su propia cuenta:

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId}/backups/{docId} {
      allow read, write: if request.auth != null && request.auth.uid == userId;
    }
  }
}
```

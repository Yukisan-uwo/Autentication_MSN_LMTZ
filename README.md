# Autenticación con Microsoft (Firebase Auth) — Android Java

App Android nativa (Java) que implementa login federado con **Microsoft** usando **Firebase Authentication** (proveedor OAuth genérico `microsoft.com`), pensada para cuentas **personales** de Microsoft (MSA).

## Qué hace

- `LoginActivity`: botón "Iniciar sesión con Microsoft" → abre una Chrome Custom Tab con el login real de Microsoft → Firebase recibe el resultado.
- Trae además, vía Microsoft Graph API (con el access token que entrega el login): foto de perfil e idioma preferido.
- `MainActivity`: muestra nombre, email, foto e idioma del usuario autenticado, con botón de cerrar sesión.

> **Nota:** con cuentas institucionales (Azure AD de una organización), el administrador del tenant puede bloquear el consentimiento de esta app por política de seguridad. Esta app está pensada y probada para cuentas **personales** de Microsoft.

## Requisitos

- Android Studio (AGP 9.2.1 / Gradle 9.4.1 incluidos en el wrapper).
- minSdk 24.

## Configuración necesaria para correr el proyecto

El repo **no incluye** `google-services.json` ni credenciales de Azure (cada quien debe generar las suyas). Pasos:

### 1. Firebase

1. Crea un proyecto en [Firebase Console](https://console.firebase.google.com).
2. Agrega una app Android con el package name exacto: `com.example.autenticationmsnlmtz`.
3. Descarga el `google-services.json` generado y colócalo en `app/google-services.json`.
4. En **Authentication → Sign-in method**, habilita el proveedor **Microsoft**.

### 2. Azure AD (App registration)

1. En [Azure Portal](https://portal.azure.com) → **App registrations** → **New registration**.
2. Tipo de cuenta soportada: **Cuentas personales de Microsoft solamente** (o multi-tenant + personal, según prefieras).
3. En **Certificates & secrets**, genera un **Client secret**.
4. En **Authentication**, agrega el **Redirect URI** que te muestra Firebase Console en la config del proveedor Microsoft (algo como `https://TU-PROYECTO.firebaseapp.com/__/auth/handler`) bajo la plataforma **Web** (no "Single-page application").
5. Copia el **Application (client) ID** y el **Client secret**, y pégalos en Firebase Console → Authentication → Microsoft.

### 3. SHA-1 (obligatorio para el redirect de OAuth en Android)

```
./gradlew signingReport
```

Copia el `SHA1` del variant `debug` y agrégalo en Firebase Console → Configuración del proyecto → tu app Android → "Agregar huella digital".

### 4. Compilar

```
./gradlew assembleDebug
```

## Problemas comunes

- **AADSTS900561 (endpoint solo acepta POST)**: el redirect URI está registrado como "Single-page application" en vez de "Web" en Azure.
- **"IdP denied access" / "user did not grant permissions"**: la cuenta usada es institucional y el administrador del tenant bloquea el consentimiento — usa una cuenta personal de Microsoft.
- **Build falla con `<adaptive-icon> requires sdk version 26`**: la carpeta `mipmap-anydpi` debe llamarse `mipmap-anydpi-v26`.

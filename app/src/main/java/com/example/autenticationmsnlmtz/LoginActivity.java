package com.example.autenticationmsnlmtz;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.tasks.Task;
import com.google.firebase.FirebaseException;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.OAuthCredential;
import com.google.firebase.auth.OAuthProvider;

/**
 * Pantalla de login. Es el "launcher" de la app (ver AndroidManifest.xml).
 *
 * FLUJO GENERAL (para la exposición):
 * 1) Creamos un OAuthProvider apuntando al proveedor "microsoft.com" que configuraste
 *    en Firebase Console (ahí guardaste el Client ID/Secret de tu app registrada en Azure AD).
 * 2) Le pedimos a FirebaseAuth que lance ese proveedor con
 *    startActivityForSignInWithProvider(). Firebase abre una Chrome Custom Tab con la
 *    pantalla de login real de Microsoft (login.microsoftonline.com).
 * 3) El usuario inicia sesión ahí (fuera de nuestra app, en el dominio real de Microsoft).
 * 4) Microsoft redirige de vuelta a Firebase con un código de autorización; Firebase lo
 *    intercambia por tokens y nos entrega un AuthResult ya dentro de nuestra Activity.
 * 5) De ese AuthResult sacamos el FirebaseUser (nombre, email, uid) y navegamos a MainActivity.
 *
 * NOTA sobre alcance: esta app está pensada para cuentas PERSONALES de Microsoft (MSA). Con
 * cuentas institucionales (Azure AD de una organización), el administrador del tenant puede
 * bloquear el consentimiento de la app incluso para el login básico, según sus políticas de
 * seguridad — eso es una decisión de gobernanza de la organización, no algo que se resuelva
 * desde la app.
 */
public class LoginActivity extends AppCompatActivity {

    private static final String TAG = "LoginActivity";

    // Nombre del proveedor tal cual lo configuraste en Firebase Console > Authentication > Sign-in method.
    // Para OAuth genérico Microsoft, Firebase usa siempre este identificador fijo.
    private static final String MICROSOFT_PROVIDER_ID = "microsoft.com";

    private FirebaseAuth firebaseAuth;
    private TextView tvStatus;
    private ProgressBar progressBar;
    private Button btnMicrosoftLogin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        // getInstance() nos da el singleton de FirebaseAuth ya conectado al proyecto
        // que registraste en google-services.json (ese archivo es lo que le dice al SDK
        // "a qué proyecto de Firebase pertenece esta app").
        firebaseAuth = FirebaseAuth.getInstance();

        tvStatus = findViewById(R.id.tvStatus);
        progressBar = findViewById(R.id.progressBar);
        btnMicrosoftLogin = findViewById(R.id.btnMicrosoftLogin);

        btnMicrosoftLogin.setOnClickListener(v -> iniciarSesionConMicrosoft());
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Si el usuario YA tenía sesión iniciada de una vez anterior (Firebase persiste la
        // sesión en disco), lo mandamos directo a MainActivity sin pedirle login de nuevo.
        // Nota: aquí NO tenemos un access token fresco de Microsoft (Firebase no lo persiste),
        // así que MainActivity se abre sin la foto de perfil en este caso.
        FirebaseUser usuarioActual = firebaseAuth.getCurrentUser();
        if (usuarioActual != null) {
            irAMainActivity(null);
            return;
        }

        // getPendingAuthResult() atiende un caso particular: si el sistema mató esta Activity
        // MIENTRAS el usuario estaba en la pantalla de login de Microsoft (por poca memoria,
        // rotación de pantalla, etc.), este método recupera el resultado que quedó pendiente
        // en vez de perderlo. Si no hay nada pendiente, simplemente no hace nada.
        @Nullable Task<AuthResult> pendingResultTask = firebaseAuth.getPendingAuthResult();

        if (pendingResultTask != null) {
            mostrarCargando(true);
            pendingResultTask
                    .addOnSuccessListener(this::onLoginExitoso)
                    .addOnFailureListener(this::onLoginFallido);
        }
    }

    /** Arma el proveedor OAuth y lanza el flujo de login federado con Microsoft. */
    private void iniciarSesionConMicrosoft() {
        mostrarCargando(true);

        // newBuilder("microsoft.com") le dice a Firebase "usa la configuración del proveedor
        // genérico OAuth que registraste con ese ID en la consola".
        OAuthProvider.Builder providerBuilder = OAuthProvider.newBuilder(MICROSOFT_PROVIDER_ID, firebaseAuth);

        // "User.Read" es el scope BÁSICO de Microsoft Graph (leer el propio perfil). Lo usamos
        // solo para traer la foto de perfil (graph.microsoft.com/v1.0/me/photo/$value) — el
        // resto de la autenticación (nombre, email, uid) ya viene incluido en el FirebaseUser
        // sin necesitar ningún scope extra.
        providerBuilder.setScopes(java.util.Collections.singletonList("User.Read"));

        // customParameters: parámetros extra que se mandan directo al endpoint de Azure AD.
        // "prompt: select_account" fuerza a que Microsoft siempre muestre el selector de cuenta,
        // en vez de reusar la última sesión de Microsoft abierta en el navegador del celular.
        java.util.Map<String, String> customParams = new java.util.HashMap<>();
        customParams.put("prompt", "select_account");
        providerBuilder.addCustomParameters(customParams);

        OAuthProvider provider = providerBuilder.build();

        // startActivityForSignInWithProvider: abre la Custom Tab con el login de Microsoft y,
        // cuando el usuario termina (o cancela), entrega el resultado en los listeners de abajo.
        // NOTA: esto requiere que el SHA-1 de tu app esté agregado en Firebase Console; si no,
        // Firebase no puede verificar el redirect y falla con un error de configuración.
        firebaseAuth.startActivityForSignInWithProvider(this, provider)
                .addOnSuccessListener(this::onLoginExitoso)
                .addOnFailureListener(this::onLoginFallido);
    }

    /** Se ejecuta cuando Firebase confirma el login y ya tenemos el usuario autenticado. */
    private void onLoginExitoso(AuthResult authResult) {
        FirebaseUser user = authResult.getUser();
        if (user != null) {
            tvStatus.setText("Bienvenido, " + user.getDisplayName());
        }

        // OAuthCredential trae el access token de Microsoft Graph que Firebase NO guarda para
        // después: solo existe en este momento, justo después del login. Por eso la consulta a
        // Graph la hacemos aquí y no en MainActivity (ahí ya no tendríamos el token disponible).
        OAuthCredential credential = (OAuthCredential) authResult.getCredential();
        String accessToken = credential != null ? credential.getAccessToken() : null;

        if (accessToken != null) {
            tvStatus.setText("Cargando datos de perfil...");
            // Corre en un hilo aparte porque Android prohíbe llamadas de red en el hilo principal.
            new Thread(() -> {
                Bundle datosPerfil = new Bundle();

                String rutaFoto = descargarFotoPerfil(accessToken);
                if (rutaFoto != null) {
                    datosPerfil.putString("fotoPerfilPath", rutaFoto);
                }

                obtenerIdioma(accessToken, datosPerfil);

                runOnUiThread(() -> {
                    mostrarCargando(false);
                    irAMainActivity(datosPerfil);
                });
            }).start();
        } else {
            mostrarCargando(false);
            irAMainActivity(null);
        }
    }

    /**
     * Trae "preferredLanguage" desde Microsoft Graph — a diferencia de jobTitle/department/
     * officeLocation (conceptos empresariales que no existen en cuentas personales), este campo
     * sí aplica a cuentas MSA y viene con datos reales.
     */
    private void obtenerIdioma(String accessToken, Bundle datosPerfil) {
        try {
            java.net.URL url = new java.net.URL(
                    "https://graph.microsoft.com/v1.0/me?$select=preferredLanguage");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + accessToken);

            int status = conn.getResponseCode();
            if (status == java.net.HttpURLConnection.HTTP_OK) {
                java.util.Scanner scanner =
                        new java.util.Scanner(conn.getInputStream(), "UTF-8").useDelimiter("\\A");
                String respuesta = scanner.hasNext() ? scanner.next() : "";
                scanner.close();

                org.json.JSONObject json = new org.json.JSONObject(respuesta);
                if (!json.isNull("preferredLanguage")) {
                    datosPerfil.putString("preferredLanguage", json.optString("preferredLanguage", null));
                }
            } else {
                Log.w(TAG, "Microsoft Graph (idioma) respondió con status " + status);
            }
            conn.disconnect();
        } catch (Exception e) {
            // No es crítico: el login YA fue exitoso, solo no mostraremos este dato extra.
            Log.e(TAG, "Error consultando idioma en Microsoft Graph", e);
        }
    }

    /**
     * Descarga la foto de perfil desde Microsoft Graph (endpoint separado del de datos: éste
     * devuelve directamente los bytes del JPG, no JSON) y la guarda en la caché de la app.
     * Devuelve la ruta del archivo local, o null si el usuario no tiene foto configurada en
     * Azure AD (Graph responde 404 en ese caso, es normal) o si algo falla.
     */
    @Nullable
    private String descargarFotoPerfil(String accessToken) {
        try {
            java.net.URL url = new java.net.URL("https://graph.microsoft.com/v1.0/me/photo/$value");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + accessToken);

            int status = conn.getResponseCode();
            if (status != java.net.HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Sin foto de perfil en Microsoft Graph (status " + status + ")");
                conn.disconnect();
                return null;
            }

            java.io.File archivo = new java.io.File(getCacheDir(), "foto_perfil_microsoft.jpg");
            try (java.io.InputStream in = conn.getInputStream();
                 java.io.FileOutputStream out = new java.io.FileOutputStream(archivo)) {
                byte[] buffer = new byte[4096];
                int leidos;
                while ((leidos = in.read(buffer)) != -1) {
                    out.write(buffer, 0, leidos);
                }
            }
            conn.disconnect();
            return archivo.getAbsolutePath();
        } catch (Exception e) {
            Log.e(TAG, "Error descargando foto de perfil", e);
            return null;
        }
    }

    /** Se ejecuta si el login falla: cancelación del usuario, red, cuenta ya vinculada a otro proveedor, etc. */
    private void onLoginFallido(@NonNull Exception e) {
        mostrarCargando(false);
        Log.e(TAG, "Error en login con Microsoft", e);

        String mensaje;

        if (e instanceof FirebaseAuthUserCollisionException) {
            // Pasa cuando el mismo correo ya se registró antes con OTRO proveedor
            // (ej: el usuario ya tiene cuenta con email/password o con Google usando ese correo).
            // Firebase no fusiona identidades automáticamente por seguridad.
            mensaje = "Ya existe una cuenta con este correo usando otro método de acceso.";
        } else if (e instanceof FirebaseException
                && e.getMessage() != null
                && e.getMessage().toLowerCase().contains("network")) {
            mensaje = "Error de red. Verifica tu conexión a internet e intenta de nuevo.";
        } else if (e.getMessage() != null
                && (e.getMessage().contains("CANCELED") || e.getMessage().contains("cancel"))) {
            // El usuario cerró la Custom Tab o presionó "atrás" antes de terminar el login.
            mensaje = "Inicio de sesión cancelado.";
        } else if (e.getMessage() != null
                && (e.getMessage().toLowerCase().contains("did not grant")
                        || e.getMessage().toLowerCase().contains("denied access"))) {
            // Pasa cuando la cuenta usada es institucional (Azure AD de una organización) y el
            // administrador de ese tenant bloquea el consentimiento de esta app. No es un error
            // de la app: es una política de seguridad de la organización. Esta app está pensada
            // para cuentas personales de Microsoft, así que sugerimos usar una de esas.
            mensaje = "Esta cuenta bloqueó el permiso de la app (política de tu organización). Intenta con una cuenta personal de Microsoft.";
        } else {
            mensaje = "No se pudo iniciar sesión: " + e.getMessage();
        }

        tvStatus.setText(mensaje);
    }

    private void irAMainActivity(@Nullable Bundle datosPerfilExtra) {
        Intent intent = new Intent(this, MainActivity.class);
        if (datosPerfilExtra != null) {
            intent.putExtras(datosPerfilExtra);
        }
        startActivity(intent);
        finish(); // Cierra LoginActivity para que el botón "atrás" no regrese aquí ya logueado.
    }

    private void mostrarCargando(boolean cargando) {
        progressBar.setVisibility(cargando ? View.VISIBLE : View.GONE);
        btnMicrosoftLogin.setEnabled(!cargando);
        tvStatus.setText(cargando ? "Cargando..." : "");
    }
}

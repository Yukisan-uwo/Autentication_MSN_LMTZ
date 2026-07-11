package com.example.autenticationmsnlmtz;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.imageview.ShapeableImageView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/**
 * Pantalla que se muestra DESPUÉS de un login exitoso.
 * Solo lee los datos del FirebaseUser ya autenticado; no vuelve a llamar a Microsoft ni a Azure AD.
 */
public class MainActivity extends AppCompatActivity {

    private FirebaseAuth firebaseAuth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        firebaseAuth = FirebaseAuth.getInstance();

        ShapeableImageView ivFotoPerfil = findViewById(R.id.ivFotoPerfil);
        TextView tvNombre = findViewById(R.id.tvNombre);
        TextView tvEmail = findViewById(R.id.tvEmail);
        TextView tvIdioma = findViewById(R.id.tvIdioma);
        Button btnCerrarSesion = findViewById(R.id.btnCerrarSesion);

        // getCurrentUser() lee la sesión que Firebase ya tiene en memoria/disco.
        // Si por alguna razón esta Activity se abre sin que haya sesión (ej: alguien
        // entra directo por deep link), la mandamos de vuelta al login.
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            irALogin();
            return;
        }

        // displayName y email vienen del perfil que Microsoft/Azure AD le compartió a Firebase
        // durante el login (mapeados automáticamente por Firebase al modelo FirebaseUser).
        tvNombre.setText(user.getDisplayName() != null ? user.getDisplayName() : "(sin nombre)");
        tvEmail.setText(user.getEmail() != null ? user.getEmail() : "(sin correo)");

        // La foto NO viene de Firebase: LoginActivity la descargó aparte de Microsoft Graph
        // (graph.microsoft.com/v1.0/me/photo/$value) con el access token de Microsoft, la guardó
        // en la caché de la app, y nos pasó la ruta como extra del Intent. Si el usuario llegó
        // aquí porque ya tenía sesión abierta (no acaba de loguearse), no hay token fresco y la
        // ruta viene vacía: se queda el círculo gris de placeholder.
        Bundle extras = getIntent().getExtras();
        String rutaFoto = extras != null ? extras.getString("fotoPerfilPath") : null;
        if (rutaFoto != null) {
            Bitmap bitmap = BitmapFactory.decodeFile(rutaFoto);
            if (bitmap != null) {
                ivFotoPerfil.setImageBitmap(bitmap);
            }
        }

        // preferredLanguage viene de Microsoft Graph (traído por LoginActivity), no de Firebase.
        // Sí aplica a cuentas personales, a diferencia de los campos empresariales.
        tvIdioma.setText("Idioma preferido: " + valorOrDefault(extras, "preferredLanguage"));

        btnCerrarSesion.setOnClickListener(v -> {
            // signOut() borra la sesión local de Firebase. NO cierra la sesión de Microsoft
            // en el navegador del dispositivo (eso requeriría un paso aparte); el usuario
            // simplemente tendrá que volver a autenticarse en esta app la próxima vez.
            firebaseAuth.signOut();
            irALogin();
        });
    }

    private static String valorOrDefault(Bundle extras, String key) {
        String valor = extras != null ? extras.getString(key) : null;
        return (valor == null || valor.isEmpty()) ? "No disponible" : valor;
    }

    private void irALogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        // Limpia el back stack para que no se pueda volver a esta pantalla con el botón "atrás"
        // una vez cerrada la sesión.
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}

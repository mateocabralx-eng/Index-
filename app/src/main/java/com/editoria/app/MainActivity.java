package com.editoria.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private static final int REQ_ARCHIVO = 1;
    private static final String PREFS = "editor_ia";
    private static final String CLAVE_URL = "url_space";

    private WebView web;
    private ProgressBar progreso;
    private ValueCallback<Uri[]> callbackArchivo;
    private Uri imagenCompartida; // foto recibida con "Compartir"

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout raiz = new FrameLayout(this);
        web = new WebView(this);
        progreso = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progreso.setMax(100);
        raiz.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        raiz.addView(progreso, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 12));
        setContentView(raiz);

        configurarWebView();
        recibirCompartido(getIntent());

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            String url = urlGuardada();
            if (url.isEmpty()) pedirUrl(false);
            else web.loadUrl(url);
        }
    }

    // ---------- Configuración del WebView ----------

    private void configurarWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new PuenteDescargas(), "AndroidDescargas");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String host = u.getHost() == null ? "" : u.getHost();
                String base = Uri.parse(urlGuardada()).getHost();
                // Enlaces del propio Space y de Hugging Face se abren dentro; el resto en el navegador
                if (host.equals(base) || host.endsWith("hf.space") || host.endsWith("huggingface.co")) {
                    return false;
                }
                startActivity(new Intent(Intent.ACTION_VIEW, u));
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                progreso.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                progreso.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    mostrarError(hayInternet()
                            ? "No se pudo abrir el editor. Revisa la URL o si el Space está encendido."
                            : "Sin conexión a internet.");
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                progreso.setProgress(p);
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (callbackArchivo != null) callbackArchivo.onReceiveValue(null);
                callbackArchivo = cb;

                // Si llegó una foto con "Compartir", se entrega directamente
                if (imagenCompartida != null) {
                    callbackArchivo.onReceiveValue(new Uri[]{imagenCompartida});
                    callbackArchivo = null;
                    imagenCompartida = null;
                    return true;
                }

                Intent galeria = new Intent(Intent.ACTION_GET_CONTENT);
                galeria.addCategory(Intent.CATEGORY_OPENABLE);
                galeria.setType("image/*");
                try {
                    startActivityForResult(Intent.createChooser(galeria, "Elegir imagen"), REQ_ARCHIVO);
                } catch (Exception e) {
                    callbackArchivo = null;
                    Toast.makeText(MainActivity.this, "No hay app de galería", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, userAgent, contentDisposition, mime, length) -> {
            String nombre = URLUtil.guessFileName(url, contentDisposition, mime);
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                // Gradio a veces genera descargas en memoria: se leen con JS
                String js = "fetch('" + url + "').then(r=>r.blob()).then(b=>{const f=new FileReader();"
                        + "f.onload=()=>AndroidDescargas.guardar(f.result,'" + nombre + "');f.readAsDataURL(b);})";
                web.evaluateJavascript(js, null);
                return;
            }
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setMimeType(mime);
            r.addRequestHeader("cookie", CookieManager.getInstance().getCookie(url));
            r.addRequestHeader("User-Agent", userAgent);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nombre);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "Descargando " + nombre, Toast.LENGTH_SHORT).show();
        });
    }

    /** Recibe descargas blob:/data: desde JavaScript y las guarda en Imágenes. */
    private class PuenteDescargas {
        @JavascriptInterface
        public void guardar(String dataUrl, String nombre) {
            try {
                String b64 = dataUrl.substring(dataUrl.indexOf(',') + 1);
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                if (!nombre.contains(".")) nombre += ".png";
                OutputStream out;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Images.Media.DISPLAY_NAME, nombre);
                    cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/EditorIA");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    out = getContentResolver().openOutputStream(uri);
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_PICTURES), "EditorIA");
                    dir.mkdirs();
                    out = new FileOutputStream(new File(dir, nombre));
                }
                out.write(bytes);
                out.close();
                aviso("Imagen guardada en Imágenes/EditorIA");
            } catch (Exception e) {
                aviso("No se pudo guardar: " + e.getMessage());
            }
        }
    }

    // ---------- Compartir imagen hacia la app ----------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        recibirCompartido(intent);
    }

    private void recibirCompartido(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) {
                imagenCompartida = u;
                aviso("Toca \"Imagen original\" para usar la foto compartida");
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ARCHIVO || callbackArchivo == null) return;
        Uri[] resultado = null;
        if (res == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                resultado = new Uri[n];
                for (int i = 0; i < n; i++) resultado[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                resultado = new Uri[]{data.getData()};
            }
        }
        callbackArchivo.onReceiveValue(resultado);
        callbackArchivo = null;
    }

    // ---------- URL del Space ----------

    private String urlGuardada() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        return p.getString(CLAVE_URL, BuildConfig.URL_POR_DEFECTO);
    }

    private void pedirUrl(boolean cancelable) {
        EditText campo = new EditText(this);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        campo.setHint("https://usuario-editor-ia.hf.space");
        campo.setText(urlGuardada());
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        FrameLayout marco = new FrameLayout(this);
        marco.setPadding(pad, pad / 2, pad, 0);
        marco.addView(campo);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("URL de tu editor")
                .setMessage("Pega la dirección directa de tu Space (termina en .hf.space).")
                .setView(marco)
                .setCancelable(cancelable)
                .setPositiveButton("Abrir", (d, w) -> {
                    String url = normalizar(campo.getText().toString());
                    if (url.isEmpty()) {
                        pedirUrl(cancelable);
                        return;
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(CLAVE_URL, url).apply();
                    web.loadUrl(url);
                });
        if (cancelable) b.setNegativeButton("Cancelar", null);
        b.show();
    }

    /** Acepta también huggingface.co/spaces/usuario/nombre y lo convierte a usuario-nombre.hf.space */
    static String normalizar(String url) {
        url = url.trim();
        if (url.isEmpty()) return "";
        if (!url.startsWith("http")) url = "https://" + url;
        Uri u = Uri.parse(url);
        if ("huggingface.co".equals(u.getHost()) && u.getPathSegments().size() >= 3
                && "spaces".equals(u.getPathSegments().get(0))) {
            String sub = (u.getPathSegments().get(1) + "-" + u.getPathSegments().get(2))
                    .toLowerCase().replace('.', '-').replace('_', '-');
            return "https://" + sub + ".hf.space";
        }
        return url;
    }

    // ---------- Menú, errores y navegación ----------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "Recargar");
        menu.add(0, 2, 1, "Cambiar URL del editor");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) {
            web.reload();
            return true;
        }
        if (item.getItemId() == 2) {
            pedirUrl(true);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void mostrarError(String msg) {
        new AlertDialog.Builder(this)
                .setTitle("Editor IA")
                .setMessage(msg)
                .setPositiveButton("Reintentar", (d, w) -> web.reload())
                .setNeutralButton("Cambiar URL", (d, w) -> pedirUrl(true))
                .show();
    }

    @SuppressWarnings("deprecation")
    private boolean hayInternet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    private void aviso(String t) {
        runOnUiThread(() -> Toast.makeText(this, t, Toast.LENGTH_LONG).show());
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
}

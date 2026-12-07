package com.consola.tv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var salida: TextView
    private lateinit var scroll: ScrollView
    private lateinit var entrada: EditText

    private var proceso: Process? = null
    private var tuberia: OutputStream? = null
    private var esRoot = false
    private val escritor = Executors.newSingleThreadExecutor()
    private val historial = mutableListOf<String>()
    private var posicion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crearPantalla()
        iniciarShell(false)
        pedirPermisos()
    }

    private fun crearPantalla() {
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(32, 24, 32, 24)
        }
        val botones = LinearLayout(this)
        fun boton(nombre: String, accion: () -> Unit) {
            botones.addView(Button(this).apply {
                text = nombre
                isAllCaps = false
                setOnClickListener { accion() }
            })
        }
        boton("Root") { iniciarShell(true) }
        boton("Permisos") { pedirPermisos() }
        boton("Anterior") { anterior() }
        boton("Info") {
            ejecutar("id; getprop ro.product.model; getprop ro.product.cpu.abilist; uname -a")
        }
        boton("Disco/RAM") { ejecutar("df -h; cat /proc/meminfo | head -n 3") }
        boton("Apps") { ejecutar("pm list packages -3") }
        boton("Diagnosticar Termux") {
            ejecutar("getprop ro.product.cpu.abilist; pm list packages | grep termux; " +
                "dumpsys package com.termux | grep -iE 'versionName|Abi'; " +
                "logcat -d -b crash | tail -n 60")
        }
        boton("WebView") {
            ejecutar("getprop ro.build.type; getprop ro.build.tags; getprop ro.product.cpu.abilist; " +
                "dumpsys webviewupdate; " +
                "for p in com.android.webview com.google.android.webview; do echo \"== \$p\"; " +
                "pm path \$p; dumpsys package \$p | grep versionName; done")
        }
        boton("Analizar") {
            ejecutar("id; echo SU: $(which su) $(su -v 2>&1); echo MAGISK: $(magisk -V 2>&1); " +
                "getenforce; echo BOOT: $(getprop ro.boot.verifiedbootstate) locked=$(getprop ro.boot.flash.locked) " +
                "dyn=$(getprop ro.boot.dynamic_partitions); grep -E ' (/|/product|/system) ' /proc/mounts; " +
                "df -h /product /system; cmd overlay list | grep -i webview; ls /product/overlay /data/adb")
        }
        boton("Firma WebView") { guardarFirma() }
        boton("Probar overlay") { probarOverlay() }
        boton("Usar Google") {
            ejecutar("cmd webviewupdate set-webview-implementation com.google.android.webview; " +
                "dumpsys webviewupdate")
        }
        boton("Detener") { iniciarShell(esRoot) }
        boton("Limpiar") { salida.text = "" }

        salida = TextView(this).apply {
            setTextColor(Color.rgb(51, 255, 136))
            typeface = Typeface.MONOSPACE
            textSize = 14f
        }
        scroll = ScrollView(this).apply {
            isFocusable = true
            addView(salida)
        }
        entrada = EditText(this).apply {
            hint = "Escribe un comando y pulsa OK"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            typeface = Typeface.MONOSPACE
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, evento ->
                if (evento == null || evento.action == KeyEvent.ACTION_DOWN) enviar()
                true
            }
        }

        raiz.addView(HorizontalScrollView(this).apply { addView(botones) })
        raiz.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        raiz.addView(entrada, LinearLayout.LayoutParams(-1, -2))
        setContentView(raiz)
        entrada.requestFocus()
    }

    private fun enviar() {
        val orden = entrada.text.toString().trim()
        if (orden.isEmpty()) return
        entrada.setText("")
        ejecutar(orden)
    }

    private fun anterior() {
        if (historial.isEmpty()) return
        posicion = if (posicion > 0) posicion - 1 else historial.size - 1
        entrada.setText(historial[posicion])
        entrada.setSelection(entrada.text.length)
        entrada.requestFocus()
    }

    private fun ejecutar(orden: String) {
        historial.add(orden)
        posicion = historial.size
        escribir((if (esRoot) "\n# " else "\n$ ") + orden + "\n")
        mandar(orden)
    }

    private fun mandar(orden: String) {
        val destino = tuberia ?: return
        escritor.execute {
            try {
                destino.write((orden + "\n").toByteArray())
                destino.flush()
            } catch (e: Exception) {
                runOnUiThread { escribir("Error: ${e.message}\n") }
            }
        }
    }

    private fun iniciarShell(root: Boolean) {
        val viejo = proceso
        proceso = null
        tuberia = null
        viejo?.destroy()
        try {
            val nuevo = ProcessBuilder(if (root) "su" else "sh")
                .redirectErrorStream(true)
                .start()
            proceso = nuevo
            tuberia = nuevo.outputStream
            esRoot = root
            escribir(if (root) "\n[Pidiendo root: si aparece un aviso, acéptalo]\n"
                     else "\n[Shell normal]\n")
            leer(nuevo)
            if (root) mandar("id")
        } catch (e: Exception) {
            escribir("No se pudo abrir ${if (root) "su" else "sh"}: ${e.message}\n")
            if (root) iniciarShell(false)
        }
    }

    private fun leer(p: Process) {
        Thread {
            try {
                val lector = InputStreamReader(p.inputStream)
                val bloque = CharArray(4096)
                while (true) {
                    val n = lector.read(bloque)
                    if (n < 0) break
                    val texto = String(bloque, 0, n)
                    runOnUiThread { if (p === proceso) escribir(texto) }
                    Thread.sleep(15)
                }
                p.waitFor()
            } catch (_: Exception) {
            }
            runOnUiThread {
                if (p === proceso) {
                    escribir("\n[La shell se ha cerrado]\n")
                    iniciarShell(false)
                }
            }
        }.start()
    }

    private fun escribir(texto: String) {
        salida.append(texto)
        if (salida.length() > 60000) {
            salida.text = salida.text.takeLast(40000)
        }
        scroll.post { scroll.scrollTo(0, salida.height) }
    }

    @Suppress("DEPRECATION")
    private fun guardarFirma() {
        try {
            val info = packageManager.getPackageInfo(
                "com.google.android.webview", PackageManager.GET_SIGNATURES)
            val cert = info.signatures!![0].toByteArray()
            val huella = MessageDigest.getInstance("SHA-256").digest(cert)
                .joinToString(":") { "%02X".format(it) }
            val destino = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "firma-webview.txt")
            destino.writeText("version=${info.versionName}\nsha256=$huella\n" +
                "firma=${Base64.encodeToString(cert, Base64.NO_WRAP)}\n")
            escribir("\nGuardado en ${destino.absolutePath}\nSHA-256: $huella\n")
        } catch (e: Exception) {
            escribir("\nNo se pudo guardar la firma: ${e.message}\n")
        }
    }

    private fun probarOverlay() {
        if (!esRoot) {
            escribir("\nPulsa primero Root\n")
            return
        }
        val descargas = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val apk = descargas.listFiles()
            ?.filter {
                it.name.endsWith(".apk", true) &&
                    packageManager.getPackageArchiveInfo(it.path, 0)?.packageName ==
                    "com.consola.overlaywebview"
            }
            ?.maxByOrNull { it.lastModified() }
        if (apk == null) {
            escribir("\nNo encuentro el APK del overlay en Descargas (¿has aceptado Permisos?)\n")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Probar overlay")
            .setMessage("La pantalla se pondrá en negro y Android reiniciará la interfaz. " +
                "Si en 3 minutos no vuelve, desenchufa la caja.")
            .setPositiveButton("Probar") { _, _ ->
                try {
                    val copia = File(filesDir, "overlay.apk")
                    apk.copyTo(copia, true)
                    val guion = File(filesDir, "probar.sh")
                    assets.open("probar.sh").use { e -> guion.outputStream().use { e.copyTo(it) } }
                    ejecutar("nsenter -t 1 -m sh ${guion.absolutePath} ${copia.absolutePath}")
                } catch (e: Exception) {
                    escribir("\nError: ${e.message}\n")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pedirPermisos() {
        if (Build.VERSION.SDK_INT < 23) return
        val faltan = arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isEmpty()) escribir("\n[Almacenamiento: concedido]\n")
        else requestPermissions(faltan.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, res)
        val ok = res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED }
        escribir(if (ok) "\n[Almacenamiento: concedido]\n"
                 else "\n[Almacenamiento: denegado. Pulsa Permisos o actívalo en Ajustes > Apps]\n")
        if (ok) iniciarShell(esRoot)
    }

    override fun onDestroy() {
        val p = proceso
        proceso = null
        p?.destroy()
        escritor.shutdown()
        super.onDestroy()
    }
}

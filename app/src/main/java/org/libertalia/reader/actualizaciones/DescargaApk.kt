package org.libertalia.reader.actualizaciones

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import org.libertalia.reader.datos.Preferencias

/**
 * La app descarga ella misma el APK de una versión nueva (con el gestor de descargas de
 * Android, a la carpeta Descargas) y abre el instalador. Como la descarga es suya, cuando la
 * versión nueva ya está instalada puede ofrecer borrar ese APK, que ya no hace falta.
 */
object DescargaApk {

    sealed interface Estado {
        data class Descargando(val fraccion: Float?) : Estado
        data object Hecha : Estado
        data object Fallo : Estado
    }

    /** Un APK descargado que ya no hace falta (su versión ya está instalada). */
    data class ApkSobrante(val nombre: String, val bytes: Long)

    private fun gestor(contexto: Context) = contexto.getSystemService(DownloadManager::class.java)

    /** Empieza a descargar el APK de [version] en Descargas. Devuelve el id de la descarga. */
    fun empezar(contexto: Context, version: VersionNueva, prefs: Preferencias): Long? {
        val url = version.urlApk ?: return null
        val gestor = gestor(contexto)
        // Una descarga anterior (de otra versión o sin terminar) sobra.
        if (prefs.apkDescargaId >= 0) runCatching { gestor.remove(prefs.apkDescargaId) }
        val nombre = "Libertalia-Reader-${version.version}.apk"
        val peticion = DownloadManager.Request(Uri.parse(url))
            .setTitle(nombre)
            .setMimeType(TIPO_APK)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nombre)
        val id = runCatching { gestor.enqueue(peticion) }.getOrNull() ?: return null
        prefs.apkDescargaId = id
        prefs.apkDescargaVersion = version.version
        return id
    }

    /** Cómo va la descarga [id]. */
    fun estado(contexto: Context, id: Long): Estado = runCatching {
        gestor(contexto).query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return@use Estado.Fallo
            when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_SUCCESSFUL -> Estado.Hecha
                DownloadManager.STATUS_FAILED -> Estado.Fallo
                else -> {
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val bajado = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    Estado.Descargando(if (total > 0) (bajado.toFloat() / total).coerceIn(0f, 1f) else null)
                }
            }
        }
    }.getOrDefault(Estado.Fallo)

    /**
     * Abre el instalador de Android con el APK descargado. La primera vez Android pide
     * permitir «Instalar apps desconocidas» para Libertalia; la instalación la confirma el usuario.
     */
    fun instalar(contexto: Context, id: Long): Boolean = runCatching {
        val uri = gestor(contexto).getUriForDownloadedFile(id) ?: return false
        contexto.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, TIPO_APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /**
     * Si hay un APK descargado por la app cuya versión ya está instalada (o una anterior), sus
     * datos para preguntar si se borra. Si el archivo ya no existe, se olvida.
     */
    fun sobrante(contexto: Context, prefs: Preferencias): ApkSobrante? {
        val id = prefs.apkDescargaId
        val version = prefs.apkDescargaVersion
        if (id < 0 || version == null) return null
        // Todavía no se ha instalado: el APK aún hace falta.
        if (Actualizaciones.esMasNueva(version, Actualizaciones.versionActual(contexto))) return null
        val datos = runCatching {
            gestor(contexto).query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (!c.moveToFirst()) return@use null
                if (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) != DownloadManager.STATUS_SUCCESSFUL) return@use null
                ApkSobrante(
                    c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "Libertalia-Reader-$version.apk",
                    c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                )
            }
        }.getOrNull()
        if (datos == null) {
            // Se borró a mano o la descarga no terminó: se quita del gestor y se olvida.
            runCatching { gestor(contexto).remove(id) }
            olvidar(prefs)
        }
        return datos
    }

    /** Borra el APK descargado (el gestor de descargas borra también el archivo de Descargas). */
    fun borrar(contexto: Context, prefs: Preferencias) {
        if (prefs.apkDescargaId >= 0) runCatching { gestor(contexto).remove(prefs.apkDescargaId) }
        olvidar(prefs)
    }

    /** Deja el APK donde está y no vuelve a preguntar. */
    fun olvidar(prefs: Preferencias) {
        prefs.apkDescargaId = -1L
        prefs.apkDescargaVersion = null
    }

    private const val TIPO_APK = "application/vnd.android.package-archive"
}

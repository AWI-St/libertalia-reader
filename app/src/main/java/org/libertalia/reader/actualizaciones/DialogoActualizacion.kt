package org.libertalia.reader.actualizaciones

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.libertalia.reader.LibertaliaApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import org.libertalia.reader.R

/** Cómo ha ido «Buscar ahora» en Ajustes. */
sealed interface BusquedaActualizacion {
    data object Buscando : BusquedaActualizacion
    data object AlDia : BusquedaActualizacion
    data object Error : BusquedaActualizacion
    data class Nueva(val version: VersionNueva) : BusquedaActualizacion

    /** Hay versión nueva y ya se ha respondido al aviso. */
    data class Avisada(val version: VersionNueva) : BusquedaActualizacion
}

/**
 * «Hay una versión nueva»: «Descargar» baja el APK de GitHub a Descargas con el gestor de
 * descargas de Android, enseña el avance y al terminar abre el instalador (se instala encima
 * de la versión actual, sin perder nada). Si se cierra el cuadro, la descarga sigue y su
 * notificación abre el instalador. Si la versión no trae APK, se abre su página.
 */
@Composable
fun DialogoActualizacion(version: VersionNueva, alCerrar: () -> Unit) {
    val contexto = LocalContext.current
    val prefs = remember { (contexto.applicationContext as LibertaliaApp).preferencias }
    var descarga by remember { mutableStateOf<Long?>(null) }
    var estado by remember { mutableStateOf<DescargaApk.Estado?>(null) }
    // Mientras se descarga, se mira el avance cada poco; al terminar, se abre el instalador.
    LaunchedEffect(descarga) {
        val id = descarga ?: return@LaunchedEffect
        while (true) {
            val actual = withContext(Dispatchers.IO) { DescargaApk.estado(contexto, id) }
            estado = actual
            if (actual is DescargaApk.Estado.Hecha) {
                DescargaApk.instalar(contexto, id)
                alCerrar()
                break
            }
            if (actual is DescargaApk.Estado.Fallo) break
            delay(400)
        }
    }
    AlertDialog(
        onDismissRequest = alCerrar,
        containerColor = colorResource(R.color.fondo_tarjeta),
        titleContentColor = colorResource(R.color.texto),
        textContentColor = colorResource(R.color.texto),
        title = { Text(stringResource(R.string.actualizacion_titulo)) },
        text = {
            when (val e = estado) {
                is DescargaApk.Estado.Descargando, DescargaApk.Estado.Hecha -> Column {
                    Text(stringResource(R.string.actualizacion_descargando, version.version))
                    Spacer(Modifier.height(16.dp))
                    val fraccion = (e as? DescargaApk.Estado.Descargando)?.fraccion ?: 1f.takeIf { e == DescargaApk.Estado.Hecha }
                    if (fraccion != null) {
                        LinearProgressIndicator(progress = { fraccion }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                DescargaApk.Estado.Fallo -> Text(stringResource(R.string.actualizacion_fallo))
                null -> Text(stringResource(R.string.actualizacion_texto, version.version, Actualizaciones.versionActual(contexto)))
            }
        },
        confirmButton = {
            when (estado) {
                null -> TextButton(onClick = {
                    val id = DescargaApk.empezar(contexto, version, prefs)
                    if (id != null) {
                        estado = DescargaApk.Estado.Descargando(null)
                        descarga = id
                    } else {
                        runCatching { contexto.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(version.urlPagina))) }
                        alCerrar()
                    }
                }) { Text(stringResource(R.string.actualizacion_descargar)) }
                DescargaApk.Estado.Fallo -> TextButton(onClick = {
                    runCatching { contexto.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(version.urlPagina))) }
                    alCerrar()
                }) { Text(stringResource(R.string.actualizacion_abrir_pagina)) }
                else -> TextButton(onClick = alCerrar) { Text(stringResource(R.string.actualizacion_segundo_plano)) }
            }
        },
        dismissButton = {
            if (estado == null) TextButton(onClick = alCerrar) { Text(stringResource(R.string.actualizacion_ahora_no)) }
        },
    )
}

/**
 * La versión nueva ya está instalada: «¿Borrar el APK?» de Descargas, que ya no hace falta.
 */
@Composable
fun DialogoBorrarApk(apk: DescargaApk.ApkSobrante, alResponder: (borrar: Boolean) -> Unit) {
    val contexto = LocalContext.current
    AlertDialog(
        onDismissRequest = { alResponder(false) },
        containerColor = colorResource(R.color.fondo_tarjeta),
        titleContentColor = colorResource(R.color.texto),
        textContentColor = colorResource(R.color.texto),
        title = { Text(stringResource(R.string.apk_borrar_titulo)) },
        text = {
            Text(stringResource(R.string.apk_borrar_texto, apk.nombre, Formatter.formatShortFileSize(contexto, apk.bytes)))
        },
        confirmButton = {
            TextButton(onClick = { alResponder(true) }) { Text(stringResource(R.string.originales_borrar)) }
        },
        dismissButton = {
            TextButton(onClick = { alResponder(false) }) { Text(stringResource(R.string.originales_conservar)) }
        },
    )
}

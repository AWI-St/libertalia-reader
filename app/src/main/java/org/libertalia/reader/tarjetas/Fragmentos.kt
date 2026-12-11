package org.libertalia.reader.tarjetas

import org.json.JSONObject
import org.libertalia.reader.datos.ColorSubrayado
import org.libertalia.reader.datos.Tarjeta
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Subrayados unidos en una sola tarjeta («Unir con otro subrayado»). En la base de datos
 * cada subrayado es una fila (para pintarlo en su sitio del libro); en las pantallas de
 * tarjetas se ven juntos, por orden del texto: «fragmento 1 […] fragmento 2 […] fragmento 3».
 * Cada fragmento conserva su propio color: una tarjeta puede tener varios.
 */
object Fragmentos {

    /** Lo que separa los fragmentos en el texto de una tarjeta unida. */
    const val SEPARADOR = " […] "

    /** Colores de los fragmentos de cada tarjeta unida (por id de la principal), en orden. */
    private val colores = ConcurrentHashMap<String, List<ColorSubrayado>>()

    /**
     * Orden del texto. Los subrayados antiguos de una misma pantalla tienen todos el mismo
     * progreso (Readium solo dice la pantalla): entonces se mira el texto de alrededor que
     * guardó Readium (si uno aparece en el «después» del otro, va detrás).
     */
    val ordenDelTexto: Comparator<Tarjeta> = Comparator { a, b ->
        if (abs(a.progreso - b.progreso) > 1e-12) return@Comparator a.progreso.compareTo(b.progreso)
        antesEnElTexto(a, b) ?: a.fechaCreacion.compareTo(b.fechaCreacion)
    }

    /** Ordena por el texto (si el orden no fuera coherente, por progreso y fecha). */
    fun ordenar(lista: List<Tarjeta>): List<Tarjeta> =
        runCatching { lista.sortedWith(ordenDelTexto) }
            .getOrElse { lista.sortedWith(compareBy({ it.progreso }, { it.fechaCreacion })) }

    /** -1 si [a] va antes que [b] en el texto, 1 si va después, null si no se sabe. */
    private fun antesEnElTexto(a: Tarjeta, b: Tarjeta): Int? {
        val (antesA, despuesA) = alrededor(a) ?: return null
        val (antesB, despuesB) = alrededor(b) ?: return null
        val textoA = muestra(a.texto)
        val textoB = muestra(b.texto)
        if (textoA.isEmpty() || textoB.isEmpty()) return null
        return when {
            textoB in despuesA || textoA in antesB -> -1
            textoA in despuesB || textoB in antesA -> 1
            else -> null
        }
    }

    /** El texto de antes y de después que guardó Readium con el subrayado, sin saltos de línea. */
    private fun alrededor(tarjeta: Tarjeta): Pair<String, String>? =
        leerAlrededor(tarjeta)?.let { (antes, despues) -> normalizar(antes) to normalizar(despues) }

    /** Lee el texto de alrededor de la posición de Readium (en las pruebas se cambia: no hay org.json). */
    internal var leerAlrededor: (Tarjeta) -> Pair<String, String>? = { tarjeta ->
        runCatching {
            JSONObject(tarjeta.posicion).optJSONObject("text")?.let { it.optString("before") to it.optString("after") }
        }.getOrNull()
    }

    /** El principio del subrayado (lo de alrededor solo guarda unas 200 letras). */
    private fun muestra(texto: String): String = normalizar(texto).take(30)

    private fun normalizar(texto: String): String = texto.replace(Regex("\\s+"), " ").trim()

    /**
     * Una tarjeta por grupo: la principal, con el texto de todos sus fragmentos en orden.
     * Las tarjetas sueltas quedan igual. Se conserva el orden de [lista].
     */
    fun agrupar(lista: List<Tarjeta>): List<Tarjeta> {
        val porGrupo = lista.groupBy { it.idGrupo ?: it.id }
        return lista.filter { it.idGrupo == null }.map { cabeza ->
            val grupo = porGrupo[cabeza.id].orEmpty()
            if (grupo.size < 2) {
                colores.remove(cabeza.id)
                cabeza
            } else {
                val ordenado = ordenar(grupo)
                colores[cabeza.id] = ordenado.map { it.color ?: cabeza.color ?: ColorSubrayado.AMARILLO }
                cabeza.copy(
                    texto = ordenado.joinToString(SEPARADOR) { it.texto.trim() },
                    // La frase de alrededor ya no vale para varios fragmentos.
                    contexto = null,
                )
            }
        }
    }

    /** Si la tarjeta junta varios subrayados. */
    fun esUnida(tarjeta: Tarjeta): Boolean = tarjeta.contexto == null && SEPARADOR in tarjeta.texto

    /**
     * El color de cada fragmento de la tarjeta, en el orden del texto (uno solo si no está
     * unida). Vale para tarjetas que han pasado por [agrupar].
     */
    fun coloresDe(tarjeta: Tarjeta): List<ColorSubrayado> {
        val propio = listOfNotNull(tarjeta.color)
        if (!esUnida(tarjeta)) return propio
        return colores[tarjeta.id]?.takeIf { it.size == tarjeta.texto.split(SEPARADOR).size } ?: propio
    }

    /** Los colores distintos de la tarjeta, en el orden en que aparecen. */
    fun coloresDistintos(tarjeta: Tarjeta): List<ColorSubrayado> = coloresDe(tarjeta).distinct()
}

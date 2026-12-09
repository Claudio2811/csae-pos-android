package cl.csae.mobile.data.catalogo

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * **Port a csae-cloud (2026-10-21):** deserializer tolerante de booleanos.
 *
 * ## Por que hace falta
 *
 * SQLite no tiene tipo booleano: guarda 0 o 1 en un INTEGER. csae-cloud
 * devuelve las filas CRUDAS de la tabla, asi que un `INTEGER NOT NULL
 * DEFAULT 1` llega a la app como `1` (numero), no como `true`.
 *
 * El deserializer de kotlinx.serialization para `Boolean` es ESTRICTO: si
 * el JSON trae `1`lanza `JsonDecodingException` al parsear. Eso reventaba
 * todo el pull del catalogo (el `servicio.iva_incluido` viene siempre).
 *
 * Este serializer acepta las tres formas que pueden aparecer:
 *  - `true` / `false` (booleano JSON)
 *  - `1` / `0` (INTEGER de SQLite)
 *  - `"true"` / `"false"` / `"1"` / `"0"` (texto)
 *
 * Y `null` se devuelve como `null` (no como `false`), para no mentir sobre
 * un dato que no vino.
 */
object FlexibleBooleanSerializer : KSerializer<Boolean?> {

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeBoolean()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonNull -> null
            is JsonPrimitive -> when {
                element.isString -> element.content.toBooleanStrictOrNull()
                    ?: element.content.toIntOrNull()?.let { it != 0 }
                else -> element.booleanOrNull
                    ?: element.content.toIntOrNull()?.let { it != 0 }
            }
            else -> null
        }
    }

    override fun serialize(encoder: Encoder, value: Boolean?) {
        encoder.encodeBoolean(value ?: false)
    }
}

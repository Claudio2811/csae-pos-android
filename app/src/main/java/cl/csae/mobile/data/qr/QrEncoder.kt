package cl.csae.mobile.data.qr

/**
 * **Port a csae-cloud (2026-10-22):** generador de codigos QR (ISO/IEC 18004)
 * en modo BYTE, sin dependencias externas.
 *
 * **Por que existe:** el ticket del POS es un CONSUMO y su QR
 * (`csae:consumir:<consumoId>`) hay que dibujarlo en pantalla. El proyecto
 * NO tiene ZXing (solo quedo una regla vieja en `proguard-rules.pro`) y no
 * se pueden agregar dependencias, asi que la matriz de modulos se calcula
 * aca y la UI la dibuja con Compose (ver `QrCodeImage`).
 *
 * Implementacion propia siguiendo el estandar ISO/IEC 18004:
 *  - modo byte (indicador `0100`), versiones 1..40, nivel L/M/Q/H.
 *  - Reed-Solomon sobre GF(2^8) para los codewords de correccion de error.
 *  - mascaras 0..7 con la penalizacion estandar para elegir la mejor.
 *
 * La matriz resultante se valido modulo a modulo contra una
 * implementacion de referencia (Nayuki/QR-Code-generator, licencia MIT).
 */
object QrEncoder {

    /**
     * Nivel de correccion de error. El valor `formatBits` es el indicador de
     * 2 bits que va en los bits de formato del simbolo.
     */
    enum class Ecc(internal val formatBits: Int) {
        /** Tolera ~7% de codewords erroneos. */
        LOW(1),

        /** Tolera ~15% de codewords erroneos. */
        MEDIUM(0),

        /** Tolera ~25% de codewords erroneos. */
        QUARTILE(3),

        /** Tolera ~30% de codewords erroneos. */
        HIGH(2),
    }

    /**
     * Matriz de modulos de un QR. `true` = modulo oscuro.
     */
    class Matrix internal constructor(
        val size: Int,
        private val modules: BooleanArray,
    ) {
        /** `true` si el modulo en (x, y) es oscuro. */
        fun isDark(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    /**
     * Genera el QR de [text].
     *
     * @throws IllegalArgumentException si el payload no entra en un QR de
     *   version 40 con el nivel de correccion pedido.
     */
    fun encode(text: String, ecc: Ecc = Ecc.MEDIUM): Matrix {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = chooseVersion(bytes.size, ecc)
            ?: throw IllegalArgumentException("El payload no cabe en un QR de version 40")
        return Builder(version, ecc).build(bytes)
    }

    /** Elige la version mas chica que alcanza para [byteCount] en modo byte. */
    private fun chooseVersion(byteCount: Int, ecc: Ecc): Int? {
        for (version in MIN_VERSION..MAX_VERSION) {
            val needed = 4 + charCountBits(version) + byteCount * 8
            if (needed <= numDataCodewords(version, ecc) * 8) return version
        }
        return null
    }

    /** Cantidad de bits del indicador de cantidad de caracteres (modo byte). */
    private fun charCountBits(version: Int): Int = if (version <= 9) 8 else 16

    // ------------------------------------------------------------------
    // Constantes y tablas del estandar
    // ------------------------------------------------------------------

    private const val MIN_VERSION = 1
    private const val MAX_VERSION = 40

    private const val PENALTY_N1 = 3
    private const val PENALTY_N2 = 3
    private const val PENALTY_N3 = 40
    private const val PENALTY_N4 = 10

    /** Codewords de correccion de error por bloque, indice = version. */
    private val ECC_CODEWORDS_PER_BLOCK = arrayOf(
        // 0  1  2  3  4  5  6  7  8  9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40
        intArrayOf(-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30), // LOW
        intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28), // MEDIUM
        intArrayOf(-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30), // QUARTILE
        intArrayOf(-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30), // HIGH
    )

    /** Cantidad de bloques de correccion de error, indice = version. */
    private val NUM_ERROR_CORRECTION_BLOCKS = arrayOf(
        // 0  1  2  3  4  5  6  7  8  9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40
        intArrayOf(-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25), // LOW
        intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49), // MEDIUM
        intArrayOf(-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68), // QUARTILE
        intArrayOf(-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81), // HIGH
    )

    /**
     * Cantidad de codewords de datos (sin correccion de error) que tiene un
     * QR de la version y nivel indicados.
     */
    private fun numDataCodewords(version: Int, ecc: Ecc): Int =
        numRawDataModules(version) / 8 -
            ECC_CODEWORDS_PER_BLOCK[ecc.ordinal][version] *
            NUM_ERROR_CORRECTION_BLOCKS[ecc.ordinal][version]

    /**
     * Cantidad de modulos disponibles para datos (ya descontados los patrones
     * de funcion, los bits de formato y los bits de version).
     */
    private fun numRawDataModules(version: Int): Int {
        val size = version * 4 + 17
        var result = size * size          // modulos totales
        result -= 8 * 8 * 3               // los 3 patrones finder con separador
        result -= 15 * 2 + 1              // bits de formato + modulo oscuro
        result -= (size - 16) * 2         // patrones de sincronizacion
        if (version >= 2) {
            val numAlign = version / 7 + 2
            result -= (numAlign - 1) * (numAlign - 1) * 25
            result -= (numAlign - 2) * 2 * 20
            if (version >= 7) result -= 6 * 3 * 2   // informacion de version
        }
        return result
    }

    // ------------------------------------------------------------------
    // Aritmetica de GF(2^8) para Reed-Solomon
    // ------------------------------------------------------------------

    /** Multiplica dos elementos del campo GF(2^8) con polinomio 0x11D. */
    private fun reedSolomonMultiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    /** Polinomio generador de Reed-Solomon de grado [degree]. */
    private fun reedSolomonComputeDivisor(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in result.indices) {
                result[j] = reedSolomonMultiply(result[j], root)
                if (j + 1 < result.size) result[j] = result[j] xor result[j + 1]
            }
            root = reedSolomonMultiply(root, 0x02)
        }
        return result
    }

    /** Resto de la division polinomica: los codewords de correccion de error. */
    private fun reedSolomonComputeRemainder(data: ByteArray, divisor: IntArray): IntArray {
        val result = IntArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() xor result[0]) and 0xFF
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in result.indices) {
                result[i] = result[i] xor reedSolomonMultiply(divisor[i], factor)
            }
        }
        return result
    }

    // ------------------------------------------------------------------
    // Construccion del simbolo
    // ------------------------------------------------------------------

    /** Estado mutable mientras se arma el QR. */
    private class Builder(val version: Int, val ecc: Ecc) {
        val size = version * 4 + 17
        private val modules = BooleanArray(size * size)
        private val isFunction = BooleanArray(size * size)

        fun build(bytes: ByteArray): Matrix {
            drawFunctionPatterns()
            val allCodewords = addEccAndInterleave(dataCodewords(bytes))
            drawCodewords(allCodewords)

            // Se prueban las 8 mascaras y se queda con la de menor penalizacion.
            var bestMask = 0
            var minPenalty = Int.MAX_VALUE
            for (mask in 0..7) {
                applyMask(mask)
                drawFormatBits(mask)
                val penalty = penaltyScore()
                if (penalty < minPenalty) {
                    minPenalty = penalty
                    bestMask = mask
                }
                applyMask(mask)   // el XOR vuelve a dejar la matriz sin mascara
            }
            applyMask(bestMask)
            drawFormatBits(bestMask)
            return Matrix(size, modules)
        }

        /** Arma el flujo de bits: modo, cantidad, datos, terminador y relleno. */
        private fun dataCodewords(bytes: ByteArray): ByteArray {
            val capacityBits = numDataCodewords(version, ecc) * 8
            val bb = BitBuffer()
            bb.append(0b0100, 4)                        // modo byte
            bb.append(bytes.size, charCountBits(version))
            for (b in bytes) bb.append(b.toInt() and 0xFF, 8)
            bb.append(0, minOf(4, capacityBits - bb.length))       // terminador
            bb.append(0, (8 - bb.length % 8) % 8)                  // alinea a byte
            var pad = 0xEC
            while (bb.length < capacityBits) {
                bb.append(pad, 8)
                pad = pad xor (0xEC xor 0x11)
            }
            return bb.toBytes()
        }

        // ---- patrones de funcion ----

        private fun drawFunctionPatterns() {
            for (i in 0 until size) {
                setFunction(6, i, i % 2 == 0)
                setFunction(i, 6, i % 2 == 0)
            }
            drawFinderPattern(3, 3)
            drawFinderPattern(size - 4, 3)
            drawFinderPattern(3, size - 4)

            val alignPos = alignmentPatternPositions()
            val numAlign = alignPos.size
            for (i in 0 until numAlign) {
                for (j in 0 until numAlign) {
                    val esEsquina = (i == 0 && j == 0) ||
                        (i == 0 && j == numAlign - 1) ||
                        (i == numAlign - 1 && j == 0)
                    if (!esEsquina) drawAlignmentPattern(alignPos[i], alignPos[j])
                }
            }

            drawFormatBits(0)   // provisional; se sobreescribe con la mascara final
            drawVersion()
        }

        private fun drawFormatBits(mask: Int) {
            val data = ecc.formatBits shl 3 or mask
            var rem = data
            for (i in 0 until 10) rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
            val bits = (data shl 10 or rem) xor 0x5412

            for (i in 0..5) setFunction(8, i, getBit(bits, i))
            setFunction(8, 7, getBit(bits, 6))
            setFunction(8, 8, getBit(bits, 7))
            setFunction(7, 8, getBit(bits, 8))
            for (i in 9 until 15) setFunction(14 - i, 8, getBit(bits, i))

            for (i in 0 until 8) setFunction(size - 1 - i, 8, getBit(bits, i))
            for (i in 8 until 15) setFunction(8, size - 15 + i, getBit(bits, i))
            setFunction(8, size - 8, true)   // modulo siempre oscuro
        }

        private fun drawVersion() {
            if (version < 7) return
            var rem = version
            for (i in 0 until 12) rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            val bits = version shl 12 or rem
            for (i in 0 until 18) {
                val bit = getBit(bits, i)
                val a = size - 11 + i % 3
                val b = i / 3
                setFunction(a, b, bit)
                setFunction(b, a, bit)
            }
        }

        private fun drawFinderPattern(x: Int, y: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val xx = x + dx
                    val yy = y + dy
                    if (xx in 0 until size && yy in 0 until size) {
                        setFunction(xx, yy, dist != 2 && dist != 4)
                    }
                }
            }
        }

        private fun drawAlignmentPattern(x: Int, y: Int) {
            for (dy in -2..2) {
                for (dx in -2..2) {
                    setFunction(x + dx, y + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                }
            }
        }

        private fun setFunction(x: Int, y: Int, dark: Boolean) {
            modules[y * size + x] = dark
            isFunction[y * size + x] = true
        }

        // ---- codewords y mascaras ----

        /** Divide los datos en bloques, les calcula el ECC e intercala. */
        private fun addEccAndInterleave(data: ByteArray): ByteArray {
            val numBlocks = NUM_ERROR_CORRECTION_BLOCKS[ecc.ordinal][version]
            val blockEccLen = ECC_CODEWORDS_PER_BLOCK[ecc.ordinal][version]
            val rawCodewords = numRawDataModules(version) / 8
            val numShortBlocks = numBlocks - rawCodewords % numBlocks
            val shortBlockLen = rawCodewords / numBlocks

            val rsDiv = reedSolomonComputeDivisor(blockEccLen)
            val blocks = Array(numBlocks) { IntArray(shortBlockLen + 1) }
            var k = 0
            for (i in 0 until numBlocks) {
                val datLen = shortBlockLen - blockEccLen + (if (i < numShortBlocks) 0 else 1)
                val dat = ByteArray(datLen) { data[k + it] }
                k += datLen
                val ecc = reedSolomonComputeRemainder(dat, rsDiv)
                for (j in dat.indices) blocks[i][j] = dat[j].toInt() and 0xFF
                for (j in ecc.indices) blocks[i][shortBlockLen + 1 - blockEccLen + j] = ecc[j]
            }

            val result = ByteArray(rawCodewords)
            var idx = 0
            for (i in 0 until blocks[0].size) {
                for (j in 0 until numBlocks) {
                    // los bloques cortos tienen un byte de relleno que se salta
                    if (i != shortBlockLen - blockEccLen || j >= numShortBlocks) {
                        result[idx++] = blocks[j][i].toByte()
                    }
                }
            }
            return result
        }

        /** Dibuja los codewords en el area de datos con el zigzag estandar. */
        private fun drawCodewords(data: ByteArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0 until 2) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!isFunction[y * size + x] && i < data.size * 8) {
                            modules[y * size + x] = getBit(data[i ushr 3].toInt(), 7 - (i and 7))
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        private fun applyMask(mask: Int) {
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val invert = when (mask) {
                        0 -> (x + y) % 2 == 0
                        1 -> y % 2 == 0
                        2 -> x % 3 == 0
                        3 -> (x + y) % 3 == 0
                        4 -> (x / 3 + y / 2) % 2 == 0
                        5 -> x * y % 2 + x * y % 3 == 0
                        6 -> (x * y % 2 + x * y % 3) % 2 == 0
                        7 -> ((x + y) % 2 + x * y % 3) % 2 == 0
                        else -> error("Mascara invalida: $mask")
                    }
                    if (invert && !isFunction[y * size + x]) {
                        modules[y * size + x] = !modules[y * size + x]
                    }
                }
            }
        }

        // ---- penalizacion (para elegir la mascara) ----

        private fun penaltyScore(): Int {
            var result = 0

            // filas: modulos del mismo color seguidos y patrones tipo finder
            for (y in 0 until size) {
                var runColor = false
                var runX = 0
                val history = IntArray(7)
                for (x in 0 until size) {
                    if (modules[y * size + x] == runColor) {
                        runX++
                        if (runX == 5) result += PENALTY_N1 else if (runX > 5) result++
                    } else {
                        finderPenaltyAddHistory(runX, history)
                        if (!runColor) result += finderPenaltyCountPatterns(history) * PENALTY_N3
                        runColor = modules[y * size + x]
                        runX = 1
                    }
                }
                result += finderPenaltyTerminateAndCount(runColor, runX, history) * PENALTY_N3
            }

            // columnas: mismo criterio
            for (x in 0 until size) {
                var runColor = false
                var runY = 0
                val history = IntArray(7)
                for (y in 0 until size) {
                    if (modules[y * size + x] == runColor) {
                        runY++
                        if (runY == 5) result += PENALTY_N1 else if (runY > 5) result++
                    } else {
                        finderPenaltyAddHistory(runY, history)
                        if (!runColor) result += finderPenaltyCountPatterns(history) * PENALTY_N3
                        runColor = modules[y * size + x]
                        runY = 1
                    }
                }
                result += finderPenaltyTerminateAndCount(runColor, runY, history) * PENALTY_N3
            }

            // bloques 2x2 del mismo color
            for (y in 0 until size - 1) {
                for (x in 0 until size - 1) {
                    val color = modules[y * size + x]
                    if (color == modules[y * size + x + 1] &&
                        color == modules[(y + 1) * size + x] &&
                        color == modules[(y + 1) * size + x + 1]
                    ) {
                        result += PENALTY_N2
                    }
                }
            }

            // balance entre modulos oscuros y claros
            var dark = 0
            for (m in modules) if (m) dark++
            val total = size * size
            val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            result += k * PENALTY_N4
            return result
        }

        private fun finderPenaltyCountPatterns(history: IntArray): Int {
            val n = history[1]
            val core = n > 0 && history[2] == n && history[3] == n * 3 && history[4] == n && history[5] == n
            return (if (core && history[0] >= n * 4 && history[6] >= n) 1 else 0) +
                (if (core && history[6] >= n * 4 && history[0] >= n) 1 else 0)
        }

        private fun finderPenaltyTerminateAndCount(runColor: Boolean, runLength: Int, history: IntArray): Int {
            var length = runLength
            if (runColor) {
                finderPenaltyAddHistory(length, history)
                length = 0
            }
            length += size
            finderPenaltyAddHistory(length, history)
            return finderPenaltyCountPatterns(history)
        }

        private fun finderPenaltyAddHistory(runLength: Int, history: IntArray) {
            var value = runLength
            if (history[0] == 0) value += size
            System.arraycopy(history, 0, history, 1, history.size - 1)
            history[0] = value
        }

        /** Posiciones (ascendentes) de los patrones de alineacion. */
        private fun alignmentPatternPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val numAlign = version / 7 + 2
            val step = (version * 8 + numAlign * 3 + 5) / (numAlign * 4 - 4) * 2
            val result = IntArray(numAlign)
            result[0] = 6
            var pos = size - 7
            for (i in result.size - 1 downTo 1) {
                result[i] = pos
                pos -= step
            }
            return result
        }
    }

    private fun getBit(x: Int, i: Int): Boolean = ((x ushr i) and 1) != 0

    /** Acumulador de bits (big endian) para armar el flujo de datos. */
    private class BitBuffer {
        private var buffer = IntArray(256)
        var length = 0
            private set

        fun append(value: Int, bits: Int) {
            for (i in bits - 1 downTo 0) {
                if (length == buffer.size) buffer = buffer.copyOf(buffer.size * 2)
                buffer[length++] = (value ushr i) and 1
            }
        }

        fun toBytes(): ByteArray {
            val out = ByteArray(length / 8)
            for (i in 0 until length) {
                if (buffer[i] != 0) {
                    out[i ushr 3] = (out[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte()
                }
            }
            return out
        }
    }
}

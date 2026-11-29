// Los números sueltos de este archivo son la disposición de bits del formato MPEG-TS/ADTS (ISO 13818-1, 14496-3).
@file:Suppress("MagicNumber")

package dev.angel.sonora.engine.video.cast

import java.io.OutputStream

/**
 * Arma un video MPEG-TS (el formato de la TV digital) con imagen H.264 y sonido AAC, para transmitirlo a la Xbox o a una
 * TV por DLNA: YouTube da 1080p con imagen y sonido por separado y esos aparatos solo abren un archivo con los dos. No
 * se vuelve a comprimir nada: solo se empaqueta.
 *
 * Tiempos en unidades de 90 kHz (los del formato). La imagen va con PTS y DTS (los videos de YouTube traen cuadros B, que
 * se decodifican en otro orden del que se muestran) y el reloj (PCR) en su mismo canal.
 */
internal class TsMuxer(private val out: OutputStream) {

    private val counters = HashMap<Int, Int>()

    /** Las tablas que dicen qué hay en el video; se repiten en cada cuadro clave para que el aparato pueda empezar ahí. */
    fun writeTables() {
        writeSection(PAT_PID, pat())
        writeSection(PMT_PID, pmt())
    }

    /** Un cuadro de imagen en formato Annex B (con códigos de inicio). [key]: cuadro clave, se le anteponen SPS y PPS. */
    fun writeVideo(pts90: Long, dts90: Long, annexB: ByteArray, key: Boolean, spsPps: ByteArray) {
        val payload = ByteArrayBuilder().apply {
            add(ACCESS_UNIT_DELIMITER)
            if (key) add(spsPps)
            add(annexB)
        }.toByteArray()
        val header = pesHeader(VIDEO_STREAM_ID, pts90, dts90, payload.size, unbounded = true)
        packetize(VIDEO_PID, header + payload, pcr90 = dts90, randomAccess = key)
    }

    /** Un cuadro de sonido AAC con su cabecera ADTS ya puesta. */
    fun writeAudio(pts90: Long, adtsFrame: ByteArray) {
        val header = pesHeader(AUDIO_STREAM_ID, pts90, null, adtsFrame.size, unbounded = false)
        packetize(AUDIO_PID, header + adtsFrame, pcr90 = null, randomAccess = false)
    }

    private fun pesHeader(streamId: Int, pts90: Long, dts90: Long?, payloadSize: Int, unbounded: Boolean): ByteArray {
        val timestamps = if (dts90 != null) timestamp(PTS_WITH_DTS, pts90) + timestamp(DTS_ONLY, dts90) else timestamp(PTS_ONLY, pts90)
        val headerData = OPTIONAL_HEADER + timestamps.size
        val pesLength = if (unbounded) 0 else (headerData + payloadSize).takeIf { it <= MAX_PES_LENGTH } ?: 0
        return byteArrayOf(
            0,
            0,
            1,
            streamId.toByte(),
            (pesLength shr BYTE).toByte(),
            pesLength.toByte(),
            PES_FLAGS.toByte(),
            (if (dts90 != null) FLAGS_PTS_DTS else FLAGS_PTS).toByte(),
            timestamps.size.toByte(),
        ) + timestamps
    }

    /** Parte el paquete en trozos de 188 bytes; el primero lleva el reloj y, si es cuadro clave, la marca de inicio. */
    private fun packetize(pid: Int, data: ByteArray, pcr90: Long?, randomAccess: Boolean) {
        var offset = 0
        var first = true
        while (offset < data.size) {
            val fields = if (first) adaptationFields(pcr90, randomAccess) else ByteArray(0)
            val room = PAYLOAD_BYTES - (if (fields.isEmpty()) 0 else 1 + fields.size)
            val stuffing = (room - (data.size - offset)).coerceAtLeast(0)
            val adaptation = adaptation(fields, stuffing)
            val packet = ByteArrayBuilder()
            packet.add(SYNC.toByte())
            packet.add(((if (first) PUSI else 0) or (pid shr BYTE)).toByte())
            packet.add(pid.toByte())
            packet.add(((if (adaptation.isEmpty()) PAYLOAD_ONLY else ADAPTATION_AND_PAYLOAD) or nextCounter(pid)).toByte())
            packet.add(adaptation)
            val take = PACKET_BYTES - HEADER_BYTES - adaptation.size
            packet.add(data, offset, take)
            out.write(packet.toByteArray())
            offset += take
            first = false
        }
    }

    /** Banderas del campo de adaptación del primer trozo: inicio de cuadro clave y reloj. */
    private fun adaptationFields(pcr90: Long?, randomAccess: Boolean): ByteArray {
        if (pcr90 == null && !randomAccess) return ByteArray(0)
        val flags = (if (randomAccess) RANDOM_ACCESS else 0) or (if (pcr90 != null) PCR_FLAG else 0)
        return byteArrayOf(flags.toByte()) + (pcr90?.let(::pcr) ?: ByteArray(0))
    }

    /** El campo de adaptación completo (con su largo), rellenado para que el último trozo mida 188 bytes. */
    private fun adaptation(fields: ByteArray, stuffing: Int): ByteArray {
        if (fields.isEmpty() && stuffing == 0) return ByteArray(0)
        if (fields.isEmpty()) {
            // Solo relleno: un byte de largo (0) o largo + banderas en 0 + 0xFF.
            return if (stuffing == 1) byteArrayOf(0) else byteArrayOf((stuffing - 1).toByte(), 0) + ByteArray(stuffing - 2) { STUFF }
        }
        return byteArrayOf((fields.size + stuffing).toByte()) + fields + ByteArray(stuffing) { STUFF }
    }

    private fun writeSection(pid: Int, section: ByteArray) {
        val payload = byteArrayOf(0) + section
        val packet = ByteArray(PACKET_BYTES) { STUFF }
        packet[0] = SYNC.toByte()
        packet[1] = (PUSI or (pid shr BYTE)).toByte()
        packet[2] = pid.toByte()
        packet[3] = (PAYLOAD_ONLY or nextCounter(pid)).toByte()
        payload.copyInto(packet, HEADER_BYTES)
        out.write(packet)
    }

    private fun nextCounter(pid: Int): Int {
        val value = counters[pid] ?: 0
        counters[pid] = (value + 1) and COUNTER_MASK
        return value
    }

    private fun pat(): ByteArray = section(
        tableId = 0x00,
        idExtension = 1,
        body = byteArrayOf(0, PROGRAM.toByte(), (RESERVED_3 or (PMT_PID shr BYTE)).toByte(), PMT_PID.toByte()),
    )

    private fun pmt(): ByteArray = section(
        tableId = 0x02,
        idExtension = PROGRAM,
        body = byteArrayOf(
            (RESERVED_3 or (VIDEO_PID shr BYTE)).toByte(),
            VIDEO_PID.toByte(),
            RESERVED_4.toByte(),
            0,
        ) + stream(H264, VIDEO_PID) + stream(AAC_ADTS, AUDIO_PID),
    )

    private fun stream(type: Int, pid: Int) =
        byteArrayOf(type.toByte(), (RESERVED_3 or (pid shr BYTE)).toByte(), pid.toByte(), RESERVED_4.toByte(), 0)

    private fun section(tableId: Int, idExtension: Int, body: ByteArray): ByteArray {
        val length = SECTION_HEADER_AFTER_LENGTH + body.size + CRC_BYTES
        val head = byteArrayOf(
            tableId.toByte(),
            (SECTION_SYNTAX or (length shr BYTE)).toByte(),
            length.toByte(),
            (idExtension shr BYTE).toByte(),
            idExtension.toByte(),
            VERSION_CURRENT.toByte(),
            0,
            0,
        )
        val withoutCrc = head + body
        val crc = crc32(withoutCrc)
        return withoutCrc + byteArrayOf((crc shr 24).toByte(), (crc shr 16).toByte(), (crc shr BYTE).toByte(), crc.toByte())
    }

    internal companion object {
        const val PACKET_BYTES = 188
        private const val HEADER_BYTES = 4
        private const val PAYLOAD_BYTES = PACKET_BYTES - HEADER_BYTES
        private const val SYNC = 0x47
        private const val PUSI = 0x40
        private const val PAYLOAD_ONLY = 0x10
        private const val ADAPTATION_AND_PAYLOAD = 0x30
        private const val COUNTER_MASK = 0x0F
        private const val RANDOM_ACCESS = 0x40
        private const val PCR_FLAG = 0x10
        private const val STUFF: Byte = 0xFF.toByte()
        private const val BYTE = 8

        const val PAT_PID = 0x0000
        const val PMT_PID = 0x1000
        const val VIDEO_PID = 0x0100
        const val AUDIO_PID = 0x0101
        private const val PROGRAM = 1
        private const val H264 = 0x1B
        private const val AAC_ADTS = 0x0F
        private const val RESERVED_3 = 0xE0
        private const val RESERVED_4 = 0xF0
        private const val SECTION_SYNTAX = 0xB0
        private const val VERSION_CURRENT = 0xC1
        private const val SECTION_HEADER_AFTER_LENGTH = 5
        private const val CRC_BYTES = 4

        private const val VIDEO_STREAM_ID = 0xE0
        private const val AUDIO_STREAM_ID = 0xC0
        private const val PES_FLAGS = 0x80
        private const val FLAGS_PTS = 0x80
        private const val FLAGS_PTS_DTS = 0xC0
        private const val OPTIONAL_HEADER = 3
        private const val MAX_PES_LENGTH = 0xFFFF
        private const val PTS_ONLY = 0x2
        private const val PTS_WITH_DTS = 0x3
        private const val DTS_ONLY = 0x1

        /** Delimitador de cuadro: algunos decodificadores de TV lo necesitan para saber dónde empieza cada imagen. */
        private val ACCESS_UNIT_DELIMITER = byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte())

        /** PTS o DTS en los 5 bytes del formato (33 bits con marcas). */
        fun timestamp(prefix: Int, t: Long): ByteArray = byteArrayOf(
            ((prefix shl 4) or ((t shr 29).toInt() and 0x0E) or 1).toByte(),
            (t shr 22).toByte(),
            (((t shr 14).toInt() and 0xFE) or 1).toByte(),
            (t shr 7).toByte(),
            (((t shl 1).toInt() and 0xFE) or 1).toByte(),
        )

        /** Reloj de programa: base de 33 bits a 90 kHz, extensión en 0. */
        fun pcr(base: Long): ByteArray = byteArrayOf(
            (base shr 25).toByte(),
            (base shr 17).toByte(),
            (base shr 9).toByte(),
            (base shr 1).toByte(),
            (((base and 1).toInt() shl 7) or 0x7E).toByte(),
            0,
        )

        /** CRC-32/MPEG-2 de las tablas. */
        fun crc32(data: ByteArray): Int {
            var crc = -1
            for (byte in data) {
                crc = crc xor ((byte.toInt() and 0xFF) shl 24)
                repeat(8) { crc = if (crc and Int.MIN_VALUE != 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1 }
            }
            return crc
        }

        /**
         * Cabecera ADTS de un cuadro AAC desde la configuración del sonido (csd-0 del MP4: tipo, frecuencia y canales).
         */
        fun adts(audioSpecificConfig: ByteArray, frameBytes: Int): ByteArray {
            val objectType = (audioSpecificConfig[0].toInt() and 0xFF) shr 3
            val frequency = ((audioSpecificConfig[0].toInt() and 0x07) shl 1) or ((audioSpecificConfig[1].toInt() and 0xFF) shr 7)
            val channels = ((audioSpecificConfig[1].toInt() and 0xFF) shr 3) and 0x0F
            val length = frameBytes + ADTS_BYTES
            // ADTS guarda el perfil como tipo - 1; HE-AAC (5) se anuncia como LC (el SBR va implícito).
            val profile = (if (objectType == HE_AAC) AAC_LC else objectType) - 1
            return byteArrayOf(
                0xFF.toByte(),
                0xF1.toByte(),
                ((profile shl 6) or (frequency shl 2) or (channels shr 2)).toByte(),
                (((channels and 0x03) shl 6) or (length shr 11)).toByte(),
                (length shr 3).toByte(),
                (((length and 0x07) shl 5) or 0x1F).toByte(),
                0xFC.toByte(),
            )
        }

        const val ADTS_BYTES = 7
        private const val HE_AAC = 5
        private const val AAC_LC = 2

        /** Si el cuadro viene con largos (AVCC: 4 bytes por NAL) en vez de códigos de inicio, se convierte. */
        fun toAnnexB(sample: ByteArray): ByteArray {
            val startCode = sample.size > 4 && sample[0] == 0.toByte() && sample[1] == 0.toByte() &&
                (sample[2] == 1.toByte() || (sample[2] == 0.toByte() && sample[3] == 1.toByte()))
            if (startCode) return sample
            val out = ByteArrayBuilder()
            var offset = 0
            while (offset + 4 <= sample.size) {
                val length = ((sample[offset].toInt() and 0xFF) shl 24) or ((sample[offset + 1].toInt() and 0xFF) shl 16) or
                    ((sample[offset + 2].toInt() and 0xFF) shl 8) or (sample[offset + 3].toInt() and 0xFF)
                offset += 4
                if (length <= 0 || offset + length > sample.size) break
                out.add(START_CODE)
                out.add(sample, offset, length)
                offset += length
            }
            return out.toByteArray()
        }

        private val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}

/** Un ByteArrayOutputStream sin excepciones declaradas, para armar paquetes. */
internal class ByteArrayBuilder {
    private val buffer = java.io.ByteArrayOutputStream()

    fun add(byte: Byte) = buffer.write(byte.toInt())

    fun add(bytes: ByteArray) = buffer.write(bytes, 0, bytes.size)

    fun add(bytes: ByteArray, offset: Int, length: Int) = buffer.write(bytes, offset, length)

    fun toByteArray(): ByteArray = buffer.toByteArray()
}

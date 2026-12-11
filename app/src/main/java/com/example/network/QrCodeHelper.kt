package com.example.network

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject

data class PairingInfo(
    val deviceId: String,
    val deviceName: String,
    val ipAddress: String,
    val port: Int
)

object QrCodeHelper {

    fun buildPairingUri(info: PairingInfo): String {
        return Uri.Builder()
            .scheme("wishare")
            .authority("pair")
            .appendQueryParameter("id", info.deviceId)
            .appendQueryParameter("name", info.deviceName)
            .appendQueryParameter("ip", info.ipAddress)
            .appendQueryParameter("port", info.port.toString())
            .build()
            .toString()
    }

    fun parsePairingPayload(raw: String): PairingInfo? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // Format 1: wishare://pair?ip=...&port=...&name=...&id=...
        if (trimmed.startsWith("wishare://", ignoreCase = true)) {
            val uri = Uri.parse(trimmed)
            val ip = uri.getQueryParameter("ip")?.trim().orEmpty()
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: WiShareNetworkManager.DEFAULT_PORT
            val name = uri.getQueryParameter("name")?.trim().orEmpty().ifBlank { "WiShare Device" }
            val id = uri.getQueryParameter("id")?.trim().orEmpty().ifBlank { "$ip:$port" }
            if (isValidIpv4(ip) && port in 1..65535) {
                return PairingInfo(deviceId = id, deviceName = name, ipAddress = ip, port = port)
            }
        }

        // Format 2: JSON payload
        if (trimmed.startsWith("{")) {
            try {
                val obj = JSONObject(trimmed)
                val ip = obj.optString("ip", "").trim()
                val port = obj.optInt("port", WiShareNetworkManager.DEFAULT_PORT)
                val name = obj.optString("name", "WiShare Device").trim().ifBlank { "WiShare Device" }
                val id = obj.optString("id", "$ip:$port").trim().ifBlank { "$ip:$port" }
                if (isValidIpv4(ip) && port in 1..65535) {
                    return PairingInfo(deviceId = id, deviceName = name, ipAddress = ip, port = port)
                }
            } catch (_: Exception) {
                // Fall through to ip:port check
            }
        }

        // Format 3: plain ip or ip:port
        val parts = trimmed.split(":")
        val ipPart = parts.firstOrNull()?.trim().orEmpty()
        val portPart = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: WiShareNetworkManager.DEFAULT_PORT
        if (isValidIpv4(ipPart) && portPart in 1..65535) {
            return PairingInfo(
                deviceId = "$ipPart:$portPart",
                deviceName = "WiShare ($ipPart)",
                ipAddress = ipPart,
                port = portPart
            )
        }
        return null
    }

    fun isValidIpv4(ip: String): Boolean {
        val segments = ip.split(".")
        if (segments.size != 4) return false
        return segments.all { seg ->
            val n = seg.toIntOrNull() ?: return false
            n in 0..255 && seg == n.toString()
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap? {
        return try {
            val hints = mapOf(
                EncodeHintType.MARGIN to 2,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val reader = MultiFormatReader().apply {
                setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
            }
            reader.decode(binaryBitmap).text
        } catch (_: Exception) {
            null
        }
    }

    fun decodeQrFromImageProxy(image: ImageProxy): String? {
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining())
            buffer.get(data)
            val source = PlanarYUVLuminanceSource(
                data,
                plane.rowStride,
                image.height,
                0,
                0,
                image.width,
                image.height,
                false
            )
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val reader = MultiFormatReader().apply {
                setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
            }
            reader.decode(binaryBitmap).text
        } catch (_: Exception) {
            null
        }
    }
}

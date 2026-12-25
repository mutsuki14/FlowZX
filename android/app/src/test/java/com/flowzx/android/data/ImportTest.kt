package com.flowzx.android.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class ImportTest {
    private val url = "https://a.test.com/sub?token=1&x=2"

    @Test
    fun recognizesPayloads() {
        val enc = ShareUri.encode(url)
        val sub = ImportPayload.Subscription("My Sub", url)
        assertEquals(sub, ImportPayload.parse("clash://install-config?url=$enc&name=My%20Sub"))
        assertEquals(sub, ImportPayload.parse("sing-box://import-remote-profile?url=$enc#My%20Sub"))
        assertEquals(sub, ImportPayload.parse("sub://" + Base64.getEncoder().encodeToString(url.toByteArray()) + "#My%20Sub"))
        assertEquals(ImportPayload.Subscription("a.test.com", url), ImportPayload.parse("我的订阅\n$url"))
        val links = "vless://b831381d-6324-4d53-ad4f-8cda48b30811@a.test.com:443?security=tls#A\ntrojan://p@b.test.com:443#B"
        assertEquals(ImportPayload.Nodes(links, 2), ImportPayload.parse(links))
        for (bad in listOf("", "hello", "clash://install-config?url=file%3A%2F%2F%2Fetc", "clash://quit")) assertNull(bad, ImportPayload.parse(bad))
    }

    @Test
    fun decodesNormalAndInvertedQr() {
        val m = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 300, 300)
        for (dark in listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())) {
            val light = dark xor 0x00FFFFFF
            val px = IntArray(300 * 300) { if (m[it % 300, it / 300]) dark else light }
            assertEquals(url, QrImage.decode(RGBLuminanceSource(300, 300, px)))
        }
    }

    @Test
    fun shareQrRoundTrip() {
        val sub = ImportPayload.Subscription("我的 & 订阅+1", url)
        for (text in listOf(ImportPayload.shareLink(sub.name, sub.url), "trojan://p@b.test.com:443#香港")) {
            val m = QrImage.matrix(text)!!
            val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            assertEquals(text, QrImage.decode(RGBLuminanceSource(m.width, m.height, px)))
        }
        assertEquals(sub, ImportPayload.parse(ImportPayload.shareLink(sub.name, sub.url)))
        assertNull(QrImage.matrix("x".repeat(4000)))
    }

    @Test
    fun exportedLogsHideSecrets() {
        val out = LogExport.redact("GET https://u:p@a.test.com/sub?token=SECRET failed, trojan://SECRET@b.com:443#x")
        assertFalse(out, "SECRET" in out || "u:p" in out)
        assertEquals("GET https://a.test.com/… failed, trojan://…", out)
    }
}
